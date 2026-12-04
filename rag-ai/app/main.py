"""RAG Python AI 服务入口。

职责：
  1. 提供 /internal/chat 流式问答接口（仅供 Java 后端调用）；
  2. 进程内启动 Redis Streams 文档处理 Worker；
  3. 启动时初始化 ES 索引、RAG 主链等单例。

启动方式：uvicorn app.main:app --host 127.0.0.1 --port 8000
"""

import asyncio
import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI

from app.api.chat import router as chat_router
from app.config import settings
from app.core.es import create_es_client, ensure_index
from app.ingestion.pipeline import IngestionPipeline
from app.rag.chain import RagChain
from app.rag.embeddings import ZhipuEmbeddings
from app.rag.reranker import ZhipuReranker
from app.rag.retriever import HybridRetriever
from app.worker.consumer import IngestionWorker

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s %(levelname)s [%(name)s] %(message)s",
)
logger = logging.getLogger(__name__)


@asynccontextmanager
async def lifespan(app: FastAPI):
    """应用生命周期：启动时初始化组件并拉起 Worker，关闭时停止。"""
    # ---- 初始化 ----
    es = create_es_client()
    ensure_index(es)

    embeddings = ZhipuEmbeddings()
    reranker = ZhipuReranker()
    retriever = HybridRetriever(es)

    # RAG 主链（无状态，全局单例）
    app.state.rag_chain = RagChain(retriever, embeddings, reranker)

    # 文档处理 Worker（进程内 asyncio 任务，不引入 Celery）
    worker = IngestionWorker(IngestionPipeline(es, embeddings))
    worker_task = asyncio.create_task(worker.start())

    logger.info("RAG AI 服务已启动: %s:%s", settings.host, settings.port)
    yield

    # ---- 关闭 ----
    await worker.stop()
    worker_task.cancel()


app = FastAPI(title="RAG AI Service", lifespan=lifespan)
app.include_router(chat_router)


@app.get("/health")
async def health() -> dict:
    """健康检查（Java 端与监控使用）。"""
    return {"status": "ok"}
