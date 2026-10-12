package app.axg.test.data.ledger

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-10-09 是周五（与设计稿「10月9日 星期五」一致），作为固定基准时间。
 */
class DateRangesTest {

    private val zone: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")

    /** 构造本地时间（月为 1..12）。 */
    private fun at(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0): Long =
        Calendar.getInstance(zone).apply {
            clear()
            set(year, month - 1, day, hour, minute, 0)
        }.timeInMillis

    private fun bounds(range: QuickRange, now: Long): Bounds =
        DateRanges.bounds(LedgerFilter.Quick(range), now, zone)

    @Test
    fun `今天 - 当日 0 点到次日 0 点（end 排他）`() {
        val b = bounds(QuickRange.TODAY, at(2026, 10, 9, 15, 30))
        assertEquals(at(2026, 10, 9), b.startMs)
        assertEquals(at(2026, 10, 10), b.endMs)
    }

    @Test
    fun `本周 - 周一到下周一`() {
        val b = bounds(QuickRange.THIS_WEEK, at(2026, 10, 9, 15, 30))
        assertEquals(at(2026, 10, 5), b.startMs)
        assertEquals(at(2026, 10, 12), b.endMs)
    }

    @Test
    fun `周日属于上一周（周一为周首）`() {
        // 2026-10-11 是周日
        val b = bounds(QuickRange.THIS_WEEK, at(2026, 10, 11, 9, 0))
        assertEquals(at(2026, 10, 5), b.startMs)
        assertEquals(at(2026, 10, 12), b.endMs)
    }

    @Test
    fun `本月与上月`() {
        val now = at(2026, 10, 9, 15, 30)

        val m = bounds(QuickRange.THIS_MONTH, now)
        assertEquals(at(2026, 10, 1), m.startMs)
        assertEquals(at(2026, 11, 1), m.endMs)

        val lm = bounds(QuickRange.LAST_MONTH, now)
        assertEquals(at(2026, 9, 1), lm.startMs)
        assertEquals(at(2026, 10, 1), lm.endMs)
    }

    @Test
    fun `上月跨年`() {
        val lm = bounds(QuickRange.LAST_MONTH, at(2026, 1, 15, 10, 0))
        assertEquals(at(2025, 12, 1), lm.startMs)
        assertEquals(at(2026, 1, 1), lm.endMs)
    }

    @Test
    fun `上月覆盖闰年二月`() {
        // 2024 是闰年；2024-03 的上月是完整的 2024-02（29 天）
        val lm = bounds(QuickRange.LAST_MONTH, at(2024, 3, 15, 10, 0))
        assertEquals(at(2024, 2, 1), lm.startMs)
        assertEquals(at(2024, 3, 1), lm.endMs)
    }

    @Test
    fun `近30天含今天共 30 个自然日`() {
        val b = bounds(QuickRange.LAST_30D, at(2026, 10, 9, 15, 30))
        assertEquals(at(2026, 9, 10), b.startMs)
        assertEquals(at(2026, 10, 10), b.endMs)
    }

    @Test
    fun `今年从 1 月 1 日起`() {
        val y = bounds(QuickRange.THIS_YEAR, at(2026, 10, 9, 15, 30))
        assertEquals(at(2026, 1, 1), y.startMs)
        assertEquals(at(2027, 1, 1), y.endMs)
    }

    @Test
    fun `自定义区间含首含尾（end 转次日 0 点）`() {
        val c = DateRanges.bounds(
            LedgerFilter.Custom(at(2026, 10, 3), at(2026, 10, 5)),
            nowMs = 0L,
            zone = zone,
        )
        assertEquals(at(2026, 10, 3), c.startMs)
        assertEquals(at(2026, 10, 6), c.endMs)
    }

    @Test
    fun `自定义区间顺序颠倒也能取正`() {
        val c = DateRanges.bounds(
            LedgerFilter.Custom(at(2026, 10, 5), at(2026, 10, 3)),
            nowMs = 0L,
            zone = zone,
        )
        assertEquals(at(2026, 10, 3), c.startMs)
        assertEquals(at(2026, 10, 6), c.endMs)
    }

    @Test
    fun `顶栏文字随筛选变化`() {
        val now = at(2026, 10, 9, 15, 30)
        assertEquals("2026年10月", DateRanges.headerText(LedgerFilter.Default, now, zone))
        assertEquals("今天", DateRanges.headerText(LedgerFilter.Quick(QuickRange.TODAY), now, zone))
        assertEquals("2026年9月", DateRanges.headerText(LedgerFilter.Quick(QuickRange.LAST_MONTH), now, zone))
        assertEquals("2026年", DateRanges.headerText(LedgerFilter.Quick(QuickRange.THIS_YEAR), now, zone))
    }

    @Test
    fun `筛选激活态只在偏离缺省时`() {
        assertFalse(DateRanges.isActive(LedgerFilter.Default))
        assertTrue(DateRanges.isActive(LedgerFilter.Quick(QuickRange.TODAY)))
        assertTrue(DateRanges.isActive(LedgerFilter.Custom(1L, 2L)))
    }
}