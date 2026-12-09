package com.jianji.app.ui.me

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jianji.app.JianjiApplication
import com.jianji.app.data.AvatarSnapshot
import com.jianji.app.data.SessionState
import com.jianji.app.data.budget.BudgetKind
import com.jianji.app.data.budget.BudgetPeriod
import com.jianji.app.data.budget.BudgetRules
import com.jianji.app.data.budget.BudgetSetting
import com.jianji.app.data.ledger.DateRanges
import com.jianji.app.data.ledger.LedgerFilter
import com.jianji.app.data.ledger.QuickRange
import com.jianji.app.data.import.BillImportSource
import com.jianji.app.notification.ListenerConnectionState
import com.jianji.app.notification.NotificationAccess
import com.jianji.app.notification.NotificationListenerHealth
import com.jianji.app.notification.NotificationPermission
import com.jianji.app.notification.PowerControl
import com.jianji.app.settings.ThemeMode
import com.jianji.app.util.MoneyFormat
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 预算保存结果。 */
sealed interface BudgetSaveResult {
    data object Success : BudgetSaveResult
    data object InvalidAmount : BudgetSaveResult
    data class Failed(val message: String) : BudgetSaveResult
}

/**
 * 「我的」页 ViewModel。
 *
 * 预算进度来自真实数据（本月支出合计 / 用户设置的月预算，与记账页同一数据源），
 * 通知权限、监听连接、省电管控状态全部来自系统的真实状态，不使用任何演示数值。
 *
 * 同步模型（与 test 内核一致）：**登录即自动上传**，另有一个「同步到云端」
 * 拨动开关可整体暂停/恢复网络同步（关闭后应用完全不访问网络）；
 * 这里展示"待上传 N 条"这类真实进度。
 */
class MeViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as JianjiApplication
    private val zone: TimeZone = TimeZone.getDefault()

    init {
        // 头像按账号分文件：登录 / 登出 / 换账号时同步一次快照，
        // 避免把 A 账号的头像显示到 B 账号上
        viewModelScope.launch {
            app.sessionManager.state.collect { state ->
                app.avatarStore.refresh((state as? SessionState.LoggedIn)?.session?.userId)
            }
        }
    }

    /** 记账页同款合并视图（本月），预算卡的"本月支出"与它同源 */
    private val monthView = combine(
        app.ledgerRepository.cacheFlow,
        app.ledgerRepository.queueFlow,
    ) { cache, queue ->
        app.ledgerRepository.buildView(cache, queue, currentBounds(), zone)
    }
        // 第三份 buildView 全量计算：同样在 combine 结果上 flowOn，
        // 切到「我的」页时每次数据变化的重算不在主线程（理由同 HomeViewModel.view）
        .flowOn(Dispatchers.Default)

    /** 用户设置的月预算（分）；未设置过为 null，界面显示「未设置」 */
    val monthlyBudgetMinor: StateFlow<Long?> = app.budgetStore.flow
        .map { it[BudgetKind.EXPENSE]?.amountCents }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    /** 本月支出合计（分），与记账页同一数据源 */
    val monthExpenseMinor: StateFlow<Long> = monthView
        .map { it.expenseCents }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), 0L)

    /** 预算达标提醒是否开启（设置行存在即开启；没有独立的开关位）。 */
    val budgetAlertEnabled: StateFlow<Boolean> = app.budgetStore.flow
        .map { it[BudgetKind.EXPENSE] != null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), false)

    /** 预算提醒阈值（百分比，默认 90）。 */
    val budgetAlertThreshold: StateFlow<Int> = app.budgetStore.flow
        .map { it[BudgetKind.EXPENSE]?.threshold ?: BudgetRules.DEFAULT_THRESHOLD }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            BudgetRules.DEFAULT_THRESHOLD,
        )

    private val _notificationAccessGranted = MutableStateFlow(NotificationAccess.isGranted(app))

    /** 通知访问权限是否已授权（真实状态） */
    val notificationAccessGranted: StateFlow<Boolean> = _notificationAccessGranted.asStateFlow()

    /**
     * 监听服务当前是否与系统绑定成功（真实状态）。
     *
     * 注意与「已授权」区分：授权后服务可能尚未被系统拉起（此时 connected 为 false），
     * 界面上如实展示为「已开启 · 未运行」，不笼统写成已生效。
     */
    val listenerConnected: StateFlow<Boolean> = ListenerConnectionState.connected

    private val _listenerLastConnectedAt = MutableStateFlow(0L)

    /** 监听服务最后一次连接上的时间（SharedPreferences 快照，0 = 从未）；界面据此显示"上次连接 x 前"。 */
    val listenerLastConnectedAt: StateFlow<Long> = _listenerLastConnectedAt.asStateFlow()

    private val _notificationPermissionGranted =
        MutableStateFlow(NotificationPermission.isGranted(app))

    /** 常驻通知当前是否可见（POST_NOTIFICATIONS / 应用通知开关的真实状态） */
    val notificationPermissionGranted: StateFlow<Boolean> =
        _notificationPermissionGranted.asStateFlow()

    // ---------------- 账号与同步 ----------------

    /** 会话状态（未登录 / 已登录），界面据此切换「账号」区。 */
    val sessionState: StateFlow<SessionState> = app.sessionManager.state

    /** 当前登录的邮箱；未登录为空串。 */
    val accountEmail: StateFlow<String> = app.sessionManager.state
        .map { (it as? SessionState.LoggedIn)?.session?.email.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), "")

    /**
     * 当前账号头像。
     *
     * 服务端没有头像字段，头像只存在本机；[AvatarSnapshot.file] 为 null
     * （未登录 / 没设置过）时界面显示默认头像。
     */
    val avatar: StateFlow<AvatarSnapshot> = app.avatarStore.state

    /** 把相册选中的图片保存为当前账号头像；失败时回调 false，由界面如实提示。 */
    fun updateAvatar(uri: Uri, onResult: (Boolean) -> Unit) {
        val userId = currentUserId()
        if (userId == null) {
            onResult(false)
            return
        }
        viewModelScope.launch {
            onResult(app.avatarStore.save(userId, uri))
        }
    }

    /** 删除自定义头像，回到默认头像。 */
    fun resetAvatar() {
        val userId = currentUserId() ?: return
        viewModelScope.launch { app.avatarStore.reset(userId) }
    }

    private fun currentUserId(): Long? =
        (app.sessionManager.state.value as? SessionState.LoggedIn)?.session?.userId

    /** 待上传条数（本地队列里还没传上去的；登录后会自动清空）。 */
    val pendingSyncCount: StateFlow<Int> = app.ledgerRepository.queueFlow
        .map { state -> state.items.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), 0)

    /** 云同步开关（持久化；从未拨动过时跟随登录态——登录即同步）。 */
    val syncEnabled: StateFlow<Boolean> = app.cloudSync.enabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), false)

    /**
     * 拨动云同步开关。开启后立即触发一次同步（补传队列 + 拉预算）；
     * 关闭只是暂停网络同步——不登出、不动本地数据，重新开启后自动续传。
     */
    fun setSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            app.cloudSync.setEnabled(enabled)
            if (enabled) {
                app.pendingUploader.kick()
                app.budgetSync.kick()
            }
        }
    }

    // ---------------- 省电管控 ----------------

    private val _batteryOptimizationsIgnored =
        MutableStateFlow(PowerControl.isIgnoringBatteryOptimizations(app))

    /** 标准电池优化是否已对本应用放开（true = 已放开）。 */
    val batteryOptimizationsIgnored: StateFlow<Boolean> = _batteryOptimizationsIgnored.asStateFlow()

    /** 深色模式偏好（跟随系统 / 浅色 / 深色），由 [com.jianji.app.MainActivity] 应用到主题 */
    val themeMode: StateFlow<ThemeMode> = app.themePreferences.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), ThemeMode.SYSTEM)

    /** 应用真实版本号，取自 PackageManager，不写死。 */
    val versionName: String = runCatching {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName
    }.getOrNull() ?: "1.0"

    private var lastRefreshAtMs = 0L

    /**
     * 回到前台补一次服务端刷新（60 秒节流；预算卡与同步进度用得到最新数据）。
     * 失败静默——本地数据继续显示，绝不清空已有内容。
     */
    fun refreshOnResume() {
        val now = System.currentTimeMillis()
        if (now - lastRefreshAtMs < REFRESH_MIN_INTERVAL_MS) return
        lastRefreshAtMs = now
        viewModelScope.launch {
            runCatching { app.ledgerRepository.refresh(currentBounds()) }
        }
    }

    fun refreshNotificationAccess() {
        _notificationAccessGranted.value = NotificationAccess.isGranted(app)
    }

    /** 从系统设置返回后刷新通知显示权限的真实状态。 */
    fun refreshNotificationPermission() {
        _notificationPermissionGranted.value = NotificationPermission.isGranted(app)
    }

    /** 从系统设置返回后刷新监听服务的最后已知连接时间。 */
    fun refreshListenerHealth() {
        _listenerLastConnectedAt.value = NotificationListenerHealth.lastConnectedAt(app)
    }

    /** 从系统设置返回后刷新省电管控状态。 */
    fun refreshBatteryState() {
        _batteryOptimizationsIgnored.value = PowerControl.isIgnoringBatteryOptimizations(app)
    }

    /**
     * 导入微信 / 支付宝账单文件。
     *
     * 解析与写库在 [com.jianji.app.data.import.BillImporter] 的 IO 线程完成；
     * 完成后触发一次上传（未登录时上传器会跳过，条目留在本地队列等登录）。
     * 结果文案交给界面统一提示。
     */
    fun importBills(source: BillImportSource, uri: Uri, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val message = runCatching {
                val input = app.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("无法读取所选文件")
                input.use { app.billImporter.import(source, it) }
            }.fold(
                onSuccess = { summary ->
                    app.pendingUploader.kick()
                    summary.message()
                },
                onFailure = { error ->
                    Log.w("MeViewModel", "账单导入失败", error)
                    "导入失败，请确认文件类型和格式后重试"
                },
            )
            onResult(message)
        }
    }

    /** 退出登录：清掉本地会话，上传随之暂停（条目保留在本地队列里，重新登录后续传）。 */
    fun logout(onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = runCatching { app.sessionManager.logout() }.isSuccess
            onResult(ok)
        }
    }

    /**
     * 保存月预算与提醒设置（元字符串输入，内部转成「分」存储）。
     *
     * 预算只有一个维度：每月支出（test 内核的 budget_settings 表；
     * "提醒开关关闭"等价于删除这一行，表里没有行就是没有预算）。
     *
     * 保存后立刻踢一次提醒检查：把预算调到已经超出的水平时，用户应当马上看到提醒，
     * 而不是等下一笔账单。
     *
     * 已登录时把本地全量预算同步到服务端（全量替换）。同步是尽力而为的后台动作：
     * 本地保存已成功，上传失败只记日志，等下次保存 / 登录再传——绝不因此回滚本地保存。
     */
    fun saveMonthlyBudget(
        input: String,
        threshold: Int,
        alertEnabled: Boolean,
        onResult: (BudgetSaveResult) -> Unit,
    ) {
        val minor = MoneyFormat.parseUserInputToMinor(input)
        if (minor == null) {
            onResult(BudgetSaveResult.InvalidAmount)
            return
        }
        viewModelScope.launch {
            val result = try {
                if (alertEnabled) {
                    app.budgetStore.save(
                        BudgetSetting(
                            kind = BudgetKind.EXPENSE,
                            amountCents = minor,
                            period = BudgetPeriod.MONTHLY,
                            threshold = threshold,
                        )
                    )
                } else {
                    app.budgetStore.remove(BudgetKind.EXPENSE)
                }
                app.budgetNotifier.kick()
                app.budgetSync.push()
                BudgetSaveResult.Success
            } catch (error: Exception) {
                BudgetSaveResult.Failed(error.javaClass.simpleName)
            }
            onResult(result)
        }
    }

    /** 保存深色模式偏好；写入失败时回调 false，由界面如实提示，不假装已生效。 */
    fun setThemeMode(mode: ThemeMode, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = runCatching { app.themePreferences.setThemeMode(mode) }.isSuccess
            onResult(ok)
        }
    }

    private fun currentBounds() =
        DateRanges.bounds(LedgerFilter.Quick(QuickRange.THIS_MONTH), System.currentTimeMillis(), zone)

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L

        /** 「我的」页回到前台时的刷新节流。 */
        const val REFRESH_MIN_INTERVAL_MS = 60_000L
    }
}