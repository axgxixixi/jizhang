"""FastAPI 依赖：从请求里取当前用户、客户端信息。"""

from __future__ import annotations

import secrets
from typing import Annotated

from fastapi import Depends, Header, Request
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.config import settings
from app.db import get_db
from app.errors import ACCOUNT_DISABLED, INVALID_API_KEY, SESSION_EXPIRED, AppError
from app.models import User
from app.security import decode_access_token

DbSession = Annotated[AsyncSession, Depends(get_db)]


async def require_api_key(x_api_key: Annotated[str | None, Header()] = None) -> None:
    """客户端准入闸门：业务接口要求携带 `X-Api-Key`（与 .env 的 API_KEY 比对）。

    这是"防扫描器/未授权客户端"的廉价闸门，不是用户认证——密钥随 App 分发、
    可被逆向提取，真正的认证仍是账号体系。`API_KEY` 留空时整体跳过（本机调试）。

    比对用 `compare_digest`（常量时间）——别用 `==`，那会泄露前缀匹配长度。
    """
    expected = settings.API_KEY
    if not expected:
        return
    if not x_api_key or not secrets.compare_digest(x_api_key.encode(), expected.encode()):
        raise AppError(INVALID_API_KEY)


def client_ip(request: Request) -> str:
    """取客户端 IP。

    不信任 `X-Forwarded-For`——本项目后端直接对外，没有反向代理，
    接受这个头等于让客户端随意伪造来源。以后真加了代理再打开开关。
    """
    return request.client.host if request.client else ""


def user_agent(request: Request) -> str:
    return request.headers.get("user-agent", "")[:512]


async def current_user(
    db: DbSession,
    authorization: Annotated[str | None, Header()] = None,
) -> User:
    """从 `Authorization: Bearer <token>` 解出当前用户。"""
    if not authorization or not authorization.lower().startswith("bearer "):
        raise AppError(SESSION_EXPIRED)

    token = authorization[7:].strip()
    user_id = decode_access_token(token)

    user = (await db.execute(select(User).where(User.id == user_id))).scalar_one_or_none()
    if user is None:
        # 令牌有效但用户没了（被删）——同样按会话失效处理
        raise AppError(SESSION_EXPIRED)
    if not user.is_active:
        raise AppError(ACCOUNT_DISABLED)
    return user


CurrentUser = Annotated[User, Depends(current_user)]