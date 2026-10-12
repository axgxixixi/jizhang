"""邮箱验证码：生成、下发、校验。

Redis 里的三把 key（都带 TTL，过期即自动清理）：

    code:{purpose}:{email}           验证码明文       TTL = CODE_TTL_SECONDS
    code:cooldown:{purpose}:{email}  发送冷却标记     TTL = CODE_RESEND_COOLDOWN_SECONDS
    code:attempts:{purpose}:{email}  已尝试次数       TTL = CODE_TTL_SECONDS

`purpose` 把不同用途的码彻底隔离：注册码（"register"）和重置密码码（"reset"）
互不干扰——拿着一个注册码不可能重置别人的密码，反之亦然。

校验成功即删除验证码（一次性使用）。尝试次数上限 `CODE_MAX_ATTEMPTS`
用来挡住"6 位数字暴力猜"——没有它，验证码形同虚设。

与限流不同，这里是**硬依赖**：Redis 挂了就如实报错，不能放行。
"""

from __future__ import annotations

import logging
import secrets

from redis.exceptions import RedisError

from app import cache
from app.config import settings
from app.errors import CACHE_UNAVAILABLE, CODE_SEND_TOO_OFTEN, INVALID_CODE, AppError

logger = logging.getLogger(__name__)

_MSG_CODE_ERROR = "验证码错误或已过期，请重新获取"


#: 默认用途。旧调用点不传 purpose 时行为不变（注册码）
DEFAULT_PURPOSE = "register"


def _code_key(email: str, purpose: str) -> str:
    return f"code:{purpose}:{email}"


def _cooldown_key(email: str, purpose: str) -> str:
    return f"code:cooldown:{purpose}:{email}"


def _attempts_key(email: str, purpose: str) -> str:
    return f"code:attempts:{purpose}:{email}"


def _generate() -> str:
    """定长数字码，用 `secrets` 而不是 `random`——验证码是安全凭据。"""
    length = settings.CODE_LENGTH
    return "".join(secrets.choice("0123456789") for _ in range(length))


async def issue(email: str, purpose: str = DEFAULT_PURPOSE) -> str:
    """生成并存入验证码，返回明文供发送。冷却期内抛 2003。"""
    try:
        client = cache.get_client()
        # 先占冷却位：SET NX 成功才算抢到，避免并发下连发两封
        acquired = await client.set(
            _cooldown_key(email, purpose),
            "1",
            ex=settings.CODE_RESEND_COOLDOWN_SECONDS,
            nx=True,
        )
        if not acquired:
            ttl = await client.ttl(_cooldown_key(email, purpose))
            raise AppError(
                CODE_SEND_TOO_OFTEN,
                f"验证码发送过于频繁，请 {max(ttl, 1)} 秒后再试",
                retry_after=max(ttl, 1),
            )

        code = _generate()
        pipe = client.pipeline()
        pipe.set(_code_key(email, purpose), code, ex=settings.CODE_TTL_SECONDS)
        pipe.delete(_attempts_key(email, purpose))  # 新码，尝试次数归零
        await pipe.execute()
        cache.clear_degraded()
        return code
    except AppError:
        raise
    except RedisError as exc:
        logger.error("验证码写入失败：%s", exc)
        cache.mark_degraded()
        raise AppError(CACHE_UNAVAILABLE, "验证码服务暂时不可用，请稍后再试") from exc


async def verify(email: str, code: str, purpose: str = DEFAULT_PURPOSE) -> None:
    """校验并消费验证码。任何不通过都抛 2004。"""
    try:
        client = cache.get_client()
        stored = await client.get(_code_key(email, purpose))
        if stored is None:
            raise AppError(INVALID_CODE, _MSG_CODE_ERROR)

        if not secrets.compare_digest(stored, code.strip()):
            attempts = await client.incr(_attempts_key(email, purpose))
            if attempts == 1:
                # 让尝试计数器与验证码同生共死
                await client.expire(_attempts_key(email, purpose), settings.CODE_TTL_SECONDS)
            if attempts >= settings.CODE_MAX_ATTEMPTS:
                # 猜太多次了，直接作废这个码，逼用户重新获取
                await client.delete(_code_key(email, purpose))
                logger.warning("验证码尝试次数超限，已作废：%s (%s)", email, purpose)
            raise AppError(INVALID_CODE, _MSG_CODE_ERROR)

        # 一次性：验证通过立刻删除，防止同一码复用到第二个账号
        await client.delete(_code_key(email, purpose), _attempts_key(email, purpose))
        cache.clear_degraded()
    except AppError:
        raise
    except RedisError as exc:
        logger.error("验证码校验失败：%s", exc)
        cache.mark_degraded()
        raise AppError(CACHE_UNAVAILABLE, "验证码服务暂时不可用，请稍后再试") from exc


async def release_cooldown(email: str, purpose: str = DEFAULT_PURPOSE) -> None:
    """发信失败时把冷却位还回去，否则用户要白等一分钟才能重试。"""
    try:
        await cache.get_client().delete(_cooldown_key(email, purpose))
    except RedisError as exc:  # noqa: BLE001
        logger.debug("清除冷却位失败（忽略）：%s", exc)