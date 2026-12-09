package com.jianji.app.data.budget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** [BudgetRules.progress] 的预算进度测试（首页 hero 卡与「我的」页预算卡共用）。 */
class BudgetProgressTest {

    @Test
    fun `未设置预算回落到 None`() {
        assertEquals(BudgetRules.BudgetProgress.None, BudgetRules.progress(10_000, null))
        assertEquals(BudgetRules.BudgetProgress.None, BudgetRules.progress(10_000, 0))
        assertEquals(BudgetRules.BudgetProgress.None, BudgetRules.progress(10_000, -5))
    }

    @Test
    fun `百分比与剩余额度`() {
        // 预算 2000 元 = 200_000 分；已用 232.94 元 = 23_294 分 → 11%
        val p = BudgetRules.progress(expenseCents = 23_294, budgetCents = 200_000)
        assertEquals(11, p.percent)
        assertEquals(176_706L, p.remainingCents)
        assertFalse(p.exceeded)
    }

    @Test
    fun `超支时剩余为负且比例封顶`() {
        val p = BudgetRules.progress(expenseCents = 300_000, budgetCents = 200_000)
        assertEquals(150, p.percent)
        assertEquals(-100_000L, p.remainingCents)
        assertTrue(p.exceeded)
        assertEquals(1f, p.ratio)
    }

    @Test
    fun `恰好用完不算超支`() {
        val p = BudgetRules.progress(expenseCents = 200_000, budgetCents = 200_000)
        assertEquals(100, p.percent)
        assertEquals(0L, p.remainingCents)
        assertFalse(p.exceeded)
        assertEquals(1f, p.ratio)
    }

    @Test
    fun `百分比取整向下且封顶 999`() {
        // 1/3 → 33%
        assertEquals(33, BudgetRules.progress(100, 300).percent)
        // 极端超支也不越界
        assertEquals(999, BudgetRules.progress(Long.MAX_VALUE / 1000, 1).percent)
    }
}