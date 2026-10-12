"""应用装配与生命周期。

启动顺序是**刻意固定**的：

    拉起隧道 → 后台重试 ping 数据库 → 建表 → 开始服务

关键点是"任何依赖失败都只记日志、不阻止进程启动"。数据库没通时服务照样
起来，`/health` 会告诉你为什么——这比"进程直接退出、只留一行栈"好排查得多，
尤其隧道是远程的、失败原因往往是凭据或网络这类需要人看一眼的东西。

`/health` 是唯一的真相来源：服务起来了 ≠ 数据库通了。
"""

from __future__ import annotations

import asyncio
import logging
from contextlib import asynccontextmanager
from typing import Any

from fastapi import Depends, FastAPI, Request

from app import __version__, cache, db
from app.api import routes_auth, routes_captcha, routes_me, routes_transactions
from app.config import settings
from app.context import get_request_id, new_request_id, set_request_id
from app.deps import require_api_key
from app.envelope import install_error_handlers, ok
from app.logging_conf import setup_logging
from app.security import ensure_secret_key
from app.tunnel import tunnel as ssh_tunnel

logger = logging.getLogger(__name__)

#: 启动时数据库重试的延迟序列（秒）。隧道刚建好、对端还在握手时，
#: 第一次 ping 失败很常见，没必要立刻报警。
_DB_RETRY_DELAYS = (0.5, 1, 2, 3, 4.5)


async def _bootstrap_database() -> None:
    """等数据库可用，然后建表。全程失败只记日志。"""
    for delay in _DB_RETRY_DELAYS:
        try:
            await db.ping()
        except Exception as exc:  # noqa: BLE001
            logger.info("数据库暂不可用（%.1fs 后重试）：%s", delay, exc)
            await asyncio.sleep(delay)
        else:
            try:
                await db.init_models()
                logger.info("数据库已就绪，表结构已同步")
            except Exception as exc:  # noqa: BLE001
                logger.error("建表失败：%s", exc)
            return
    logger.error("数据库多次重试仍不可用，服务继续启动——请查看 /health 与 manage.py check")


@asynccontextmanager
async def lifespan(app: FastAPI):
    setup_logging()
    ensure_secret_key()
    logger.info("启动 %s v%s（端口 %s）", settings.APP_NAME, __version__, settings.PORT)

    ssh_tunnel.setup()
    await ssh_tunnel.start()

    bootstrap = asyncio.create_task(_bootstrap_database(), name="db-bootstrap")

    try:
        yield
    finally:
        bootstrap.cancel()
        try:
            await bootstrap
        except (asyncio.CancelledError, Exception):  # noqa: BLE001
            pass
        await ssh_tunnel.stop()
        await cache.close()
        await db.dispose()
        logger.info("已关闭")


def create_app() -> FastAPI:
    setup_logging()

    # 文档只在 DEBUG 下开放：生产环境把接口清单暴露出去没有必要
    docs = settings.DEBUG

    app = FastAPI(
        title=settings.APP_NAME,
        version=__version__,
        lifespan=lifespan,
        docs_url="/docs" if docs else None,
        redoc_url="/redoc" if docs else None,
        openapi_url="/openapi.json" if docs else None,
    )

    @app.middleware("http")
    async def _request_id(request: Request, call_next):
        # 允许客户端自带 request_id 方便串联日志；没有就生成一个
        rid = request.headers.get("X-Request-Id") or new_request_id()
        set_request_id(rid)
        response = await call_next(request)
        response.headers["X-Request-Id"] = rid
        return response

    install_error_handlers(app)
    # 客户端准入：以下全部路由要求 X-Api-Key（.env 的 API_KEY 留空时不校验）。
    # 豁免面是刻意的——/health 是运维探活通道，/docs 等文档页在浏览器里
    # 打不开自定义头（仅 DEBUG 注册，生产不可达）。
    api_guard = [Depends(require_api_key)]
    app.include_router(routes_auth.router, dependencies=api_guard)
    app.include_router(routes_captcha.router, dependencies=api_guard)
    app.include_router(routes_me.router, dependencies=api_guard)
    app.include_router(routes_transactions.router, dependencies=api_guard)

    @app.get("/", include_in_schema=False, dependencies=api_guard)
    async def root() -> dict:
        return ok(
            {
                "app": settings.APP_NAME,
                "version": __version__,
                "docs": "/docs" if docs else None,
                "health": "/health",
            }
        )

    @app.get("/health", summary="健康检查：隧道 / 数据库 / Redis")
    async def health() -> dict[str, Any]:
        tunnel_status = ssh_tunnel.status().as_dict()

        db_state: dict[str, Any] = {"ok": False, "error": ""}
        try:
            await db.ping()
            db_state["ok"] = True
        except Exception as exc:  # noqa: BLE001
            db_state["error"] = str(exc)

        redis_state: dict[str, Any] = {"ok": False, "error": ""}
        try:
            await cache.ping()
            redis_state["ok"] = True
            cache.clear_degraded()
        except Exception as exc:  # noqa: BLE001
            redis_state["error"] = str(exc)
            cache.mark_degraded()

        return ok(
            {
                "app": settings.APP_NAME,
                "version": __version__,
                "request_id": get_request_id(),
                "tunnel": tunnel_status,
                "db": db_state,
                "redis": redis_state,
            }
        )

    return app


app = create_app()