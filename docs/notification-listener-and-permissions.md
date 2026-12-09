# 简记：通知监听与权限重绑机制

> 本文描述当前代码（`master` 分支工作区）的实际实现，供维护与排查「支付了没记账」「权限开着却显示未运行」等问题时参考。
>
> 主要代码位于 `app/src/main/java/com/jianji/app/notification/`。

---

## 一、应用简介

**简记（Jianji）** 是一个本地优先的个人记账 Android 应用，核心能力是**通过读取微信 / 支付宝的支付通知自动记账**。

| 项 | 说明 |
|---|---|
| 包名 | `com.jianji.app` |
| 技术栈 | Kotlin + Jetpack Compose + Room 3 + DataStore + OkHttp |
| minSdk / targetSdk | 24 / 37 |
| 数据模型 | 待上传队列 + 服务端缓存（本地 `ledger.db`） |
| 云同步 | 可选功能，默认跟随登录态；关闭后应用完全不访问网络 |

设计上的几条硬约束：

1. **记账不依赖网络与登录**：未登录时记录先写入本地待上传队列（`ORPHAN_USER_ID`），登录后自动认领并上传。
2. **本地优先**：服务端只是备份，网络失败绝不清空本地数据。
3. **绝不强制登录**：会话失效只提示「云同步暂停」，本地账单完好。
4. **通知只作为数据处理**：不依据通知内容执行任何操作；只处理白名单包名。
5. **取 token 必须走 `SessionManager.freshAccessToken`**：后端刷新令牌立即轮换，绕过会触发重放检测导致登出。

---

## 二、两个必须区分的权限

代码刻意把「读取通知」和「显示通知」拆成两个独立的类，**绝不混用**。

| | 通知使用权（读取） | 通知显示权限（POST_NOTIFICATIONS） |
|---|---|---|
| 管理类 | `NotificationAccess` | `NotificationPermission` |
| 作用 | 允许简记读取微信 / 支付宝通知 | 允许简记显示自己的常驻通知 |
| 授予方式 | 系统设置中手动开启，应用内无法弹窗 | Android 13+ 运行时权限 |
| 拒绝后果 | 自动记账完全不工作 | 只影响常驻通知可见性，**不影响自动记账** |
| 状态查询 | `NotificationManagerCompat.getEnabledListenerPackages()` | `NotificationManagerCompat.areNotificationsEnabled()` |

### 2.1 通知使用权（读取）

`NotificationAccess.kt`：

```kotlin
fun isGranted(context: Context): Boolean {
    val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(context)
    return enabledPackages.contains(context.packageName)
}
```

打开系统设置页做了两级回退：

1. **API 30+**：`ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS` + 本应用组件名，直达「简记」自己的授权页；
2. 打不开（部分定制 ROM 裁掉了详情页）：回退到 `ACTION_NOTIFICATION_LISTENER_SETTINGS` 列表页；
3. 两级都失败：异常抛给调用方，由 UI 如实提示，不静默失败。

组件名统一由 `NotificationAccess.listenerComponent(context)` 提供，重绑也复用它。

### 2.2 通知显示权限

`NotificationPermission.kt`：

- `isRuntimePermissionRequired`：仅 Android 13（API 33）及以上为 true；
- `isGranted`：统一用 `areNotificationsEnabled()`，能反映用户事后在系统设置里关闭通知的情况；
- `settingsIntent`：API 26+ 直达本应用通知设置页，更低版本退回应用详情页；
- `actionFor(runtimeRequired, granted)`：纯函数，决定点击「通知权限」行时是弹运行时权限框还是跳设置页。已有 JVM 单测 `NotificationPermissionTest` 锁定行为。

### 2.3 Manifest 声明

`AndroidManifest.xml`：

```xml
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
<uses-permission android:name="android.permission.INTERNET" />

<service
    android:name=".notification.JianjiNotificationListenerService"
    android:exported="true"
    android:label="@string/app_name"
    android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE">
    <intent-filter>
        <action android:name="android.service.notification.NotificationListenerService" />
    </intent-filter>
</service>

<service
    android:name=".notification.KeepAliveService"
    android:exported="false"
    android:foregroundServiceType="specialUse">
    <property
        android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
        android:value="保持进程在后台运行，确保支付通知不漏记" />
</service>
```

注意：

- 监听服务**不进入前台**，没有 `foregroundServiceType`，也不会调用 `startForeground`；
- 常驻通知由独立的 `KeepAliveService` 负责；
- 未注册开机广播（`BOOT_COMPLETED` 启动前台服务同样受后台限制），依靠 `START_STICKY` 和「回到前台补一次启动」兜底。

---

## 三、通知监听机制

### 3.1 服务与系统的绑定关系

`JianjiNotificationListenerService` 继承 `NotificationListenerService`，由系统在用户授权后**主动绑定**，应用无法自行启动或绑定。

生命周期回调：

| 回调 | 行为 |
|---|---|
| `onListenerConnected()` | 内存状态置 true；写入健康快照；debug 日志 |
| `onNotificationPosted(sbn)` | 解析通知，成功则交给 `NotificationIngest` |
| `onListenerDisconnected()` | 内存状态置 false；写入快照；安排重绑重试 |
| `onDestroy()` | 兜底置 false（撤销授权等路径不一定先走 Disconnected） |

`onNotificationPosted` 运行在 **binder 线程**，因此只做微秒级纯计算，随后通过 `Channel` 非阻塞投递，**绝不在回调里做 IO**。

### 3.2 一条通知的完整处理链路

```
微信 / 支付宝发出通知
        │
        ▼  系统投递
JianjiNotificationListenerService.onNotificationPosted
        │
        ├─ NotificationText.collectBody()      收集所有文本槽并归一化
        ├─ NotificationFilter.sourceOf()       包名白名单（微信 / 支付宝）
        ├─ PaymentNotificationParser.parse()   四级过滤 + 方向 / 金额判定
        └─ NotificationIngest.offer()          非阻塞投递
                │
                ▼  appScope(Dispatchers.Default) 后台协程
        内容窗口去重 → repository.enqueue(PendingItem) → uploader.kick()
                │
                ▼
        Room pending_items（client_key 唯一索引）
                │
                ▼  已登录且云同步开启
        TransactionsRepository.flushPending → 服务端（client_key 幂等）
                │
                ▼
        LedgerCache 镜像 → UI 刷新
```

### 3.3 文本收集

`NotificationText.kt` 会收集所有可能承载正文的槽位，因为不同 ROM / 应用版本放置正文的位置不同：

- `EXTRA_TEXT`、`EXTRA_BIG_TEXT`、`EXTRA_SUB_TEXT`、`EXTRA_INFO_TEXT`、`EXTRA_TEXT_LINES`；
- `MessagingStyle` 的 `EXTRA_MESSAGES` / `EXTRA_HISTORIC_MESSAGES`（聊天式排版的正文只在这些里）。

随后 `normalize()` 把全角数字、全角小数点、`￥` 归一为半角形式。

### 3.4 四级过滤（宁缺毋滥）

`NotificationFilter.kt` + `PaymentNotificationParser.kt`：

1. **包名白名单**：只认 `com.tencent.mm`（微信）和 `com.eg.android.AlipayGphone`（支付宝）。**只看包名，绝不依据标题 / 正文里的「微信」「支付宝」文字**——任何应用都能伪造通知文案，只有系统投递的包名不可伪造。
2. **必须像钱**：同时命中金额形态（`¥` 前缀或「元」后缀）和支付语义词。
3. **负向词排除**：聊天、通话、订阅号、优惠券、立减金到账等直接丢弃。
4. **验证码排除**：验证码类内容不记账、不落库、不进日志。

### 3.5 方向与金额判定

**方向**：必须恰好命中支出词或收入词其中一类；两类都命中或都不命中都丢弃。判定前先抹平「收款方 / 付款方 / 收款账户」等**角色词**，避免「付款成功 ¥8.80 收款方 张三」被误判为方向歧义。

**金额**：

- 支持千分位 `1,234.56` 与不带逗号的 `1234.56`；
- 全文所有金额去重后必须**恰好一个**才采用；
- 0 元不算；超过 100 万元视为解析异常并丢弃。

**名称**：优先提取商户名，其次使用非通用标题，最后回落到来源名（「微信」/「支付宝」）。商户提取失败不阻断记账。

**时间**：只使用系统投递时间 `postTime`；0、未来 5 分钟以上、30 天以前都回落到当前时间。

### 3.6 幂等键与四层去重

`clientKey` 分两级：

1. 正文含「交易单号 / 订单号 / 流水号」等 → `tx:<来源>:<单号>`（最强，同一次支付的多条通知带同一单号）；
2. 否则 `SHA-1(packageName|postTime|amountCents|direction|title)`。

用 `postTime` 而非解析后的 `occurredAt`：同一通知被系统重发时 `postTime` 不变，键稳定。

去重共四层：

| 层 | 位置 | 作用范围 |
|---|---|---|
| 1 | `NotificationIngest.offer` 的 `updateKey`（LRU 128） | 进程内，挡同一条通知的多次更新 |
| 2 | `NotificationIngest.isContentDuplicate` 内容窗口（60 秒 / 尾部 64 条） | 进程内 + 队列，挡「付款成功 + 余额变动」这类伴随通知 |
| 3 | `pending_items.client_key` 唯一索引 | 跨进程、永久 |
| 4 | 云端 `(user_id, client_key)` 唯一约束 | 登录上传后 |

### 3.7 入队与上传

`NotificationIngest` 构造 `PendingItem`：

- `userId = repository.currentOwnerId()`：未登录时为 `ORPHAN_USER_ID`，先存本地；
- `origin = "notification"`；
- `category = BillCategory.PENDING`：通知里只有商户名，不猜分类，如实标「待确认」；
- `rawText = parsed.rawText`：归一化后的通知正文（截 512 字符），随条目入库并上传。

入队后调用 `PendingUploader.kick()`。上传器使用 `Channel.CONFLATED` 合并触发，退避序列为 `2s → 10s → 30s → 2min → 10min`，单轮最多 6 次。刻意不用 WorkManager，代价是进程被杀后补传要等下一次冷启动。

### 3.8 保活

`KeepAliveService` 是一条独立的前台服务：

- 用 `IMPORTANCE_LOW` 的常驻通知把进程保持在前台优先级；
- 启动**无条件且幂等**：`Application.onCreate` 与 `MainActivity.onResume` 各补一次；
- Android 12+ 后台启动被拒绝时静默吞掉（`ForegroundServiceStartNotAllowedException`）；
- 与监听服务**不互斥、不通信**，只承诺「进程在运行」，不冒充「还在监听」。

---

## 四、连接状态与权限重绑

### 4.1 「已授权」与「已连接」是两个状态

这是整套机制的核心：

- **已授权**：`NotificationAccess.isGranted()`，系统设置里的开关；
- **已连接**：`ListenerConnectionState.connected`，服务是否真的被系统绑定。

两者可能不一致：授权后服务可能尚未被系统拉起，此时 `connected == false`。界面必须分开展示。

`ListenerConnectionState` 是纯进程内 `MutableStateFlow(false)`，只由服务的 `onListenerConnected` / `onListenerDisconnected` / `onDestroy` 更新。

`NotificationListenerHealth` 另外把「最后已知连接状态」写入 SharedPreferences（`nls_health.xml`）：

- `onConnected` 写 `connected=true` + `last_connected_at`（`apply()` 异步落盘）；
- `onDisconnected` 写 `connected=false` + `last_disconnected_at`（`commit()` 同步落盘）；
- 代码只读取 `last_connected_at`，`connected` 快照仅用于 adb 取证。

界面展示（`MeScreen`）：

| 条件 | 文案 |
|---|---|
| `!accessGranted` | `未开启`（橙色） |
| `accessGranted && listenerConnected` | `已开启 · 运行中` |
| `accessGranted && !listenerConnected` | `已开启 · 未运行`（橙色）+ 次行「上次连接 x 前」 |

### 4.2 主动重绑：`NotificationRebinder`

系统绑定 NLS 是**异步且不可控**的：刚授权、冷启动、被 OEM 省电策略杀掉进程后，授权列表里仍有本应用，但服务可能迟迟没有被系统绑回来。

```kotlin
fun requestIfNeeded(context: Context) {
    if (!NotificationAccess.isGranted(context)) return
    if (ListenerConnectionState.connected.value) return

    val now = System.currentTimeMillis()
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val last = prefs.getLong(KEY_LAST_REQUEST_AT, 0L)
    // 时钟回拨（now < last）时按「太久没请求」处理
    if (last in 1..now && now - last < MIN_INTERVAL_MS) return

    // 先落盘再请求
    prefs.edit().putLong(KEY_LAST_REQUEST_AT, now).apply()
    try {
        NotificationListenerService.requestRebind(
            NotificationAccess.listenerComponent(context)
        )
    } catch (e: Exception) {
        // 组件被禁用、ROM 限制等：只记日志，下次回前台还会再试
    }
}
```

参数：

- `GRACE_MS = 3_000L`：调用方延迟 3 秒再判断，给系统已有的绑定回调留出到达时间；
- `MIN_INTERVAL_MS = 60_000L`：跨进程持久化节流，60 秒内最多请求一次。

触发点：

| 触发点 | 代码位置 | 说明 |
|---|---|---|
| 进程启动 | `JianjiApplication.onCreate` | 延迟 `GRACE_MS` 后调用 |
| 回到前台 | `MainActivity.onResume` | 从系统设置返回、App 回前台时调用 |

`requestRebind` 是 API 24+ 的官方接口，与 `minSdk` 一致。

### 4.3 断开后的服务内重试

`JianjiNotificationListenerService.onListenerDisconnected()` 会在 **1 秒 / 5 秒 / 15 秒** 三个时点检查：

- 如果已重连（`connected == true`）或服务已销毁，跳过；
- 否则调用 `requestRebind`，并记录是第几次。

设计理由：部分 OEM 会主动断开监听连接，但系统往往马上自行重连；过早重绑反而可能打扰系统。

### 4.4 用户手动入口

- 「我的 → 通知读取权限」→ `NotificationAccess.openSettings()`，直达本应用授权详情页；
- 「我的 → 通知权限」（仅 Android 13+ 显示）→ 根据 `NotificationPermission.actionFor` 弹运行时权限框或跳通知设置页；
- 从系统设置返回时，`MeScreen` 在 `ON_RESUME` 刷新四项真实状态：通知使用权、通知显示权限、最后连接时间、电池优化状态。

---

## 五、排查「权限开着却显示未运行」

### 5.1 先确认系统侧的真实状态

```bash
# 1. 系统设置里是否真的启用了本应用（应包含 com.jianji.app）
adb shell settings get secure enabled_notification_listeners

# 2. 系统当前实际绑定的监听器（找 live / connected 字样）
adb shell dumpsys notification | grep -i -A5 "listener"

# 3. 本应用落盘的连接快照
adb shell run-as com.jianji.app cat shared_prefs/nls_health.xml

# 4. 连接 / 断开 / 重绑日志（仅 debug 包输出）
adb logcat -s JianjiListener NlsRebinder
```

判断：

| 现象 | 结论 |
|---|---|
| `settings` 有本应用，`dumpsys` 无 live listener | 系统确实没绑定，问题在重绑或系统策略 |
| `dumpsys` 有 live listener，但界面显示未运行 | 状态同步问题（进程重建、UI 未刷新） |
| `nls_health.xml` 中 `last_connected_at` 很新但 `connected=false` | 服务曾连上，之后被断开 |

### 5.2 当前实现的已知限制

1. **纯内存连接状态**：`ListenerConnectionState` 初值恒为 `false`，进程重建后必须等系统重新绑定并回调 `onListenerConnected` 才能恢复。
2. **无「连接中 / 未知」中间态**：冷启动到绑定回调到达之间，界面会短暂显示「未运行」。
3. **持久化快照只写不读**：`NotificationListenerHealth` 的 `connected` 字段不参与 UI 判断，无法区分「从未连接」与「刚刚还在运行、正在重连」。
4. **重绑节流可能延迟恢复**：60 秒窗口内不重复请求，且时间戳先写后请求，请求失败也照样占用窗口。
5. **服务内重试窗口有限**：仅 1s / 5s / 15s 三个时点，之后依赖用户回前台触发 `NotificationRebinder`。
6. **`onConnected` 使用 `apply()`**：进程在落盘前被杀时可能丢失「已连接」快照。

### 5.3 厂商省电管控

通知监听和前台服务都挡不住厂商的省电策略（一加 / OPPO ColorOS 的「耗电行为控制」「应用耗电管理」）。`PowerControl` 只能查询标准 Doze 白名单，与厂商额外管控不完全一致，因此 UI 只显示「已放开 / 受限制」，并跳转应用详情页让用户自行调整。

---

## 六、隐私约定

- 只处理白名单包名的通知；
- 通知内容只作为**数据**处理，绝不依据通知内容执行任何操作；
- 诊断日志只在本应用为 debuggable 时输出，且只输出来源、金额、方向、结构化丢弃原因与名称，**不输出标题或正文**；
- 归一化后的通知正文会作为 `rawText` 随账单入库并上传（截 512 字符），用于核对「这笔账来自哪条通知」。

> 注意：`JianjiNotificationListenerService` 与 `NotificationText` 的类注释中仍写着「不保存通知原文 / 不落库、不上传」，与实际实现（`NotificationIngest` → `PendingItem.rawText` → `BatchItemDto.rawText` → 服务端）不一致。维护时以实际数据流为准，或统一修正注释。

---

## 七、关键文件索引

| 文件 | 职责 |
|---|---|
| `notification/JianjiNotificationListenerService.kt` | 系统监听服务；生命周期、通知接收、断开重试 |
| `notification/NotificationAccess.kt` | 通知使用权查询与设置页跳转 |
| `notification/NotificationPermission.kt` | 通知显示权限（POST_NOTIFICATIONS） |
| `notification/NotificationRebinder.kt` | 主动请求系统重绑（跨进程节流） |
| `notification/ListenerConnectionState.kt` | 进程内连接状态 |
| `notification/NotificationListenerHealth.kt` | 连接状态持久化快照 |
| `notification/NotificationIngest.kt` | 解析结果入队、内容窗口去重 |
| `notification/PaymentNotificationParser.kt` | 支付通知解析（纯函数） |
| `notification/NotificationFilter.kt` | 包名白名单、负向词、验证码过滤 |
| `notification/NotificationText.kt` | 通知文本收集与归一化 |
| `notification/PaymentNotificationRules.kt` | 角色词归一、商户提取 |
| `notification/DedupeKeyFactory.kt` | 交易单号提取与幂等键 |
| `notification/PendingUploader.kt` | 待上传队列后台重试上传 |
| `notification/KeepAliveService.kt` | 前台保活与常驻通知 |
| `notification/PowerControl.kt` | 电池优化状态查询与跳转 |
| `ui/me/MeViewModel.kt` | 权限 / 连接状态暴露给 UI |
| `ui/me/MeScreen.kt` | 状态展示与手动入口 |
| `ui/JianjiRoot.kt` | 权限引导交互与认证覆盖层 |
