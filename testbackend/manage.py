"""后端管理脚本。

    python manage.py check          逐项体检：配置 / SSH 隧道 / PostgreSQL / Redis / 邮箱 / 验证码
    python manage.py init-db        建库（若不存在）+ 建表
    python manage.py purge-tokens   清理已过期/已作废的会话记录
    python manage.py run            启动服务（默认 0.0.0.0:8001）

所有命令都会按 .env 自己拉 SSH 隧道，不需要你另外开 ssh -L。

`check` 是排障的第一站：它会把隧道建起来，真连一次 PG / Redis / SMTP，
把"服务起来了但连不上库"这类问题在启动 App 之前就暴露出来。
"""

from __future__ import annotations

import argparse
import asyncio
import random
import re
import sys
from collections.abc import Awaitable, Callable

# Windows 控制台默认 cp936，中文会乱码；统一切到 UTF-8。
try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    sys.stderr.reconfigure(encoding="utf-8", errors="replace")
except (AttributeError, ValueError):  # pragma: no cover
    pass

from sqlalchemy import text
from sqlalchemy.ext.asyncio import create_async_engine

from app import cache, db  # noqa: E402
from app.config import ENV_FILE, settings  # noqa: E402
from app.logging_conf import setup_logging  # noqa: E402
from app.security import ensure_secret_key  # noqa: E402
from app.services import auth, mail  # noqa: E402
from app.tunnel import tunnel as ssh_tunnel  # noqa: E402

OK = "[ OK ]"
FAIL = "[FAIL]"
WARN = "[WARN]"

#: 库名会拼进 CREATE DATABASE 语句（标识符不能参数化），因此严格限制字符集
_SAFE_IDENT = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*$")


# ---------------- 输出工具 ----------------


def _line(status: str, title: str, detail: str = "") -> None:
    text_out = f"{status} {title}"
    if detail:
        text_out += f"\n       {detail}"
    print(text_out)


def _section(title: str) -> None:
    print(f"\n=== {title} ===")


# ---------------- 隧道 ----------------


async def _start_tunnel() -> bool:
    """拉起隧道；失败返回 False（不抛异常）。"""
    if not settings.SSH_ENABLED:
        print("SSH 隧道已在 .env 中关闭（SSH_ENABLED=false），将直连配置里的地址。")
        return True
    ssh_tunnel.setup()
    try:
        await asyncio.to_thread(ssh_tunnel.connect_once)
    except Exception as exc:  # noqa: BLE001
        _line(FAIL, "SSH 隧道", str(exc))
        return False
    status = ssh_tunnel.status()
    _line(OK, "SSH 隧道", f"{settings.SSH_USER}@{settings.SSH_HOST}:{settings.SSH_PORT}")
    for forward in status.forwards:
        print(f"       {forward}")
    return True


async def _stop_tunnel() -> None:
    await ssh_tunnel.stop()


# ---------------- check ----------------


async def _check_config() -> None:
    _section("配置")
    _line(OK, "配置文件", str(ENV_FILE))
    _line(OK, "服务地址", f"{settings.HOST}:{settings.PORT}（DEBUG={settings.DEBUG}）")
    _line(OK, "数据库", f"{settings.db_endpoint[0]}:{settings.db_endpoint[1]}/{settings.PG_DATABASE}")
    _line(OK, "Redis", f"{settings.redis_endpoint[0]}:{settings.redis_endpoint[1]}/db{settings.REDIS_DB}")

    if not settings.SECRET_KEY:
        ensure_secret_key()
        _line(WARN, "SECRET_KEY", "原本为空，已生成并写入 .env")
    else:
        _line(OK, "SECRET_KEY", "已配置")

    missing = [
        name
        for name in ("SSH_PASSWORD", "PG_PASSWORD", "REDIS_PASSWORD")
        if settings.SSH_ENABLED and not getattr(settings, name)
    ]
    if settings.SSH_ENABLED and missing:
        _line(WARN, "密码未填写", "、".join(missing) + " 为空，隧道/数据库大概率连不上")


async def _check_database() -> bool:
    _section("PostgreSQL")
    try:
        await db.ping()
    except Exception as exc:  # noqa: BLE001
        _line(FAIL, "连接", str(exc))
        print("       检查 PG_USER / PG_PASSWORD；库不存在时先跑 manage.py init-db")
        return False

    _line(OK, "连接", f"{settings.db_endpoint[0]}:{settings.db_endpoint[1]}/{settings.PG_DATABASE}")

    # 建表状态：表不存在不致命（init-db 会建），只是提醒
    try:
        async with db.engine.connect() as conn:
            count = await conn.scalar(
                text(
                    "SELECT count(*) FROM information_schema.tables "
                    "WHERE table_schema = 'public' "
                    "AND table_name IN ('users', 'refresh_tokens', 'transactions')"
                )
            )
    except Exception as exc:  # noqa: BLE001
        _line(WARN, "表结构查询失败", str(exc))
        return True

    if count == 3:
        _line(OK, "表结构", "users / refresh_tokens / transactions 均已存在")
    else:
        _line(WARN, "表结构", "尚未建表，请运行 manage.py init-db")
    return True


async def _check_redis() -> bool:
    _section("Redis")
    try:
        await cache.ping()
    except Exception as exc:  # noqa: BLE001
        _line(FAIL, "连接", str(exc))
        print("       检查 REDIS_PASSWORD / REDIS_DB")
        return False
    _line(OK, "连接", f"{settings.redis_endpoint[0]}:{settings.redis_endpoint[1]}/db{settings.REDIS_DB}")
    return True


async def _check_mail() -> None:
    _section("邮箱（验证码）")
    if not settings.MAIL_ENABLED:
        _line(WARN, "已关闭", "MAIL_ENABLED=false，验证码只会打到日志里，注册流程无法真实验证")
        return
    if not settings.SMTP_USER or not settings.SMTP_PASSWORD:
        _line(FAIL, "配置缺失", "SMTP_USER / SMTP_PASSWORD 未填写")
        return
    try:
        await asyncio.to_thread(mail.check_sync)
    except Exception as exc:  # noqa: BLE001
        _line(FAIL, "登录失败", f"{exc}\n       SMTP_PASSWORD 必须填 QQ 邮箱的「授权码」，不是登录密码")
        return
    _line(OK, "登录成功", f"{settings.SMTP_USER} @ {settings.SMTP_HOST}:{settings.SMTP_PORT}")


async def _check_captcha() -> bool:
    """点选验证码：依赖（Pillow）→ 字体 → 试生成一张。

    最常踩的坑是换机器后字体不存在——生成时才报 500，不如在这里直接暴露。
    """
    _section("点选验证码（登录 / 发码前的点选图片）")
    try:
        from app.services import captcha_image
    except ImportError as exc:  # 基本只会是 Pillow 没装
        _line(FAIL, "依赖缺失", f"Pillow 未安装（{exc}）——先跑 pip install -r requirements.txt")
        return False

    try:
        font = captcha_image.load_font()
    except RuntimeError as exc:
        _line(FAIL, "字体缺失", str(exc))
        return False
    _line(OK, "字体", f"{font.path}（{settings.CAPTCHA_FONT_SIZE}px）")

    try:
        result = await asyncio.to_thread(captcha_image.generate, random.Random(0))
    except Exception as exc:  # noqa: BLE001
        _line(FAIL, "试生成失败", str(exc))
        return False
    _line(
        OK,
        "试生成",
        f"{settings.CAPTCHA_WIDTH}x{settings.CAPTCHA_HEIGHT}，{len(result.png)} 字节，{result.tips}",
    )
    _line(
        OK,
        "强制开关",
        "CAPTCHA_REQUIRED=true：登录 / 注册发码 / 重置发码都必须携带验证凭证"
        if settings.CAPTCHA_REQUIRED
        else "CAPTCHA_REQUIRED=false：三个接口暂不校验（App 未接入前的过渡状态）",
    )
    return True


async def cmd_check(_: argparse.Namespace) -> int:
    setup_logging()
    failed = 0

    await _check_config()

    tunnel_ok = await _start_tunnel()
    if not tunnel_ok:
        print("\n隧道不通，跳过数据库与 Redis 检查。")
        return 1

    try:
        if not await _check_database():
            failed += 1
        if not await _check_redis():
            failed += 1
    finally:
        await _stop_tunnel()

    await _check_mail()
    if not await _check_captcha():
        failed += 1

    print()
    if failed:
        _line(FAIL, "体检未通过", f"{failed} 项异常，请按上面的提示处理")
    else:
        _line(OK, "体检通过", "隧道 / 数据库 / Redis / 验证码 均正常")
    return 1 if failed else 0


# ---------------- init-db ----------------


async def _ensure_database() -> None:
    """库不存在就建。`CREATE DATABASE` 不能在事务里跑，所以要 AUTOCOMMIT。"""
    name = settings.PG_DATABASE
    if not _SAFE_IDENT.match(name):
        raise SystemExit(f"PG_DATABASE 含非法字符（只允许字母/数字/下划线）：{name!r}")

    engine = create_async_engine(settings.maintenance_dsn, isolation_level="AUTOCOMMIT")
    try:
        async with engine.connect() as conn:
            exists = await conn.scalar(
                text("SELECT 1 FROM pg_database WHERE datname = :name"), {"name": name}
            )
            if exists:
                _line(OK, "数据库已存在", name)
                return
            # 库名无法参数化，上面已用白名单正则校验过字符集。
            # 显式指定 template0 + UTF8：服务器若用中文 locale 的 template1，
            # 建出来的库编码可能不是 UTF8，存中文会出问题。
            await conn.execute(
                text(f'CREATE DATABASE "{name}" WITH ENCODING \'UTF8\' TEMPLATE template0')
            )
            _line(OK, "已创建数据库", name)
    finally:
        await engine.dispose()


async def cmd_init_db(_: argparse.Namespace) -> int:
    setup_logging()

    if not await _start_tunnel():
        return 1
    try:
        _section("数据库")
        await _ensure_database()
        await db.init_models()
        _line(OK, "表结构已同步", "users / refresh_tokens / transactions")
    except Exception as exc:  # noqa: BLE001
        _line(FAIL, "初始化失败", str(exc))
        return 1
    finally:
        await _stop_tunnel()
        await db.dispose()

    print()
    _line(OK, "完成", "现在可以运行 manage.py run")
    return 0


# ---------------- purge-tokens ----------------


async def cmd_purge_tokens(_: argparse.Namespace) -> int:
    setup_logging()
    if not await _start_tunnel():
        return 1
    try:
        async with db.SessionFactory() as session:
            removed = await auth.purge_expired_tokens(session)
        _line(OK, "已清理过期会话", f"{removed} 行")
    except Exception as exc:  # noqa: BLE001
        _line(FAIL, "清理失败", str(exc))
        return 1
    finally:
        await _stop_tunnel()
        await db.dispose()
    return 0


# ---------------- run ----------------


async def cmd_run(args: argparse.Namespace) -> int:
    import uvicorn

    host = args.host or settings.HOST
    port = args.port or settings.PORT

    print(f"启动 {settings.APP_NAME} → http://{host}:{port}  (Ctrl+C 停止)")
    print(f"健康检查 → http://127.0.0.1:{port}/health")
    if settings.DEBUG:
        print(f"接口文档 → http://127.0.0.1:{port}/docs")
    print()

    config = uvicorn.Config(
        "app.main:app",
        host=host,
        port=port,
        reload=args.reload,
        # 用 app/logging_conf.py 的格式，别让 uvicorn 再装一套
        log_config=None,
        access_log=False,
    )
    await uvicorn.Server(config).serve()
    return 0


# ---------------- 入口 ----------------


def main() -> int:
    parser = argparse.ArgumentParser(
        prog="manage.py",
        description="testbackend 管理脚本",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog=__doc__,
    )
    sub = parser.add_subparsers(dest="command", metavar="<command>")

    sub.add_parser("check", help="逐项体检：配置 / 隧道 / 数据库 / Redis / 邮箱 / 验证码")
    sub.add_parser("init-db", help="建库（若不存在）+ 建表")
    sub.add_parser("purge-tokens", help="清理过期会话")

    run = sub.add_parser("run", help="启动服务")
    run.add_argument("--reload", action="store_true", help="代码改动自动重启（开发用）")
    run.add_argument("--host", help=f"监听地址（默认 {settings.HOST}）")
    run.add_argument("--port", type=int, help=f"监听端口（默认 {settings.PORT}）")

    args = parser.parse_args()
    if not args.command:
        parser.print_help()
        return 1

    handlers: dict[str, Callable[[argparse.Namespace], Awaitable[int]]] = {
        "check": cmd_check,
        "init-db": cmd_init_db,
        "purge-tokens": cmd_purge_tokens,
        "run": cmd_run,
    }

    try:
        return asyncio.run(handlers[args.command](args))
    except KeyboardInterrupt:
        print("\n已中断")
        return 130


if __name__ == "__main__":
    raise SystemExit(main())