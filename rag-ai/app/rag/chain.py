"""RAG 主链：问题改写 → 混合检索 → 精排 → 生成 → 引用校验。

这是问答的核心流程，对应技术方案第 9 章。设计原则：
  1. 代码可控的固定流程（不使用开放式 Agent），保证权限与引用可控；
  2. 任何外部依赖失败都有明确的降级或报错路径；
  3. 引用编号由本模块统一分配与校验，模型不能编造来源。
"""

import logging
import re
from dataclasses import dataclass
from typing import AsyncIterator

from app.rag import prompts
from app.rag.embeddings import ZhipuEmbeddings
from app.rag.llm import create_llm
from app.rag.reranker import ZhipuReranker
from app.rag.retriever import HybridRetriever, RetrievedChunk
from langchain_core.messages import HumanMessage, SystemMessage

logger = logging.getLogger(__name__)

# 回答中的引用标记，如 [1] [2]
CITATION_PATTERN = re.compile(r"\[(\d{1,2})\]")


@dataclass
class ChatParams:
    """一次问答的全部参数（由 Java 后端传入）。"""
    question: str
    history: list[dict]          # [{"role": "USER"/"ASSISTANT", "content": "..."}]
    kb_id: int
    vector_top_k: int
    bm25_top_k: int
    rerank_top_n: int
    score_threshold: float


@dataclass
class CitationItem:
    """最终返回给 Java 的引用项。"""
    ref_index: int
    chunk_id: str
    document_id: int
    document_name: str
    page_no: int | None
    section: str | None
    snippet: str
    cited: bool


class RagChain:
    """RAG 主链。无状态，可被多个请求并发复用。"""

    def __init__(self, retriever: HybridRetriever,
                 embeddings: ZhipuEmbeddings,
                 reranker: ZhipuReranker) -> None:
        self._retriever = retriever
        self._embeddings = embeddings
        self._reranker = reranker

    async def run(self, params: ChatParams) -> AsyncIterator[dict]:
        """执行问答，以事件流形式产出结果（与 Java 端的 SSE 协议对应）。

        事件类型：token / citations / usage / done / error。
        """
        try:
            # ---------- 1. 多轮问题改写 ----------
            standalone_question = await self._rewrite_question(params)
            logger.info("改写后问题: %s", standalone_question)

            # ---------- 2. 查询向量化 + 混合检索 ----------
            query_vector = self._embeddings.embed_query(standalone_question)
            candidates = self._retriever.search(
                question=standalone_question,
                query_vector=query_vector,
                kb_id=params.kb_id,
                bm25_top_k=params.bm25_top_k,
                vector_top_k=params.vector_top_k,
            )

            if not candidates:
                # 完全无检索结果：直接返回固定话术，不调用大模型
                async for event in self._emit_plain_answer(prompts.NO_EVIDENCE_ANSWER):
                    yield event
                return

            # ---------- 3. Rerank 精排 + 阈值过滤 ----------
            ranked = self._reranker.rerank(
                query=standalone_question,
                documents=[c.content for c in candidates],
                top_n=params.rerank_top_n,
            )
            selected: list[RetrievedChunk] = []
            for index, score in ranked:
                chunk = candidates[index]
                chunk.rerank_score = score
                # 阈值过滤（rerank 降级时分数为 0，此时不做阈值过滤以免误杀）
                if params.score_threshold > 0 and score > 0 and score < params.score_threshold:
                    continue
                selected.append(chunk)

            if not selected:
                async for event in self._emit_plain_answer(prompts.NO_EVIDENCE_ANSWER):
                    yield event
                return

            # ---------- 4. 构造带编号的上下文 ----------
            # 引用编号 [1..n] 在这里统一分配，与 selected 列表顺序一一对应
            context = self._build_context(selected)
            messages = [
                SystemMessage(content=prompts.ANSWER_SYSTEM),
                HumanMessage(content=prompts.ANSWER_USER.format(
                    context=context, question=params.question)),
            ]

            # ---------- 5. 流式生成 ----------
            full_answer: list[str] = []
            prompt_tokens = completion_tokens = None
            llm = create_llm(streaming=True)
            async for chunk in llm.astream(messages):
                text = chunk.content if isinstance(chunk.content, str) else ""
                if text:
                    full_answer.append(text)
                    yield {"type": "token", "content": text}
                # 最后一个 chunk 可能携带 usage 元数据
                usage = getattr(chunk, "usage_metadata", None)
                if usage:
                    prompt_tokens = usage.get("input_tokens")
                    completion_tokens = usage.get("output_tokens")

            answer_text = "".join(full_answer)

            # ---------- 6. 引用校验 ----------
            # 只承认 1..n 范围内的编号，模型编造的其他编号直接忽略
            cited_indexes = {
                int(m) for m in CITATION_PATTERN.findall(answer_text)
                if 1 <= int(m) <= len(selected)
            }
            citations = [
                CitationItem(
                    ref_index=i + 1,
                    chunk_id=chunk.chunk_id,
                    document_id=chunk.document_id,
                    document_name=chunk.document_name,
                    page_no=chunk.page_no,
                    section=chunk.section,
                    snippet=chunk.content[:500],  # 引用快照截取前 500 字
                    cited=(i + 1) in cited_indexes,
                )
                for i, chunk in enumerate(selected)
            ]

            yield {
                "type": "citations",
                "items": [vars(c) for c in citations],
            }
            yield {
                "type": "usage",
                "prompt_tokens": prompt_tokens,
                "completion_tokens": completion_tokens,
            }
            yield {"type": "done"}

        except Exception as e:
            logger.exception("RAG 链执行失败")
            yield {"type": "error", "message": f"问答处理失败: {e}"}

    async def _rewrite_question(self, params: ChatParams) -> str:
        """多轮追问改写：结合历史把最新问题改写为独立问题。

        无历史时跳过（省一次模型调用）。
        """
        if not params.history:
            return params.question
        history_text = "\n".join(
            f"{'用户' if m['role'] == 'USER' else '助手'}: {m['content'][:300]}"
            for m in params.history[-6:]
        )
        llm = create_llm(streaming=False, temperature=0.0)
        try:
            response = await llm.ainvoke([
                SystemMessage(content=prompts.REWRITE_SYSTEM),
                HumanMessage(content=prompts.REWRITE_USER.format(
                    history=history_text, question=params.question)),
            ])
            rewritten = response.content.strip()
            return rewritten if rewritten else params.question
        except Exception as e:
            # 改写失败降级为原问题，不阻断问答
            logger.warning("问题改写失败，使用原问题: %s", e)
            return params.question

    @staticmethod
    def _build_context(chunks: list[RetrievedChunk]) -> str:
        """把选中片段拼成带编号、来源信息的参考资料文本。"""
        parts = []
        for i, chunk in enumerate(chunks):
            location = f"《{chunk.document_name}》"
            if chunk.page_no:
                location += f" 第{chunk.page_no}页"
            if chunk.section:
                location += f" / {chunk.section}"
            parts.append(f"[{i + 1}] 来源：{location}\n{chunk.content}")
        return "\n\n".join(parts)

    @staticmethod
    async def _emit_plain_answer(text: str):
        """无检索结果时直接返回固定话术（走相同事件协议）。"""
        yield {"type": "token", "content": text}
        yield {"type": "citations", "items": []}
        yield {"type": "usage", "prompt_tokens": None, "completion_tokens": None}
        yield {"type": "done"}
