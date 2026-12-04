# rag-ai — Python LangChain RAG 服务

仅监听 `127.0.0.1:8000`，只接受 Java 主后端携带 `X-Internal-Token` 的内部调用。

## 启动

```bat
cd D:\RAG项目\rag-ai
python -m venv .venv                # 首次
.venv\Scripts\python.exe -m pip install -r requirements.txt   # 首次
copy .env.example .env              # 首次，然后填写 Key
.venv\Scripts\python.exe -m uvicorn app.main:app --host 127.0.0.1 --port 8000
```

## 目录说明

```text
app/
├── main.py              FastAPI 入口：初始化 ES 索引、RAG 链、文档 Worker
├── config.py            .env 配置（pydantic-settings）
├── api/chat.py          /internal/chat SSE 流式问答接口
├── core/                ES 客户端（HTTPS+CA）、Redis 客户端
├── rag/                 核心：Embedding、Rerank、DeepSeek、混合检索、RAG 主链、提示词
├── ingestion/           解析（PDF/Word/Excel/PPT/HTML）、分块、入库流水线
└── worker/              Redis Streams 消费者
```

## 与 Java 端的事件协议

队列 `rag:ingestion:requests`（Java 发布）：
- `ingestion.requested`：task_id / document_id / kb_id / file_path / file_name / file_type / version
- `document.delete.requested`：document_id

结果事件 `rag:ingestion:events`（Python 发布）：
- `ingestion.progress`：stage = PARSING/CHUNKING/EMBEDDING/INDEXING
- `ingestion.completed`：chunk_count
- `ingestion.failed`：reason

问答 SSE 事件：`token` / `citations` / `usage` / `done` / `error`。
