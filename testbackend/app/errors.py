"""错误码与业务异常。

号码段与 Android 端 `ErrorCodes` 一一对应，**改动必须两边同步**。
分段约定：
    1xxx  请求本身的问题（参数、格式）
    2xxx  业务规则（凭据、验证码、会话）
    3xxx  依赖不可用（数据库、缓存）
    5xxx  未预期的服务端错误
"""

from __future__ import annotations

from typing import Any

# ---------------- 错误码 ----------------
OK = 0

INVALID_PARAMS = 1001  # 参数校验失败
INVALID_EMAIL = 1002  # 邮箱格式不正确
WEAK_PASSWORD = 1003  # 密码不符合策略
INVALID_AMOUNT = 1004  # 金额不合法（<=0 或超出上限）
INVALID_TIME_RANGE = 1005  # 时间区间不合法（start >= end）
TOO_MANY_ITEMS = 1006  # 单批提交的条目过多
MALFORMED_BODY = 1009  # 请求体不是合法 JSON
INVALID_API_KEY = 1010  # 缺少或无效的客户端访问凭证（X-Api-Key）

INVALID_CREDENTIALS = 2001  # 邮箱或密码错误
TOO_MANY_REQUESTS = 2002  # 请求过于频繁
CODE_SEND_TOO_OFTEN = 2003  # 验证码发送过于频繁
INVALID_CODE = 2004  # 验证码错误或已过期
SESSION_EXPIRED = 2005  # 会话已失效，请重新登录
EMAIL_TAKEN = 2006  # 该邮箱已注册
ACCOUNT_DISABLED = 2007  # 账号已被禁用
TRANSACTION_NOT_FOUND = 2008  # 记录不存在
CAPTCHA_INVALID = 2009  # 点选验证码：点击位置/顺序不正确
CAPTCHA_EXPIRED = 2010  # 点选验证码：题目已过期或已使用
CAPTCHA_REQUIRED = 2011  # 需要先通过点选验证码（凭证缺失/失效/已使用）

DB_UNAVAILABLE = 3001  # 数据库暂时不可用
CACHE_UNAVAILABLE = 3002  # 缓存暂时不可用

INTERNAL_ERROR = 5000  # 服务器内部错误

#: 错误码 → 默认中文文案。App 优先用这里的 message 直接展示。
MESSAGES: dict[int, str] = {
    OK: "ok",
    INVALID_PARAMS: "参数校验失败",
    INVALID_EMAIL: "邮箱格式不正确",
    WEAK_PASSWORD: "密码不符合要求",
    INVALID_AMOUNT: "金额不合法",
    INVALID_TIME_RANGE: "时间范围不合法",
    TOO_MANY_ITEMS: "单次提交的记录条数过多",
    MALFORMED_BODY: "请求体格式错误",
    INVALID_API_KEY: "缺少或无效的访问凭证",
    INVALID_CREDENTIALS: "邮箱或密码错误",
    TOO_MANY_REQUESTS: "操作过于频繁，请稍后再试",
    CODE_SEND_TOO_OFTEN: "验证码发送过于频繁，请稍后再试",
    INVALID_CODE: "验证码错误或已过期",
    SESSION_EXPIRED: "登录状态已失效，请重新登录",
    EMAIL_TAKEN: "该邮箱已注册",
    ACCOUNT_DISABLED: "账号已被禁用",
    TRANSACTION_NOT_FOUND: "记录不存在",
    CAPTCHA_INVALID: "安全验证未通过，请重新验证",
    CAPTCHA_EXPIRED: "安全验证已过期，请重新验证",
    CAPTCHA_REQUIRED: "请先完成安全验证",
    DB_UNAVAILABLE: "数据库暂时不可用，请稍后再试",
    CACHE_UNAVAILABLE: "服务暂时不可用，请稍后再试",
    INTERNAL_ERROR: "服务器开小差了，请稍后再试",
}

#: 错误码 → HTTP 状态码
HTTP_STATUS: dict[int, int] = {
    OK: 200,
    INVALID_PARAMS: 422,
    INVALID_EMAIL: 422,
    WEAK_PASSWORD: 422,
    INVALID_AMOUNT: 422,
    INVALID_TIME_RANGE: 422,
    TOO_MANY_ITEMS: 422,
    MALFORMED_BODY: 400,
    INVALID_API_KEY: 401,
    INVALID_CREDENTIALS: 401,
    TOO_MANY_REQUESTS: 429,
    CODE_SEND_TOO_OFTEN: 429,
    INVALID_CODE: 400,
    SESSION_EXPIRED: 401,
    EMAIL_TAKEN: 409,
    ACCOUNT_DISABLED: 403,
    TRANSACTION_NOT_FOUND: 404,
    CAPTCHA_INVALID: 400,
    CAPTCHA_EXPIRED: 400,
    CAPTCHA_REQUIRED: 400,
    DB_UNAVAILABLE: 503,
    CACHE_UNAVAILABLE: 503,
    INTERNAL_ERROR: 500,
}


def message_for(code: int) -> str:
    return MESSAGES.get(code, MESSAGES[INTERNAL_ERROR])


def status_for(code: int) -> int:
    return HTTP_STATUS.get(code, 500)


class AppError(Exception):
    """所有可预期的业务失败都抛这个，由信封层统一转成响应。

    `retry_after` 只对限流类错误（2002 / 2003）有意义，会写成 `Retry-After` 头。
    """

    def __init__(
        self,
        code: int,
        message: str | None = None,
        *,
        retry_after: int | None = None,
        data: Any = None,
    ) -> None:
        self.code = code
        self.message = message or message_for(code)
        self.retry_after = retry_after
        self.data = data
        super().__init__(self.message)

    @property
    def http_status(self) -> int:
        return status_for(self.code)