"""ORM 模型。

三张表：用户、会话（refresh token）、收支记录。
验证码、冷却、限流计数都在 Redis 里，不落库。
"""

from __future__ import annotations

from datetime import datetime

from sqlalchemy import (
    BigInteger,
    Boolean,
    DateTime,
    ForeignKey,
    Index,
    String,
    Text,
    UniqueConstraint,
    func,
)
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column


class Base(DeclarativeBase):
    pass


class User(Base):
    __tablename__ = "users"

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    #: 统一小写后存储，唯一索引保证不重复注册
    email: Mapped[str] = mapped_column(String(255), unique=True, index=True, nullable=False)
    #: bcrypt 哈希（先做 SHA-256 预哈希，见 security.py）
    password_hash: Mapped[str] = mapped_column(String(255), nullable=False)
    is_active: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now(), nullable=False
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now(), onupdate=func.now(), nullable=False
    )

    def __repr__(self) -> str:  # pragma: no cover
        return f"<User id={self.id} email={self.email!r}>"


class RefreshToken(Base):
    """不透明刷新令牌。明文只在签发那一刻返回给客户端，库里只留 SHA-256。

    `family_id` 把"同一次登录派生出来的一串令牌"绑在一起：刷新时轮换出新令牌，
    旧令牌立即作废且**无宽限期**。如果一个已作废的令牌被再次使用，说明它被
    窃取了，此时把整个 family 撤销，攻击者和用户一起登出——宁可误伤，不可放过。
    """

    __tablename__ = "refresh_tokens"

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("users.id", ondelete="CASCADE"), index=True, nullable=False
    )
    #: SHA-256 十六进制，64 字符
    token_hash: Mapped[str] = mapped_column(String(64), unique=True, index=True, nullable=False)
    family_id: Mapped[str] = mapped_column(String(36), index=True, nullable=False)
    expires_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    #: 非空即已作废（轮换、登出、重放检测）
    revoked_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    user_agent: Mapped[str] = mapped_column(Text, default="", nullable=False)
    client_ip: Mapped[str] = mapped_column(String(64), default="", nullable=False)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now(), nullable=False
    )

    def __repr__(self) -> str:  # pragma: no cover
        return f"<RefreshToken id={self.id} user_id={self.user_id} revoked={self.revoked_at is not None}>"


class Transaction(Base):
    """一条收支记录（微信/支付宝通知自动解析，或手动记一笔）。

    金额用「分」存整数，恒为正，方向看 `direction`——通知文本解析出来的
    就是"元.角分"字符串，转成分是精确的；SUM 与比较也不会有浮点误差。

    幂等键 `dedup_key` 由**客户端**生成（通知去重键或 `manual:{uuid}`），
    服务端只做唯一约束。这是离线补传能安全重试的唯一支点：客户端上传失败
    后可以无脑重发同一批，靠 (user_id, dedup_key) 去重。
    """

    __tablename__ = "transactions"
    __table_args__ = (
        UniqueConstraint("user_id", "dedup_key", name="uq_transactions_user_dedup"),
        # 列表与汇总的唯一查询模式：按用户 + 时间区间（倒序扫）
        Index("ix_transactions_user_time", "user_id", "occurred_at", "id"),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("users.id", ondelete="CASCADE"), index=True, nullable=False
    )

    #: 金额，单位「分」，恒为正
    amount_cents: Mapped[int] = mapped_column(BigInteger, nullable=False)
    #: "income" | "expense"
    direction: Mapped[str] = mapped_column(String(8), nullable=False)

    #: 名称/摘要（通知里的对方名或手动填写的名称）
    title: Mapped[str] = mapped_column(String(128), default="", nullable=False)
    #: "wechat" | "alipay" | "manual" | "other"
    source: Mapped[str] = mapped_column(String(16), nullable=False)
    #: source = "other" 时的软件名称
    source_app: Mapped[str] = mapped_column(String(32), default="", nullable=False)
    note: Mapped[str] = mapped_column(String(512), default="", nullable=False)

    #: 客户端生成的幂等去重键，<= 64 字符
    dedup_key: Mapped[str] = mapped_column(String(64), nullable=False)
    #: "notification" | "manual"（仅用于排查与统计，不参与业务）
    origin: Mapped[str] = mapped_column(String(16), default="manual", nullable=False)

    #: 交易发生时间（客户端本地绝对毫秒 → timestamptz）
    occurred_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)

    #: 通知原文兜底（截断到 512）。解析规则随微信/支付宝改版会失效，
    #: 留原文是为了将来能离线重解析，不然历史数据只能丢。
    raw_text: Mapped[str] = mapped_column(String(512), default="", nullable=False)

    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now(), nullable=False
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), server_default=func.now(), onupdate=func.now(), nullable=False
    )

    def __repr__(self) -> str:  # pragma: no cover
        return (
            f"<Transaction id={self.id} user_id={self.user_id} "
            f"{self.direction} {self.amount_cents}分 {self.source!r}>"
        )