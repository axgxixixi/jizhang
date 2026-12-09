package com.jianji.app.data.budget

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 预算提醒纯规则测试（周期边界 / 周期标识 / 达标判定 / 文案）。
 *
 * 检查编排（拉服务端汇总、发系统通知、去重落库）依赖 Android 组件与网络，
 * 以真机验证为准；这里覆盖 SQL / 通知之外的最后一层——判定与文案的
 * 边界精度（恰好达标、跨周期重置、超支措辞）。
 */
class BudgetRulesTest {

    private val zone = TimeZone.getTimeZone("Asia/Shanghai")

    /** 指定时刻的毫秒（默认当日 12 点，避开边界歧义）。 */
    private fun ms(year: Int, month: Int, day: Int, hour: Int = 12): Long =
        Calendar.getInstance(zone).apply {
            clear()
            set(year, month - 1, day, hour, 0, 0)
        }.timeInMillis

    private fun cal(at: Long) = Calendar.getInstance(zone).apply { timeInMillis = at }

    // ---------------- 周期边界 ----------------

    @Test
    fun `月周期边界为月初到次月初`() {
        val b = BudgetRules.bounds(BudgetPeriod.MONTHLY, ms(2026, 10, 10), zone)
        assertEquals(ms(2026, 10, 1, 0), b.startMs)
        assertEquals(ms(2026, 11, 1, 0), b.endMs)
    }

    @Test
    fun `周周期边界从周一开始跨 7 天`() {
        val b = BudgetRules.bounds(BudgetPeriod.WEEKLY, ms(2026, 10, 10), zone)
        val start = cal(b.startMs!!)
        assertEquals(Calendar.MONDAY, start.get(Calendar.DAY_OF_WEEK))
        assertEquals(0, start.get(Calendar.HOUR_OF_DAY))
        assertEquals(7 * 86_400_000L, b.endMs!! - b.startMs!!)
    }

    @Test
    fun `日与年周期边界`() {
        val d = BudgetRules.bounds(BudgetPeriod.DAILY, ms(2026, 10, 10), zone)
        assertEquals(ms(2026, 10, 10, 0), d.startMs)
        assertEquals(ms(2026, 10, 11, 0), d.endMs)

        val y = BudgetRules.bounds(BudgetPeriod.YEARLY, ms(2026, 10, 10), zone)
        assertEquals(ms(2026, 1, 1, 0), y.startMs)
        assertEquals(ms(2027, 1, 1, 0), y.endMs)
    }

    // ---------------- 周期标识 ----------------

    @Test
    fun `同一周期内 key 相同 跨周期必不同`() {
        val k1 = BudgetRules.periodKey(BudgetPeriod.MONTHLY, ms(2026, 10, 1), zone)
        val k2 = BudgetRules.periodKey(BudgetPeriod.MONTHLY, ms(2026, 10, 28), zone)
        assertEquals(k1, k2)

        val k3 = BudgetRules.periodKey(BudgetPeriod.MONTHLY, ms(2026, 11, 1), zone)
        assertNotEquals(k1, k3)

        // 周六 / 周日同属本周（周一起始）
        val w1 = BudgetRules.periodKey(BudgetPeriod.WEEKLY, ms(2026, 10, 10), zone)
        val w2 = BudgetRules.periodKey(BudgetPeriod.WEEKLY, ms(2026, 10, 11), zone)
        assertEquals(w1, w2)

        // 下周一换 key
        val w3 = BudgetRules.periodKey(BudgetPeriod.WEEKLY, ms(2026, 10, 12), zone)
        assertNotEquals(w1, w3)
    }

    // ---------------- 达标判定 ----------------

    @Test
    fun `达标判定精确到分`() {
        // 预算 ¥3,000 的 90% = ¥2,700：恰好达标
        assertTrue(BudgetRules.reached(270_000, 300_000, 90))
        assertFalse(BudgetRules.reached(269_999, 300_000, 90))

        // 100% 阈值：恰好花完
        assertTrue(BudgetRules.reached(300_000, 300_000, 100))
        assertFalse(BudgetRules.reached(299_999, 300_000, 100))

        // 预算为 0 不提醒（防御）
        assertFalse(BudgetRules.reached(100, 0, 90))
    }

    @Test
    fun `shouldAlert 达标且本周期未提醒过`() {
        val setting = BudgetSetting(
            kind = BudgetKind.EXPENSE,
            amountCents = 300_000,
            period = BudgetPeriod.MONTHLY,
            threshold = 90,
        )
        // 达标、从未提醒 → 提醒
        assertTrue(BudgetRules.shouldAlert(setting, 270_000, "oct"))
        // 未达标 → 不提醒
        assertFalse(BudgetRules.shouldAlert(setting, 269_999, "oct"))
        // 本周期已提醒 → 不重复
        assertFalse(BudgetRules.shouldAlert(setting.copy(lastNotifiedKey = "oct"), 500_000, "oct"))
        // 新周期 → 重新提醒
        assertTrue(BudgetRules.shouldAlert(setting.copy(lastNotifiedKey = "sep"), 270_000, "oct"))
    }

    // ---------------- 文案 ----------------

    @Test
    fun `通知文案 常规与超支`() {
        // 未超支：显示"提醒线"金额（预算 × 阈值%），而不是实际累计
        assertEquals(
            "今日支出已达 ¥90",
            BudgetRules.alertBody(BudgetKind.EXPENSE, BudgetPeriod.DAILY, 9_500, 10_000, 90),
        )
        // 实际 2,850、提醒线 2,700：正文报的仍是提醒线
        assertEquals(
            "本月支出已达 ¥2,700",
            BudgetRules.alertBody(BudgetKind.EXPENSE, BudgetPeriod.MONTHLY, 285_000, 300_000, 90),
        )
        assertEquals(
            "本月支出 ¥3,200，已超出预算 ¥3,000",
            BudgetRules.alertBody(BudgetKind.EXPENSE, BudgetPeriod.MONTHLY, 320_000, 300_000, 90),
        )
        assertEquals(
            "本月收入已达 ¥7,200",
            BudgetRules.alertBody(BudgetKind.INCOME, BudgetPeriod.MONTHLY, 720_000, 800_000, 90),
        )
        assertEquals("支出提醒", BudgetRules.alertTitle(BudgetKind.EXPENSE))
        assertEquals("收入提醒", BudgetRules.alertTitle(BudgetKind.INCOME))
    }

    @Test
    fun `弹窗预览与菜单摘要文案`() {
        assertEquals(
            "本月支出达到 ¥2,700 时，通过通知提醒你",
            BudgetRules.previewText(BudgetKind.EXPENSE, BudgetPeriod.MONTHLY, 300_000, 90),
        )
        assertEquals("未设置", BudgetRules.summaryText(emptyList()))

        val expense = BudgetSetting(BudgetKind.EXPENSE, 300_000, BudgetPeriod.MONTHLY, 90)
        assertEquals("每月支出 ¥3,000", BudgetRules.summaryText(listOf(expense)))

        val income = BudgetSetting(BudgetKind.INCOME, 800_000, BudgetPeriod.WEEKLY, 90)
        assertEquals("2 项提醒", BudgetRules.summaryText(listOf(expense, income)))
    }

    @Test
    fun `金额文案整元去掉零头`() {
        assertEquals("¥3,000", BudgetRules.amountText(300_000))
        assertEquals("¥3,000.50", BudgetRules.amountText(300_050))
    }
}