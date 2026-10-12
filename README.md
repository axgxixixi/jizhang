# 记账

监听微信 / 支付宝支付通知的自动记账 App（Android），配一套自托管后端。

```
app/                       Android 客户端（Kotlin + Jetpack Compose）
testbackend/               后端（FastAPI + PostgreSQL + Redis，详见 testbackend/README.md）
记录页面.html / 我的.html    UI 设计稿（记录页、我的页）
README.md                  本文件
```

## 功能

- **自动记账**：通过 `NotificationListenerService` 监听微信 / 支付宝的支付通知，
  自动记录收支（付款 = 支出，收款 / 到账 / 退款 = 收入）。识别不出的通知
  **宁可不记也不记错**——方向或金额不确定一律丢弃，计数在「我的」页可见。
- **手动记账**：记录页右下角 `+` 号弹窗（金额 / 名称 / 时间 / 备注 / 来源）。
- **离线优先**：通知先落本地队列（Room），联网并登录后自动补传；
  上传幂等（`(user_id, dedup_key)` 唯一约束），断网补传不会重复。
- **不强制登录**：未登录照常记账（本地队列），登录后未归属的条目自动
  认领并上传云端；会话在后台静默续期（无感登录）。
- **保活与厂商适配**：前台服务常驻通知保活；「我的 → 权限」里提供
  通知使用权 / 通知权限的检测与跳转，以及**耗电行为控制**的检测与
  应用详情页跳转（一加 / OPPO 用户可在这里进「电池」防止后台被冻结漏记）。
- **预算提醒**：「我的 → 预算设置」分别给支出 / 收入设提醒（周期
  每天 / 每周 / 每月 / 每年 + 金额 + 阈值百分比，默认 90%），周期内
  累计达到阈值时通过系统通知提醒；同一周期不重复提醒，数据变化时
  自动核对（已登录用服务端汇总，未登录用本地队列）。

## 客户端

用 Android Studio 打开工程直接真机运行即可。命令行校验（编译 + 单测）：

```bash
# Windows（JAVA_HOME 必须指向 Android Studio 自带 JDK）
JAVA_HOME='D:\Android Studio\jbr' ./gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest
```

- minSdk 24（Android 7.0）/ targetSdk 37，Kotlin + Compose + Material3
- 本地持久化：**Room3**（`data/db/`，待上传队列 + 列表缓存 + 预算设置），
  会话存储仍是 DataStore（`data/SessionStorage.kt`）。不引入 Navigation /
  WorkManager / 日期库——导航是状态驱动、后台补传自己实现退避重试
- minSdk 24 未启用 core library desugaring → 日期逻辑一律
  `java.util.Calendar` / `SimpleDateFormat`，**禁止 `java.time.*`**
- 主题强制浅色（纸感设计稿），改主题时必须配 `SystemBarStyle.light`

关键模块：

| 路径 | 职责 |
|---|---|
| `notify/PaymentNotificationListenerService.kt` | 通知监听（三层过滤解析支付通知） |
| `notify/PendingUploader.kt` | 待上传队列的指数退避补传 |
| `notify/KeepAliveService.kt` | 前台服务保活（常驻通知） |
| `notify/BudgetNotifier.kt` | 预算提醒检查（数据变化时核对，达标发系统通知） |
| `notify/PowerControl.kt` | 耗电行为控制检测与应用详情页跳转 |
| `data/TransactionsRepository.kt` | 数据层唯一入口（缓存 ∪ 待上传合并、幂等上传） |
| `data/db/` | Room 数据库（待上传队列 + 列表缓存 + 预算设置；会话仍在 DataStore） |
| `data/SessionManager.kt` | 会话状态机 + 单飞令牌刷新（后端刷新立即轮换，必须走它） |
| `ui/ledger/` | 记录页（列表 / 筛选 / 自绘日历 / 记一笔弹窗） |
| `ui/profile/` | 我的页（账号 / 统计 / 权限 / 预算设置 / 危险操作） |
| `ui/components/AuthForm.kt` | 登录注册页共享组件（Anthropic 风格） |

## 后端

见 [testbackend/README.md](testbackend/README.md)（SSH 隧道、`.env` 配置、
`manage.py check / init-db / run` 等）。`.env` 含真实凭据，**不要提交**；
新环境从 `.env.example` 复制后填写。

## 修改软件名称

桌面图标、最近任务、系统设置、「通知使用权」列表里显示的名称都来自一处：

```
app/src/main/res/values/strings.xml   →   <string name="app_name">记账</string>
```

此外有几处面向用户的文案硬编码了「记账」，改名时可一并替换：

```bash
grep -rn "记账" app/src/main/java --include=*.kt
```

主要的几处：

| 位置 | 内容 |
|---|---|
| `notify/KeepAliveService.kt` | 前台服务通知的标题与渠道描述 |
| `ui/profile/ProfileScreen.kt` | 底部「记账 · v1.0」版本行、耗电行为控制的提示语 |
| `ui/ledger/LedgerTopBar.kt` | 记录页顶部标题「记账」（功能页标题，一般不算应用名） |

> 应用包名（`app.axg.test`，Manifest 的 `applicationId`）不随名称改变；
> 改包名属于工程级重构，一般不需要动。

## 开发约定（给后续维护者）

1. 错误提示文案一律**纯人话**：不要把异常类名、错误码、HTTP 状态码拼进 UI 文案
   （见 `network/ApiError.kt` 的约定），诊断信息留给日志。
2. 会话相关的网络请求必须经 `SessionManager.freshAccessToken()` 取令牌——
   后端刷新令牌是「立即轮换、无宽限期、重放撤销全族」，绕过它并发刷新会把
   整个会话刷废（用户被登出）。
3. 日期/时区逻辑用 `Calendar`，禁 `java.time`（minSdk 24 无 desugaring）。
4. 改错误码时 `testbackend/app/errors.py` 与
   `app/.../network/ApiError.kt` 的 `ErrorCodes` **必须同步**。
5. 通知解析器（`notify/` 下的纯函数）是表驱动单测覆盖的重灾区——
   改动后跑 `:app:testDebugUnitTest`。