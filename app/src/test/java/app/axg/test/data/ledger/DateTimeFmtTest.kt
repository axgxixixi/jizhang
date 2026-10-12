package app.axg.test.data.ledger

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 中文日期格式化口径。
 *
 * 固定时区构造时间，避免在 CI/不同机器时区下飘。"年月日不补零"是本项目的
 * 显示习惯（设计稿如此），钉住它防止有人顺手改成 `MM月dd日`。
 */
class DateTimeFmtTest {

    private val zone = TimeZone.getTimeZone("Asia/Shanghai")

    private fun at(year: Int, month: Int, day: Int): Long =
        Calendar.getInstance(zone).apply {
            clear()
            set(year, month - 1, day, 12, 0)
        }.timeInMillis

    @Test
    fun `month 年月不补零`() {
        assertEquals("2026年10月", DateTimeFmt.month(at(2026, 10, 11), zone))
        assertEquals("2026年1月", DateTimeFmt.month(at(2026, 1, 5), zone))
    }
}