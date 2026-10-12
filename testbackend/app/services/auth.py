"""认证服务：注册、登录、刷新、登出。

路由只做参数搬运，规则全在这里。

刷新令牌的**轮换 + 重放检测**是这块最需要注意的地方：每次刷新都作废旧令牌、
签发同 family 的新令牌，且**没有宽限期**。如果一个已作废的令牌又被拿来用，
只有两种可能：客户端并发刷新出了竞态，或者令牌被窃取了。无法区分，
所以按最坏情况处理——撤销整个 family。代价是客户端必须做单飞刷新
（Android 端 `SessionManager` 的 Mutex 就是为此存在的）。
"""

from __future__ import annotations

import logging
from datetime import datetime

from sqlalchemy import select, update
from sqlalchemy.exc import IntegrityError, SQLAlchemyError
from sqlalchemy.ext.asyncio import AsyncSession

from app import cache
from app.config import settings
from app.errors import (
    ACCOUNT_DISABLED,
    DB_UNAVAILABLE,
    EMAIL_TAKEN,
    INVALID_CREDENTIALS,
    SESSION_EXPIRED,
    WEAK_PASSWORD,
    AppError,
)
from app.models import RefreshToken, User
from app.schemas import SessionDto, UserDto
from app.security import (
    create_access_token,
    hash_password,
    hash_refresh_token,
    new_family_id,
    new_refresh_token,
    now_utc,
    password_problem,
    refresh_expiry,
    to_millis,
    verify_password,
)
from app.services import captcha, codes, mail, ratelimit

logger = logging.getLogger(__name__)


def _user_dto(user: User) -> UserDto:
    return UserDto(id=user.id, email=user.email, created_at=to_millis(user.created_at))


async def _issue_session(
    db: AsyncSession,
    user: User,
    *,
    family_id: str,
    client_ip: str,
    user_agent: str,
) -> SessionDto:
    """签发一对令牌并落库刷新令牌。"""
    access_token, expires_in = create_access_token(user.id)
    refresh_plain = new_refresh_token()

    db.add(
        RefreshToken(
            user_id=user.id,
            token_hash=hash_refresh_token(refresh_plain),
            family_id=family_id,
            expires_at=refresh_expiry(),
            user_agent=user_agent[:512],
            client_ip=client_ip[:64],
        )
    )
    await db.commit()

    return SessionDto(
        access_token=access_token,
        refresh_token=refresh_plain,
        expires_in=expires_in,
        user=_user_dto(user),
    )


# ---------------- 注册 ----------------


async def send_register_code(
    db: AsyncSession, email: str, client_ip: str, captcha_token: str | None = None
) -> None:
    """发送注册验证码。已注册的邮箱直接拒绝，省得白等一封邮件。"""
    await ratelimit.send_code(client_ip, email)
    # 先限流后消费验证码凭证：被限流时凭证不消耗，用户还能接着用
    await captcha.consume_token(captcha_token)

    try:
        exists = (await db.execute(select(User.id).where(User.email == email))).scalar_one_or_none()
    except SQLAlchemyError as exc:
        logger.error("查询邮箱占用情况失败：%s", exc)
        raise AppError(DB_UNAVAILABLE) from exc
    if exists is not None:
        raise AppError(EMAIL_TAKEN)

    code = await codes.issue(email)
    try:
        await mail.send_code(email, code)
    except AppError:
        # 发不出去就把冷却位还回去，不然用户要干等一分钟
        await codes.release_cooldown(email)
        raise


async def register(
    db: AsyncSession,
    *,
    email: str,
    password: str,
    code: str,
    client_ip: str,
    user_agent: str,
) -> SessionDto:
    await ratelimit.register(client_ip)

    problem = password_problem(password)
    if problem:
        raise AppError(WEAK_PASSWORD, problem)

    # 先验码再建号：让"码不对"和"邮箱已占用"这两种失败顺序稳定，便于客户端处理
    await codes.verify(email, code)

    try:
        exists = (await db.execute(select(User.id).where(User.email == email))).scalar_one_or_none()
    except SQLAlchemyError as exc:
        logger.error("查询邮箱占用情况失败：%s", exc)
        raise AppError(DB_UNAVAILABLE) from exc
    if exists is not None:
        raise AppError(EMAIL_TAKEN)

    user = User(email=email, password_hash=hash_password(password))
    db.add(user)
    try:
        await db.flush()
    except IntegrityError as exc:
        # 上面查过一次，这里再撞唯一索引说明是并发注册——照样按已注册处理
        await db.rollback()
        raise AppError(EMAIL_TAKEN) from exc
    except SQLAlchemyError as exc:
        await db.rollback()
        logger.error("创建用户失败：%s", exc)
        raise AppError(DB_UNAVAILABLE) from exc

    logger.info("新用户注册：%s (id=%s)", user.email, user.id)
    return await _issue_session(
        db, user, family_id=new_family_id(), client_ip=client_ip, user_agent=user_agent
    )


# ---------------- 重置密码 ----------------


async def send_reset_code(
    db: AsyncSession, email: str, client_ip: str, captcha_token: str | None = None
) -> None:
    """发送重置密码验证码。

    与注册码**相反**：邮箱不存在时静默返回——不生成码、不发信、也不报错。
    否则这个接口就成了"批量探测某邮箱是否注册过"的工具。调用方（客户端）
    看到的永远是一句"验证码已发送"，发信与否只有邮箱主人才知道。
    """
    await ratelimit.send_code(client_ip, email)
    await captcha.consume_token(captcha_token)

    try:
        exists = (await db.execute(select(User.id).where(User.email == email))).scalar_one_or_none()
    except SQLAlchemyError as exc:
        logger.error("查询邮箱占用情况失败：%s", exc)
        raise AppError(DB_UNAVAILABLE) from exc
    if exists is None:
        logger.info("重置验证码请求了未注册邮箱（静默忽略）")
        return

    code = await codes.issue(email, purpose="reset")
    try:
        await mail.send_code(email, code)
    except AppError:
        # 发不出去就把冷却位还回去，不然用户要干等一分钟
        await codes.release_cooldown(email, purpose="reset")
        raise


async def reset_password(
    db: AsyncSession,
    *,
    email: str,
    code: str,
    new_password: str,
    client_ip: str,
    user_agent: str,
) -> SessionDto:
    """校验重置码 → 改密 → **作废该账号的全部旧会话** → 直接签发新会话。

    改密即登录：用户刚证明了邮箱控制权，再要求输一遍新密码纯属折磨。
    撤销所有旧 refresh token 是"重置密码"的题中之义——密码泄漏的场景下，
    只改 hash 而留着旧令牌，等于门锁换了但钥匙还在别人手里。
    """
    await ratelimit.reset(client_ip)

    problem = password_problem(new_password)
    if problem:
        raise AppError(WEAK_PASSWORD, problem)

    await codes.verify(email, code, purpose="reset")

    try:
        user = (await db.execute(select(User).where(User.email == email))).scalar_one_or_none()
    except SQLAlchemyError as exc:
        logger.error("重置密码查询用户失败：%s", exc)
        raise AppError(DB_UNAVAILABLE) from exc
    if user is None:
        # 能通过验证码校验说明信发到过这个邮箱，走到这里只能是账号刚被删
        raise AppError(INVALID_CREDENTIALS)
    if not user.is_active:
        raise AppError(ACCOUNT_DISABLED)

    user.password_hash = hash_password(new_password)
    # 撤销全部未失效令牌（跨 family 全撤）。旧 access token 最长 30 分钟内自然过期
    await db.execute(
        update(RefreshToken)
        .where(RefreshToken.user_id == user.id, RefreshToken.revoked_at.is_(None))
        .values(revoked_at=now_utc())
    )

    logger.info("密码已重置：%s (id=%s)", user.email, user.id)
    # _issue_session 内部 commit：上面的改密 + 撤销 + 新令牌一次事务落盘
    return await _issue_session(
        db, user, family_id=new_family_id(), client_ip=client_ip, user_agent=user_agent
    )


# ---------------- 登录 ----------------


async def login(
    db: AsyncSession,
    *,
    email: str,
    password: str,
    client_ip: str,
    user_agent: str,
    captcha_token: str | None = None,
) -> SessionDto:
    await ratelimit.login(client_ip, email)
    # 点选验证码闸门：无论密码对错，凭证都只算一次（CAPTCHA_REQUIRED=false 时放行）
    await captcha.consume_token(captcha_token)

    try:
        user = (await db.execute(select(User).where(User.email == email))).scalar_one_or_none()
    except SQLAlchemyError as exc:
        logger.error("登录查询失败：%s", exc)
        raise AppError(DB_UNAVAILABLE) from exc

    # 用户不存在与密码错误返回同一个错误码：不给撞库者提供"这个邮箱存在"的信号。
    # 用户不存在时也跑一次哈希校验，让两条分支耗时接近，避免时序侧信道。
    if user is None:
        verify_password(password, _DUMMY_HASH)
        raise AppError(INVALID_CREDENTIALS)
    if not verify_password(password, user.password_hash):
        raise AppError(INVALID_CREDENTIALS)
    if not user.is_active:
        raise AppError(ACCOUNT_DISABLED)

    return await _issue_session(
        db, user, family_id=new_family_id(), client_ip=client_ip, user_agent=user_agent
    )


# 一个固定的假哈希，只为让"用户不存在"分支也付一次 bcrypt 的开销
_DUMMY_HASH = "$2b$12$" + "x" * 53


# ---------------- 刷新 ----------------


async def _revoke_family(db: AsyncSession, family_id: str) -> None:
    await db.execute(
        update(RefreshToken)
        .where(RefreshToken.family_id == family_id, RefreshToken.revoked_at.is_(None))
        .values(revoked_at=now_utc())
    )


async def refresh(
    db: AsyncSession,
    *,
    refresh_token: str,
    client_ip: str,
    user_agent: str,
) -> SessionDto:
    await ratelimit.refresh(client_ip)

    token_hash = hash_refresh_token(refresh_token)
    try:
        record = (
            await db.execute(select(RefreshToken).where(RefreshToken.token_hash == token_hash))
        ).scalar_one_or_none()
    except SQLAlchemyError as exc:
        logger.error("刷新令牌查询失败：%s", exc)
        raise AppError(DB_UNAVAILABLE) from exc

    if record is None:
        raise AppError(SESSION_EXPIRED)

    if record.revoked_at is not None:
        # 已作废的令牌被再次使用 → 判定为重放，整个 family 一起撤销
        logger.warning("检测到刷新令牌重放，撤销整个 family：%s", record.family_id)
        await _revoke_family(db, record.family_id)
        await db.commit()
        raise AppError(SESSION_EXPIRED)

    if record.expires_at <= now_utc():
        raise AppError(SESSION_EXPIRED)

    user = (await db.execute(select(User).where(User.id == record.user_id))).scalar_one_or_none()
    if user is None:
        raise AppError(SESSION_EXPIRED)
    if not user.is_active:
        raise AppError(ACCOUNT_DISABLED)

    # 轮换：旧令牌作废，同 family 发新的
    record.revoked_at = now_utc()
    return await _issue_session(
        db, user, family_id=record.family_id, client_ip=client_ip, user_agent=user_agent
    )


# ---------------- 登出 ----------------


async def logout(db: AsyncSession, *, refresh_token: str) -> None:
    """撤销整个 family，而不只是这一个令牌。

    否则用户"登出"后，攻击者手里那个更早的兄弟令牌仍然能用。
    """
    token_hash = hash_refresh_token(refresh_token)
    try:
        record = (
            await db.execute(select(RefreshToken).where(RefreshToken.token_hash == token_hash))
        ).scalar_one_or_none()
        if record is not None:
            await _revoke_family(db, record.family_id)
            await db.commit()
    except SQLAlchemyError as exc:
        # 登出失败不打扰用户：客户端本地清掉令牌即可，服务端令牌自然过期
        await db.rollback()
        logger.warning("登出时撤销令牌失败（已忽略）：%s", exc)


# ---------------- 清理 ----------------


async def purge_expired_tokens(db: AsyncSession) -> int:
    """删除已过期或早已作废的令牌行。`manage.py purge-tokens` 用。"""
    from sqlalchemy import delete

    result = await db.execute(
        delete(RefreshToken).where(
            (RefreshToken.expires_at < now_utc())
            | (RefreshToken.revoked_at.is_not(None))
        )
    )
    await db.commit()
    return result.rowcount or 0