package app.axg.test.data.ledger

import java.util.Calendar
import java.util.TimeZone

/** 月历里的一个格子。 */
data class DayCell(
    /** 该日 0 点（本地时区） */
    val dayMs: Long,
    /** 日号 1..31 */
    val day: Int,
    /** 是否属于当前展示月（否则是上/下月的补位） */
    val isCurrentMonth: Boolean,
)

/**
 * 42 格月历（6 行 × 7 列，**周一**为第一列）——自绘日历的唯一数据来源。
 *
 * 纯函数、无状态：只在换月时算一次并 remember，不缓存历史月份。
 * 42 个元素的 `List<DayCell>` 就是全部"内存"。
 */
object MonthGrid {

    const val CELLS = 42

    fun of(year: Int, month: Int, zone: TimeZone): List<DayCell> {
        val first = Calendar.getInstance(zone).apply {
            clear()
            set(year, month, 1)
        }
        // 周一为第一列：Calendar.DAY_OF_WEEK 里 SUNDAY=1 .. SATURDAY=7
        val leading = (first.get(Calendar.DAY_OF_WEEK) + 5) % 7
        val start = Calendar.getInstance(zone).apply {
            timeInMillis = first.timeInMillis
            add(Calendar.DAY_OF_MONTH, -leading)
        }

        return buildList(CELLS) {
            val cursor = Calendar.getInstance(zone).apply { timeInMillis = start.timeInMillis }
            repeat(CELLS) {
                add(
                    DayCell(
                        dayMs = cursor.timeInMillis,
                        day = cursor.get(Calendar.DAY_OF_MONTH),
                        isCurrentMonth = cursor.get(Calendar.MONTH) == month,
                    )
                )
                cursor.add(Calendar.DAY_OF_MONTH, 1)
            }
        }
    }
}