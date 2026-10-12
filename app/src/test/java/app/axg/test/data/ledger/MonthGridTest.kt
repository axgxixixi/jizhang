package app.axg.test.data.ledger

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MonthGridTest {

    private val zone: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")

    private fun dayMs(year: Int, month: Int, day: Int): Long =
        Calendar.getInstance(zone).apply {
            clear()
            set(year, month - 1, day)
        }.timeInMillis

    @Test
    fun `恒定 42 格且首格是所在周的周一`() {
        // 2026-10-01 是周四 → 首格应为 2026-09-28（周一）
        val cells = MonthGrid.of(2026, Calendar.OCTOBER, zone)
        assertEquals(42, cells.size)
        assertEquals(dayMs(2026, 9, 28), cells[0].dayMs)
        assertFalse(cells[0].isCurrentMonth)
        assertEquals(28, cells[0].day)
    }

    @Test
    fun `当月 1 号位置正确`() {
        val cells = MonthGrid.of(2026, Calendar.OCTOBER, zone)
        assertEquals(dayMs(2026, 10, 1), cells[3].dayMs) // 周四 = 第 4 列（0 基）
        assertTrue(cells[3].isCurrentMonth)
    }

    @Test
    fun `二月首日为周日时第一行含上月补位`() {
        // 2026-02-01 是周日；周一为一周之始 → 首格是 2026-01-26
        val cells = MonthGrid.of(2026, Calendar.FEBRUARY, zone)
        assertEquals(dayMs(2026, 1, 26), cells[0].dayMs)
        assertEquals(dayMs(2026, 2, 1), cells[6].dayMs)
        assertTrue(cells[6].isCurrentMonth)
        // 2026 非闰年，2 月 28 天；最后格是 3 月补位
        assertEquals(dayMs(2026, 3, 8), cells[41].dayMs)
        assertFalse(cells[41].isCurrentMonth)
    }

    @Test
    fun `跨年月份正确（一月的补位落在上一年十二月）`() {
        // 2026-01-01 是周四 → 首格 2025-12-29
        val cells = MonthGrid.of(2026, Calendar.JANUARY, zone)
        assertEquals(dayMs(2025, 12, 29), cells[0].dayMs)
        assertFalse(cells[0].isCurrentMonth)
    }

    @Test
    fun `闰年二月 29 天被包含`() {
        val cells = MonthGrid.of(2024, Calendar.FEBRUARY, zone)
        assertTrue(cells.any { it.isCurrentMonth && it.day == 29 })
    }
}