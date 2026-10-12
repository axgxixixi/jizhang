package app.axg.test.ui.ledger

import app.axg.test.data.ledger.LedgerEntry
import app.axg.test.data.ledger.LedgerFilter
import app.axg.test.data.ledger.LedgerView

/**
 * 记录页状态。
 *
 * 筛选面板与日历弹窗的开合是 [LedgerTopBar] 的局部状态（见那里的注释），
 * 这里只放需要跨组件共享的部分。
 */
data class LedgerUiState(
    val filter: LedgerFilter = LedgerFilter.Default,
    /** 顶栏右侧范围文字（默认本月 →「2026年10月」） */
    val rangeText: String = "",
    /** 筛选偏离缺省时按钮显示激活态 */
    val filterActive: Boolean = false,
    val view: LedgerView = LedgerView.Empty,
    /** 首次加载：本地缓存都还没读到时的极简占位 */
    val initialLoading: Boolean = true,
    /** 错误提示条（下次成功刷新自动消失；有缓存数据时不清空列表） */
    val banner: String? = null,
    val manualOpen: Boolean = false,
    val detail: LedgerEntry? = null,
    /** 一次性轻提示（底部小条，稍后自消） */
    val toast: String? = null,
)