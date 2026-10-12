"""邮件发送：验证码邮件。

`smtplib` 是阻塞的，所以整段扔进 `asyncio.to_thread`，不要卡住事件循环。

QQ 邮箱要用**授权码**而不是登录密码——`SMTP_PASSWORD` 填错时表现是
`SMTPAuthenticationError`，`manage.py check` 会单独把这一项测出来。
"""

from __future__ import annotations

import asyncio
import logging
import smtplib
from email.header import Header
from email.mime.text import MIMEText
from email.utils import formataddr

from app.config import settings
from app.errors import CACHE_UNAVAILABLE, AppError

logger = logging.getLogger(__name__)

#: 发信失败（网络/认证）归类到"服务暂时不可用"，不要暴露内部细节
FAILED = CACHE_UNAVAILABLE


def _build_message(to_email: str, code: str) -> MIMEText:
    body = (
        f"你的验证码是：{code}\n\n"
        f"有效期 {settings.CODE_TTL_SECONDS // 60} 分钟，请勿转发给他人。\n"
        f"如果不是你本人操作，忽略此邮件即可。\n"
    )
    message = MIMEText(body, "plain", "utf-8")
    message["Subject"] = Header(f"{settings.APP_NAME} 验证码", "utf-8")
    # formataddr 处理中文发件人名的编码，直接拼字符串会乱码
    message["From"] = formataddr((str(Header(settings.MAIL_FROM_NAME, "utf-8")), settings.SMTP_USER))
    message["To"] = to_email
    return message


def _send_sync(to_email: str, code: str) -> None:
    message = _build_message(to_email, code)
    with smtplib.SMTP_SSL(settings.SMTP_HOST, settings.SMTP_PORT, timeout=settings.MAIL_TIMEOUT_SECONDS) as smtp:
        smtp.login(settings.SMTP_USER, settings.SMTP_PASSWORD)
        smtp.sendmail(settings.SMTP_USER, [to_email], message.as_string())


async def send_code(to_email: str, code: str) -> None:
    """发送验证码邮件。失败抛 AppError。"""
    if not settings.MAIL_ENABLED:
        # 开发期没配 SMTP 时的逃生口：把验证码打到日志里
        logger.warning("MAIL_ENABLED=false，验证码未发送。%s 的验证码是 %s", to_email, code)
        return

    if not settings.SMTP_USER or not settings.SMTP_PASSWORD:
        logger.error("SMTP_USER / SMTP_PASSWORD 未配置，无法发送验证码")
        raise AppError(FAILED, "邮件服务未配置，请联系管理员")

    try:
        await asyncio.to_thread(_send_sync, to_email, code)
        logger.info("验证码已发送至 %s", to_email)
    except smtplib.SMTPAuthenticationError as exc:
        logger.error("SMTP 认证失败（SMTP_PASSWORD 要用授权码而不是登录密码）：%s", exc)
        raise AppError(FAILED, "邮件服务认证失败，请联系管理员") from exc
    except Exception as exc:  # noqa: BLE001
        logger.warning("验证码发送失败（%s）：%s", to_email, exc)
        raise AppError(FAILED, "验证码发送失败，请稍后再试") from exc


def check_sync() -> None:
    """`manage.py check` 用：只登录不发信。失败抛异常。"""
    with smtplib.SMTP_SSL(settings.SMTP_HOST, settings.SMTP_PORT, timeout=settings.MAIL_TIMEOUT_SECONDS) as smtp:
        smtp.login(settings.SMTP_USER, settings.SMTP_PASSWORD)