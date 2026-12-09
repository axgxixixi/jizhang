package com.jianji.app.data.ledger

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 中文短日期格式化（目前只有筛选面板用）。
 *
 * 刻意不用 `java.time`——minSdk 24 且没开 core library desugaring，
 * `java.time.*` 在 API 24/25 上会直接 `NoClassDefFoundError`。
 */
object DateTimeFmt {

    /** "10-01"（筛选的自定义区间标签）。 */
    fun shortDay(ms: Long, zone: TimeZone): String = fmt("MM-dd", zone).format(Date(ms))

    // SimpleDateFormat 不是线程安全的，且持有 Calendar 状态——每次新建。
    private fun fmt(pattern: String, zone: TimeZone): SimpleDateFormat =
        SimpleDateFormat(pattern, Locale.CHINA).apply { timeZone = zone }
}