"""Redis Streams 文档处理消费者。

以消费者组（rag-ai）方式监听 rag:ingestion:requests：
  1. 读取新消息 → 处理 → 发布结果事件 → ACK；
  2. 处理失败发布 failed 事件后同样 ACK（业务失败不重投，
     由管理员在页面上"重试"，会生成新版本任务）；
  3. 启动时先处理 Pending 消息（上次崩溃遗留）。
"""

import asyncio
import json
import logging
import socket

from app.config import settings
from app.core.redis_client import create_redis
from app.ingestion.pipeline import IngestionPipeline

logger = logging.getLogger(__name__)

# 单个任务最大重试次数（处理中异常时）
MAX_RETRY = 2


class IngestionWorker:
    """文档处理 Worker（在 FastAPI 进程内以 asyncio 任务运行）。"""

    def __init__(self, pipeline: IngestionPipeline) -> None:
        self._pipeline = pipeline
        self._redis = create_redis()
        self._consumer_name = f"ai-{socket.gethostname()}"
        self._running = False

    async def start(self) -> None:
        """启动消费循环（先确保消费者组存在）。"""
        self._running = True
        try:
            await self._redis.xgroup_create(
                settings.stream_ingestion_requests,
                settings.consumer_group,
                id="0", mkstream=True)
        except Exception as e:
            if "BUSYGROUP" not in str(e):
                raise
        logger.info("文档处理 Worker 已启动: consumer=%s", self._consumer_name)

        while self._running:
            try:
                # 阻塞 5 秒读取新消息
                records = await self._redis.xreadgroup(
                    settings.consumer_group,
                    self._consumer_name,
                    {settings.stream_ingestion_requests: ">"},
                    count=5,
                    block=5000,
                )
                for _, messages in records or []:
                    for message_id, fields in messages:
                        await self._handle_message(message_id, fields)
            except asyncio.CancelledError:
                break
            except Exception as e:
                logger.error("消费循环异常: %s", e)
                await asyncio.sleep(3)

    async def stop(self) -> None:
        """停止消费循环（服务关闭时调用）。"""
        self._running = False
        await self._redis.aclose()

    async def _handle_message(self, message_id: str, fields: dict) -> None:
        """处理一条队列消息。"""
        event_type = fields.get("event_type", "")
        logger.info("收到任务: %s %s", event_type, fields.get("task_id", ""))

        try:
            if event_type == "ingestion.requested":
                await self._handle_ingestion(fields)
            elif event_type == "document.delete.requested":
                await self._handle_delete(fields)
            elif event_type == "kb.delete.requested":
                await self._handle_delete_kb(fields)
            else:
                logger.warning("未知事件类型: %s", event_type)
            # 处理完成（或业务失败已上报）才 ACK
            await self._redis.xack(
                settings.stream_ingestion_requests,
                settings.consumer_group, message_id)
        except Exception as e:
            # 系统级异常不 ACK，消息留在 Pending，等待人工/重启后处理
            logger.exception("任务处理异常（不 ACK，等待重投）: %s", e)

    async def _handle_ingestion(self, fields: dict) -> None:
        """处理文档入库任务：调用流水线并上报进度/结果。"""
        task = dict(fields)

        # 进度上报：流水线在线程池执行，用 run_coroutine_threadsafe 回到事件循环发事件
        loop = asyncio.get_running_loop()

        def progress(stage: str):
            asyncio.run_coroutine_threadsafe(
                self._publish_event({
                    "type": "ingestion.progress",
                    "task_id": task.get("task_id", ""),
                    "document_id": task.get("document_id", ""),
                    "stage": stage,
                }), loop)

        try:
            # 流水线是同步 IO 密集操作，放到线程池执行避免阻塞事件循环
            chunks = await loop.run_in_executor(
                None, self._pipeline.process, task, progress)

            # 分批回传分块原文，由 Java 写入 MySQL（MySQL 是事实来源，Python 不直接写库）
            batch_size = 50
            for batch_index, start in enumerate(range(0, len(chunks), batch_size)):
                batch = [
                    {
                        "chunk_id": c.chunk_id,
                        "chunk_index": c.chunk_index,
                        "content": c.content,
                        "page_no": c.page_no,
                        "section": c.section,
                    }
                    for c in chunks[start:start + batch_size]
                ]
                await self._publish_event({
                    "type": "ingestion.chunks",
                    "task_id": task.get("task_id", ""),
                    "document_id": task.get("document_id", ""),
                    "batch_index": str(batch_index),
                    "chunks": json.dumps(batch, ensure_ascii=False),
                })

            await self._publish_event({
                "type": "ingestion.completed",
                "task_id": task.get("task_id", ""),
                "document_id": task.get("document_id", ""),
                "chunk_count": str(len(chunks)),
            })
            logger.info("文档处理完成: doc=%s, chunks=%d",
                        task.get("document_id"), len(chunks))
        except Exception as e:
            logger.exception("文档处理失败: doc=%s", task.get("document_id"))
            await self._publish_event({
                "type": "ingestion.failed",
                "task_id": task.get("task_id", ""),
                "document_id": task.get("document_id", ""),
                "reason": str(e)[:500],
            })

    async def _handle_delete(self, fields: dict) -> None:
        """处理文档删除任务：清理 ES 索引。"""
        document_id = int(fields["document_id"])
        loop = asyncio.get_running_loop()
        await loop.run_in_executor(None, self._pipeline.delete_document, document_id)
        logger.info("文档索引已删除: doc=%s", document_id)

    async def _handle_delete_kb(self, fields: dict) -> None:
        """处理知识库级删除任务：清理该知识库下全部 ES 索引。"""
        kb_id = int(fields["kb_id"])
        loop = asyncio.get_running_loop()
        await loop.run_in_executor(None, self._pipeline.delete_kb, kb_id)
        logger.info("知识库索引已删除: kb=%s", kb_id)

    async def _publish_event(self, event: dict) -> None:
        """向结果事件队列发布一条事件。"""
        await self._redis.xadd(settings.stream_ingestion_events, event)
