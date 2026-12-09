package com.jianji.app.data.ledger

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [DayGrouping] 的日期分组测试。
 * 固定基准 2026-10-17（周六）——今天/昨天/星期的判定都以它为准。
 */
class DayGroupingTest {

    private val zone: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")

    private fun at(year: Int, month: Int, day: Int, hour: Int = 0): Long =
        Calendar.getInstance(zone).apply {
            clear()
            set(year, month - 1, day, hour, 0, 0)
        }.timeInMillis

    private val now = at(2026, 10, 17, 12)

    private fun entry(
        key: String,
        atMs: Long,
        income: Boolean = false,
        cents: Long = 100,
    ) = LedgerEntry(
        clientKey = key,
        serverId = null,
        amountCents = cents,
        isIncome = income,
        title = "t",
        source = LedgerSource.WECHAT,
        sourceApp = "",
        note = "",
        occurredAt = atMs,
        pendingUpload = false,
        origin = "notification",
        rawText = "",
    )

    @Test
    fun `今天与昨天的标签`() {
        assertEquals("今天 · 10月17日", DayGrouping.dayLabel(at(2026, 10, 17), now, zone))
        assertEquals("昨天 · 10月16日", DayGrouping.dayLabel(at(2026, 10, 16), now, zone))
    }

    @Test
    fun `更早的日期带星期`() {
        // 2026-10-13 是周二
        assertEquals("10月13日 · 周二", DayGrouping.dayLabel(at(2026, 10, 13), now, zone))
        // 2026-10-11 是周日
        assertEquals("10月11日 · 周日", DayGrouping.dayLabel(at(2026, 10, 11), now, zone))
    }

    @Test
    fun `同日条目合并成一个日期头`() {
        val rows = DayGrouping.rows(
            listOf(entry("a", at(2026, 10, 17, 9)), entry("b", at(2026, 10, 17, 20))),
            now,
            zone,
        )
        assertEquals(3, rows.size) // 1 个头 + 2 条
        assertEquals("今天 · 10月17日", (rows[0] as LedgerListRow.DayHeader).label)
        assertEquals(listOf("a", "b"), rows.drop(1).map { (it as LedgerListRow.Bill).entry.clientKey })
    }

    @Test
    fun `当日小计只累计支出`() {
        val rows = DayGrouping.rows(
            listOf(
                entry("a", at(2026, 10, 17, 9), cents = 100),
                entry("b", at(2026, 10, 17, 10), income = true, cents = 250),
                entry("c", at(2026, 10, 17, 20), cents = 300),
            ),
            now,
            zone,
        )
        val header = rows[0] as LedgerListRow.DayHeader
        assertEquals(400L, header.expenseCents)
    }

    @Test
    fun `跨多日按日分组且顺序保持`() {
        val rows = DayGrouping.rows(
            listOf(
                entry("a", at(2026, 10, 17, 9)),
                entry("b", at(2026, 10, 16, 9)),
                entry("c", at(2026, 10, 16, 20)),
            ),
            now,
            zone,
        )
        assertEquals(5, rows.size) // 2 个头 + 3 条
        assertEquals("今天 · 10月17日", (rows[0] as LedgerListRow.DayHeader).label)
        assertEquals("昨天 · 10月16日", (rows[2] as LedgerListRow.DayHeader).label)
    }

    @Test
    fun `空列表产出空行集`() {
        assertEquals(emptyList<LedgerListRow>(), DayGrouping.rows(emptyList(), now, zone))
    }

    @Test
    fun `日期头的 key 稳定且唯一`() {
        val rows = DayGrouping.rows(
            listOf(entry("a", at(2026, 10, 17, 9)), entry("b", at(2026, 10, 16, 9))),
            now,
            zone,
        )
        val keys = rows.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        assertEquals("day-${at(2026, 10, 17)}", keys.first())
    }

    // ---------------- 分桶实现的等价性与边界（性能优化后锁定行为不变） ----------------

    /**
     * 旧实现（逐条 startOfDay 比较）的参照版——等价性属性测试的期望值。
     * 新实现改成「相邻分桶」后，分组边界必须与它逐字一致。
     */
    private fun legacyRows(
        entries: List<LedgerEntry>,
        nowMs: Long,
        zone: TimeZone,
    ): List<LedgerListRow> {
        val out = ArrayList<LedgerListRow>(entries.size + 8)
        var index = 0
        while (index < entries.size) {
            val day = DateRanges.startOfDay(entries[index].occurredAt, zone)
            var end = index
            var expenseCents = 0L
            while (end < entries.size &&
                DateRanges.startOfDay(entries[end].occurredAt, zone) == day
            ) {
                if (!entries[end].isIncome) expenseCents += entries[end].amountCents
                end++
            }
            out += LedgerListRow.DayHeader(day, DayGrouping.dayLabel(day, nowMs, zone), expenseCents)
            for (i in index until end) out += LedgerListRow.Bill(entries[i])
            index = end
        }
        return out
    }

    @Test
    fun `分桶实现与逐条 startOfDay 的分组结果一致（含 DST 切换时区）`() {
        val zones = listOf(
            TimeZone.getTimeZone("Asia/Shanghai"),
            TimeZone.getTimeZone("America/New_York"),   // 11 月初 DST 结束（时钟回拨）
            TimeZone.getTimeZone("America/Santiago"),   // 9 月初 DST 开始（午夜 00:00 → 01:00 跳变）
        )
        for (z in zones) {
            // 跨约 72 天、每 37 分钟一条的降序序列：步长与自然日不整除，
            // 覆盖各种跨日形态与两个 DST 切换点（8 月底 ~ 11 月上旬）
            val startMs = at(2026, 11, 10, 12)
            val entries = (0 until 2800).map { i ->
                entry("k$i", startMs - i * 37L * 60_000L, cents = (i % 7) * 10L + 1)
            }
            val expected = legacyRows(entries, now, z)
            val actual = DayGrouping.rows(entries, now, z)

            assertEquals("[$z] 行数", expected.size, actual.size)
            expected.zip(actual).forEachIndexed { i, (e, a) ->
                when {
                    e is LedgerListRow.DayHeader && a is LedgerListRow.DayHeader -> {
                        assertEquals("[$z] 第 $i 行的日边界", e.dayMs, a.dayMs)
                        assertEquals("[$z] 第 $i 行头的文案", e.label, a.label)
                        assertEquals("[$z] 第 $i 行头的支出小计", e.expenseCents, a.expenseCents)
                    }

                    e is LedgerListRow.Bill && a is LedgerListRow.Bill ->
                        assertEquals("[$z] 第 $i 行的记录", e.entry.clientKey, a.entry.clientKey)

                    else -> throw AssertionError("[$z] 第 $i 行类型不一致：$e vs $a")
                }
            }
        }
    }

    @Test
    fun `乱序输入不跨日合并（与旧语义一致）`() {
        val rows = DayGrouping.rows(
            listOf(
                entry("a", at(2026, 10, 17, 9)),
                entry("b", at(2026, 10, 15, 9)),
                entry("c", at(2026, 10, 17, 20)),
            ),
            now,
            zone,
        )
        // 旧实现按「相邻且同日」分组：乱序的 17 日被 15 日切开 → 两个 17 日头
        val headers = rows.filterIsInstance<LedgerListRow.DayHeader>()
        assertEquals(3, headers.size)
        assertEquals(at(2026, 10, 17), headers[0].dayMs)
        assertEquals(at(2026, 10, 15), headers[1].dayMs)
        assertEquals(at(2026, 10, 17), headers[2].dayMs)
    }

    @Test
    fun `同一天最后一毫秒与次日零点分属两天`() {
        val lastMs = at(2026, 10, 17, 0) + 24L * 3600_000L - 1 // 17 日 23:59:59.999
        val rows = DayGrouping.rows(
            listOf(entry("a", lastMs), entry("b", at(2026, 10, 18, 0))),
            now,
            zone,
        )
        val headers = rows.filterIsInstance<LedgerListRow.DayHeader>()
        assertEquals(2, headers.size)
        assertEquals(at(2026, 10, 17), headers[0].dayMs)
        assertEquals(at(2026, 10, 18), headers[1].dayMs)
    }
}