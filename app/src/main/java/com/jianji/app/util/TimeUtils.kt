package com.jianji.app.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * 时间工具（日期标签与时刻显示）。
 *
 * 项目 minSdk 为 24，`java.time` 需要 API 26 + core library desugaring，
 * 因此这里统一使用 [Calendar] / [SimpleDateFormat] 完成本机时区的日期计算，
 * 保证在全部支持的设备上行为一致。
 *
 * 列表的日期分组、筛选区间等更重的日期逻辑在 `data/ledger` 的
 * DateRanges / DayGrouping / DateTimeFmt 里（同样不用 java.time）。
 */
object TimeUtils {

    /**
     * 每线程一份的 "HH:mm" 格式器缓存。
     *
     * 列表每一行都要显示时刻，而 SimpleDateFormat 的**构造**（pattern 解析 +
     * 内部 Calendar 建立）比一次 format 贵一个数量级；它又不是线程安全的，
     * 所以按线程缓存。locale / 时区在运行期可能被系统改掉，变了就重建——
     * 行为与「每次新建」完全等价。
     */
    private class CachedTimeFormat(
        val locale: Locale,
        val zone: TimeZone,
        val format: SimpleDateFormat,
    )

    private fun newTimeFormat(): CachedTimeFormat {
        val locale = Locale.getDefault()
        val zone = TimeZone.getDefault()
        return CachedTimeFormat(locale, zone, SimpleDateFormat("HH:mm", locale).apply { timeZone = zone })
    }

    private val timeOfDayFormat = ThreadLocal.withInitial { newTimeFormat() }

    /** 时刻 -> "HH:mm"（24 小时制，本地时区）。 */
    fun formatTimeOfDay(millis: Long): String {
        val cached = timeOfDayFormat.get()
        if (cached.locale != Locale.getDefault() || cached.zone != TimeZone.getDefault()) {
            val fresh = newTimeFormat()
            timeOfDayFormat.set(fresh)
            return fresh.format.format(millis)
        }
        return cached.format.format(millis)
    }

    /** 时刻 -> 完整日期标签「2026年10月18日」（首页右上角，本地时区）。 */
    fun formatDateLabel(millis: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = millis }
        return "${cal.get(Calendar.YEAR)}年${cal.get(Calendar.MONTH) + 1}月" +
            "${cal.get(Calendar.DAY_OF_MONTH)}日"
    }
}