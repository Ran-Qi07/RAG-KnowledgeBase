"""智谱 Reranker 客户端。

对混合检索的候选片段做二次精排，输出相关度分数。
接口失败时降级：按原始顺序返回（不阻断问答主流程）。
"""

import logging

import httpx

from app.config import settings

logger = logging.getLogger(__name__)


class ZhipuReranker:
    """智谱 Rerank 模型客户端。"""

    def __init__(self) -> None:
        self._client = httpx.Client(
            base_url=settings.zhipu_base_url,
            headers={"Authorization": f"Bearer {settings.zhipu_api_key}"},
            timeout=60,
        )

    def rerank(self, query: str, documents: list[str], top_n: int) -> list[tuple[int, float]]:
        """对候选文档精排。

        Args:
            query: 用户问题（改写后）
            documents: 候选片段正文列表
            top_n: 保留数量

        Returns:
            [(原始下标, 相关度分数), ...] 按分数降序。
            接口异常时返回原始顺序（分数置 0），保证问答可用。
        """
        if not documents:
            return []
        try:
            response = self._client.post("/rerank", json={
                "model": settings.rerank_model,
                "query": query,
                "documents": documents,
                "top_n": min(top_n, len(documents)),
            })
            response.raise_for_status()
            data = response.json()
            # 返回格式：results[].index / results[].relevance_score
            results = data.get("results", [])
            return [(r["index"], float(r.get("relevance_score", 0.0))) for r in results]
        except Exception as e:  # 网络/鉴权/限流等异常统一降级
            logger.warning("Rerank 调用失败，降级为原始顺序: %s", e)
            return [(i, 0.0) for i in range(min(top_n, len(documents)))]
