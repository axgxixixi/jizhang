"""请求级上下文：request_id。

用 contextvar 而不是往函数签名里一路传参——日志、错误信封、响应头
（`X-Request-Id`）都要用到它，穿透各层纯属噪音。
"""

from __future__ import annotations

import uuid
from contextvars import ContextVar

_request_id: ContextVar[str] = ContextVar("request_id", default="")


def new_request_id() -> str:
    return uuid.uuid4().hex[:16]


def set_request_id(value: str) -> None:
    _request_id.set(value)


def get_request_id() -> str:
    return _request_id.get()