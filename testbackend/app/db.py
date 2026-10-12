"""数据库：异步 SQLAlchemy + asyncpg。

连接串由 `settings.db_dsn` 给出，隧道开启时它指向本地转发端口
（`127.0.0.1:15433`），所以这里完全不用关心隧道。

`pool_pre_ping=True` 是**必须的**：隧道断线重连后，池子里已有的连接
全是死的，没有 pre_ping 就会把第一条 SQL 直接打到废连接上。
"""

from __future__ import annotations

import logging
from collections.abc import AsyncIterator

from sqlalchemy import text
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine

from app.config import settings

logger = logging.getLogger(__name__)

engine = create_async_engine(
    settings.db_dsn,
    pool_size=settings.PG_POOL_SIZE,
    max_overflow=settings.PG_MAX_OVERFLOW,
    pool_recycle=settings.PG_POOL_RECYCLE_SECONDS,
    pool_pre_ping=True,
    echo=False,
    connect_args={
        # 一句 SQL 卡死会连带拖垮整个请求，交给服务端超时兜底
        "server_settings": {"statement_timeout": str(settings.PG_STATEMENT_TIMEOUT_MS)},
        "timeout": settings.SSH_CONNECT_TIMEOUT,
    },
)

SessionFactory = async_sessionmaker(
    bind=engine,
    class_=AsyncSession,
    expire_on_commit=False,  # commit 后还要读对象属性，别让它过期再查一次
    autoflush=False,
)


async def get_db() -> AsyncIterator[AsyncSession]:
    """FastAPI 依赖：一个请求一个会话。"""
    async with SessionFactory() as session:
        try:
            yield session
        except Exception:
            await session.rollback()
            raise


async def ping() -> None:
    """探活。失败抛异常，由调用方决定怎么呈现。"""
    async with engine.connect() as conn:
        await conn.execute(text("SELECT 1"))


async def init_models() -> None:
    """建表（幂等）。没有 Alembic——改字段要手动改表。"""
    from app.models import Base  # 延迟导入，避免循环引用

    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)


async def dispose() -> None:
    await engine.dispose()