# testbackend

登录 App 的后端：FastAPI + PostgreSQL + Redis，数据库通过 **SSH 隧道**访问。

## 为什么需要隧道

服务器 `100.82.77.42`（Tailscale，主机名 `linux-a`）**只开放 22 端口**，
PostgreSQL 5432 与 Redis 6379 都没有对外暴露（实测 filtered）。所以后端进程
启动时自己拉一条 SSH 隧道，把远端数据库映射到本机端口，再连本机端口：

```
本机                                              服务器 100.82.77.42
127.0.0.1:15433  ──┐                        ┌──  127.0.0.1:5432  (PostgreSQL)
                   ├── SSH 连接（22 端口）───┤
127.0.0.1:16380  ──┘                        └──  127.0.0.1:6379  (Redis)
```

上层代码（`db.py` / `cache.py`）只知道 `127.0.0.1:15433` 和 `127.0.0.1:16380`，
完全不知道隧道的存在——`config.py` 的 `db_endpoint` / `redis_endpoint` 负责这层遮蔽。
`SSH_ENABLED=false` 时改为直连 `.env` 里的地址（把后端整体搬到服务器上时用）。

隧道由 `app/tunnel.py` 实现（手写 paramiko，不用 `sshtunnel` 包）：
每个转发端口一个常驻监听线程，传输层断开后由守护任务指数退避重连（2s → 60s），
每 5 秒做一次端到端探活。**首次连不上不会让服务起不来**，状态在 `/health` 里看。

## 与记账项目共存

两个项目跑在同一台服务器上，**所有资源都错开**，可同时运行：

| 资源 | 记账项目 | 本项目 |
|---|---|---|
| PostgreSQL 库 | `jizhang` | **`test`** |
| Redis DB | `0` | **`1`** |
| 隧道映射 PG | `127.0.0.1:15432` | **`127.0.0.1:15433`** |
| 隧道映射 Redis | `127.0.0.1:16379` | **`127.0.0.1:16380`** |
| 后端端口 | `8000` | **`8001`** |

> ⚠️ 改这些值前先确认不和记账项目撞车。Windows 上 `SO_REUSEADDR` 的行为与
> Linux 不同：端口被占用时第二次绑定**不一定报错**，可能表现为静默连到错误的
> 库上——不会失败，但数据是错的。

## 快速开始

```bash
cd testbackend

# 1) 装依赖
.venv/Scripts/python.exe -m pip install -r requirements.txt

# 2) 填 .env 里带 ★ 的项（SSH_PASSWORD / PG_PASSWORD / REDIS_PASSWORD /
#    SMTP_USER / SMTP_PASSWORD）
#    SMTP_PASSWORD 是 QQ 邮箱的「授权码」，不是登录密码

# 3) 体检：逐项验证隧道 / PostgreSQL / Redis / SMTP
.venv/Scripts/python.exe manage.py check

# 4) 建库（若不存在）+ 建表
.venv/Scripts/python.exe manage.py init-db

# 5) 启动
.venv/Scripts/python.exe manage.py run --reload
```

启动后：

| 地址 | 用途 |
|---|---|
| `http://127.0.0.1:8001/health` | 健康检查：隧道 / 数据库 / Redis 实时状态 |
| `http://127.0.0.1:8001/docs` | 接口文档（仅 `DEBUG=true` 时开放） |

## manage.py

```bash
.venv/Scripts/python.exe manage.py check          # 逐项体检，缺什么会明确告诉你
.venv/Scripts/python.exe manage.py init-db        # 建库 + 建表（幂等）
.venv/Scripts/python.exe manage.py purge-tokens   # 清理过期/已作废的会话
.venv/Scripts/python.exe manage.py run [--reload] # 启动（默认 0.0.0.0:8001）
```

## API

统一前缀 `/api/v1`，所有响应都是同一个信封：

```json
{ "code": 0, "message": "ok", "data": {}, "request_id": "..." }
```

成功一律 HTTP 200 + `code=0`；失败保持同样的信封，HTTP 状态码非 2xx。

| 方法 | 路径 | 请求体 | `data` |
|---|---|---|---|
| GET | `/captcha` | — | `CaptchaDto`（点选验证码图片） |
| POST | `/captcha/verify` | `{captcha_id, points:[{x,y} × 4]}` | `{captcha_token, expire}` |
| POST | `/auth/register/code` | `{email, captcha_token}` | `null` |
| POST | `/auth/register` | `{email, password, code}` | `SessionDto` |
| POST | `/auth/reset/code` | `{email, captcha_token}` | `null` |
| POST | `/auth/reset` | `{email, code, new_password}` | `SessionDto` |
| POST | `/auth/login` | `{email, password, captcha_token}` | `SessionDto` |
| POST | `/auth/refresh` | `{refresh_token}` | `SessionDto` |
| POST | `/auth/logout` | `{refresh_token}` | `null` |
| GET | `/me` | Header `Authorization: Bearer <token>` | `UserDto` |

`CAPTCHA_REQUIRED=true`（默认）时，**登录 / 注册发码 / 重置发码**三处的
`captcha_token` 必填且一次一用：先 `GET /captcha` 拿图，再 `POST /captcha/verify`
用点击坐标换凭证（点错即作废，要重新出题）。

```jsonc
// SessionDto
{ "access_token": "…", "refresh_token": "…", "expires_in": 1800,
  "user": { "id": 1, "email": "a@b.com", "created_at": 1759999999000 } }

// CaptchaDto（POST /captcha/verify 的请求坐标与 width/height 同坐标系）
{ "captcha_id": "…32 位 hex…", "image": "data:image/png;base64,…",
  "tips": "请依次点击：船 露 心 大", "count": 4,
  "width": 360, "height": 200, "expire": 180 }
```

时间戳一律是**毫秒**。

### 错误码

与 Android 端 `network/ApiError.kt` 的 `ErrorCodes` 一一对应，**改动必须两边同步**。

| code | 含义 | HTTP |
|---|---|---|
| 0 | 成功 | 200 |
| 1001 / 1002 / 1003 | 参数校验 / 邮箱格式 / 密码强度 | 422 |
| 1009 | 请求体格式错误 | 400 |
| 2001 | 邮箱或密码错误 | 401 |
| 2002 / 2003 | 请求过于频繁 / 验证码发送过于频繁 | 429（带 `Retry-After`） |
| 2004 | 验证码错误或已过期 | 400 |
| 2005 | 会话已失效 | 401 |
| 2006 | 该邮箱已注册 | 409 |
| 2007 | 账号已被禁用 | 403 |
| 2009 / 2010 | 点选验证未通过 / 点选验证已过期 | 400 |
| 2011 | 需要先完成安全验证（凭证缺失或已使用） | 400 |
| 3001 / 3002 | 数据库 / 缓存不可用 | 503 |
| 5000 | 服务器内部错误 | 500 |

## 安全设计

- **口令**：bcrypt + 先做一次 SHA-256 再 base64 预哈希。直接喂长密码时 bcrypt
  只取前 72 字节，超出部分被静默丢弃，预哈希把密码强度保住。
- **访问令牌**：PyJWT HS256，无状态、30 分钟过期。因此"登出"不能让它立刻失效，
  只能撤销刷新令牌——这是取舍。
- **刷新令牌**：`secrets.token_urlsafe(48)`，库里只存 SHA-256 明文不落库。
  每次刷新**立即轮换、无宽限期**。已作废的令牌再次出现即判定为重放，
  **整个 family 一起撤销**。
  > 因此客户端必须做单飞刷新（Android 端 `SessionManager` 的 Mutex 就是为此），
  > 并发刷新第二个请求会带着刚作废的令牌，结果是把用户登出。
- **限流**：Redis 固定窗口计数。Redis 不可用时**放行**（降级）——限流是尽力而为
  的保护，不该因为它抖动就让登录接口集体 503。验证码是硬依赖，失败就如实报错。
- **验证码**：6 位数字，5 分钟有效，60 秒冷却，最多尝试 5 次（防暴力猜），
  验证通过即删除（一次性）。
- **点选验证码**：登录 / 注册发码 / 重置发码前必须先过「按顺序点选图中汉字」
  （`CAPTCHA_REQUIRED=false` 可临时关闭，供 App 未接入时过渡）。答案（bbox 热区）
  只存服务端 Redis，接口只回图片与提示文字；校验一次性、**点错即作废**、
  题目 3 分钟 / 凭证 2 分钟过期；出题与校验按 IP 共享限流（10/分、30/时）。
  凭证在业务规则之前消费——无论密码对错都只算一次，防止"一张验证码试两分钟密码"。

## 排障

| 现象 | 原因与处理 |
|---|---|
| `manage.py check` 报 SSH 认证失败 | `.env` 的 `SSH_USER` / `SSH_PASSWORD` 不对；确认服务器允许密码登录 |
| 隧道 OK 但数据库连接失败 | `PG_USER` / `PG_PASSWORD` 不对，或库不存在 → 跑 `init-db` |
| 建库报权限错误 | 服务器上 `axg` 需要 `CREATEDB` 权限：`ALTER ROLE axg CREATEDB;` |
| Redis 连接失败 | `REDIS_PASSWORD` / `REDIS_DB` 不对；`REDIS_DB=1` 要求服务器 `redis.conf` 的 `databases >= 2` |
| 验证码发不出去 | `check` 会单独测 SMTP 登录；`SMTP_PASSWORD` 必须是**授权码**不是 QQ 密码 |
| 登录/发码报 2011「请先完成安全验证」 | `CAPTCHA_REQUIRED=true`（默认）且请求没带验证凭证——App 尚未接入时将 `.env` 的 `CAPTCHA_REQUIRED` 改为 `false` |
| 出验证码报「验证码字体不存在」 | `CAPTCHA_FONT_PATH`（默认 `ziti.ttf`）对应的字体文件没找到——把 ziti.ttf 放回 testbackend/ 下；`manage.py check` 的「点选验证码」一节会直接报出来 |
| 每个请求都慢约 2 秒 | 本机连未监听端口要等约 2 秒才被拒绝，通常说明隧道/库没通 —— 先看 `/health` |
| 每次重启都要重新登录 | `SECRET_KEY` 没持久化。它留空时首次启动会生成并写回 `.env` |
| 日志中文乱码 | 用 `.venv\Scripts\python.exe` 直接跑；`manage.py` 已强制 stdout 为 UTF-8 |
| 手机连不上后端 | 见下方「真机联调」 |

## 真机联调

App 通过 Tailscale 访问开发机（`100.79.87.108:8001`）。排查顺序：

1. 后端监听 `0.0.0.0`（`.env` 的 `HOST` 默认就是）。
2. **Windows 防火墙放行 8001**。首次启动 uvicorn 会弹窗，选「允许专用网络」；
   没弹窗就手动加：防火墙 → 高级设置 → 入站规则 → 新建规则 → 端口 → TCP 8001。
3. 先在电脑浏览器打开 `http://100.79.87.108:8001/health`，
   再用**手机浏览器**打开同一个地址。手机能打开，App 才可能通。
4. App 的 `network/ApiConfig.kt` 里 `BASE_URL` 的主机必须与
   `res/xml/network_security_config.xml` 的白名单一致，否则明文 HTTP 被系统拦截，
   表现同样是「网络连接失败」。

## 目录结构

```
testbackend/
├── manage.py                # check / init-db / purge-tokens / run
├── requirements.txt         # ASCII 注释：pip 在 cp936 下读不了 UTF-8 中文
├── .env.example             # 模板，机密项一律留空
└── app/
    ├── main.py              # 装配、生命周期、/health
    ├── config.py            # .env → Settings（唯一配置来源）
    ├── tunnel.py            # SSH 隧道：端口转发 + 自动重连 + 状态上报
    ├── db.py                # 异步 SQLAlchemy + asyncpg
    ├── cache.py             # redis.asyncio + 降级标志
    ├── models.py            # User / RefreshToken
    ├── schemas.py           # 请求响应模型
    ├── security.py          # 口令哈希、JWT、刷新令牌
    ├── deps.py              # current_user / client_ip / user_agent
    ├── errors.py            # 错误码 + AppError（与 App 的 ErrorCodes 对应）
    ├── envelope.py          # 响应信封 + 全局异常处理
    ├── context.py           # request_id
    ├── logging_conf.py      # 日志配置
    ├── services/            # auth / codes / mail / ratelimit / captcha(+image/words)
    └── api/                 # routes_auth / routes_captcha / routes_me / routes_transactions
```