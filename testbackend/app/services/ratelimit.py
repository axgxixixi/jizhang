"""限流：Redis 固定窗口计数器。

刻意做得简单——这是防滥用的**粗粒度**闸门，不是精确计量。固定窗口在
窗口边界上最多允许 2 倍流量，对"别把我的 SMTP 配额刷爆"这个目标足够。

Redis 不可用时**放行**（降级），因为限流是尽力而为的保护：宁可暂时少一层
防护，也不要让整个登录接口因为 Redis 抖动而集体 503。验证码本身的
冷却与尝试次数另有独立存储，见 codes.py。
"""

from __future__ import annotations

import logging

from redis.exceptions import RedisError

from app import cache
from app.errors import TOO_MANY_REQUESTS, AppError

logger = logging.getLogger(__name__)


async def hit(key: str, limit: int, window_seconds: int) -> None:
    """记一次访问；超出限额抛 2002。Redis 不可用则静默放行。"""
    from app.config import settings

    if not settings.RL_WINDOW_ENABLED:
        return
    if cache.is_degraded():
        return

    redis_key = f"rl:{key}"
    try:
        client = cache.get_client()
        # INCR + EXPIRE 不是原子的：极端情况下 key 可能在两者之间过期，
        # 结果是窗口从头开始（放宽一次），不会漏掉限流本身。
        count = await client.incr(redis_key)
        if count == 1:
            await client.expire(redis_key, window_seconds)
        ttl = await client.ttl(redis_key)
        cache.clear_degraded()
    except RedisError as exc:
        logger.warning("限流计数失败，本次放行：%s", exc)
        cache.mark_degraded()
        return

    if count > limit:
        retry_after = max(ttl, 1)
        raise AppError(
            TOO_MANY_REQUESTS,
            f"操作过于频繁，请 {retry_after} 秒后再试",
            retry_after=retry_after,
        )


async def login(ip: str, email: str) -> None:
    from app.config import settings

    await hit(f"login:ip:{ip}", settings.RL_LOGIN_PER_MINUTE, 60)
    await hit(f"login:email:{email}", settings.RL_LOGIN_PER_MINUTE, 60)


async def send_code(ip: str, email: str) -> None:
    from app.config import settings

    await hit(f"code:ip:{ip}", settings.RL_CODE_PER_HOUR, 3600)
    await hit(f"code:email:{email}", settings.RL_CODE_PER_HOUR, 3600)


async def register(ip: str) -> None:
    from app.config import settings

    await hit(f"register:ip:{ip}", settings.RL_REGISTER_PER_HOUR, 3600)  # 每小时每 IP 10 次


async def reset(ip: str) -> None:
    """重置密码的粗粒度闸门（与注册同档）。"""
    from app.config import settings

    await hit(f"reset:ip:{ip}", settings.RL_REGISTER_PER_HOUR, 3600)


async def refresh(ip: str) -> None:
    from app.config import settings

    await hit(f"refresh:ip:{ip}", settings.RL_REFRESH_PER_MINUTE, 60)


async def tx_upload(user_id: int) -> None:
    """记录批量上传的粗粒度闸门。命中 2002 时客户端保留队列退避重试，不会丢数据。"""
    from app.config import settings

    await hit(f"tx:user:{user_id}", settings.RL_TX_UPLOAD_PER_MINUTE, 60)


async def captcha(ip: str) -> None:
    """点选验证码：出题与校验共享配额（按 IP，与源项目一致）。

    共享是刻意的——否则"换一张"刷图片（攒 OCR 样本）和暴力提交坐标可以分头绕。
    """
    from app.config import settings

    await hit(f"captcha:min:{ip}", settings.RL_CAPTCHA_PER_MINUTE, 60)
    await hit(f"captcha:hour:{ip}", settings.RL_CAPTCHA_PER_HOUR, 3600)