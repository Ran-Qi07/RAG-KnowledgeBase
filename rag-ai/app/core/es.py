"""Elasticsearch 客户端封装。

本机 ES 开启了 HTTPS + Basic 认证（root 账号仅有 rag-* 索引权限），
使用本地 CA 证书做完整 TLS 校验，不跳过证书验证。
"""

from elasticsearch import Elasticsearch

from app.config import settings


def create_es_client() -> Elasticsearch:
    """创建 ES 客户端（进程内单例使用）。"""
    return Elasticsearch(
        settings.es_url,
        basic_auth=(settings.es_username, settings.es_password),
        ca_certs=settings.es_ca_cert or None,
        verify_certs=True,          # 始终校验证书
        request_timeout=30,
        retry_on_timeout=True,
        max_retries=2,
    )


# 索引 mapping：正文用 SmartCN 分词，向量用 HNSW（cosine 相似度）
def build_index_mappings(dims: int) -> dict:
    """构建 rag-chunks 索引的 mapping（dims 必须与 Embedding 模型一致）。"""
    return {
        "settings": {
            "number_of_shards": 1,
            "number_of_replicas": 0,
        },
        "mappings": {
            "properties": {
                # 正文：SmartCN 中文分词，用于 BM25 检索
                "content": {"type": "text", "analyzer": "smartcn"},
                # 向量：HNSW 近似最近邻索引
                "embedding": {
                    "type": "dense_vector",
                    "dims": dims,
                    "index": True,
                    "similarity": "cosine",
                },
                # 过滤字段
                "chunk_id": {"type": "keyword"},
                "kb_id": {"type": "long"},
                "document_id": {"type": "long"},
                "document_name": {"type": "keyword", "ignore_above": 256},
                "page_no": {"type": "integer"},
                "section": {"type": "keyword", "ignore_above": 256},
                "chunk_index": {"type": "integer"},
                "doc_version": {"type": "integer"},
            }
        },
    }


def ensure_index(es: Elasticsearch) -> None:
    """索引不存在时创建（幂等，可每次启动调用）。"""
    if not es.indices.exists(index=settings.es_index):
        es.indices.create(index=settings.es_index,
                          body=build_index_mappings(settings.embedding_dims))
