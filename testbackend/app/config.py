"""配置：`.env` 是唯一来源，其余模块一律从这里取值。

隧道开启时，DSN 里的 host/port 取**本地转发端口**（`TUNNEL_*`），
而不是 `.env` 里写的远端地址。这样 `db.py` / `cache.py` 拿到的是
`127.0.0.1:15433` / `127.0.0.1:16380`，完全不知道隧道的存在——
换地址、关隧道（`SSH_ENABLED=false` 直连）都不用改上层一行代码。
"""

from __future__ import annotations

from pathlib import Path
from urllib.parse import quote

from pydantic_settings import BaseSettings, SettingsConfigDict

#: 项目根目录（testbackend/）
BASE_DIR = Path(__file__).resolve().parent.parent
#: .env 的绝对路径；首次生成 SECRET_KEY 时要写回这里
ENV_FILE = BASE_DIR / ".env"


class Settings(BaseSettings):
    model_config = SettingsConfigDict(
        env_file=ENV_FILE,
        env_file_encoding="utf-8",
        extra="ignore",  # .env 里多出来的键不报错
        case_sensitive=False,
    )

    # ---------------- 服务 ----------------
    APP_NAME: str = "Test App"
    HOST: str = "0.0.0.0"
    PORT: int = 8001
    DEBUG: bool = True
    LOG_LEVEL: str = "INFO"
    SECRET_KEY: str = ""

    # ---------------- 客户端准入 ----------------
    #: App 每个请求携带的 X-Api-Key 头；留空 = 不校验（本机调试可留空）。
    #: 这是"防扫描器/未授权客户端"的闸门，不是用户认证——密钥随 App 分发、
    #: 可被逆向提取，真正的认证仍是账号体系。
    API_KEY: str = ""

    # ---------------- SSH 隧道 ----------------
    SSH_ENABLED: bool = True
    SSH_HOST: str = ""
    SSH_PORT: int = 22
    SSH_USER: str = ""
    SSH_PASSWORD: str = ""
    #: 建连超时；隧道连接、开通道都用它
    SSH_CONNECT_TIMEOUT: int = 15
    #: 断线重连的指数退避区间（秒）
    SSH_RECONNECT_MIN_INTERVAL: float = 2.0
    SSH_RECONNECT_MAX_INTERVAL: float = 60.0

    # ---------------- PostgreSQL（远端侧地址）----------------
    PG_HOST: str = "127.0.0.1"
    PG_PORT: int = 5432
    PG_DATABASE: str = "test"
    PG_USER: str = ""
    PG_PASSWORD: str = ""
    #: 每条池连接在隧道里都占一个中继线程 + 若干 socket，故比常规配置小
    PG_POOL_SIZE: int = 5
    PG_MAX_OVERFLOW: int = 5
    PG_POOL_RECYCLE_SECONDS: int = 1800
    PG_STATEMENT_TIMEOUT_MS: int = 10000

    # ---------------- Redis（远端侧地址）----------------
    REDIS_HOST: str = "127.0.0.1"
    REDIS_PORT: int = 6379
    REDIS_DB: int = 1
    REDIS_PASSWORD: str = ""

    # ---------------- 隧道本地绑定 ----------------
    TUNNEL_BIND_HOST: str = "127.0.0.1"
    TUNNEL_DB_PORT: int = 15433
    TUNNEL_REDIS_PORT: int = 16380

    # ---------------- 邮箱验证码 ----------------
    MAIL_ENABLED: bool = True
    SMTP_HOST: str = "smtp.qq.com"
    SMTP_PORT: int = 465
    SMTP_USER: str = ""
    SMTP_PASSWORD: str = ""
    MAIL_FROM_NAME: str = "测试应用"
    MAIL_TIMEOUT_SECONDS: int = 15

    # ---------------- 令牌 ----------------
    ACCESS_TOKEN_TTL_SECONDS: int = 1800
    REFRESH_TOKEN_TTL_DAYS: int = 30
    JWT_ALGORITHM: str = "HS256"

    # ---------------- 验证码策略 ----------------
    CODE_LENGTH: int = 6
    CODE_TTL_SECONDS: int = 300
    CODE_RESEND_COOLDOWN_SECONDS: int = 60
    CODE_MAX_ATTEMPTS: int = 5

    # ---------------- 点选验证码 ----------------
    #: true 时：登录 / 注册发码 / 重置发码 必须携带 /captcha/verify 签发的一次性凭证。
    #: App 端尚未接入的那段时间可临时改为 false，否则这三个接口会返回 2011。
    CAPTCHA_REQUIRED: bool = True
    #: 题目（含答案 bbox）在 Redis 里的有效期
    CAPTCHA_TTL_SECONDS: int = 180
    #: 验证通过后凭证的有效期；App 解开弹窗后应尽快提交业务请求
    CAPTCHA_TOKEN_TTL_SECONDS: int = 120
    #: 图片尺寸：App 按接口返回的 width/height 把触摸坐标换算到该坐标系
    CAPTCHA_WIDTH: int = 360
    CAPTCHA_HEIGHT: int = 200
    CAPTCHA_FONT_SIZE: int = 40
    #: 中文字体文件；相对路径按 testbackend/ 解析（默认 ziti.ttf，随项目携带）。
    #: 找不到或加载失败时报错，不回退系统字体
    CAPTCHA_FONT_PATH: str = "ziti.ttf"
    #: 点击命中容差（像素）；>= margin 的一半即可保证判定框互不相交
    CAPTCHA_TOLERANCE: int = 10
    #: 目标字之间的最小间距（像素）
    CAPTCHA_MIN_GAP: int = 24

    # ---------------- 密码策略 ----------------
    # 长度下限；另有"至少一个大写 + 一个小写"的规则，见 security.password_problem
    PASSWORD_MIN_LENGTH: int = 8
    PASSWORD_MAX_LENGTH: int = 128
    BCRYPT_ROUNDS: int = 12

    # ---------------- 限流 ----------------
    RL_WINDOW_ENABLED: bool = True
    RL_LOGIN_PER_MINUTE: int = 10
    RL_CODE_PER_HOUR: int = 10
    RL_REGISTER_PER_HOUR: int = 10
    RL_REFRESH_PER_MINUTE: int = 30
    RL_TX_UPLOAD_PER_MINUTE: int = 60
    #: 点选验证码：出题与校验共享配额（按 IP）——防脚本狂拉图片攒 OCR 样本
    RL_CAPTCHA_PER_MINUTE: int = 10
    RL_CAPTCHA_PER_HOUR: int = 30

    # ================= 派生属性 =================
    # 上层只认这两个 endpoint，隧道与否对它们透明。

    @property
    def db_endpoint(self) -> tuple[str, int]:
        if self.SSH_ENABLED:
            return self.TUNNEL_BIND_HOST, self.TUNNEL_DB_PORT
        return self.PG_HOST, self.PG_PORT

    @property
    def redis_endpoint(self) -> tuple[str, int]:
        if self.SSH_ENABLED:
            return self.TUNNEL_BIND_HOST, self.TUNNEL_REDIS_PORT
        return self.REDIS_HOST, self.REDIS_PORT

    @property
    def db_dsn(self) -> str:
        host, port = self.db_endpoint
        return (
            f"postgresql+asyncpg://{quote(self.PG_USER, safe='')}:"
            f"{quote(self.PG_PASSWORD, safe='')}@{host}:{port}/{self.PG_DATABASE}"
        )

    @property
    def maintenance_dsn(self) -> str:
        """连到 `postgres` 维护库——`CREATE DATABASE` 只能在库外执行。"""
        host, port = self.db_endpoint
        return (
            f"postgresql+asyncpg://{quote(self.PG_USER, safe='')}:"
            f"{quote(self.PG_PASSWORD, safe='')}@{host}:{port}/postgres"
        )

    @property
    def redis_dsn(self) -> str:
        host, port = self.redis_endpoint
        auth = f":{quote(self.REDIS_PASSWORD, safe='')}@" if self.REDIS_PASSWORD else ""
        return f"redis://{auth}{host}:{port}/{self.REDIS_DB}"


settings = Settings()