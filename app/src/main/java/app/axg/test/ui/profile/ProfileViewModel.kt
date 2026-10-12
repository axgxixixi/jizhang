package app.axg.test.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.axg.test.TestApplication
import app.axg.test.data.FlushResult
import app.axg.test.data.ORPHAN_USER_ID
import app.axg.test.data.PendingItem
import app.axg.test.data.SessionState
import app.axg.test.data.budget.BudgetKind
import app.axg.test.data.budget.BudgetPeriod
import app.axg.test.data.budget.BudgetSetting
import app.axg.test.data.ledger.DateRanges
import app.axg.test.data.ledger.LedgerFilter
import app.axg.test.data.ledger.QuickRange
import app.axg.test.network.ApiError
import app.axg.test.network.requiresReauth
import java.util.TimeZone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 「我的」页 ViewModel（账号信息 / 三格统计 / 待上传数据 / 退出登录）。
 *
 * 统计数字的原则：**够得着真实数据就用真数据**。已登录 = 服务端全局统计；
 * 未登录（或统计还没拉回来）= 本地待上传队列的数字兜底，不做假占位。
 *
 * fetchMe 失败不算错误：邮箱本地会话里就有——网络问题绝不能影响
 * "看自己的信息"这种纯本地操作。
 */
class ProfileViewModel(private val app: TestApplication) : ViewModel() {

    private val repo = app.ledgerRepository
    private val sessionManager = app.sessionManager
    private val zone: TimeZone = TimeZone.getDefault()

    private val _state = MutableStateFlow(ProfileUiState())
    val state: StateFlow<ProfileUiState> = _state.asStateFlow()

    /** 上一次拉过账号信息的用户 id：登录状态变化时决定要不要重新拉。 */
    private var lastUserId: Long? = null

    init {
        // 登录状态实时跟随会话（登录 / 退出 / 被动失效都会走到这里）
        viewModelScope.launch {
            sessionManager.state.collect { sessionState ->
                val session = (sessionState as? SessionState.LoggedIn)?.session
                _state.update {
                    it.copy(
                        loggedIn = session != null,
                        email = session?.email ?: "",
                        // 登出后服务端统计不再适用，退回本地数字
                        statsLoaded = if (session != null) it.statsLoaded else false,
                        // 登录成功即复位"退出中"标志：否则退出→重新登录后，
                        // 这个残留的 true 会把下一次退出请求挡掉（点了没反应）
                        loggingOut = if (session != null) false else it.loggingOut,
                    )
                }
                if (session != null && session.userId != lastUserId) {
                    lastUserId = session.userId
                    fetchAccount()
                    fetchStats()
                }
                if (session == null) {
                    lastUserId = null
                    applyLocalStats(localItems())
                }
            }
        }

        // 待上传计数 + 本地兜底统计（未登录、或远程统计未就位时生效）
        viewModelScope.launch {
            repo.queueFlow.collect { queue ->
                val mine = queue.items.filter { it.isVisible() }
                _state.update { it.copy(pendingCount = mine.size, droppedCount = queue.dropped) }
                val current = _state.value
                if (!current.loggedIn || !current.statsLoaded) {
                    applyLocalStats(mine)
                }
            }
        }

        // 预算提醒设置：保存 / 关闭后实时反映到菜单行
        viewModelScope.launch {
            app.budgetStore.flow.collect { budgets ->
                _state.update { it.copy(budgets = budgets) }
            }
        }
    }

    /** 上一次刷新时刻：ON_RESUME 的补发事件会与 init 里的拉取叠在一起，用它去重。 */
    private var lastRefreshAt = System.currentTimeMillis()

    /** ON_RESUME 时刷新（回到前台看一眼真实数字）；60 秒内不重复。 */
    fun refreshOnResume() {
        val now = System.currentTimeMillis()
        if (now - lastRefreshAt < 60_000) return
        lastRefreshAt = now
        if (_state.value.loggedIn) {
            fetchAccount()
            fetchStats()
        }
    }

    // ---------------- 三格统计 ----------------

    private fun fetchStats() {
        viewModelScope.launch {
            try {
                val offsetMinutes = zone.getOffset(System.currentTimeMillis()) / 60_000
                val stats = repo.stats(offsetMinutes)
                // 本月笔数复用区间汇总（与记录页同一个"本月"口径）
                val month = runCatching {
                    repo.summary(DateRanges.bounds(LedgerFilter.Quick(QuickRange.THIS_MONTH), System.currentTimeMillis(), zone)).count
                }.getOrNull()
                _state.update {
                    it.copy(
                        statsLoaded = true,
                        activeDays = stats.activeDays,
                        totalCount = stats.totalCount,
                        monthCount = month ?: it.monthCount,
                    )
                }
            } catch (e: ApiError) {
                if (e.requiresReauth) return@launch // 会话已被 SessionManager 处理
                // 拉不到就继续用本地兜底数字，不打扰用户
            } catch (_: Exception) {
                // 同上
            }
        }
    }

    /** 用本地待上传队列的数字兜底三格（未登录 / 远程统计未就位时）。 */
    private fun applyLocalStats(items: List<PendingItem>) {
        val monthBounds = DateRanges.bounds(
            LedgerFilter.Quick(QuickRange.THIS_MONTH),
            System.currentTimeMillis(),
            zone,
        )
        val monthStart = monthBounds.startMs ?: Long.MIN_VALUE
        val monthEnd = monthBounds.endMs ?: Long.MAX_VALUE
        _state.update {
            it.copy(
                activeDays = items.map { item -> DateRanges.startOfDay(item.occurredAt, zone) }.distinct().size,
                totalCount = items.size,
                monthCount = items.count { item -> item.occurredAt in monthStart until monthEnd },
            )
        }
    }

    private suspend fun localItems(): List<PendingItem> = repo.pendingItems().filter { it.isVisible() }

    /** 与记录页一致：当前账号的 + 未归属（未登录期间记的）条目。 */
    private fun PendingItem.isVisible(): Boolean {
        val userId = repo.currentUserId()
        return userId == ORPHAN_USER_ID || (userId != null && userId == this.userId)
    }

    /**
     * 刷新账号信息。fetchMe 在会话被服务端撤销时（换设备登录、被清理）
     * 会触发被动失效处理，所以这次请求保留——顺带把邮箱刷成服务端的值。
     */
    private fun fetchAccount() {
        viewModelScope.launch {
            try {
                val me = sessionManager.fetchMe()
                _state.update { it.copy(email = me.email) }
            } catch (_: Exception) {
                // 拿不到就继续用本地会话里的邮箱，不算错误
            }
        }
    }

    // ---------------- 动作 ----------------

    /** 「立即上传」：循环冲队列直到清空或出错。 */
    fun uploadNow() {
        if (_state.value.uploading) return
        _state.update { it.copy(uploading = true, banner = null) }

        viewModelScope.launch {
            var uploaded = 0
            var discarded = 0
            try {
                while (true) {
                    val result = repo.flushPending()
                    when (result) {
                        is FlushResult.Uploaded -> {
                            uploaded += result.count
                            if (!result.hasMore) break
                        }

                        is FlushResult.Discarded -> {
                            discarded += result.count
                            // 被丢弃的批次已出队，继续冲下一批
                        }

                        FlushResult.Nothing, FlushResult.NotLoggedIn -> break
                    }
                }
                _state.update {
                    it.copy(
                        uploading = false,
                        toast = when {
                            uploaded > 0 -> "已上传 $uploaded 条"
                            discarded > 0 -> "有 $discarded 条被服务端拒绝，已移除"
                            else -> "没有待上传的记录"
                        },
                    )
                }
                // 上传成功后统计数字会变，刷新一次
                if (uploaded > 0) {
                    fetchStats()
                }
            } catch (e: ApiError) {
                if (e.requiresReauth) {
                    // 会话已被 SessionManager 处理；这里只收尾状态
                    _state.update { it.copy(uploading = false) }
                    return@launch
                }
                _state.update { it.copy(uploading = false, banner = e.display) }
            } catch (e: Exception) {
                _state.update { it.copy(uploading = false, banner = "上传失败，请稍后重试") }
            }
        }
    }

    /** 退出登录。logout 内部失败也不阻塞（本地会话一定被清）。 */
    fun logout() {
        if (_state.value.loggingOut) return
        _state.update { it.copy(loggingOut = true) }
        viewModelScope.launch {
            sessionManager.logout()
            // 不需要复位 loggingOut：状态已变 LoggedOut，界面随即切走
        }
    }

    // ---------------- 预算提醒 ----------------

    /**
     * 保存一项预算提醒。金额无效时只提示、不保存（返回 false，弹窗保持打开）。
     * 保存后立即请求评估一次当前周期——已达阈值会马上收到通知。
     */
    fun saveBudget(
        kind: BudgetKind,
        amountCents: Long,
        period: BudgetPeriod,
        threshold: Int,
    ): Boolean {
        if (amountCents <= 0) {
            showToast("请先填写预算金额")
            return false
        }
        viewModelScope.launch {
            app.budgetStore.save(
                BudgetSetting(
                    kind = kind,
                    amountCents = amountCents,
                    period = period,
                    threshold = threshold,
                )
            )
            app.budgetNotifier.kick()
            _state.update { it.copy(toast = "预算提醒已保存") }
        }
        return true
    }

    /** 关闭某项提醒（回到「未设置」）。 */
    fun removeBudget(kind: BudgetKind) {
        viewModelScope.launch {
            app.budgetStore.remove(kind)
            _state.update { it.copy(toast = "已关闭${kind.label}提醒") }
        }
    }

    /** 轻提示（「暂未开放」等一次性说明）。 */
    fun showToast(text: String) {
        _state.update { it.copy(toast = text) }
    }

    fun dismissBanner() {
        _state.update { it.copy(banner = null) }
    }

    fun consumeToast() {
        _state.update { it.copy(toast = null) }
    }

    companion object {
        fun factory(app: TestApplication): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    ProfileViewModel(app) as T
            }
    }
}