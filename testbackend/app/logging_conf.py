"""日志配置。

Windows 控制台默认 cp936，中文日志会乱码，所以显式把 stdout 切到 UTF-8。
uvicorn 的默认 logging 配置会被接管（`log_config=None`），保证格式统一。
"""

from __future__ import annotations

import logging
import sys

from app.config import settings

_FORMAT = "%(asctime)s %(levelname)-7s [%(name)s] %(message)s"
_DATEFMT = "%Y-%m-%d %H:%M:%S"

_configured = False


def setup_logging() -> None:
    global _configured
    if _configured:
        return

    # 管道重定向（如写文件、被 IDE 捕获）时中文才不会乱码
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8", errors="replace")
        except (AttributeError, ValueError):
            pass

    level = getattr(logging, settings.LOG_LEVEL.upper(), logging.INFO)

    handler = logging.StreamHandler(sys.stdout)
    handler.setFormatter(logging.Formatter(_FORMAT, datefmt=_DATEFMT))

    root = logging.getLogger()
    root.handlers.clear()
    root.addHandler(handler)
    root.setLevel(level)

    # paramiko 建连时会刷一堆 DEBUG 噪音，且可能把口令写进日志
    logging.getLogger("paramiko").setLevel(logging.WARNING)
    logging.getLogger("asyncio").setLevel(logging.WARNING)

    _configured = True