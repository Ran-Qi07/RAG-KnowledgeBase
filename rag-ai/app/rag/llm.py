"""DeepSeek 大模型客户端（LangChain ChatOpenAI）。

DeepSeek 提供 OpenAI 兼容接口，直接用 langchain-openai 的 ChatOpenAI
并指定 base_url 即可，同时获得 LangChain 的消息抽象与流式能力。
"""

from langchain_core.messages import HumanMessage, SystemMessage
from langchain_openai import ChatOpenAI

from app.config import settings


def create_llm(streaming: bool = True, temperature: float = 0.1) -> ChatOpenAI:
    """创建 DeepSeek 聊天模型。

    Args:
        streaming: 是否流式输出（问答用 True；问题改写用 False）
        temperature: 问答场景取低温度，减少编造
    """
    return ChatOpenAI(
        api_key=settings.deepseek_api_key,
        base_url=settings.deepseek_base_url,
        model=settings.deepseek_model,
        streaming=streaming,
        temperature=temperature,
        timeout=settings.deepseek_timeout,
        max_retries=2,
    )


__all__ = ["create_llm", "SystemMessage", "HumanMessage"]
