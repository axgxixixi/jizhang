package app.axg.test

import android.app.Application
import app.axg.test.data.BudgetStore
import app.axg.test.data.DataStoreSessionStorage
import app.axg.test.data.LedgerCache
import app.axg.test.data.PendingQueue
import app.axg.test.data.SessionManager
import app.axg.test.data.SessionState
import app.axg.test.data.TransactionsRepository
import app.axg.test.data.db.LedgerDatabase
import app.axg.test.network.ApiClient
import app.axg.test.network.HttpAuthApi
import app.axg.test.network.HttpLedgerApi
import app.axg.test.notify.BudgetNotifier
import app.axg.test.notify.KeepAliveService
import app.axg.test.notify.NotificationIngest
import app.axg.test.notify.PendingUploader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 组装点。
 *
 * 两条必须守住的约束：
 * 1. SessionManager 必须在任何 Activity 之前开始恢复会话；且 OkHttpClient
 *    与刷新用的 Mutex 必须是**进程唯一**——单飞刷新一旦跨实例失效，
 *    后端"轮换无宽限期"的机制会把会话刷废（用户莫名其妙被登出）。
 * 2. 通知监听服务由系统拉起时也会走这里（Application 先于一切组件创建），
 *    所以 ingest / uploader 在这个类里组装好，服务只做转发。
 */
class TestApplication : Application() {

    /** 进程级协程作用域（会话恢复、上传循环、通知消费共用）。 */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 进程唯一的 HTTP 客户端（连接池/线程池只有一份）。 */
    private val httpClient by lazy { ApiClient.build(applicationContext) }

    val sessionManager: SessionManager by lazy {
        SessionManager(
            storage = DataStoreSessionStorage(applicationContext),
            api = HttpAuthApi(httpClient),
            scope = appScope,
        )
    }

    /** 进程唯一的 Room 数据库（待上传队列 + 列表缓存 + 预算设置；会话仍在 DataStore）。 */
    private val ledgerDb by lazy { LedgerDatabase.get(applicationContext) }

    private val pendingQueue by lazy { PendingQueue(ledgerDb.pendingDao()) }

    val ledgerRepository: TransactionsRepository by lazy {
        TransactionsRepository(
            sessionManager = sessionManager,
            api = HttpLedgerApi(httpClient),
            cache = LedgerCache(ledgerDb.cacheDao()),
            queue = pendingQueue,
        )
    }

    val pendingUploader: PendingUploader by lazy {
        PendingUploader(ledgerRepository, appScope)
    }

    val notificationIngest: NotificationIngest by lazy {
        NotificationIngest(ledgerRepository, pendingUploader, appScope)
    }

    /** 预算提醒设置（与队列 / 缓存共用 ledgerDb 的 budget_settings 表）。 */
    val budgetStore: BudgetStore by lazy { BudgetStore(ledgerDb.budgetDao()) }

    /** 预算提醒的检查器（队列变化时后台核对，达标发系统通知）。 */
    val budgetNotifier: BudgetNotifier by lazy {
        BudgetNotifier(applicationContext, ledgerRepository, budgetStore, appScope)
    }

    override fun onCreate() {
        super.onCreate()
        // 冷启动即冲一次待上传队列（失败静默退避，用户无感）
        pendingUploader.start()
        pendingUploader.kick()

        // 预算检查循环：队列首次读出的值 debounce 后自然跑一次，
        // 覆盖"在别处记的账、本机冷启动"的场景
        budgetNotifier.start()

        // 前台保活：从桌面点开时进程在前台，启动必然合法；被系统在后台
        // 拉起（NLS rebind）时会被 Android 12+ 拒绝，服务的 start() 静默吞掉
        KeepAliveService.start(this)

        // 登录成功（含重新登录）后立刻再冲一次：把未登录期间攒在本地、
        // 刚被认领的条目同步上去。令牌静默刷新也会发出 LoggedIn，
        // 但 kick 是 CONFLATED 的，多冲几次无害。
        appScope.launch {
            sessionManager.state.collect { state ->
                if (state is SessionState.LoggedIn) pendingUploader.kick()
            }
        }
    }
}