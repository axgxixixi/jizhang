package com.jianji.app.data.ledger

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** 列表行：日期分组头或记录（首页与账单页共用）。 */
sealed interface LedgerListRow {
    val key: String

    /**
     * key 使用该日 00:00 的时间戳而不是显示文案：
     * 显示文案（如「10月15日」）不含年份，跨年列表里可能重复，会导致 LazyColumn key 冲突。
     */
    data class DayHeader(
        val dayMs: Long,
        val label: String,
        /** 当日支出合计（分）；分组头右侧的「支出 ¥86.20」。 */
        val expenseCents: Long,
    ) : LedgerListRow {
        override val key: String get() = "day-$dayMs"
    }

    /** clientKey 全局唯一（服务端与本地待上传共用），天然适合作稳定 key。 */
    data class Bill(val entry: LedgerEntry) : LedgerListRow {
        override val key: String get() = "ledger-${entry.clientKey}"
    }
}

/**
 * 记录 → 列表行（日期分组 + 行），纯函数可 JVM 单测。
 *
 * 分页追加时同一天的条目会落在两个批次里——按自然日分组后日期头天然合并
 * （同一 dayMs 只会出现一个头），不需要跨批次的合并逻辑。
 * 「今天/昨天」标签在每次展开时重算，跨午夜后重新渲染即可刷新。
 */
object DayGrouping {

    private val weekNames = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")

    /** 日期分组标签：`今天 · 10月17日` / `昨天 · 10月16日` / `10月13日 · 周一`。 */
    fun dayLabel(dayMs: Long, nowMs: Long, zone: TimeZone): String {
        val dayStart = DateRanges.startOfDay(dayMs, zone)
        val todayStart = DateRanges.startOfDay(nowMs, zone)
        // 星期不用 SimpleDateFormat("EEEE")：部分 ROM 的 Locale 数据会输出英文
        val dateText = SimpleDateFormat("M月d日", Locale.CHINA).apply { timeZone = zone }
            .format(Date(dayStart))
        return when (dayStart) {
            todayStart -> "今天 · $dateText"
            DateRanges.plusDays(todayStart, -1, zone) -> "昨天 · $dateText"
            else -> {
                val week = weekNames[
                    Calendar.getInstance(zone).apply { timeInMillis = dayStart }
                        .get(Calendar.DAY_OF_WEEK) - 1
                ]
                "$dateText · $week"
            }
        }
    }

    /**
     * 展开成「日期头 + 记录」的行列表。
     *
     * [entries] 必须已按时间倒序排好（调用方保证，见 BillPaging/LedgerMerge 的全序）——
     * 同一自然日的条目因此必然连续。当日小计只累计支出（收入不冲抵），
     * 与分组头「支出 ¥xx」的语义一致。
     */
    fun rows(entries: List<LedgerEntry>, nowMs: Long, zone: TimeZone): List<LedgerListRow> {
        val out = ArrayList<LedgerListRow>(entries.size + 8)
        var index = 0
        while (index < entries.size) {
            // 相邻分桶：每组只算两次 Calendar（本日 0 点 / 次日 0 点），组内每条
            // 只做两次 long 比较——旧写法对每条 entry 都 new 一个 Calendar
            val dayStart = DateRanges.startOfDay(entries[index].occurredAt, zone)
            val dayEnd = nextDayStart(dayStart, zone)
            var end = index
            var expenseCents = 0L
            while (end < entries.size) {
                val t = entries[end].occurredAt
                // 两侧边界都判：上界 = 是否还在本日；下界保证乱序输入不被跨日误并
                // （旧实现按「相邻且 startOfDay 相等」分组，乱序时不合并——逐字保持）
                if (t < dayStart || t >= dayEnd) break
                if (!entries[end].isIncome) expenseCents += entries[end].amountCents
                end++
            }
            out += LedgerListRow.DayHeader(dayStart, dayLabel(dayStart, nowMs, zone), expenseCents)
            for (i in index until end) out += LedgerListRow.Bill(entries[i])
            index = end
        }
        return out
    }

    /**
     * 某个自然日的结束边界（下一个 0 点）。
     *
     * 外层再包一次 startOfDay：在「0 点恰好不存在」的时区（DST 在午夜切换），
     * plusDays 会得到次日 01:00，直接当上界会把次日 00:00~01:00 误并进本日。
     */
    private fun nextDayStart(dayStart: Long, zone: TimeZone): Long =
        DateRanges.startOfDay(DateRanges.plusDays(dayStart, 1, zone), zone)
}