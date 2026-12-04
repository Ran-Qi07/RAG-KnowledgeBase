"""内部问答接口：POST /internal/chat（SSE 流式）。

仅供 Java 主后端调用（X-Internal-Token 认证，且服务只监听 127.0.0.1）。
"""

import json
import logging

from fastapi import APIRouter, Depends, Request
from fastapi.responses import StreamingResponse
from pydantic import BaseModel, Field

from app.rag.chain import ChatParams, RagChain

logger = logging.getLogger(__name__)
router = APIRouter()


class HistoryMessage(BaseModel):
    """一条历史消息。"""
    role: str = Field(pattern="^(USER|ASSISTANT)$")
    content: str


class ChatRequest(BaseModel):
    """Java 后端发来的问答请求（字段与 RagAiClient 对应）。"""
    trace_id: str
    user_id: int
    conversation_id: int
    question: str = Field(max_length=2000)
    history: list[HistoryMessage] = []
    kb_id: int
    vector_top_k: int = 20
    bm25_top_k: int = 20
    rerank_top_n: int = 8
    score_threshold: float = 0.0


def verify_internal_token(request: Request) -> None:
    """服务间认证：校验 X-Internal-Token 请求头。"""
    from app.config import settings
    token = request.headers.get("X-Internal-Token", "")
    if token != settings.internal_token:
        from fastapi import HTTPException
        raise HTTPException(status_code=403, detail="非法的内部调用")


@router.post("/internal/chat", dependencies=[Depends(verify_internal_token)])
async def chat(req: ChatRequest, request: Request) -> StreamingResponse:
    """流式问答：把 RAG 链的事件逐个序列化为 SSE data 行。"""
    chain: RagChain = request.app.state.rag_chain

    params = ChatParams(
        question=req.question,
        history=[m.model_dump() for m in req.history],
        kb_id=req.kb_id,
        vector_top_k=req.vector_top_k,
        bm25_top_k=req.bm25_top_k,
        rerank_top_n=req.rerank_top_n,
        score_threshold=req.score_threshold,
    )

    async def event_stream():
        logger.info("开始问答: trace=%s, kb=%s, conv=%s",
                    req.trace_id, req.kb_id, req.conversation_id)
        async for event in chain.run(params):
            # SSE 协议：data: <json>\n\n
            yield f"data: {json.dumps(event, ensure_ascii=False)}\n\n"
        logger.info("问答结束: trace=%s", req.trace_id)

    return StreamingResponse(event_stream(), media_type="text/event-stream")
