"""点选验证码：出题、校验、一次性凭证。

（迁移自独立验证码项目的 app/main.py 路由逻辑 + app/store.py 存储逻辑；
存储改为复用本项目的异步 Redis 客户端 `cache.py`，SSH 隧道由 `tunnel.py`
统一负责，不再需要源项目里那套独立的 sshtunnel 封装。）

Redis 里的两把 key：

    captcha:chal:{captcha_id}     题目答案（目标字的 bbox 列表）  TTL = CAPTCHA_TTL_SECONDS
    captcha:token:{token}         验证通过后签发的一次性凭证      TTL = CAPTCHA_TOKEN_TTL_SECONDS

安全要点：
- 答案（bbox 热区）只存在服务端，接口只回图片与提示文字，客户端拿不到；
- 校验一次性：无论对错都先 GET+DEL 把题目取出，失败即作废，重试要重新出题；
- 凭证一次一用：登录 / 发码接口每请求消费一个，避免"一张验证码试两分钟"；
- 与限流（尽力而为、可降级）不同，这里是硬依赖：Redis 挂了就如实报 3002。
"""

from __future__ import annotations

import asyncio
import json
import logging
import random
import secrets
from uuid import uuid4

from redis.exceptions import RedisError

from app import cache
from app.config import settings
from app.errors import (
    CACHE_UNAVAILABLE,
    CAPTCHA_EXPIRED,
    CAPTCHA_INVALID,
    CAPTCHA_REQUIRED,
    AppError,
)
from app.services import captcha_image

logger = logging.getLogger(__name__)

_CHAL_PREFIX = "captcha:chal:"
_TOKEN_PREFIX = "captcha:token:"

_MSG_UNAVAILABLE = "验证码服务暂时不可用，请稍后再试"


async def issue() -> tuple[str, captcha_image.CaptchaResult]:
    """生成一道题并存入 Redis，返回 (captcha_id, 生成结果)。

    图片渲染是纯 CPU 活（几十毫秒起步），丢进线程池，别卡住事件循环。
    """
    result = await asyncio.to_thread(captcha_image.generate, random.Random())
    captcha_id = uuid4().hex
    try:
        await cache.get_client().set(
            _CHAL_PREFIX + captcha_id,
            json.dumps(result.answer, ensure_ascii=False),
            ex=settings.CAPTCHA_TTL_SECONDS,
        )
        cache.clear_degraded()
    except RedisError as exc:
        logger.error("验证码写入失败：%s", exc)
        cache.mark_degraded()
        raise AppError(CACHE_UNAVAILABLE, _MSG_UNAVAILABLE) from exc
    return captcha_id, result


async def _consume(key: str) -> str | None:
    """原子 GET + DEL，返回旧值；key 不存在返回 None。

    用 MULTI/EXEC 保证原子性（不依赖 GETDEL，兼容旧版 Redis），
    同一张验证码 / 同一个凭证都只能被取出一次。
    """
    try:
        async with cache.get_client().pipeline(transaction=True) as pipe:
            pipe.get(key)
            pipe.delete(key)
            value, _ = await pipe.execute()
        cache.clear_degraded()
        return value
    except RedisError as exc:
        logger.error("验证码读取失败：%s", exc)
        cache.mark_degraded()
        raise AppError(CACHE_UNAVAILABLE, _MSG_UNAVAILABLE) from exc


async def verify(captcha_id: str, points: list[tuple[float, float]]) -> str:
    """校验点击坐标（命中 bbox + 顺序），通过后签发一次性凭证并返回。

    任何失败都抛 AppError，且题目已作废（失败重试必须重新出题）。
    """
    raw = await _consume(_CHAL_PREFIX + captcha_id)
    if raw is None:
        # 已过期、已使用，或根本不存在——对外是同一句话
        raise AppError(CAPTCHA_EXPIRED)
    try:
        answer = json.loads(raw)
    except ValueError:
        logger.error("验证码答案数据损坏：%s", captcha_id)
        raise AppError(CAPTCHA_EXPIRED) from None
    if len(answer) != len(points):
        raise AppError(CAPTCHA_EXPIRED)

    tolerance = settings.CAPTCHA_TOLERANCE
    for index, (x, y) in enumerate(points):
        if not (0 <= x <= settings.CAPTCHA_WIDTH and 0 <= y <= settings.CAPTCHA_HEIGHT):
            raise AppError(CAPTCHA_INVALID, "点击位置超出图片范围")
        if not captcha_image.point_hits(answer[index]["bbox"], x, y, tolerance):
            # 统一报错文案：不透露是第几个点错，更不泄露正确答案
            raise AppError(CAPTCHA_INVALID)

    token = secrets.token_hex(16)
    try:
        await cache.get_client().set(
            _TOKEN_PREFIX + token, "1", ex=settings.CAPTCHA_TOKEN_TTL_SECONDS
        )
        cache.clear_degraded()
    except RedisError as exc:
        logger.error("验证凭证写入失败：%s", exc)
        cache.mark_degraded()
        raise AppError(CACHE_UNAVAILABLE, _MSG_UNAVAILABLE) from exc
    return token


async def consume_token(token: str | None) -> None:
    """登录 / 发码接口的闸门：消费一次性凭证。

    `CAPTCHA_REQUIRED=false` 时直接放行（App 尚未接入时的过渡开关）。
    凭证在业务规则之前消费——无论密码对错都只算一次，
    否则一张验证码能拿着试两分钟密码。
    """
    if not settings.CAPTCHA_REQUIRED:
        return
    if not token:
        raise AppError(CAPTCHA_REQUIRED)
    consumed = await _consume(_TOKEN_PREFIX + token)
    if consumed is None:
        raise AppError(CAPTCHA_REQUIRED, "安全验证已失效，请重新验证")