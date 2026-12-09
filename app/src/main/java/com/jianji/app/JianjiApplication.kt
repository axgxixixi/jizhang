package com.jianji.app

import android.app.Application
import com.jianji.app.data.AvatarStore
import com.jianji.app.data.BudgetStore
import com.jianji.app.data.BudgetSync
import com.jianji.app.data.CloudSync
import com.jianji.app.data.DataStoreSessionStorage
import com.jianji.app.data.LedgerCache
import com.jianji.app.data.PendingQueue
import com.jianji.app.data.SessionManager
import com.jianji.app.data.SessionState
import com.jianji.app.data.TransactionsRepository
import com.jianji.app.data.db.LedgerDatabase
import com.jianji.app.data.import.BillImporter
import com.jianji.app.network.ApiClient
import com.jianji.app.network.HttpAuthApi
import com.jianji.app.network.HttpBudgetApi
import com.jianji.app.network.HttpLedgerApi
import com.jianji.app.notification.BudgetNotifier
import com.jianji.app.notification.KeepAliveService
import com.jianji.app.notification.NotificationIngest
import com.jianji.app.notification.NotificationRebinder
import com.jianji.app.notification.PendingUploader
import com.jianji.app.settings.OnboardingPreferences
import com.jianji.app.settings.ThemePreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 应用容器：持有数据库、仓库与偏好设置的进程内单例。
 *
 * MVP 不引入依赖注入框架，用最简单的方式提供全局依赖，
 * 需要新增依赖时按同样方式暴露即可。
 *
 * 两条必须守住的约束：
 * 1. `sessionManager` 与 `httpClient` 必须**进程唯一**（都是 by lazy）：后端刷新令牌
 *    立即轮换、无宽限期，单飞刷新的 Mutex 一旦跨实例失效，并发刷新会把会话刷废、
 *    用户莫名其妙被登出。
 * 2. 通知监听服务由系统拉起时也会走这里（Application 先于一切组件创建），
 *    所以 `notificationIngest` 在这个类里组装好，服务只做转发。
 *
 * 内核（通知保活 / 存储 / 后端通信）与 test 项目一致：
 * 账本 = 待上传队列 + 服务端缓存（ledger.db），登录（且云同步开关开启）即自动上传；
 * 未登录时记录先留在本地队列里，登录后自动认领上传——记账永远不依赖网络与登录。
 */
class JianjiApplication : Application() {

    /**
     * 进程级协程作用域（会话恢复、通知消费、上传循环共用）。
     *
     * 用 `SupervisorJob`：单个任务失败不能掀掉整个作用域；用 Default 调度器：
     * 这些任务都是短小的计算 + 挂起的数据库/网络调用，不占 UI 线程。
     */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 进程唯一的 HTTP 客户端（连接池/线程池只有一份）。 */
    private val httpClient by lazy { ApiClient.build(applicationContext) }

    /** 会话状态机（登录/注册/找回密码/单飞刷新令牌）。 */
    val sessionManager: SessionManager by lazy {
        SessionManager(
            storage = DataStoreSessionStorage(applicationContext),
            api = HttpAuthApi(httpClient),
            scope = appScope,
        )
    }

    val themePreferences: ThemePreferences by lazy { ThemePreferences(this) }

    /** 首次启动引导（权限引导弹窗只弹一次）。 */
    val onboardingPreferences: OnboardingPreferences by lazy { OnboardingPreferences(this) }

    /**
     * 本机头像（按账号分文件）。
     *
     * 服务端没有头像字段，头像只存在本机；进程内一份，保存后通过它的
     * StateFlow 通知「我的」页与账号弹窗刷新。
     */
    val avatarStore: AvatarStore by lazy { AvatarStore(applicationContext) }

    /**
     * 云同步总开关（「我的」页拨动，DataStore 持久化）。
     *
     * 所有账单/预算的网络出口都经它放行——从未拨动过时跟随登录态
     * （登录即同步，与旧行为一致）；一旦拨动过，关闭后应用完全不访问网络。
     */
    val cloudSync: CloudSync by lazy { CloudSync(applicationContext, sessionManager) }

    /** 账本数据库（ledger.db）：待上传队列 + 服务端缓存 + 预算设置。 */
    private val ledgerDb by lazy { LedgerDatabase.get(applicationContext) }

    private val pendingQueue by lazy { PendingQueue(ledgerDb.pendingDao()) }

    private val ledgerCache by lazy { LedgerCache(ledgerDb.cacheDao()) }

    /** 账本唯一仓库：待上传队列、服务端缓存与合并视图（记录页的数据源）。 */
    val ledgerRepository: TransactionsRepository by lazy {
        TransactionsRepository(
            sessionManager = sessionManager,
            api = HttpLedgerApi(httpClient),
            cache = ledgerCache,
            queue = pendingQueue,
            syncGate = cloudSync,
        )
    }

    /** 预算设置（budget_settings 表）。 */
    val budgetStore: BudgetStore by lazy { BudgetStore(ledgerDb.budgetDao()) }

    /** 微信 / 支付宝账单文件导入（解析后写入待上传队列）。 */
    val billImporter: BillImporter by lazy { BillImporter(ledgerRepository) }

    /** 预算设置的云同步（保存后上传 / 登录后下拉合并，服务端只当备份）。 */
    val budgetSync: BudgetSync by lazy {
        BudgetSync(
            sessionManager = sessionManager,
            api = HttpBudgetApi(httpClient),
            store = budgetStore,
            scope = appScope,
            syncGate = cloudSync,
            // 从服务端恢复出预算后立即检查一次：本周期若已达标，"换新设备"的用户
            // 应当马上看到提醒，而不是等下一笔账单
            onMerged = { budgetNotifier.kick() },
        )
    }

    /** 预算达标提醒（队列变化 → 周期核对 → 系统通知 + App 内弹窗）。 */
    val budgetNotifier: BudgetNotifier by lazy {
        BudgetNotifier(
            context = applicationContext,
            repository = ledgerRepository,
            store = budgetStore,
            scope = appScope,
        )
    }

    /** 待上传队列的后台上传器（退避重试；未登录时条目留在本地等登录）。 */
    val pendingUploader: PendingUploader by lazy { PendingUploader(ledgerRepository, appScope) }

    /**
     * 支付通知 → 待上传队列的编排（监听服务只把解析结果丢进来）。
     *
     * 记完一笔就踢一次上传器：未登录时那次调用什么也不做。
     */
    val notificationIngest: NotificationIngest by lazy {
        NotificationIngest(
            repository = ledgerRepository,
            uploader = pendingUploader,
            scope = appScope,
        )
    }

    override fun onCreate() {
        super.onCreate()
        // 前台保活（无条件、幂等）：让进程常驻，降低被系统回收导致漏记的概率。
        // 从桌面点开时启动必然合法；被系统在后台拉起时会被 Android 12+ 拒绝，静默吞掉
        KeepAliveService.start(this)
        // 已授权但系统还没把监听服务绑回来时（冷启动 / 被系统重拉），主动请求一次重绑。
        // 延迟 GRACE_MS 是给系统已有的绑定回调留出到达时间，避免打断正在进行的绑定；
        // 重绑请求本身带跨进程节流，进程反复重建也不会频繁打扰系统
        appScope.launch {
            delay(NotificationRebinder.GRACE_MS)
            NotificationRebinder.requestIfNeeded(this@JianjiApplication)
        }
        // 冷启动冲一次待上传队列（未登录时什么也不做，条目留在本地）
        pendingUploader.start()
        pendingUploader.kick()
        // 预算检查循环：队列首次读出的值 debounce 后自然跑一次，
        // 覆盖"在别处记的账、本机冷启动"的场景
        budgetNotifier.start()
        // 登录成功（含重新登录）后立刻再冲一次：把登录前攒下的、刚被认领的条目传上去。
        // 令牌静默刷新也会发出 LoggedIn，但 kick 是 CONFLATED 的，多冲几次无害。
        // 预算同样在登录后拉一次（BudgetSync 内部按账号去重，静默刷新不会重复请求）。
        appScope.launch {
            sessionManager.state.collect { state ->
                if (state is SessionState.LoggedIn) {
                    pendingUploader.kick()
                    budgetSync.kick()
                }
            }
        }
    }
}