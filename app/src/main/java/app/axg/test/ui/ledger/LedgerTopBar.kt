package app.axg.test.ui.ledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import app.axg.test.data.ledger.DateTimeFmt
import app.axg.test.data.ledger.LedgerFilter
import app.axg.test.data.ledger.QuickRange
import app.axg.test.ui.components.PanelButton
import app.axg.test.ui.theme.Accent
import app.axg.test.ui.theme.AccentSoft
import app.axg.test.ui.theme.Ink
import app.axg.test.ui.theme.InkDim
import app.axg.test.ui.theme.PaperBorder
import app.axg.test.ui.theme.PaperSurface
import java.util.TimeZone

/** 筛选面板里正在挑选的日期字段。 */
private enum class DateField { START, END }

/**
 * 顶栏：「记账」+ 范围文字 + 筛选按钮。
 *
 * 筛选面板与它的草稿状态（chips 高亮、自定义起止日、已打开的小日历）全部
 * 封装在这个文件里——它们是纯局部交互状态，只有「应用」时才回调出去。
 */
@Composable
fun LedgerTopBar(
    rangeText: String,
    filterActive: Boolean,
    filter: LedgerFilter,
    onApplyFilter: (LedgerFilter) -> Unit,
) {
    val zone = remember { TimeZone.getDefault() }

    var panelOpen by remember { mutableStateOf(false) }
    var calendarFor by remember { mutableStateOf<DateField?>(null) }
    // 草稿：应用前不影响页面数据
    var draftQuick by remember { mutableStateOf<QuickRange?>(QuickRange.THIS_MONTH) }
    var draftStart by remember { mutableStateOf<Long?>(null) }
    var draftEnd by remember { mutableStateOf<Long?>(null) }

    fun openPanel() {
        when (val f = filter) {
            is LedgerFilter.Quick -> {
                draftQuick = f.range
                draftStart = null
                draftEnd = null
            }

            is LedgerFilter.Custom -> {
                draftQuick = null
                draftStart = f.startDayMs
                draftEnd = f.endDayMs
            }
        }
        panelOpen = true
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "记账",
            fontSize = 20.sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            color = Ink,
            letterSpacing = (-0.2).sp,
        )
        Spacer(Modifier.weight(1f))
        Text(rangeText, fontSize = 13.sp, color = InkDim)

        // 筛选按钮 + 面板（同一锚点容器：Popup 相对按钮定位）
        Box {
            Surface(
                onClick = { if (panelOpen) panelOpen = false else openPanel() },
                shape = RoundedCornerShape(8.dp),
                color = PaperSurface,
                border = BorderStroke(1.dp, if (filterActive) Accent else PaperBorder),
                contentColor = if (filterActive) Accent else Ink,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FilterAlt,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = if (filterActive) Accent else InkDim,
                    )
                    Text(
                        text = filterLabel(filter, filterActive, zone),
                        fontSize = 13.sp,
                    )
                }
            }

            if (panelOpen) {
                val offsetY = with(LocalDensity.current) { 40.dp.roundToPx() }
                Popup(
                    alignment = Alignment.TopEnd,
                    offset = IntOffset(0, offsetY),
                    onDismissRequest = { panelOpen = false },
                    // focusable 让"点面板外"自动关闭
                    properties = PopupProperties(focusable = true),
                ) {
                    FilterPanel(
                        draftQuick = draftQuick,
                        draftStart = draftStart,
                        draftEnd = draftEnd,
                        onQuick = {
                            draftQuick = it
                            draftStart = null
                            draftEnd = null
                        },
                        onPickDate = { field -> calendarFor = field },
                        onReset = {
                            // 与设计稿一致：重置只改草稿，点「应用」才生效
                            draftQuick = QuickRange.THIS_MONTH
                            draftStart = null
                            draftEnd = null
                        },
                        onApply = {
                            onApplyFilter(
                                when {
                                    draftStart != null && draftEnd != null ->
                                        LedgerFilter.Custom(draftStart!!, draftEnd!!)

                                    draftQuick != null -> LedgerFilter.Quick(draftQuick!!)
                                    else -> LedgerFilter.Default
                                }
                            )
                            panelOpen = false
                        },
                    )
                }
            }
        }
    }

    // 日历弹窗（单日模式）：从面板的日期框打开，选择后回到面板
    val pickTarget = calendarFor
    if (pickTarget != null) {
        val anchor = when (pickTarget) {
            DateField.START -> draftStart
            DateField.END -> draftEnd
        } ?: System.currentTimeMillis()
        LedgerCalendarDialog(
            initialDayMs = anchor,
            rangeMode = false,
            onDismiss = { calendarFor = null },
            onApplySingle = { dayMs ->
                when (pickTarget) {
                    DateField.START -> draftStart = dayMs
                    DateField.END -> draftEnd = dayMs
                }
                draftQuick = null
                calendarFor = null
            },
        )
    }
}

/** 按钮文字：默认「筛选」，激活时显示当前条件（今天 / 10-01–10-05）。 */
private fun filterLabel(filter: LedgerFilter, active: Boolean, zone: TimeZone): String =
    if (!active) {
        "筛选"
    } else {
        when (filter) {
            is LedgerFilter.Quick -> filter.range.label
            is LedgerFilter.Custom ->
                "${DateTimeFmt.shortDay(filter.startDayMs, zone)}–${DateTimeFmt.shortDay(filter.endDayMs, zone)}"
        }
    }

/**
 * 筛选下拉面板（对应设计稿的 .panel）。
 *
 * 用 Popup 而不是 DropdownMenu：M3 的菜单容器有自己的颜色/圆角/内边距，
 * 改起来比自己画还费。
 */
@Composable
private fun FilterPanel(
    draftQuick: QuickRange?,
    draftStart: Long?,
    draftEnd: Long?,
    onQuick: (QuickRange) -> Unit,
    onPickDate: (DateField) -> Unit,
    onReset: () -> Unit,
    onApply: () -> Unit,
) {
    Surface(
        modifier = Modifier.width(300.dp),
        shape = RoundedCornerShape(10.dp),
        color = PaperSurface,
        border = BorderStroke(1.dp, PaperBorder),
        shadowElevation = 8.dp,
    ) {
        Column(Modifier.padding(14.dp)) {
            GroupLabel("快捷范围")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                QuickChip(QuickRange.TODAY, draftQuick, onQuick, Modifier.weight(1f))
                QuickChip(QuickRange.THIS_WEEK, draftQuick, onQuick, Modifier.weight(1f))
                QuickChip(QuickRange.THIS_MONTH, draftQuick, onQuick, Modifier.weight(1f))
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                QuickChip(QuickRange.LAST_MONTH, draftQuick, onQuick, Modifier.weight(1f))
                QuickChip(QuickRange.LAST_30D, draftQuick, onQuick, Modifier.weight(1f))
                QuickChip(QuickRange.THIS_YEAR, draftQuick, onQuick, Modifier.weight(1f))
            }

            Spacer(Modifier.height(16.dp))
            GroupLabel("自定义区间")
            Row(verticalAlignment = Alignment.CenterVertically) {
                DateBox(
                    text = draftStart?.let { DateTimeFmt.date(it, TimeZone.getDefault()) },
                    placeholder = "开始日期",
                    modifier = Modifier.weight(1f),
                    onClick = { onPickDate(DateField.START) },
                )
                Text(
                    "至",
                    fontSize = 12.sp,
                    color = InkDim,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                DateBox(
                    text = draftEnd?.let { DateTimeFmt.date(it, TimeZone.getDefault()) },
                    placeholder = "结束日期",
                    modifier = Modifier.weight(1f),
                    onClick = { onPickDate(DateField.END) },
                )
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(thickness = 1.dp, color = PaperBorder)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()) {
                PanelButton(text = "重置", primary = false, enabled = true, onClick = onReset)
                Spacer(Modifier.weight(1f))
                PanelButton(text = "应用", primary = true, enabled = true, onClick = onApply)
            }
        }
    }
}

@Composable
private fun GroupLabel(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        color = InkDim,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

@Composable
private fun QuickChip(
    range: QuickRange,
    selected: QuickRange?,
    onQuick: (QuickRange) -> Unit,
    modifier: Modifier = Modifier,
) {
    val on = range == selected
    Surface(
        onClick = { onQuick(range) },
        shape = RoundedCornerShape(6.dp),
        color = if (on) AccentSoft else PaperSurface,
        border = BorderStroke(1.dp, if (on) Accent else PaperBorder),
        contentColor = if (on) Accent else Ink,
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier.padding(vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(range.label, fontSize = 12.sp)
        }
    }
}

@Composable
private fun DateBox(
    text: String?,
    placeholder: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(6.dp),
        color = PaperSurface,
        border = BorderStroke(1.dp, PaperBorder),
        contentColor = if (text != null) Ink else InkDim,
        modifier = modifier,
    ) {
        Box(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
            Text(text ?: placeholder, fontSize = 12.sp)
        }
    }
}