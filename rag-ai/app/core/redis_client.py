"""Redis 客户端封装（用于 Streams 任务队列）。"""

import redis.asyncio as aioredis

from app.config import settings


def create_redis() -> aioredis.Redis:
    """创建异步 Redis 客户端（decode_responses=True 直接得到字符串）。"""
    return aioredis.Redis(
        host=settings.redis_host,
        port=settings.redis_port,
        password=settings.redis_password or None,
        decode_responses=True,
    )
