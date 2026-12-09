package com.jianji.app.data

/**
 * 本月收支汇总（单位：分）。
 *
 * 记录页顶部金额卡的 UI 模型；由 ViewModel 从新内核的合并视图（LedgerView）派生。
 */
data class MonthSummary(
    val expenseMinor: Long = 0L,
    val incomeMinor: Long = 0L,
) {
    /** 结余 = 收入 - 支出，可能为负。 */
    val balanceMinor: Long get() = incomeMinor - expenseMinor
}