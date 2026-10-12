package app.axg.test.ui.ledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.axg.test.data.ledger.DateRanges
import app.axg.test.data.ledger.DateTimeFmt
import app.axg.test.data.ledger.DayCell
import app.axg.test.data.ledger.MonthGrid
import app.axg.test.ui.components.PanelButton
import app.axg.test.ui.theme.Accent
import app.axg.test.ui.theme.AccentSoft
import app.axg.test.ui.theme.Ink
import app.axg.test.ui.theme.InkDim
import app.axg.test.ui.theme.PaperBorder
import app.axg.test.ui.theme.PaperSurface
import java.util.Calendar
import java.util.TimeZone

/**
 * 已选日期的区间：[startMs] 为起点（必填），[endMs] 为空表示"还差终点"。
 */
private data class RangePick(val startMs: Long?, val endMs: Long?)

/**
 * 自绘的轻量日历弹窗（两个用途共用）：
 * - 区间模式：筛选面板的自定义起止日期
 * - 单日模式：手动记账选日期（只回传一天）
 *
 * 刻意不用 Material3 的 DatePicker/DateRangePicker：视觉体系对不上
 * （大色块 + 表盘），而且这里只需要"选一天/选一段"两件事。
 *
 * 内存约束的落地：
 * - 42 格数据来自 [MonthGrid] 纯函数，只在换月时重算（remember 键是月份游标）
 * - 普通 Row/Column 平铺，不进 Lazy 容器（数量恒定，Lazy 只会多一层测量开销）
 * - 不预加载、不缓存其它月份；无图片资源、无第三方库
 */
@Composable
fun LedgerCalendarDialog(
    initialDayMs: Long,
    rangeMode: Boolean,
    initialEndDayMs: Long? = null,
    onDismiss: () -> Unit,
    onApplyRange: (startDayMs: Long, endDayMs: Long) -> Unit = { _, _ -> },
    onApplySingle: (dayMs: Long) -> Unit = {},
) {
    val zone = remember { TimeZone.getDefault() }
    var cursorMs by remember { mutableStateOf(startOfMonth(initialDayMs, zone)) }
    var pick by remember {
        mutableStateOf(
            if (rangeMode) RangePick(initialDayMs, initialEndDayMs) else RangePick(initialDayMs, initialDayMs)
        )
    }
    // "今天"的轮廓标记在弹窗打开期间固定，不必每帧重取
    val todayMs = remember { DateRanges.startOfDay(System.currentTimeMillis(), zone) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.width(324.dp),
            shape = RoundedCornerShape(10.dp),
            color = PaperSurface,
            border = BorderStroke(1.dp, PaperBorder),
        ) {
            Column(Modifier.padding(14.dp)) {
                MonthHeader(
                    cursorMs = cursorMs,
                    zone = zone,
                    onPrev = { cursorMs = addMonths(cursorMs, -1, zone) },
                    onNext = { cursorMs = addMonths(cursorMs, 1, zone) },
                )
                WeekHeader()
                CalendarBody(
                    cursorMs = cursorMs,
                    pick = pick,
                    todayMs = todayMs,
                    zone = zone,
                ) { dayMs ->
                    pick = if (rangeMode) nextRangePick(pick, dayMs) else RangePick(dayMs, dayMs)
                }
                Spacer(Modifier.height(12.dp))
                Actions(
                    rangeMode = rangeMode,
                    canConfirm = pick.startMs != null,
                    onClear = {
                        pick = if (rangeMode) RangePick(null, null) else pick
                    },
                    onCancel = onDismiss,
                    onConfirm = {
                        val start = pick.startMs ?: return@Actions
                        val end = pick.endMs ?: start
                        if (rangeMode) onApplyRange(start, end) else onApplySingle(start)
                    },
                )
            }
        }
    }
}

/** 区间选择状态机：首点起、再点终；打完一轮后重新开始；反向点自动取正。 */
private fun nextRangePick(pick: RangePick, dayMs: Long): RangePick {
    val start = pick.startMs
    val end = pick.endMs
    return when {
        start == null -> RangePick(dayMs, null)
        end != null -> RangePick(dayMs, null) // 已完成的选择：重新开始
        dayMs >= start -> RangePick(start, dayMs)
        else -> RangePick(dayMs, start) // 点在起点之前：交换成合法区间
    }
}

@Composable
private fun MonthHeader(cursorMs: Long, zone: TimeZone, onPrev: () -> Unit, onNext: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 用排版字符做翻月箭头（不用 emoji、不增图标依赖）
        Text(
            text = "‹",
            fontSize = 20.sp,
            color = InkDim,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onPrev)
                .padding(top = 2.dp),
        )
        Text(
            text = DateTimeFmt.month(cursorMs, zone),
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = Ink,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "›",
            fontSize = 20.sp,
            color = InkDim,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onNext)
                .padding(top = 2.dp),
        )
    }
}

@Composable
private fun WeekHeader() {
    val names = listOf("一", "二", "三", "四", "五", "六", "日")
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp)) {
        names.forEach { name ->
            Text(
                text = name,
                fontSize = 11.sp,
                color = InkDim,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun CalendarBody(
    cursorMs: Long,
    pick: RangePick,
    todayMs: Long,
    zone: TimeZone,
    onDay: (Long) -> Unit,
) {
    // 只在换月时重算 42 格（MonthGrid.of 是纯函数）
    val cells = remember(cursorMs) {
        val calendar = Calendar.getInstance(zone).apply { timeInMillis = cursorMs }
        MonthGrid.of(calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH), zone)
    }
    Column {
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { cell ->
                    DayCellView(
                        cell = cell,
                        state = cellState(cell, pick, todayMs),
                        modifier = Modifier.weight(1f),
                        onClick = { onDay(cell.dayMs) },
                    )
                }
            }
        }
    }
}

private enum class CellState { NORMAL, OUT_OF_MONTH, TODAY, RANGE_EDGE, IN_RANGE }

private fun cellState(cell: DayCell, pick: RangePick, todayMs: Long): CellState {
    val start = pick.startMs
    val end = pick.endMs
    return when {
        // 选中优先于今天/非当月
        start != null && (cell.dayMs == start || (end != null && cell.dayMs == end)) ->
            CellState.RANGE_EDGE

        start != null && end != null && cell.dayMs > start && cell.dayMs < end ->
            CellState.IN_RANGE

        cell.dayMs == todayMs -> CellState.TODAY
        !cell.isCurrentMonth -> CellState.OUT_OF_MONTH
        else -> CellState.NORMAL
    }
}

@Composable
private fun DayCellView(
    cell: DayCell,
    state: CellState,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    val background = when (state) {
        CellState.RANGE_EDGE, CellState.IN_RANGE -> AccentSoft
        else -> PaperSurface
    }
    val border = when (state) {
        CellState.RANGE_EDGE, CellState.TODAY -> BorderStroke(1.dp, Accent)
        else -> null
    }
    val textColor = when (state) {
        CellState.RANGE_EDGE -> Accent
        CellState.OUT_OF_MONTH -> InkDim.copy(alpha = 0.45f)
        else -> Ink
    }

    Box(modifier = modifier.padding(1.dp), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(shape)
                .background(background)
                .then(if (border != null) Modifier.border(border, shape) else Modifier)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = cell.day.toString(),
                fontSize = 13.sp,
                fontWeight = if (state == CellState.RANGE_EDGE) FontWeight.Medium else FontWeight.Normal,
                color = textColor,
            )
        }
    }
}

@Composable
private fun Actions(
    rangeMode: Boolean,
    canConfirm: Boolean,
    onClear: () -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    Row(Modifier.fillMaxWidth()) {
        if (rangeMode) {
            PanelButton(text = "清除", primary = false, enabled = true, onClick = onClear)
        } else {
            PanelButton(text = "取消", primary = false, enabled = true, onClick = onCancel)
        }
        Spacer(Modifier.weight(1f))
        PanelButton(text = "确定", primary = true, enabled = canConfirm, onClick = onConfirm)
    }
}

private fun startOfMonth(dayMs: Long, zone: TimeZone): Long =
    Calendar.getInstance(zone).apply {
        timeInMillis = DateRanges.startOfDay(dayMs, zone)
        set(Calendar.DAY_OF_MONTH, 1)
    }.timeInMillis

private fun addMonths(monthMs: Long, delta: Int, zone: TimeZone): Long =
    Calendar.getInstance(zone).apply {
        timeInMillis = monthMs
        add(Calendar.MONTH, delta)
    }.timeInMillis