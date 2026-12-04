"""混合检索器：BM25 + 向量检索 + RRF 融合。

流程（对应技术方案第 9 章）：
  1. 向量检索：查询向量与 chunk 向量做 HNSW 近邻搜索（语义召回）；
  2. BM25 检索：SmartCN 分词后的全文匹配（关键词召回）；
  3. RRF（Reciprocal Rank Fusion）融合两路结果并去重；
  4. 两路检索都限定 kb_id 过滤，保证只检索允许的已发布知识库。
"""

import logging
from dataclasses import dataclass, field

from elasticsearch import Elasticsearch

from app.config import settings

logger = logging.getLogger(__name__)

# RRF 常数 k：业界常用 60，平衡两路排名差异
RRF_K = 60


@dataclass
class RetrievedChunk:
    """一条检索命中的片段。"""
    chunk_id: str
    document_id: int
    document_name: str
    page_no: int | None
    section: str | None
    content: str
    rrf_score: float = 0.0
    rerank_score: float = 0.0
    extra: dict = field(default_factory=dict)


class HybridRetriever:
    """Elasticsearch 混合检索器。"""

    def __init__(self, es: Elasticsearch) -> None:
        self._es = es

    def search(self, question: str, query_vector: list[float], kb_id: int,
               bm25_top_k: int, vector_top_k: int, rrf_candidates: int = 30) -> list[RetrievedChunk]:
        """执行混合检索，返回 RRF 融合后的候选片段（按融合分数降序）。"""
        # 两路检索共用同一个过滤条件：限定知识库
        kb_filter = {"term": {"kb_id": kb_id}}

        bm25_hits = self._bm25_search(question, kb_filter, bm25_top_k)
        vector_hits = self._vector_search(query_vector, kb_filter, vector_top_k)
        return self._rrf_merge(bm25_hits, vector_hits, rrf_candidates)

    def _bm25_search(self, question: str, kb_filter: dict, top_k: int) -> list[dict]:
        """BM25 全文检索（SmartCN 分词）。"""
        response = self._es.search(
            index=settings.es_index,
            size=top_k,
            query={
                "bool": {
                    "must": [{"match": {"content": question}}],
                    "filter": [kb_filter],
                }
            },
        )
        return [hit["_source"] for hit in response["hits"]["hits"]]

    def _vector_search(self, query_vector: list[float], kb_filter: dict, top_k: int) -> list[dict]:
        """kNN 向量检索（HNSW，cosine 相似度）。"""
        response = self._es.search(
            index=settings.es_index,
            size=top_k,
            knn={
                "field": "embedding",
                "query_vector": query_vector,
                "k": top_k,
                "num_candidates": max(top_k * 5, 50),
                "filter": [kb_filter],
            },
        )
        return [hit["_source"] for hit in response["hits"]["hits"]]

    @staticmethod
    def _rrf_merge(bm25_hits: list[dict], vector_hits: list[dict],
                   limit: int) -> list[RetrievedChunk]:
        """RRF 融合：score = Σ 1/(k + rank)。

        同一片段在两路都命中时分数叠加，排名越靠前贡献越大；
        对 chunk_id 去重后按融合分数排序，截取前 limit 个。
        """
        scores: dict[str, float] = {}
        sources: dict[str, dict] = {}

        for rank, source in enumerate(bm25_hits):
            cid = source["chunk_id"]
            scores[cid] = scores.get(cid, 0.0) + 1.0 / (RRF_K + rank + 1)
            sources.setdefault(cid, source)

        for rank, source in enumerate(vector_hits):
            cid = source["chunk_id"]
            scores[cid] = scores.get(cid, 0.0) + 1.0 / (RRF_K + rank + 1)
            sources.setdefault(cid, source)

        ordered = sorted(scores.items(), key=lambda kv: kv[1], reverse=True)[:limit]
        return [
            RetrievedChunk(
                chunk_id=cid,
                document_id=int(sources[cid].get("document_id", 0)),
                document_name=sources[cid].get("document_name", ""),
                page_no=sources[cid].get("page_no"),
                section=sources[cid].get("section"),
                content=sources[cid].get("content", ""),
                rrf_score=score,
            )
            for cid, score in ordered
        ]
