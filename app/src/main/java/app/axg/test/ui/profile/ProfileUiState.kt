package app.axg.test.ui.profile

import app.axg.test.data.budget.BudgetKind
import app.axg.test.data.budget.BudgetSetting

/**
 * 「我的」页状态。
 *
 * 通知授权状态不在其中——那是系统态，由 [ProfileScreen] 在 ON_RESUME 时
 * 直接查询，放进 ViewModel 反而多一层同步。
 */
data class ProfileUiState(
    /** 当前是否处于登录态（未登录时记录只存本地） */
    val loggedIn: Boolean = false,
    /** 本地会话里的邮箱，登录后立即可用 */
    val email: String = "",
    /** 当前账号待上传条数 */
    val pendingCount: Int = 0,
    /** 因超限被丢弃的条数（只增不减） */
    val droppedCount: Int = 0,
    val uploading: Boolean = false,
    val loggingOut: Boolean = false,
    val banner: String? = null,
    val toast: String? = null,

    // ---------------- 三格统计 ----------------
    /** 服务端统计是否已就位（false 时三格显示本地队列的数字兜底） */
    val statsLoaded: Boolean = false,
    /** 记账天数：有记录的自然日数 */
    val activeDays: Int = 0,
    /** 总记录数 */
    val totalCount: Int = 0,
    /** 本月笔数 */
    val monthCount: Int = 0,

    // ---------------- 预算提醒 ----------------
    /** 已保存的提醒配置（kind 为键；缺失 = 该项未设置）。行存在即"已启用"。 */
    val budgets: Map<BudgetKind, BudgetSetting> = emptyMap(),
)