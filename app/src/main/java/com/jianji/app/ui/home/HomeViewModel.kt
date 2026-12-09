package com.jianji.app.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jianji.app.JianjiApplication
import com.jianji.app.data.MonthSummary
import com.jianji.app.data.budget.BudgetKind
import com.jianji.app.data.budget.BudgetRules
import com.jianji.app.data.ledger.BillCategory
import com.jianji.app.data.ledger.BillQuery
import com.jianji.app.data.ledger.DateRanges
import com.jianji.app.data.ledger.LedgerEntry
import com.jianji.app.data.ledger.LedgerFilter
import com.jianji.app.data.ledger.LedgerView
import com.jianji.app.data.ledger.QuickRange
import com.jianji.app.network.toApiError
import com.jianji.app.util.TimeUtils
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

/**
 * 首页 ViewModel（原「记账页」的后继）。
 *
 * 页面数据 = 服务端缓存 ∪ 待上传队列 × 本月，由
 * [com.jianji.app.data.TransactionsRepository.buildView] 合并后经 Flow 自动推送——
 * 通知入队、上传成功、云端刷新都会自动反映到界面。
 *
 * 通知访问权限与监听服务连接状态由「我的」页展示，本页不重复维护。
 */
class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as JianjiApplication
    private val repository = app.ledgerRepository
    private val zone: TimeZone = TimeZone.getDefault()

    /** 首页右上角的日期标签（「2026年10月18日」）。 */
    private val _dateLabel = MutableStateFlow(TimeUtils.formatDateLabel(System.currentTimeMillis()))

    /**
     * 右上角日期标签（完整年月日）。
     *
     * 做成 StateFlow 而不是构造期快照：ViewModel 由 Activity 持有、进程活着就不会
     * 重建，固定值会在跨天后停留在旧日期；由 [refreshOnResume] 随回到前台重算。
     */
    val dateLabel: StateFlow<String> = _dateLabel.asStateFlow()

    /** 本月合并视图：按日分组的 sections + 收支合计（分） */
    val view: StateFlow<LedgerView> = combine(
        repository.cacheFlow,
        repository.queueFlow,
    ) { cache, queue ->
        // bounds 在合并处实时重算：跨月后自然跟随，不需要重建 ViewModel
        repository.buildView(cache, queue, currentBounds(), zone)
    }
        // combine 的 transform 在"收集协程的上下文"里执行（不是独立调度边界）：
        // 必须给 combine 结果整体加 flowOn，重算（排序 / 分组 / 逐条 Calendar）
        // 才真正在 Default 上跑——只给上游各自 flowOn 是没用的
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), LedgerView.Empty)

    /** 本月支出 / 收入 / 结余（分），从合并视图派生；hero 卡用 */
    val monthSummary: StateFlow<MonthSummary> = view
        .map { MonthSummary(expenseMinor = it.expenseCents, incomeMinor = it.incomeCents) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), MonthSummary())

    /**
     * 「最近记录」：最近 7 个自然日内的最新 [RECENT_COUNT] 条（UI 再套日期分组头与小计）。
     *
     * 直接走镜像 SQL ∪ 待上传队列（与账单页同一条路径），**不经过「本月视图」
     * 的 meta 范围 / 登录归属校验**——未登录、跨月、刷新失败或服务端暂时拉不到
     * 数据时，本地已落库的记录照常显示，不会出现"刷新后最近记录消失"。
     */
    val recent: StateFlow<List<LedgerEntry>> = combine(
        repository.cacheFlow,
        repository.queueFlow,
    ) { _, _ ->
        // 首页只取前 RECENT_COUNT 条，不需要 total（省一次 COUNT + 队列全量扫描）
        repository.billPage(recentQuery(), null, RECENT_COUNT, withTotal = false).entries
    }
        // 同上：查询编排 + 内存归并整体放 Default
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    /** 本月预算进度（未设置预算时为 [BudgetRules.BudgetProgress.None]）。 */
    val budget: StateFlow<BudgetRules.BudgetProgress> = combine(
        view,
        app.budgetStore.flow,
    ) { ledgerView, budgets ->
        BudgetRules.progress(
            expenseCents = ledgerView.expenseCents,
            budgetCents = budgets[BudgetKind.EXPENSE]?.amountCents,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        BudgetRules.BudgetProgress.None,
    )

    init {
        // 有数据落到服务端（上传成功）→ 刷新，把「待上传」行换成本地缓存的服务端版本。
        // 这里刻意不节流：队列副本已删、服务端版本要靠这次刷新才落进镜像，
        // 节流会让这一行短暂消失。
        viewModelScope.launch {
            repository.uploaded.collect { refresh() }
        }
        // 冷启动的首刷走节流版：与紧随其后的 ON_RESUME 合并成一次请求
        refreshOnResume()
    }

    /**
     * 拉取本月区间数据 + 汇总到本地缓存。
     *
     * 由进入页面 / 回到前台（界面 ON_RESUME）以及上传成功事件触发；
     * 失败静默——缓存与队列里的数据继续显示，绝不清空已有内容。
     */
    fun refresh() {
        viewModelScope.launch {
            runCatching { repository.refresh(currentBounds()) }
        }
    }

    private var lastRefreshAtMs = 0L

    /**
     * 进入页面 / 回到前台：10 秒节流补一次服务端刷新（与 MeViewModel 同思路）。
     *
     * 冷启动时 init 与 ON_RESUME 只隔几毫秒、快速切 Tab 也会连着触发——
     * 没必要每个都发一次 list+summary（每次都是两个网络请求 + 一轮缓存写入
     * 与重算）。上传成功与删除后的刷新不经过这里，不受节流影响。
     */
    fun refreshOnResume() {
        // 日期标签是纯本地计算，不受下面的网络刷新节流影响：跨天后回到前台
        // 必须显示当天日期（页面数据本就会跟随跨月，标签不能落后）
        _dateLabel.value = TimeUtils.formatDateLabel(System.currentTimeMillis())
        val now = System.currentTimeMillis()
        if (now - lastRefreshAtMs < REFRESH_MIN_INTERVAL_MS) return
        lastRefreshAtMs = now
        refresh()
    }

    /**
     * 删除一条记录（列表里滑开删除按钮后触发）。
     *
     * - 待上传的条目：本地出队即删，不需要网络；
     * - 已同步的条目：调服务端删除，成功才消失（仓储层会同步清本地镜像）。
     *
     * 失败时回调**具体原因**（如"云同步已关闭"或网络错误），由界面把这一行
     * 滑回原位并如实提示，不会留下「划走了但其实没删掉」的状态。
     */
    fun deleteEntry(entry: LedgerEntry, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            val failure = runCatching {
                repository.delete(entry)
                // 服务端删除后本地缓存还留着旧行，刷一次对齐
                if (!entry.pendingUpload) refresh()
                null
            }.getOrElse { it.toApiError().display }
            onResult(failure)
        }
    }

    /**
     * 把一条记录的分类改成 [category]（列表里点击该行后选择）。
     *
     * 待确认的是补一个分类，已有分类的是改掉它——两条路径都同时写队列与本地镜像
     * （见 [com.jianji.app.data.TransactionsRepository.updateCategory]）。
     * 落库后队列 / 缓存的 Flow 会自然推送新分类，列表即时更新；
     * 失败时回调**具体原因**，由界面提示，不会留下"看起来改了、其实没存"的状态。
     */
    fun updateCategory(entry: LedgerEntry, category: BillCategory, onFailed: (String) -> Unit) {
        viewModelScope.launch {
            runCatching { repository.updateCategory(entry, category) }
                .onFailure { onFailed(it.toApiError().display) }
        }
    }

    private fun currentBounds() =
        DateRanges.bounds(LedgerFilter.Quick(QuickRange.THIS_MONTH), System.currentTimeMillis(), zone)

    /** 「最近记录」的查询：最近 7 天（含今天），不限类别与方向。 */
    private fun recentQuery(): BillQuery = BillQuery(
        bounds = DateRanges.bounds(
            LedgerFilter.Quick(QuickRange.LAST_7D),
            System.currentTimeMillis(),
            zone,
        ),
        categories = emptySet(),
        direction = null,
    )

    private companion object {
        /** 「最近记录」条数：最近 7 天内最多展示这么多条。 */
        const val RECENT_COUNT = 10

        /** 「回到前台补一次刷新」的节流窗口（吸收冷启动 init + ON_RESUME 的重复）。 */
        const val REFRESH_MIN_INTERVAL_MS = 10_000L

        /** Flow 在界面不可见时保留订阅的时长，避免短暂切后台后重复查询 */
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}