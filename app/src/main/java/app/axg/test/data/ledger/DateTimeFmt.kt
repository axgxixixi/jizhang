package app.axg.test.data.ledger

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 中文日期格式化。
 *
 * 刻意不用 `java.time`——minSdk 24 且没开 core library desugaring，
 * `java.time.*` 在 API 24/25 上会直接 `NoClassDefFoundError`。
 *
 * 星期几不用 `SimpleDateFormat("EEEE")`（不同 ROM 的 Locale 数据可能出英文），
 * 用 [Calendar.DAY_OF_WEEK] 手动映射。
 */
object DateTimeFmt {

    private val weekNames = arrayOf("日", "一", "二", "三", "四", "五", "六")

    /** "10月9日 星期五"（列表日期分组标签）。 */
    fun dayLabel(ms: Long, zone: TimeZone): String {
        val day = fmt("M月d日", zone).format(Date(ms))
        val week = weekNames[calendar(ms, zone).get(Calendar.DAY_OF_WEEK) - 1]
        return "$day 星期$week"
    }

    /** "2026年10月"（顶栏月份文字）。 */
    fun month(ms: Long, zone: TimeZone): String = fmt("yyyy年M月", zone).format(Date(ms))

    /** "2026年"（今年范围）。 */
    fun year(ms: Long, zone: TimeZone): String = fmt("yyyy年", zone).format(Date(ms))

    /** "10-01"（筛选的自定义区间标签）。 */
    fun shortDay(ms: Long, zone: TimeZone): String = fmt("MM-dd", zone).format(Date(ms))

    /** "15:30"。 */
    fun time(ms: Long, zone: TimeZone): String = fmt("HH:mm", zone).format(Date(ms))

    /** "2026-10-09 15:30"（详情弹窗）。 */
    fun full(ms: Long, zone: TimeZone): String = fmt("yyyy-MM-dd HH:mm", zone).format(Date(ms))

    /** "2026-10-09"（记账弹窗的日期行）。 */
    fun date(ms: Long, zone: TimeZone): String = fmt("yyyy-MM-dd", zone).format(Date(ms))

    private fun calendar(ms: Long, zone: TimeZone): Calendar =
        Calendar.getInstance(zone).apply { timeInMillis = ms }

    // SimpleDateFormat 不是线程安全的，且持有 Calendar 状态——每次新建。
    // 调用频率是"渲染每一行"，构造开销远小于一次布局，不必优化成 ThreadLocal。
    private fun fmt(pattern: String, zone: TimeZone): SimpleDateFormat =
        SimpleDateFormat(pattern, Locale.CHINA).apply { timeZone = zone }
}