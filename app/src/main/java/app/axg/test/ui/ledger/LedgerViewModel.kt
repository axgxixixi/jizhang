package app.axg.test.ui.ledger

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.axg.test.TestApplication
import app.axg.test.data.PendingItem
import app.axg.test.data.ledger.DateRanges
import app.axg.test.data.ledger.LedgerEntry
import app.axg.test.data.ledger.LedgerFilter
import app.axg.test.data.ledger.LedgerSource
import app.axg.test.network.ApiError
import app.axg.test.network.requiresReauth
import java.util.TimeZone
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 记录页 ViewModel。
 *
 * 页面数据 = `缓存 ∪ 待上传队列 × 当前筛选`，由 [TransactionsRepository.buildView]
 * 合并后经 flow 自动推送——"入队后行立刻出现、同步成功后自动换成服务端版本"
 * 都不需要手写。网络错误只在 banner 里提示，绝不清空已有数据。
 */
class LedgerViewModel(private val app: TestApplication) : ViewModel() {

    private val repo = app.ledgerRepository
    private val zone: TimeZone = TimeZone.getDefault()

    private val _state = MutableStateFlow(LedgerUiState())
    val state: StateFlow<LedgerUiState> = _state.asStateFlow()

    private val filter = MutableStateFlow<LedgerFilter>(LedgerFilter.Default)

    /** 正在进行的刷新对应的筛选条件；null 表示没有请求在飞。 */
    private var inFlight: LedgerFilter? = null

    init {
        // 数据流：缓存 ∪ 队列 × 筛选
        viewModelScope.launch {
            combine(repo.cacheFlow, repo.queueFlow, filter) { cache, queue, f ->
                repo.buildView(cache, queue, currentBounds(f), zone)
            }.collect { view ->
                _state.update { it.copy(view = view, initialLoading = false) }
            }
        }

        // 头部文字与激活态
        viewModelScope.launch {
            filter.collect { f ->
                _state.update {
                    it.copy(
                        filter = f,
                        rangeText = DateRanges.headerText(f, System.currentTimeMillis(), zone),
                        filterActive = DateRanges.isActive(f),
                    )
                }
            }
        }

        // 有数据落到服务端（上传成功）→ 刷新，把"待上传"行换成本地缓存的服务端版本
        viewModelScope.launch {
            repo.uploaded.collect { refresh() }
        }

        refresh()
    }

    /**
     * 拉取列表 + 汇总。失败只在 banner 提示，缓存数据继续显示。
     *
     * 请求去重：同条件的重复调用（init 与首次 ON_RESUME 会叠在一起——Lifecycle
     * 向新 observer 补发当前状态）直接折叠；请求在飞时若筛选条件变了，
     * 结束后用**最新的**条件自动补刷一次，保证切筛选永远能刷到。
     */
    fun refresh() {
        if (inFlight != null) return
        startRefresh(filter.value)
    }

    private fun startRefresh(f: LedgerFilter) {
        inFlight = f
        viewModelScope.launch {
            try {
                repo.refresh(currentBounds(f))
                _state.update { it.copy(banner = null) }
            } catch (e: ApiError) {
                if (!e.requiresReauth) {
                    // requiresReauth 由 SessionManager 处理（UI 会切登录页）
                    _state.update { it.copy(banner = e.display) }
                }
            } catch (e: Exception) {
                _state.update { it.copy(banner = "加载失败，请稍后重试") }
            } finally {
                inFlight = null
                if (filter.value != f) startRefresh(filter.value)
            }
        }
    }

    fun applyFilter(f: LedgerFilter) {
        if (f == filter.value) return
        filter.value = f
        refresh()
    }

    fun resetFilter() = applyFilter(LedgerFilter.Default)

    fun dismissBanner() {
        _state.update { it.copy(banner = null) }
    }

    // ---------------- 手动记账 ----------------

    fun openManual() {
        _state.update { it.copy(manualOpen = true) }
    }

    fun closeManual() {
        _state.update { it.copy(manualOpen = false) }
    }

    /** 保存一条手动记录（金额已由弹窗校验并解析为分）。未登录也能记（本地保存）。 */
    fun saveManual(
        amountCents: Long,
        isIncome: Boolean,
        title: String,
        note: String,
        source: LedgerSource,
        sourceApp: String,
        occurredAt: Long,
    ) {
        val userId = repo.currentOwnerId()
        viewModelScope.launch {
            repo.enqueue(
                PendingItem(
                    clientKey = "manual:${UUID.randomUUID()}",
                    userId = userId,
                    amountCents = amountCents,
                    direction = if (isIncome) "income" else "expense",
                    title = title.trim().ifBlank { source.displayLabel(sourceApp) },
                    source = source.wire,
                    sourceApp = sourceApp.trim(),
                    note = note.trim(),
                    occurredAt = occurredAt,
                    origin = "manual",
                    createdAt = System.currentTimeMillis(),
                )
            )
            _state.update { it.copy(manualOpen = false, toast = "已记一笔") }
            app.pendingUploader.kick()
        }
    }

    // ---------------- 详情 / 删除 ----------------

    fun openDetail(entry: LedgerEntry) {
        _state.update { it.copy(detail = entry) }
    }

    fun closeDetail() {
        _state.update { it.copy(detail = null) }
    }

    fun deleteEntry(entry: LedgerEntry) {
        viewModelScope.launch {
            try {
                repo.delete(entry)
                _state.update { it.copy(detail = null, toast = "已删除") }
                // 服务端删除后本地缓存还留着旧行，刷一次对齐
                if (!entry.pendingUpload) refresh()
            } catch (e: ApiError) {
                if (e.requiresReauth) return@launch
                _state.update { it.copy(detail = null, banner = e.display) }
            }
        }
    }

    fun consumeToast() {
        _state.update { it.copy(toast = null) }
    }

    private fun currentBounds(f: LedgerFilter) =
        DateRanges.bounds(f, System.currentTimeMillis(), zone)

    companion object {
        fun factory(app: TestApplication): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    LedgerViewModel(app) as T
            }
    }
}