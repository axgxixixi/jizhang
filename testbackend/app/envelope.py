"""统一响应信封与全局异常处理。

**每个**响应都是同一个形状，成功失败都不例外：

    {"code": 0, "message": "ok", "data": {...}, "request_id": "..."}

成功一律 HTTP 200 + `code=0`；失败保持同样的信封，但 HTTP 状态码按
`errors.HTTP_STATUS` 来。这样 App 端只需要一套解析逻辑。
"""

from __future__ import annotations

import logging

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from starlette.exceptions import HTTPException as StarletteHTTPException

from app import errors
from app.config import settings
from app.context import get_request_id
from app.errors import AppError

logger = logging.getLogger(__name__)


def envelope(code: int, message: str, data=None) -> dict:
    return {
        "code": code,
        "message": message,
        "data": data,
        "request_id": get_request_id(),
    }


def ok(data=None) -> dict:
    return envelope(errors.OK, errors.MESSAGES[errors.OK], data)


def _json(code: int, message: str, *, data=None, retry_after: int | None = None) -> JSONResponse:
    headers = {"X-Request-Id": get_request_id()}
    if retry_after:
        headers["Retry-After"] = str(retry_after)
    return JSONResponse(
        status_code=errors.status_for(code),
        content=envelope(code, message, data),
        headers=headers,
    )


# 参数校验失败时，把 pydantic 的报错压成一句人话，别把 loc/ctx 原样抛给客户端
def _first_field_error(exc: RequestValidationError) -> str:
    try:
        first = exc.errors()[0]
    except (IndexError, TypeError):
        return errors.MESSAGES[errors.INVALID_PARAMS]
    field = ".".join(str(p) for p in first.get("loc", ()) if p not in ("body", "query", "path"))
    msg = first.get("msg", "格式不正确")
    return f"{field}: {msg}" if field else msg


def install_error_handlers(app: FastAPI) -> None:
    @app.exception_handler(AppError)
    async def _app_error(_: Request, exc: AppError) -> JSONResponse:
        # 限流不是错误，是正常保护，用 info 级别即可
        log = logger.info if exc.code in (errors.TOO_MANY_REQUESTS, errors.CODE_SEND_TOO_OFTEN) else logger.warning
        log("业务错误 code=%s %s", exc.code, exc.message)
        return _json(exc.code, exc.message, data=exc.data, retry_after=exc.retry_after)

    @app.exception_handler(RequestValidationError)
    async def _validation_error(_: Request, exc: RequestValidationError) -> JSONResponse:
        message = _first_field_error(exc)
        logger.info("参数校验失败: %s", message)
        return _json(errors.INVALID_PARAMS, message)

    @app.exception_handler(StarletteHTTPException)
    async def _http_error(_: Request, exc: StarletteHTTPException) -> JSONResponse:
        # 404 / 405 之类也套上信封，否则 App 会解析失败
        code = errors.INVALID_PARAMS if exc.status_code < 500 else errors.INTERNAL_ERROR
        message = str(exc.detail) if exc.detail else errors.message_for(code)
        return _json(code, message)

    @app.exception_handler(Exception)
    async def _unhandled(request: Request, exc: Exception) -> JSONResponse:
        logger.exception("未处理异常 %s %s", request.method, request.url.path)
        # DEBUG 下把异常原文带出来，省得每次都要翻日志；生产环境只给通用文案
        message = errors.MESSAGES[errors.INTERNAL_ERROR]
        if settings.DEBUG:
            message = f"{type(exc).__name__}: {exc}"
        return _json(errors.INTERNAL_ERROR, message)