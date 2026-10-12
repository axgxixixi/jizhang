"""请求 / 响应模型。

请求模型一律 `extra="forbid"`：字段拼错时直接报错，好过静默忽略后
出现"为什么我传了却没生效"的排查。

邮件格式用一个务实的正则校验，不引入 `email-validator` 依赖——
真正的有效性只有发信才知道，这里只拦住明显不像邮箱的输入。
"""

from __future__ import annotations

import re

from pydantic import BaseModel, ConfigDict, Field, field_validator

_EMAIL_RE = re.compile(r"^[^@\s]+@[^@\s.]+(\.[^@\s.]+)+$")

_STRICT = ConfigDict(extra="forbid", str_strip_whitespace=True)


def _check_email(value: str) -> str:
    value = value.strip().lower()
    if len(value) > 255 or not _EMAIL_RE.match(value):
        from app.errors import AppError, INVALID_EMAIL

        raise AppError(INVALID_EMAIL)
    return value


class _Request(BaseModel):
    model_config = _STRICT


# ---------------- 请求 ----------------


class RegisterCodeRequest(_Request):
    email: str
    #: 点选验证码凭证（CAPTCHA_REQUIRED=true 时必填，一次一用）
    captcha_token: str | None = Field(default=None, max_length=128)

    @field_validator("email")
    @classmethod
    def _email(cls, v: str) -> str:
        return _check_email(v)


class RegisterRequest(_Request):
    email: str
    password: str = Field(min_length=1, max_length=128)
    code: str = Field(min_length=1, max_length=12)

    @field_validator("email")
    @classmethod
    def _email(cls, v: str) -> str:
        return _check_email(v)


class LoginRequest(_Request):
    email: str
    password: str = Field(min_length=1, max_length=128)
    #: 点选验证码凭证（CAPTCHA_REQUIRED=true 时必填，一次一用）
    captcha_token: str | None = Field(default=None, max_length=128)

    @field_validator("email")
    @classmethod
    def _email(cls, v: str) -> str:
        return _check_email(v)


class RefreshRequest(_Request):
    refresh_token: str = Field(min_length=1, max_length=512)


class ResetCodeRequest(_Request):
    """请求发送重置密码验证码。邮箱不存在时服务端静默成功（防枚举）。"""

    email: str
    #: 点选验证码凭证（CAPTCHA_REQUIRED=true 时必填，一次一用）
    captcha_token: str | None = Field(default=None, max_length=128)

    @field_validator("email")
    @classmethod
    def _email(cls, v: str) -> str:
        return _check_email(v)


class ResetPasswordRequest(_Request):
    email: str
    code: str = Field(min_length=1, max_length=12)
    #: 新密码（强度校验在服务层，失败返回 2006）
    new_password: str = Field(min_length=1, max_length=128)

    @field_validator("email")
    @classmethod
    def _email(cls, v: str) -> str:
        return _check_email(v)


# ---------------- 点选验证码 ----------------


class CaptchaPoint(BaseModel):
    """一次点击的坐标（图片左上角为原点，像素；与 /captcha 返回的 width/height 同坐标系）。"""

    model_config = ConfigDict(extra="forbid")

    x: float
    y: float


class CaptchaVerifyRequest(_Request):
    captcha_id: str = Field(pattern=r"^[0-9a-f]{32}$")
    #: 按提示顺序的点击坐标；个数固定，与 services/captcha_image.TARGET_COUNT 一致
    points: list[CaptchaPoint] = Field(min_length=4, max_length=4)


# ---------------- 响应 ----------------


class UserDto(BaseModel):
    id: int
    email: str
    #: 毫秒时间戳
    created_at: int


class SessionDto(BaseModel):
    access_token: str
    refresh_token: str
    #: 访问令牌有效期（秒）
    expires_in: int
    user: UserDto


# ---------------- 记账 ----------------


#: 方向 / 来源 / 出处的允许值（与 Android 端枚举一致）
DIRECTIONS = ("income", "expense")
SOURCES = ("wechat", "alipay", "manual", "other")
ORIGINS = ("notification", "manual")

#: 单批上传的业务上限；超出返回 1006（可拆分重试），不是 1001（格式错误）
MAX_ITEMS_PER_BATCH = 50

#: 批量条目用宽松配置：见 BatchItem 的注释
_LOOSE = ConfigDict(extra="ignore", str_strip_whitespace=True)


class BatchItem(BaseModel):
    """批量上传的单条（微信/支付宝通知或离线手动记账）。

    刻意用 `extra="ignore"` 而不是 `_Request` 的 forbid：这是后台服务发来的
    批量补传，一批里只要有一条字段不认识，整批 1001 会让客户端队列永远卡住。
    未知字段忽略、超长字段服务端截断，语义校验逐条做，坏的那条进 rejected，
    不拖累整批——让"结构不认识"退化成"内容被降级"而不是"永久卡死"。
    """

    model_config = _LOOSE

    #: 幂等去重键（= 服务端 dedup_key），由客户端生成
    client_key: str = Field(min_length=1, max_length=64)
    amount_cents: int
    direction: str
    title: str = ""
    source: str
    source_app: str = ""
    note: str = ""
    #: 交易发生时间（毫秒时间戳）
    occurred_at: int
    origin: str = "notification"
    raw_text: str = ""


class BatchUploadRequest(_Request):
    #: 硬上限只防超大请求体；业务上限（MAX_ITEMS_PER_BATCH）在服务层检查
    items: list[BatchItem] = Field(max_length=200)


class TransactionDto(BaseModel):
    id: int
    client_key: str
    amount_cents: int
    direction: str
    title: str
    source: str
    source_app: str
    note: str
    #: 毫秒时间戳
    occurred_at: int
    origin: str
    #: 通知原文（详情弹窗核对用，客户端行模型也带着）
    raw_text: str
    created_at: int


class TransactionPage(BaseModel):
    items: list[TransactionDto]
    total: int
    limit: int
    offset: int
    has_more: bool


class SummaryDto(BaseModel):
    income_cents: int
    expense_cents: int
    balance_cents: int
    count: int


class TransactionStatsDto(BaseModel):
    """「我的」页的全局统计（不受筛选影响）。"""

    total_count: int
    #: 记账天数：有记录的**当地**自然日数（按请求携带的时区偏移切分）
    active_days: int
    #: 最早一条记录的时间（毫秒）；没有任何记录时为 null
    first_occurred_at: int | None


class RejectedItem(BaseModel):
    client_key: str
    reason: str


class BatchUploadResult(BaseModel):
    received: int
    inserted: int
    duplicated: int
    rejected: list[RejectedItem]