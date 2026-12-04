"""用户自建知识库端到端测试（开发验证用）。

覆盖：
  1. 用户 A 创建私有知识库、在线新建文本文档、等待处理、查看分块、下载原文；
  2. 用户 A 用自己的知识库问答并校验引用；
  3. 用户 B 无法看到/访问用户 A 的知识库（越权返回 404），也不能用于问答；
  4. 管理员可见并管理用户知识库（列表含所有者、可查看文档、可删除）；
  5. 删除知识库为级联删除（文档与索引一并清理）。
"""

import http.cookiejar
import json
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

BASE = "http://127.0.0.1:8080"

DOC_TITLE = "周报提交规范"
DOC_CONTENT = """周报管理制度

全体员工应在每周五下午5点前提交本周工作周报。
周报需包含：本周完成事项、风险与阻塞、下周工作计划。
周报发送至部门负责人邮箱，并抄送本人直属主管。
未按时提交周报的员工，当月绩效考核将扣除相应分数。
"""


class Session:
    """独立 Cookie 会话（模拟一个浏览器用户）。"""

    def __init__(self):
        self.jar = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(
            urllib.request.HTTPCookieProcessor(self.jar))

    def cookie(self, name):
        for c in self.jar:
            if c.name == name:
                return c.value
        return ""

    def api(self, method, path, body=None, raw=None,
            content_type="application/json", expect_binary=False):
        data = raw if raw is not None else (
            json.dumps(body).encode() if body is not None else None)
        req = urllib.request.Request(
            BASE + path, data=data, method=method,
            headers={"Content-Type": content_type,
                     "X-XSRF-TOKEN": self.cookie("XSRF-TOKEN")})
        try:
            with self.opener.open(req, timeout=60) as resp:
                content = resp.read()
                if expect_binary:
                    return resp.status, content
                return resp.status, json.loads(content) if content else None
        except urllib.error.HTTPError as e:
            return e.code, e.read().decode("utf-8", "replace")

    def login(self, username, password):
        self.api("GET", "/api/auth/csrf")
        status, result = self.api("POST", "/api/auth/login",
                                  {"username": username, "password": password})
        assert status == 200, f"登录失败: {result}"


def check(name, ok, detail=""):
    print(f"[{'PASS' if ok else 'FAIL'}] {name}" + (f" - {detail}" if detail else ""))
    if not ok:
        sys.exit(1)


def wait_document_done(sess, kb_id, doc_id, timeout=180):
    deadline = time.time() + timeout
    doc = None
    while time.time() < deadline:
        status, result = sess.api("GET", f"/api/kb/{kb_id}/documents?page=1")
        doc = next((d for d in result["data"]["records"] if d["id"] == doc_id), None)
        if doc:
            print(f"   文档状态: {doc['status']} (分块 {doc['chunkCount']})")
            if doc["status"] in ("COMPLETED", "FAILED"):
                return doc
        time.sleep(5)
    return doc


def main():
    suffix = uuid.uuid4().hex[:6]
    user_a = f"kba_{suffix}"
    user_b = f"kbb_{suffix}"

    # ---------- 用户 A：注册登录 ----------
    a = Session()
    a.api("GET", "/api/auth/csrf")
    status, result = a.api("POST", "/api/auth/register",
                           {"username": user_a, "password": "test123456"})
    check("用户A注册", status == 200 and result["code"] == 0, str(result))
    a.login(user_a, "test123456")

    # ---------- 创建私有知识库 ----------
    status, result = a.api("POST", "/api/kb", {
        "name": f"我的部门制度-{suffix}", "description": "E2E 用户自建库",
    })
    check("用户A创建知识库", status == 200 and result["code"] == 0, str(result))
    kb_id = result["data"]["id"]
    check("创建后即可用", result["data"]["status"] == "PUBLISHED")

    # ---------- 在线新建文本文档 ----------
    status, result = a.api("POST", f"/api/kb/{kb_id}/documents/text",
                           {"title": DOC_TITLE, "content": DOC_CONTENT})
    check("在线新建文档", status == 200 and result["code"] == 0, str(result))
    doc_id = result["data"]["id"]
    check("文档进入异步处理", result["data"]["status"] in ("PENDING", "PARSING", "CHUNKING"))

    doc = wait_document_done(a, kb_id, doc_id)
    check("文本文档处理完成", doc and doc["status"] == "COMPLETED",
          f"status={doc['status'] if doc else '?'} reason={doc.get('failReason') if doc else ''}")
    check("生成分块", (doc["chunkCount"] or 0) > 0, f"chunks={doc['chunkCount']}")

    # ---------- 查看文档内容 ----------
    status, result = a.api("GET", f"/api/kb/{kb_id}/documents/{doc_id}/chunks")
    chunks = result["data"]
    check("查看分块内容", status == 200 and len(chunks) > 0)
    check("分块包含原文关键内容",
          any("周五" in c["content"] for c in chunks))

    # ---------- 下载原文 ----------
    status, binary = a.api("GET", f"/api/kb/{kb_id}/documents/{doc_id}/download",
                           expect_binary=True)
    check("下载原文", status == 200 and "周五".encode() in binary)

    # ---------- 用私有库问答 ----------
    status, result = a.api("POST", "/api/conversations",
                           {"knowledgeBaseId": kb_id, "title": "周报咨询"})
    check("用私有库创建会话", status == 200 and result["code"] == 0, str(result))
    conv_id = result["data"]["id"]

    req = urllib.request.Request(
        BASE + "/api/chat/stream",
        data=json.dumps({"conversationId": conv_id,
                         "question": "周报最晚什么时候提交？"}).encode(),
        method="POST",
        headers={"Content-Type": "application/json",
                 "X-XSRF-TOKEN": a.cookie("XSRF-TOKEN")})
    answer, citations, done = [], None, False
    with a.opener.open(req, timeout=300) as resp:
        for raw_line in resp:
            line = raw_line.decode("utf-8").rstrip("\n")
            if not line.startswith("data:"):
                continue
            payload = line[5:].strip()
            if not payload:
                continue
            event = json.loads(payload)
            if isinstance(event, dict) and "content" in event:
                answer.append(event["content"])
            elif isinstance(event, list):
                citations = event
            elif isinstance(event, dict) and "messageId" in event:
                done = True
            elif isinstance(event, dict) and "message" in event:
                print("   SSE 错误:", event)
    text = "".join(answer)
    print(f"\n回答：{text}\n")
    check("私有库问答有回答", len(text) > 0)
    check("回答包含周报提交时间", "周五" in text)
    check("返回真实引用", citations and len(citations) > 0,
          f"citations={len(citations) if citations else 0}")
    check("引用文档名正确", any("周报提交规范" in (c.get("document_name") or "")
                                for c in citations or []))
    check("流正常结束", done)

    # ---------- 用户 B：越权隔离 ----------
    b = Session()
    b.api("GET", "/api/auth/csrf")
    status, result = b.api("POST", "/api/auth/register",
                           {"username": user_b, "password": "test123456"})
    check("用户B注册", status == 200 and result["code"] == 0, str(result))
    b.login(user_b, "test123456")

    status, result = b.api("GET", "/api/kb/available")
    check("用户B问答列表看不到A的私有库",
          all(kb["id"] != kb_id for kb in result["data"]))

    status, result = b.api("GET", f"/api/kb/{kb_id}/documents")
    check("用户B访问A的文档列表返回404", status == 404, f"HTTP {status}")

    status, result = b.api("GET", f"/api/kb/{kb_id}/documents/{doc_id}/chunks")
    check("用户B查看A的分块返回404", status == 404, f"HTTP {status}")

    status, result = b.api("POST", "/api/conversations",
                           {"knowledgeBaseId": kb_id, "title": "越权尝试"})
    check("用户B用A的私有库建会话返回404", status == 404, f"HTTP {status}")

    # ---------- 管理员：可见并可管理 ----------
    admin = Session()
    admin.login("admin", "123456")

    status, result = admin.api("GET", "/api/admin/kb?page=1")
    kb_entry = next((k for k in result["data"]["records"] if k["id"] == kb_id), None)
    check("管理员列表可见用户知识库", kb_entry is not None)
    check("管理员看到所有者", kb_entry and kb_entry.get("ownerName") == user_a,
          f"ownerName={kb_entry.get('ownerName') if kb_entry else None}")

    status, result = admin.api("GET", f"/api/kb/{kb_id}/documents?page=1")
    check("管理员可查看用户文档", status == 200)

    # 管理员级联删除用户知识库
    status, result = admin.api("DELETE", f"/api/kb/{kb_id}")
    check("管理员删除用户知识库", status == 200 and result["code"] == 0, str(result))

    status, result = admin.api("GET", f"/api/kb/{kb_id}/documents?page=1")
    check("删除后知识库不可访问", status == 404, f"HTTP {status}")

    status, result = a.api("GET", "/api/kb/mine?page=1")
    check("用户A的列表已无该知识库", all(k["id"] != kb_id for k in result["data"]["records"]))

    print("\n===== 用户自建知识库测试全部通过 =====")


if __name__ == "__main__":
    main()
