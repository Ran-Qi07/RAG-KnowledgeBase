"""文档处理流水线：解析 → 分块 → 向量化 → 写入 ES。

由 Redis Streams 消费者调用。设计要点：
  1. 幂等：同一 document_id+version 重复处理时，先删除旧索引再写入；
  2. 阶段上报：每个阶段向事件队列发 progress 事件，管理页面可实时看到状态；
  3. 失败即抛异常，由消费者统一发送 failed 事件并记录原因。
"""

import logging

from elasticsearch import Elasticsearch

from app.config import settings
from app.core.es import ensure_index
from app.ingestion.chunker import Chunk, chunk_blocks
from app.ingestion.parsers import parse_document
from app.rag.embeddings import ZhipuEmbeddings

logger = logging.getLogger(__name__)


class IngestionPipeline:
    """文档处理流水线。"""

    def __init__(self, es: Elasticsearch, embeddings: ZhipuEmbeddings) -> None:
        self._es = es
        self._embeddings = embeddings

    def process(self, task: dict, progress) -> list[Chunk]:
        """处理一个文档，返回生成的分块列表。

        Args:
            task: 队列消息 {task_id, document_id, kb_id, file_path, file_name, file_type, version}
            progress: 阶段上报回调 progress(stage: str)
        """
        document_id = int(task["document_id"])
        kb_id = int(task["kb_id"])
        version = int(task.get("version", 1))

        # 1. 解析
        progress("PARSING")
        blocks = parse_document(task["file_path"], task["file_type"])
        logger.info("解析完成: doc=%s, blocks=%d", document_id, len(blocks))

        # 2. 分块
        progress("CHUNKING")
        chunks = chunk_blocks(blocks)
        logger.info("分块完成: doc=%s, chunks=%d", document_id, len(chunks))

        # 3. 向量化（批量）
        progress("EMBEDDING")
        vectors = self._embeddings.embed_documents([c.content for c in chunks])

        # 4. 写入 ES（先删旧版本数据保证幂等）
        progress("INDEXING")
        self._delete_document_chunks(document_id)
        self._bulk_index(chunks, vectors, task)

        return chunks

    def delete_document(self, document_id: int) -> None:
        """删除文档的全部索引数据（文档删除事件调用）。"""
        self._delete_document_chunks(document_id)

    def delete_kb(self, kb_id: int) -> None:
        """删除知识库的全部索引数据（知识库级联删除事件调用）。"""
        ensure_index(self._es)
        self._es.delete_by_query(
            index=settings.es_index,
            query={"term": {"kb_id": kb_id}},
            refresh=True,
        )

    def _delete_document_chunks(self, document_id: int) -> None:
        """按 document_id 删除该文档所有旧片段（幂等处理的关键）。"""
        ensure_index(self._es)
        self._es.delete_by_query(
            index=settings.es_index,
            query={"term": {"document_id": document_id}},
            refresh=True,
        )

    def _bulk_index(self, chunks: list[Chunk], vectors: list[list[float]], task: dict) -> None:
        """批量写入 ES：_id 使用 chunk_id，天然防重复。"""
        operations = []
        for chunk, vector in zip(chunks, vectors):
            operations.append({"index": {"_index": settings.es_index, "_id": chunk.chunk_id}})
            operations.append({
                "chunk_id": chunk.chunk_id,
                "kb_id": int(task["kb_id"]),
                "document_id": int(task["document_id"]),
                "document_name": task["file_name"],
                "page_no": chunk.page_no,
                "section": chunk.section,
                "chunk_index": chunk.chunk_index,
                "doc_version": int(task.get("version", 1)),
                "content": chunk.content,
                "embedding": vector,
            })
        if not operations:
            return
        response = self._es.bulk(operations=operations, refresh=True)
        if response.get("errors"):
            failed = [item for item in response["items"]
                      if item["index"].get("status", 200) >= 300]
            raise RuntimeError(f"ES 批量写入失败 {len(failed)} 条: {failed[0]['index'].get('error')}")
