"""智谱 Embedding 客户端。

实现 LangChain 的 Embeddings 接口，便于在 LangChain 链中复用；
文档处理时批量调用，检索时对单个问题调用。
"""

import httpx
from langchain_core.embeddings import Embeddings

from app.config import settings

# 单次批量 Embedding 的最大文本数（避免超出接口限制）
BATCH_SIZE = 32


class ZhipuEmbeddings(Embeddings):
    """智谱 Embedding 模型（OpenAI 兼容格式 /embeddings 接口）。"""

    def __init__(self) -> None:
        self._client = httpx.Client(
            base_url=settings.zhipu_base_url,
            headers={"Authorization": f"Bearer {settings.zhipu_api_key}"},
            timeout=60,
        )

    def embed_documents(self, texts: list[str]) -> list[list[float]]:
        """批量生成文档向量：按 BATCH_SIZE 分批调用后合并结果。"""
        vectors: list[list[float]] = []
        for i in range(0, len(texts), BATCH_SIZE):
            batch = texts[i:i + BATCH_SIZE]
            vectors.extend(self._call(batch))
        return vectors

    def embed_query(self, text: str) -> list[float]:
        """生成单个问题的查询向量。"""
        return self._call([text])[0]

    def _call(self, texts: list[str]) -> list[list[float]]:
        """调用智谱 Embedding 接口。"""
        response = self._client.post("/embeddings", json={
            "model": settings.embedding_model,
            "input": texts,
            # 显式指定维度，必须与 ES 索引 mapping 和 .env 中 EMBEDDING_DIMS 一致
            "dimensions": settings.embedding_dims,
        })
        response.raise_for_status()
        data = response.json()
        # OpenAI 兼容格式：data[].embedding，按 index 排序保证与输入顺序一致
        items = sorted(data["data"], key=lambda x: x["index"])
        return [item["embedding"] for item in items]
