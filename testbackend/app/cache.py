"""Redis：验证码、发送冷却、限流计数。

这里只放**临时状态**。会话（refresh token）在 PostgreSQL 里，因为那是
必须持久化的业务数据，丢了就等于所有人被登出。

Redis 通过隧道访问，隧道抖动时连接会失败。这里的策略是"快速失败 +
降级标志"：限流这种尽力而为的调用在降级期间直接放行，而不是让每个
请求都卡满超时。验证码是硬依赖，失败就如实报错。
"""

from __future__ import annotations

import logging
import time

import redis.asyncio as aioredis

from app.config import settings

logger = logging.getLogger(__name__)

#: 降级标志生效时长（秒）：避免每个请求都去戳一次已经挂掉的 Redis
_DEGRADED_COOLDOWN = 5.0

_client: aioredis.Redis | None = None
_degraded_until: float = 0.0


def get_client() -> aioredis.Redis:
    global _client
    if _client is None:
        host, port = settings.redis_endpoint
        _client = aioredis.Redis(
            host=host,
            port=port,
            db=settings.REDIS_DB,
            password=settings.REDIS_PASSWORD or None,
            decode_responses=True,
            socket_connect_timeout=3,
            socket_timeout=5,
            health_check_interval=30,
            retry_on_timeout=False,
        )
        logger.info("Redis 客户端已创建：%s:%s/%s", host, port, settings.REDIS_DB)
    return _client


def mark_degraded() -> None:
    """记一次失败，让后续尽力而为的调用在冷却期内直接跳过。"""
    global _degraded_until
    _degraded_until = time.time() + _DEGRADED_COOLDOWN


def is_degraded() -> bool:
    return time.time() < _degraded_until


def clear_degraded() -> None:
    global _degraded_until
    _degraded_until = 0.0


async def ping() -> None:
    """探活。失败抛异常。"""
    await get_client().ping()


async def close() -> None:
    global _client
    if _client is not None:
        try:
            await _client.aclose()
        except Exception:  # noqa: BLE001
            pass
        _client = None