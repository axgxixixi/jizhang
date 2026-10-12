"""认证路由：注册（含验证码）、登录、刷新、登出。

按约定，路由函数只做参数搬运与信封包装，规则全在 `services/auth.py`。
"""

from __future__ import annotations

from fastapi import APIRouter, Request

from app.deps import DbSession, client_ip, user_agent
from app.envelope import ok
from app.schemas import (
    LoginRequest,
    RefreshRequest,
    RegisterCodeRequest,
    RegisterRequest,
    ResetCodeRequest,
    ResetPasswordRequest,
)
from app.services import auth

router = APIRouter(prefix="/api/v1/auth", tags=["auth"])


@router.post("/register/code", summary="发送注册验证码")
async def register_code(payload: RegisterCodeRequest, db: DbSession, request: Request):
    await auth.send_register_code(db, payload.email, client_ip(request), payload.captcha_token)
    return ok(None)


@router.post("/register", summary="注册并直接登录")
async def register(payload: RegisterRequest, db: DbSession, request: Request):
    session = await auth.register(
        db,
        email=payload.email,
        password=payload.password,
        code=payload.code,
        client_ip=client_ip(request),
        user_agent=user_agent(request),
    )
    return ok(session.model_dump())


@router.post("/reset/code", summary="发送重置密码验证码")
async def reset_code(payload: ResetCodeRequest, db: DbSession, request: Request):
    await auth.send_reset_code(db, payload.email, client_ip(request), payload.captcha_token)
    return ok(None)


@router.post("/reset", summary="重置密码并直接登录")
async def reset_password(payload: ResetPasswordRequest, db: DbSession, request: Request):
    session = await auth.reset_password(
        db,
        email=payload.email,
        code=payload.code,
        new_password=payload.new_password,
        client_ip=client_ip(request),
        user_agent=user_agent(request),
    )
    return ok(session.model_dump())


@router.post("/login", summary="登录")
async def login(payload: LoginRequest, db: DbSession, request: Request):
    session = await auth.login(
        db,
        email=payload.email,
        password=payload.password,
        captcha_token=payload.captcha_token,
        client_ip=client_ip(request),
        user_agent=user_agent(request),
    )
    return ok(session.model_dump())


@router.post("/refresh", summary="刷新会话")
async def refresh(payload: RefreshRequest, db: DbSession, request: Request):
    session = await auth.refresh(
        db,
        refresh_token=payload.refresh_token,
        client_ip=client_ip(request),
        user_agent=user_agent(request),
    )
    return ok(session.model_dump())


@router.post("/logout", summary="登出")
async def logout(payload: RefreshRequest, db: DbSession):
    await auth.logout(db, refresh_token=payload.refresh_token)
    return ok(None)