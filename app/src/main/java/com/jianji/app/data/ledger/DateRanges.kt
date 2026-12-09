package com.jianji.app.data.ledger

import java.util.Calendar
import java.util.TimeZone

/** 快捷时间范围（与设计稿筛选面板的 chips 一致）。 */
enum class QuickRange(val label: String) {
    /** 不限时间（边界两侧都是 null）。 */
    ALL("全部"),
    TODAY("今天"),
    THIS_WEEK("本周"),
    THIS_MONTH("本月"),
    LAST_MONTH("上月"),
    LAST_30D("近30天"),
    LAST_7D("近7天"),
    THIS_YEAR("今年"),
}

/** 页面（首页/账单页）的筛选条件。 */
sealed interface LedgerFilter {
    data class Quick(val range: QuickRange) : LedgerFilter

    /** 自定义区间：两个自然日的 0 点（含首含尾，内部转成 [start, end)） */
    data class Custom(val startDayMs: Long, val endDayMs: Long) : LedgerFilter
}

/** 查询边界：`[startMs, endMs)`，end **排他**。null = 该侧不限。 */
data class Bounds(val startMs: Long?, val endMs: Long?)

/**
 * 筛选范围 → 查询边界（纯函数，可 JVM 单测）。
 *
 * 全部用 [Calendar]（见 DateTimeFmt 注释：minSdk 24 没有 java.time）。
 * 边界是「次日 0 点」而不是 23:59:59.999——后者在毫秒精度下会漏记录。
 */
object DateRanges {

    /** 某时刻所在自然日的 0 点。 */
    fun startOfDay(ms: Long, zone: TimeZone): Long = Calendar.getInstance(zone).apply {
        timeInMillis = ms
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** 在 0 点基础上加减天数（Calendar 运算，跨月/闰年安全）。 */
    fun plusDays(dayMs: Long, days: Int, zone: TimeZone): Long = Calendar.getInstance(zone).apply {
        timeInMillis = dayMs
        add(Calendar.DAY_OF_MONTH, days)
    }.timeInMillis

    fun bounds(filter: LedgerFilter, nowMs: Long, zone: TimeZone): Bounds = when (filter) {
        is LedgerFilter.Quick -> quickBounds(filter.range, nowMs, zone)
        is LedgerFilter.Custom -> {
            val start = startOfDay(minOf(filter.startDayMs, filter.endDayMs), zone)
            val end = plusDays(startOfDay(maxOf(filter.startDayMs, filter.endDayMs), zone), 1, zone)
            Bounds(start, end)
        }
    }

    private fun quickBounds(range: QuickRange, nowMs: Long, zone: TimeZone): Bounds {
        val todayStart = startOfDay(nowMs, zone)
        return when (range) {
            // 不限时间：两侧 null（数据层按「无边界」查询）
            QuickRange.ALL -> Bounds(null, null)

            QuickRange.TODAY -> Bounds(todayStart, plusDays(todayStart, 1, zone))

            QuickRange.THIS_WEEK -> {
                // 周一为一周之始（中文习惯）
                val dow = Calendar.getInstance(zone).apply { timeInMillis = todayStart }
                    .get(Calendar.DAY_OF_WEEK)
                val offset = (dow + 5) % 7 // 周一 = 0，周日 = 6
                val start = plusDays(todayStart, -offset, zone)
                Bounds(start, plusDays(start, 7, zone))
            }

            QuickRange.THIS_MONTH -> monthBounds(nowMs, 0, zone)
            QuickRange.LAST_MONTH -> monthBounds(nowMs, -1, zone)

            QuickRange.LAST_30D -> Bounds(plusDays(todayStart, -29, zone), plusDays(todayStart, 1, zone))

            // 近 7 天：含今天，共 7 个自然日
            QuickRange.LAST_7D -> Bounds(plusDays(todayStart, -6, zone), plusDays(todayStart, 1, zone))

            QuickRange.THIS_YEAR -> {
                val start = Calendar.getInstance(zone).apply {
                    timeInMillis = todayStart
                    set(Calendar.MONTH, Calendar.JANUARY)
                    set(Calendar.DAY_OF_MONTH, 1)
                }.timeInMillis
                val end = Calendar.getInstance(zone).apply {
                    timeInMillis = start
                    add(Calendar.YEAR, 1)
                }.timeInMillis
                Bounds(start, end)
            }
        }
    }

    private fun monthBounds(ms: Long, deltaMonths: Int, zone: TimeZone): Bounds {
        val start = Calendar.getInstance(zone).apply {
            timeInMillis = ms
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.MONTH, deltaMonths)
        }
        val end = Calendar.getInstance(zone).apply {
            timeInMillis = start.timeInMillis
            add(Calendar.MONTH, 1)
        }
        return Bounds(start.timeInMillis, end.timeInMillis)
    }
}