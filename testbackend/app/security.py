"""口令哈希、JWT 访问令牌、不透明刷新令牌。

三个容易踩的点，这里都处理掉了：

1. **bcrypt 只取前 72 字节**。直接喂长密码，超出部分被静默丢弃，
   等于把密码强度砍到 72 字节。所以先做一次 SHA-256 再 base64——
   定长、无 NUL 字节、且保留了全部熵。
2. **访问令牌无状态**：HS256 签名，带 `exp`，服务端不查库。
   因此"登出"不能让访问令牌立刻失效，只能撤销刷新令牌；访问令牌靠
   短 TTL（30 分钟）自然过期。这是取舍，不是疏漏。
3. **刷新令牌必须可撤销**：库里只存 SHA-256，明文不落库。
"""

from __future__ import annotations

import base64
import hashlib
import logging
import re
import secrets
import uuid
from datetime import UTC, datetime, timedelta

import bcrypt
import jwt

from app.config import ENV_FILE, settings
from app.errors import SESSION_EXPIRED

logger = logging.getLogger(__name__)

#: 访问令牌类型标记，防止拿刷新令牌当访问令牌用
ACCESS_TOKEN_TYPE = "access"


# ---------------- 时间助手 ----------------


def now_utc() -> datetime:
    return datetime.now(UTC)


def to_millis(dt: datetime) -> int:
    """转毫秒时间戳——Android 端一律按毫秒解析。"""
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=UTC)
    return int(dt.timestamp() * 1000)


# ---------------- 口令 ----------------


def _prehash(raw: str) -> bytes:
    return base64.b64encode(hashlib.sha256(raw.encode("utf-8")).digest())


def hash_password(raw: str) -> str:
    return bcrypt.hashpw(_prehash(raw), bcrypt.gensalt(rounds=settings.BCRYPT_ROUNDS)).decode()


def verify_password(raw: str, hashed: str) -> bool:
    try:
        return bcrypt.checkpw(_prehash(raw), hashed.encode())
    except (ValueError, TypeError):
        # 哈希格式不对（脏数据）时按验证失败处理，不要把异常抛到接口层
        return False


#: 密码强度：至少一个大写 + 一个小写（ASCII 口径，与 Android 端 AuthValidation 一致）
_HAS_UPPER = re.compile(r"[A-Z]")
_HAS_LOWER = re.compile(r"[a-z]")


def password_problem(password: str) -> str | None:
    """返回不合规的原因；合规返回 None。注册与重置密码共用，登录不校验规则。"""
    if len(password) < settings.PASSWORD_MIN_LENGTH:
        return f"密码至少 {settings.PASSWORD_MIN_LENGTH} 位"
    if len(password) > settings.PASSWORD_MAX_LENGTH:
        return f"密码最长 {settings.PASSWORD_MAX_LENGTH} 位"
    if not _HAS_UPPER.search(password) or not _HAS_LOWER.search(password):
        return "密码需同时包含大写和小写字母"
    return None


# ---------------- 访问令牌（JWT）----------------


def create_access_token(user_id: int) -> tuple[str, int]:
    """返回 (token, 有效期秒数)。"""
    ttl = settings.ACCESS_TOKEN_TTL_SECONDS
    issued = now_utc()
    payload = {
        "sub": str(user_id),
        "typ": ACCESS_TOKEN_TYPE,
        "iat": issued,
        "exp": issued + timedelta(seconds=ttl),
        "jti": uuid.uuid4().hex,
    }
    token = jwt.encode(payload, settings.SECRET_KEY, algorithm=settings.JWT_ALGORITHM)
    return token, ttl


def decode_access_token(token: str) -> int:
    """解出 user_id。任何失败都统一抛 SESSION_EXPIRED，不向客户端区分原因。"""
    from app.errors import AppError

    try:
        payload = jwt.decode(token, settings.SECRET_KEY, algorithms=[settings.JWT_ALGORITHM])
    except jwt.PyJWTError as exc:
        logger.debug("访问令牌解析失败：%s", exc)
        raise AppError(SESSION_EXPIRED) from exc

    if payload.get("typ") != ACCESS_TOKEN_TYPE:
        raise AppError(SESSION_EXPIRED)

    try:
        return int(payload["sub"])
    except (KeyError, TypeError, ValueError) as exc:
        raise AppError(SESSION_EXPIRED) from exc


# ---------------- 刷新令牌 ----------------


def new_refresh_token() -> str:
    """48 字节 urlsafe 随机串——足够大，不需要再叠签名。"""
    return secrets.token_urlsafe(48)


def hash_refresh_token(plain: str) -> str:
    return hashlib.sha256(plain.encode("utf-8")).hexdigest()


def new_family_id() -> str:
    return str(uuid.uuid4())


def refresh_expiry() -> datetime:
    return now_utc() + timedelta(days=settings.REFRESH_TOKEN_TTL_DAYS)


# ---------------- 密钥 ----------------


def ensure_secret_key() -> None:
    """`SECRET_KEY` 为空时生成一个并**写回 .env**。

    不写回的话每次重启都会换一把新密钥，所有已签发的访问令牌立即失效——
    表现就是"每次重启 App 都要重新登录"。
    """
    if settings.SECRET_KEY:
        return

    generated = secrets.token_urlsafe(48)
    settings.SECRET_KEY = generated

    try:
        text = ENV_FILE.read_text(encoding="utf-8") if ENV_FILE.exists() else ""
        if "SECRET_KEY=" in text:
            lines = [
                f"SECRET_KEY={generated}" if line.strip().startswith("SECRET_KEY=") else line
                for line in text.splitlines()
            ]
            ENV_FILE.write_text("\n".join(lines) + "\n", encoding="utf-8")
        else:
            with ENV_FILE.open("a", encoding="utf-8") as fh:
                fh.write(f"\nSECRET_KEY={generated}\n")
        logger.info("已生成新的 SECRET_KEY 并写入 %s", ENV_FILE.name)
    except OSError as exc:
        # 写不进去也不致命，只是本次进程有效
        logger.warning("SECRET_KEY 生成成功但写入 %s 失败（本次运行有效）：%s", ENV_FILE.name, exc)