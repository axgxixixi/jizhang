"""SSH 隧道：把服务器的 PostgreSQL / Redis 映射到本机端口。

服务器上的这两个服务都不对公网开放，只有 SSH 端口（22）可达——实测
5432 / 6379 都是 filtered。后端启动时自己拉起隧道，之后本进程按
`127.0.0.1:15433` / `127.0.0.1:16380` 访问，对上层代码完全透明
（见 `config.db_dsn` / `config.redis_dsn`）。

实现要点：
- 每个转发端口一个常驻监听线程（accept 循环），每条进来的连接开一条
  paramiko `direct-tcpip` 通道，之后双向 select 搬运字节。
- 监听套接字与 SSH 传输层相互独立：传输层断了只需重连，监听端口不受影响，
  已建立的通道会自然断开（上层连接池靠 `pre_ping` 回收）。
- 一个 asyncio 守护任务负责健康检查与指数退避重连，并把状态暴露给 `/health`。

Windows 说明：`select` 在 Windows 上只接受 socket，而 `paramiko.Channel.fileno()`
在 Windows 下返回的是 `paramiko.pipe.WindowsPipe` 里一对 localhost socket 的 fd，
所以 [_ForwardServer._relay] 的 `select.select([client, channel], ...)` 可以正常工作。
"""

from __future__ import annotations

import asyncio
import logging
import select
import socket
import threading
import time
from dataclasses import dataclass, field

import paramiko

from .config import settings

logger = logging.getLogger(__name__)

#: 双向搬运时单个缓冲块大小
_BUFFER_SIZE = 64 * 1024
#: select 超时：定期醒来检查停止标志，避免线程卡死无法退出
_SELECT_TIMEOUT = 1.0
#: 健康检查间隔（秒）
_HEALTH_CHECK_INTERVAL = 5.0
#: TCP keepalive 心跳间隔（秒）——NAT/防火墙会掐掉空闲长连接
_KEEPALIVE_SECONDS = 30


@dataclass
class Forward:
    """一个本地端口转发规则。"""

    bind_host: str
    bind_port: int
    remote_host: str
    remote_port: int
    label: str

    @property
    def display(self) -> str:
        return f"{self.bind_host}:{self.bind_port} → {self.remote_host}:{self.remote_port} ({self.label})"


@dataclass
class TunnelStatus:
    """给 /health 看的状态快照。"""

    enabled: bool
    connected: bool = False
    connecting: bool = False
    last_error: str = ""
    connected_since: float = 0.0
    forwards: list[str] = field(default_factory=list)
    reconnect_count: int = 0

    @property
    def uptime_seconds(self) -> int:
        if not self.connected or not self.connected_since:
            return 0
        return int(time.time() - self.connected_since)

    def as_dict(self) -> dict:
        return {
            "enabled": self.enabled,
            "connected": self.connected,
            "connecting": self.connecting,
            "last_error": self.last_error,
            "uptime_seconds": self.uptime_seconds,
            "forwards": self.forwards,
            "reconnect_count": self.reconnect_count,
        }


class _ForwardServer(threading.Thread):
    """监听本地端口，把每条连接转发进 SSH 通道。"""

    daemon = True

    def __init__(self, tunnel: "SSHTunnel", forward: Forward) -> None:
        super().__init__(name=f"tunnel-forward-{forward.label}")
        self._tunnel = tunnel
        self._forward = forward
        self._stop_event = threading.Event()
        self._server: socket.socket | None = None
        self.error: str = ""

    def run(self) -> None:
        forward = self._forward
        try:
            server = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
            server.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            server.bind((forward.bind_host, forward.bind_port))
            server.listen(64)
            server.settimeout(_SELECT_TIMEOUT)
        except OSError as exc:
            self.error = f"本地端口 {forward.bind_port} 绑定失败：{exc}"
            logger.error("%s", self.error)
            self._tunnel.record_error(self.error)
            return

        self._server = server
        logger.info("隧道转发已就绪：%s", forward.display)

        while not self._stop_event.is_set():
            try:
                client, addr = server.accept()
            except socket.timeout:
                continue
            except OSError:
                break  # 套接字被关闭（停止流程），正常退出
            threading.Thread(
                target=self._pipe,
                args=(client, addr),
                daemon=True,
            ).start()

        try:
            server.close()
        except OSError:
            pass

    def _pipe(self, client: socket.socket, addr: tuple) -> None:
        """一条连接的完整生命周期：开通道 → 双向搬运 → 收尾。"""
        forward = self._forward
        transport = self._tunnel.transport
        channel: paramiko.Channel | None = None
        try:
            if transport is None or not transport.is_active():
                raise RuntimeError("SSH 隧道未连接")
            channel = transport.open_channel(
                "direct-tcpip",
                (forward.remote_host, forward.remote_port),
                addr,
                timeout=settings.SSH_CONNECT_TIMEOUT,
            )
        except Exception as exc:  # noqa: BLE001 - 任何失败都只是这一条连接的事
            logger.warning("转发 %s 失败（来自 %s）：%s", forward.label, addr[0], exc)
            self._tunnel.record_error(f"转发 {forward.label} 失败：{exc}")
            client.close()
            return

        try:
            self._relay(client, channel)
        finally:
            try:
                channel.close()
            except Exception:  # noqa: BLE001
                pass
            try:
                client.close()
            except OSError:
                pass

    @staticmethod
    def _relay(client: socket.socket, channel: paramiko.Channel) -> None:
        while True:
            readable, _, _ = select.select([client, channel], [], [], _SELECT_TIMEOUT)
            if not readable:
                continue
            if client in readable:
                data = client.recv(_BUFFER_SIZE)
                if not data:
                    return
                channel.sendall(data)
            if channel in readable:
                data = channel.recv(_BUFFER_SIZE)
                if not data:
                    return
                client.sendall(data)

    def stop(self) -> None:
        self._stop_event.set()
        if self._server is not None:
            try:
                self._server.close()
            except OSError:
                pass


class SSHTunnel:
    """SSH 隧道：连接 + 端口转发 + 自动重连。"""

    def __init__(self) -> None:
        self.transport: paramiko.Transport | None = None
        self._forwards: list[Forward] = []
        self._servers: list[_ForwardServer] = []
        self._status = TunnelStatus(enabled=settings.SSH_ENABLED)
        self._lock = threading.Lock()
        self._supervisor: asyncio.Task | None = None
        self._stopping = False

    # ---------------- 生命周期 ----------------

    def setup(self) -> None:
        """按配置构造转发规则并启动本地监听（不建立 SSH 连接）。"""
        self._forwards = [
            Forward(
                bind_host=settings.TUNNEL_BIND_HOST,
                bind_port=settings.TUNNEL_DB_PORT,
                remote_host=settings.PG_HOST,
                remote_port=settings.PG_PORT,
                label="postgres",
            ),
            Forward(
                bind_host=settings.TUNNEL_BIND_HOST,
                bind_port=settings.TUNNEL_REDIS_PORT,
                remote_host=settings.REDIS_HOST,
                remote_port=settings.REDIS_PORT,
                label="redis",
            ),
        ]
        self._status.forwards = [f.display for f in self._forwards]

        if not settings.SSH_ENABLED:
            logger.warning(
                "SSH_ENABLED=false：直连 %s / %s，未启用隧道", settings.PG_HOST, settings.REDIS_HOST
            )
            return

        for forward in self._forwards:
            server = _ForwardServer(self, forward)
            server.start()
            self._servers.append(server)

        # 等一小会儿，把"本地端口被占用"这种**本地**故障立刻暴露出来。
        # 不做这一步的话，bind 失败只写进 server.error，而 supervisor 会一直
        # 以为是 SSH 断了、徒劳重连——真正的原因（端口冲突）反而看不见。
        for server in self._servers:
            server.join(timeout=0.2)
            if server.error:
                self._status.last_error = server.error
                logger.error("%s（隧道无法工作，请检查是否有另一个后端进程在跑）", server.error)

    async def start(self) -> None:
        """建立连接并启动守护任务。

        首次连不上**不抛异常**：服务照常起来，状态由 `/health` 呈现，
        守护任务会持续重连。这样"服务器地址填错了"表现为 /health 里一行红字，
        而不是一个起不来的进程。
        """
        if not settings.SSH_ENABLED:
            return
        try:
            await asyncio.to_thread(self._connect)
        except Exception as exc:  # noqa: BLE001
            self._status.last_error = str(exc)
            logger.error(
                "SSH 隧道建立失败（服务继续启动，每 %ss 重试一次）：%s", _HEALTH_CHECK_INTERVAL, exc
            )
        self._supervisor = asyncio.create_task(self._supervise(), name="ssh-tunnel-supervisor")

    async def stop(self) -> None:
        self._stopping = True
        if self._supervisor is not None:
            self._supervisor.cancel()
            try:
                await self._supervisor
            except (asyncio.CancelledError, Exception):  # noqa: BLE001
                pass
            self._supervisor = None
        for server in self._servers:
            server.stop()
        self._servers.clear()
        if self.transport is not None:
            try:
                self.transport.close()
            except Exception:  # noqa: BLE001
                pass
            self.transport = None
        self._status.connected = False
        logger.info("SSH 隧道已关闭")

    # ---------------- 连接与重连 ----------------

    def connect_once(self) -> None:
        """建立一次连接（失败抛异常）。CLI 体检用，服务运行时由守护任务调用 [_connect]。"""
        self._connect()

    def _connect(self) -> None:
        """建立 SSH 传输层。失败抛异常，由调用方决定重试策略。"""
        if not settings.SSH_HOST or not settings.SSH_USER:
            raise RuntimeError("SSH_HOST / SSH_USER 未配置，无法建立隧道")

        self._status.connecting = True
        try:
            sock = socket.create_connection(
                (settings.SSH_HOST, settings.SSH_PORT),
                timeout=settings.SSH_CONNECT_TIMEOUT,
            )
            transport = paramiko.Transport(sock)
            transport.banner_timeout = settings.SSH_CONNECT_TIMEOUT
            transport.auth_timeout = settings.SSH_CONNECT_TIMEOUT
            transport.connect(username=settings.SSH_USER, password=settings.SSH_PASSWORD)
            transport.set_keepalive(_KEEPALIVE_SECONDS)
        except paramiko.AuthenticationException as exc:
            raise RuntimeError(
                f"SSH 认证失败（检查 .env 的 SSH_USER / SSH_PASSWORD）：{exc}"
            ) from exc
        except Exception as exc:  # noqa: BLE001
            raise RuntimeError(f"SSH 连接 {settings.SSH_HOST}:{settings.SSH_PORT} 失败：{exc}") from exc
        finally:
            self._status.connecting = False

        with self._lock:
            old = self.transport
            self.transport = transport
        if old is not None:
            try:
                old.close()
            except Exception:  # noqa: BLE001
                pass

        self._status.connected = True
        self._status.connected_since = time.time()
        self._status.last_error = ""
        logger.info(
            "SSH 隧道已建立：%s@%s:%s（%d 条转发）",
            settings.SSH_USER,
            settings.SSH_HOST,
            settings.SSH_PORT,
            len(self._forwards),
        )

    def is_healthy(self) -> bool:
        """传输层活着 **且** 每条转发都能真正打通到对端。"""
        transport = self.transport
        if transport is None or not transport.is_active():
            return False
        for forward in self._forwards:
            if not self._probe(forward):
                return False
        return True

    def _probe(self, forward: Forward) -> bool:
        """对本地转发端口做一次真实连接，验证端到端可用。"""
        try:
            with socket.create_connection((forward.bind_host, forward.bind_port), timeout=5):
                return True
        except OSError:
            return False

    def record_error(self, message: str) -> None:
        self._status.last_error = message

    async def _supervise(self) -> None:
        """守护任务：不通就重连，间隔指数退避。"""
        backoff = settings.SSH_RECONNECT_MIN_INTERVAL
        while not self._stopping:
            await asyncio.sleep(_HEALTH_CHECK_INTERVAL)
            if self._stopping:
                return
            try:
                healthy = await asyncio.to_thread(self.is_healthy)
            except Exception as exc:  # noqa: BLE001
                logger.warning("隧道健康检查异常：%s", exc)
                healthy = False

            if healthy:
                backoff = settings.SSH_RECONNECT_MIN_INTERVAL
                continue

            self._status.connected = False
            try:
                await asyncio.to_thread(self._connect)
            except Exception as exc:  # noqa: BLE001
                self._status.last_error = str(exc)
                self._status.reconnect_count += 1
                logger.warning("隧道重连失败（%ss 后重试）：%s", backoff, exc)
                await asyncio.sleep(backoff)
                backoff = min(backoff * 2, settings.SSH_RECONNECT_MAX_INTERVAL)
            else:
                backoff = settings.SSH_RECONNECT_MIN_INTERVAL

    # ---------------- 状态 ----------------

    def status(self) -> TunnelStatus:
        return self._status


#: 进程内唯一实例（由 main 的 lifespan 管理）
tunnel = SSHTunnel()