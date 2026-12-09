package com.jianji.app.ui.bills

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jianji.app.JianjiApplication
import com.jianji.app.data.BILL_PAGE_SIZE
import com.jianji.app.data.SessionState
import com.jianji.app.data.ledger.BillCategory
import com.jianji.app.data.ledger.BillCursor
import com.jianji.app.data.ledger.BillDirection
import com.jianji.app.data.ledger.BillQuery
import com.jianji.app.data.ledger.DateRanges
import com.jianji.app.data.ledger.LedgerEntry
import com.jianji.app.data.ledger.LedgerFilter
import com.jianji.app.data.ledger.QuickRange
import com.jianji.app.network.toApiError
import java.util.TimeZone
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** 账单页的筛选状态（时间 / 类别 / 类型三维组合）。 */
data class BillFilterState(
    /** 默认「全部」——账单页打开就是全量列表（设计稿）。 */
    val time: LedgerFilter = LedgerFilter.Quick(QuickRange.ALL),
    /** 空 = 全部类别。 */
    val categories: Set<BillCategory> = emptySet(),
    /** null = 全部类型。 */
    val direction: BillDirection? = null,
) {
    /** 生效的筛选条件数（筛选按钮上的角标）。 */
    val activeCount: Int
        get() = (if (time != LedgerFilter.Quick(QuickRange.ALL)) 1 else 0) +
            (if (categories.isNotEmpty()) 1 else 0) +
            (if (direction != null) 1 else 0)

    fun toQuery(nowMs: Long, zone: TimeZone): BillQuery = BillQuery(
        bounds = DateRanges.bounds(time, nowMs, zone),
        categories = categories,
        direction = direction,
    )
}

/** 账单页的界面状态。 */
data class BillsUiState(
    /** 已加载的条目（按全序排列、跨页累积）。 */
    val entries: List<LedgerEntry> = emptyList(),
    /** 首屏/换筛选：骨架屏。 */
    val loading: Boolean = true,
    /** 翻页中：底部转圈（列表保持可见）。 */
    val loadingMore: Boolean = false,
    /** 本地已没有更多。 */
    val endReached: Boolean = false,
    /** 本地符合筛选的总条数（footer 的「x / y 笔」）。 */
    val total: Int = 0,
) {
    /** 筛选后确实没有数据（区别于加载中）。 */
    val empty: Boolean get() = !loading && entries.isEmpty()
}

/**
 * 账单页 ViewModel：筛选状态机 + 游标分页 + 失效重载。
 *
 * 分页数据由 [com.jianji.app.data.TransactionsRepository.billPage] 提供
 * （本地镜像 SQL 分页 ∪ 待上传队列，二路归并）；首屏与筛选变化时后台补一次
 * 服务端镜像（[com.jianji.app.data.TransactionsRepository.refreshMirror]），
 * 本地为空时骨架屏保持到镜像拉完，避免"先闪空状态再出数据"。
 *
 * 失效规则：
 * - 筛选变化 → [reload]（清屏重查第一页）；
 * - 上传成功 / 队列条数变化 → [reloadKeepingDepth]（重载到当前深度，不清屏，
 *   避免用户已经下滑多页时被截回第一页导致滚动跳动）；
 * - 登录态就绪（冷启动恢复会话 / 登录成功）→ [reload]：未登录时打开的页面
 *   没有本地数据，且没有任何写入会来唤醒它，必须补一次镜像刷新；
 * - 本地镜像变化 → 纯本地重查到当前深度（见 init 里 cacheFlow 的说明）。
 */
class BillsViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as JianjiApplication
    private val repository = app.ledgerRepository
    private val zone: TimeZone = TimeZone.getDefault()

    private val _filter = MutableStateFlow(BillFilterState())

    /** 当前筛选（面板直接读写）。 */
    val filter: StateFlow<BillFilterState> = _filter.asStateFlow()

    private val _state = MutableStateFlow(BillsUiState())

    /** 当前列表状态。 */
    val state: StateFlow<BillsUiState> = _state.asStateFlow()

    /** 下一页游标；null = 已到末尾。 */
    private var cursor: BillCursor? = null

    private var loadJob: Job? = null

    init {
        reload()
        // 上传成功（"待上传"行换成服务端版本）/ 队列条数变化（新记一笔、删除出队）
        // → 重载到当前深度，列表内容更新但不跳动
        viewModelScope.launch {
            repository.uploaded.collect { reloadKeepingDepth() }
        }
        viewModelScope.launch {
            repository.queueFlow
                .map { it.items.size }
                .distinctUntilChanged()
                .drop(1)
                .collect { reloadKeepingDepth() }
        }
        // 登录态就绪（冷启动恢复会话 / 登录成功）→ 完整重载一次（含镜像刷新）。
        // 未登录时打开的页面既没有本地数据、也没有任何写入会来唤醒它——登录
        // 本身不拉账单数据，必须在这里补上，否则页面会一直停在空状态。
        // 按「是否为已登录」去重：令牌静默刷新重发的 LoggedIn 不会重复触发。
        viewModelScope.launch {
            app.sessionManager.state
                .map { it is SessionState.LoggedIn }
                .distinctUntilChanged()
                .collect { reload() }
        }
        // 本地镜像变化（首页刷新写入、上传后回填、自己的镜像刷新）→ 重查本地。
        // 场景：打开页面时镜像还没数据（重装后 / 未登录）→ 落进空状态；之后数据
        // 从别处写入，这里必须跟上，否则页面停在空状态直到被重建。
        // 只做本地查询（reloadToDepth，不发网络）：镜像刷新的写入本身也会触发
        // 本流，在这里再发网络会自我激发；加载在途时跳过——[reload] 的收尾会
        // 复查本地，兜住这段时间的写入。
        viewModelScope.launch {
            repository.cacheFlow
                .drop(1)
                .collect {
                    // 加载 / 翻页在途时不介入：[reload] 的收尾会复查本地，
                    // 兜住这段时间的写入，也不会把翻页结果覆盖回去
                    if (loadJob?.isActive == true || _state.value.loadingMore) return@collect
                    loadJob = viewModelScope.launch { reloadToDepth(_state.value.entries.size) }
                }
        }
    }

    // ---------------- 筛选 ----------------

    /**
     * 应用筛选并重查第一页——由筛选面板的「完成」触发。
     *
     * 面板内的点选只改草稿（见 [BillFilterPanel]），不走到这里；
     * 未点「完成」就关闭面板 = 改动作废。
     */
    fun applyFilter(next: BillFilterState) {
        if (next == _filter.value) return
        _filter.value = next
        reload()
    }

    // ---------------- 加载 ----------------

    /** 筛选变化：清屏重查第一页 + 后台补镜像。 */
    private fun reload() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            cursor = null
            _state.value = BillsUiState(loading = true)

            val first = repository.billPage(currentQuery(), null, BILL_PAGE_SIZE)
            cursor = first.nextCursor
            if (first.entries.isNotEmpty()) {
                _state.value = BillsUiState(
                    entries = first.entries,
                    endReached = first.nextCursor == null,
                    total = first.total,
                )
            }

            // 镜像刷新（本地为空时骨架屏保持到这里）：未登录 / 失败会立即返回，
            // 由下面的收尾复查呈现本地实况
            repository.refreshMirror(currentQuery().bounds)
            // 统一以本地最终状态收尾：镜像刷新的网络阶段可能有别处写入
            // （首页并发刷新），必须复查本地——直接置空会把已有数据判成空
            reloadToDepth(_state.value.entries.size)
        }
    }

    /** 数据变化：重载到当前已加载深度（通常是 1 页，用户没下滑时零感知）。 */
    private fun reloadKeepingDepth() {
        val depth = _state.value.entries.size
        if (depth == 0) {
            reload()
            return
        }
        loadJob?.cancel()
        loadJob = viewModelScope.launch { reloadToDepth(depth) }
    }

    /** 从第一页重查到 [depth] 条为止。 */
    private suspend fun reloadToDepth(depth: Int) {
        var c: BillCursor? = null
        val acc = ArrayList<LedgerEntry>(depth)
        var total = 0
        while (true) {
            val page = repository.billPage(currentQuery(), c, BILL_PAGE_SIZE)
            total = page.total
            if (page.entries.isEmpty()) {
                c = null
                break
            }
            acc += page.entries
            c = page.nextCursor
            if (c == null || acc.size >= depth) break
        }
        cursor = c
        _state.value = BillsUiState(
            entries = acc,
            loading = false,
            endReached = c == null,
            total = total,
        )
    }

    /** 滚动近底时追加下一页（重复调用由 loadingMore/endReached 拦住）。 */
    fun loadMore() {
        val current = _state.value
        if (current.loading || current.loadingMore || current.endReached) return
        val c = cursor ?: return
        viewModelScope.launch {
            _state.value = _state.value.copy(loadingMore = true)
            val page = runCatching { repository.billPage(currentQuery(), c, BILL_PAGE_SIZE) }
                .getOrElse { com.jianji.app.data.ledger.BillPage(emptyList(), null, current.total) }
            cursor = page.nextCursor
            _state.value = _state.value.copy(
                entries = _state.value.entries + page.entries,
                loadingMore = false,
                endReached = page.nextCursor == null,
                total = page.total,
            )
        }
    }

    // ---------------- 删除 ----------------

    /**
     * 删除一条记录（滑动删除）。失败时回调**具体原因**，界面把行滑回原位并如实提示；
     * 删除成功由队列/缓存流的变化触发重载。
     */
    fun deleteEntry(entry: LedgerEntry, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            val failure = runCatching {
                repository.delete(entry)
                null
            }.getOrElse { it.toApiError().display }
            if (failure == null) reloadKeepingDepth()
            onResult(failure)
        }
    }

    /**
     * 把一条记录的分类改成 [category]（列表里点击该行后选择）。
     *
     * 这里必须显式重载：镜像行的写入会经 cacheFlow 触发本地重查，但**队列条目
     * 改分类不改变队列条数**（init 里 queueFlow 只观察 size），不重载的话列表
     * 会一直显示旧分类。重载保留当前已下滑的深度，不改动滚动位置。
     */
    fun updateCategory(entry: LedgerEntry, category: BillCategory, onFailed: (String) -> Unit) {
        viewModelScope.launch {
            val failure = runCatching { repository.updateCategory(entry, category) }
                .exceptionOrNull()?.toApiError()?.display
            if (failure != null) {
                onFailed(failure)
            } else {
                reloadKeepingDepth()
            }
        }
    }

    private fun currentQuery(): BillQuery =
        _filter.value.toQuery(System.currentTimeMillis(), zone)
}