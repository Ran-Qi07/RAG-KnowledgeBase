"""端到端联调脚本（开发验证用，不属于业务代码）。

验证链路：
  登录(admin) → 创建并发布知识库 → 上传文档 → 等待异步处理 →
  创建会话 → SSE 流式问答 → 校验引用 → 校验历史消息持久化。
"""

import http.cookiejar
import json
import sys
import time
import urllib.error
import urllib.request
import uuid
from pathlib import Path

BASE = "http://127.0.0.1:8080"
AI_BASE = "http://127.0.0.1:8000"
TEST_FILE = Path(__file__).parent / "差旅管理制度.txt"

jar = http.cookiejar.CookieJar()
opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))


def cookie(name: str) -> str:
    for c in jar:
        if c.name == name:
            return c.value
    return ""


def api(method: str, path: str, body=None, raw: bytes | None = None,
        content_type: str = "application/json"):
    """带 CSRF 头的 JSON 请求。"""
    data = raw if raw is not None else (json.dumps(body).encode() if body is not None else None)
    req = urllib.request.Request(BASE + path, data=data, method=method,
                                 headers={"Content-Type": content_type,
                                          "X-XSRF-TOKEN": cookie("XSRF-TOKEN")})
    try:
        with opener.open(req, timeout=60) as resp:
            text = resp.read().decode("utf-8")
            return resp.status, json.loads(text) if text else None
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "replace")


def check(name: str, ok: bool, detail: str = ""):
    print(f"[{'PASS' if ok else 'FAIL'}] {name}" + (f" - {detail}" if detail else ""))
    if not ok:
        sys.exit(1)


# ---------- 0. AI 服务健康 ----------
with urllib.request.urlopen(AI_BASE + "/health", timeout=5) as r:
    check("AI 服务健康检查", json.load(r)["status"] == "ok")

# ---------- 1. CSRF + 登录 ----------
status, result = api("GET", "/api/auth/csrf")
check("获取 CSRF Token", status == 200, str(result))

status, result = api("POST", "/api/auth/login",
                     {"username": "admin", "password": "123456"})
check("管理员登录", status == 200 and result["code"] == 0, str(result))
check("初始管理员需强制改密", result["data"]["mustChangePassword"] is True)

# ---------- 2. 创建并发布知识库 ----------
kb_name = f"综合制度知识库-{uuid.uuid4().hex[:6]}"
status, result = api("POST", "/api/admin/kb", {
    "name": kb_name, "description": "E2E 测试",
    "vectorTopK": 20, "bm25TopK": 20, "rerankTopN": 8, "scoreThreshold": 0,
})
check("创建知识库", status == 200 and result["code"] == 0, str(result))
kb_id = result["data"]["id"]

status, result = api("PUT", f"/api/admin/kb/{kb_id}/status?status=PUBLISHED")
check("发布知识库", status == 200 and result["code"] == 0, str(result))

# ---------- 3. 上传测试文档（multipart） ----------
boundary = uuid.uuid4().hex
file_bytes = TEST_FILE.read_bytes()
body = (
    f"--{boundary}\r\n"
    f'Content-Disposition: form-data; name="files"; filename="{TEST_FILE.name}"\r\n'
    f"Content-Type: text/plain\r\n\r\n"
).encode() + file_bytes + f"\r\n--{boundary}--\r\n".encode()

status, result = api("POST", f"/api/kb/{kb_id}/documents/upload", raw=body,
                     content_type=f"multipart/form-data; boundary={boundary}")
check("上传文档", status == 200 and result["code"] == 0, str(result))
doc_id = result["data"]["accepted"][0]["id"]

# ---------- 4. 等待异步处理完成 ----------
deadline = time.time() + 180
final = None
while time.time() < deadline:
    status, result = api("GET", f"/api/kb/{kb_id}/documents?page=1")
    doc = next(d for d in result["data"]["records"] if d["id"] == doc_id)
    final = doc
    print(f"   文档状态: {doc['status']} (分块 {doc['chunkCount']})")
    if doc["status"] in ("COMPLETED", "FAILED"):
        break
    time.sleep(5)
check("文档异步处理完成", final and final["status"] == "COMPLETED",
      f"status={final['status'] if final else '?'} reason={final.get('failReason') if final else ''}")
check("文档已生成分块", (final["chunkCount"] or 0) > 0, f"chunks={final['chunkCount']}")

# ---------- 5. 创建会话并流式问答 ----------
status, result = api("POST", "/api/conversations",
                     {"knowledgeBaseId": kb_id, "title": "差旅咨询"})
check("创建会话", status == 200 and result["code"] == 0, str(result))
conv_id = result["data"]["id"]

req = urllib.request.Request(
    BASE + "/api/chat/stream",
    data=json.dumps({"conversationId": conv_id,
                     "question": "一线城市出差住宿标准是多少？"}).encode(),
    method="POST",
    headers={"Content-Type": "application/json",
             "X-XSRF-TOKEN": cookie("XSRF-TOKEN")})
answer_parts, citations, done = [], None, False
with opener.open(req, timeout=300) as resp:
    decoder = lambda b: b.decode("utf-8")
    buf = ""
    for raw_line in resp:
        line = raw_line.decode("utf-8").rstrip("\n")
        if not line.startswith("data:"):
            continue
        payload = line[5:].strip()
        if not payload:
            continue
        event = json.loads(payload)
        if isinstance(event, dict) and "content" in event:
            answer_parts.append(event["content"])
        elif isinstance(event, list):
            citations = event
        elif isinstance(event, dict) and "messageId" in event:
            done = True
        elif isinstance(event, dict) and "message" in event:
            print("   SSE 错误:", event)

answer = "".join(answer_parts)
print(f"\n回答：{answer}\n")
check("流式回答非空", len(answer) > 0)
check("回答包含知识库内容(500元)", "500" in answer)
check("引用片段存在", citations is not None and len(citations) > 0,
      f"citations={len(citations) if citations else 0}")
check("引用包含真实文档名", any(c.get("document_name") == TEST_FILE.name for c in citations or []))
check("流正常结束", done)

# ---------- 6. 历史消息持久化 ----------
status, result = api("GET", f"/api/conversations/{conv_id}/messages")
messages = result["data"]
assistant = [m for m in messages if m["role"] == "ASSISTANT"]
check("历史消息已持久化", len(messages) == 2 and len(assistant) == 1)
check("历史消息保留引用", len(assistant[0]["citations"]) > 0)

# ---------- 7. 权限隔离：普通用户不能访问管理接口 ----------
status, result = api("GET", "/api/admin/kb")
check("管理员可访问管理接口", status == 200)

username = f"user_{uuid.uuid4().hex[:6]}"
status, result = api("POST", "/api/auth/register",
                     {"username": username, "password": "test123456"})
check("普通用户注册", status == 200 and result["code"] == 0, str(result))

# 重新登录为普通用户（会替换当前 Session 的登录态）
status, result = api("POST", "/api/auth/login",
                     {"username": username, "password": "test123456"})
check("普通用户登录", status == 200, str(result))

status, result = api("GET", "/api/admin/kb")
check("普通用户访问管理接口返回 403", status == 403, f"HTTP {status}")

status, result = api("GET", "/api/kb/published")
check("普通用户可看到已发布知识库", status == 200 and len(result["data"]) > 0)

print("\n===== 端到端测试全部通过 =====")
