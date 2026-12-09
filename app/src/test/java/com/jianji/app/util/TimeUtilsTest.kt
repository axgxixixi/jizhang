package com.jianji.app.util

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TimeUtils] 的日期标签与时刻格式测试。
 *
 * 列表日期分组、筛选区间的日期逻辑已迁到 `data/ledger`
 * （DayGrouping / DateRanges，各有自己的测试），这里只覆盖剩余的工具函数。
 */
class TimeUtilsTest {

    @Test
    fun `完整日期标签带年月日`() {
        // 2026-10-18 12:00（本地时区，取正午避开日界；同 zone 进同 zone 出，不依赖运行环境）
        val ms = Calendar.getInstance().apply {
            clear()
            set(2026, 9, 18, 12, 0, 0)
        }.timeInMillis

        assertEquals("2026年10月18日", TimeUtils.formatDateLabel(ms))
    }

    @Test
    fun `时刻格式补零并跟随默认时区`() {
        val originalZone = TimeZone.getDefault()
        val originalLocale = Locale.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
            Locale.setDefault(Locale.CHINA)
            // 2026-10-17 09:05（本地时区）
            val ms = Calendar.getInstance().apply {
                clear()
                set(2026, 9, 17, 9, 5, 0)
            }.timeInMillis

            assertEquals("09:05", TimeUtils.formatTimeOfDay(ms))
            // 第二次调用走每线程缓存的格式器：结果必须一致
            assertEquals("09:05", TimeUtils.formatTimeOfDay(ms))
        } finally {
            TimeZone.setDefault(originalZone)
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    fun `时刻格式器缓存在其它线程同样可用`() {
        var result = ""
        val thread = Thread { result = TimeUtils.formatTimeOfDay(0L) }
        thread.start()
        thread.join()
        // 不锚定具体时刻（依赖运行环境时区），只要求格式正确且不抛异常
        assertTrue("实际输出：$result", Regex("""\d{2}:\d{2}""").matches(result))
    }
}