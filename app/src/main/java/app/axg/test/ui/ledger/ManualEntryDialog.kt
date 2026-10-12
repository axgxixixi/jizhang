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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.axg.test.data.ledger.DateRanges
import app.axg.test.data.ledger.DateTimeFmt
import app.axg.test.data.ledger.LedgerSource
import app.axg.test.data.ledger.Money
import app.axg.test.ui.components.PanelButton
import app.axg.test.ui.theme.Accent
import app.axg.test.ui.theme.AccentSoft
import app.axg.test.ui.theme.Expense
import app.axg.test.ui.theme.Ink
import app.axg.test.ui.theme.InkDim
import app.axg.test.ui.theme.PaperBorder
import app.axg.test.ui.theme.PaperSurface
import java.util.Calendar
import java.util.TimeZone

/** 与服务端一致的金额上限（1 亿元 = 10^10 分）。 */
private const val MAX_AMOUNT_CENTS = 10_000_000_000L

/**
 * 「记一笔」弹窗（右下角 + 号唤起）。
 *
 * 字段：金额（必填）、支出/收入、名称、时间（自绘日历 + 时间轮）、备注、
 * 来源（微信/支付宝/其他——选「其他」时填软件名）。
 */
@Composable
fun ManualEntryDialog(
    onDismiss: () -> Unit,
    onSave: (
        amountCents: Long,
        isIncome: Boolean,
        title: String,
        note: String,
        source: LedgerSource,
        sourceApp: String,
        occurredAt: Long,
    ) -> Unit,
) {
    val zone = remember { TimeZone.getDefault() }
    val nowCal = remember {
        Calendar.getInstance(zone).apply { timeInMillis = System.currentTimeMillis() }
    }

    var amountText by remember { mutableStateOf("") }
    var amountError by remember { mutableStateOf<String?>(null) }
    var isIncome by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var source by remember { mutableStateOf(LedgerSource.WECHAT) }
    var sourceApp by remember { mutableStateOf("") }

    var dayMs by remember { mutableStateOf(DateRanges.startOfDay(System.currentTimeMillis(), zone)) }
    var hour by remember { mutableIntStateOf(nowCal.get(Calendar.HOUR_OF_DAY)) }
    var minute by remember { mutableIntStateOf(nowCal.get(Calendar.MINUTE)) }
    var calendarOpen by remember { mutableStateOf(false) }
    var timeOpen by remember { mutableStateOf(false) }

    fun submit() {
        val cents = Money.parseInput(amountText)
        when {
            cents == null || cents <= 0 -> amountError = "请输入有效金额"
            cents > MAX_AMOUNT_CENTS -> amountError = "金额超出上限"
            else -> onSave(
                cents,
                isIncome,
                title,
                note,
                source,
                sourceApp,
                combineDateTime(dayMs, hour, minute, zone),
            )
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.width(340.dp),
            shape = RoundedCornerShape(10.dp),
            color = PaperSurface,
            border = BorderStroke(1.dp, PaperBorder),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("记一笔", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = Ink)
                Spacer(Modifier.height(14.dp))

                // 金额
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("¥", fontSize = 20.sp, color = InkDim)
                    Spacer(Modifier.width(8.dp))
                    LedgerTextField(
                        value = amountText,
                        onValueChange = {
                            amountText = it.take(14)
                            amountError = null
                        },
                        placeholder = "0.00",
                        keyboardType = KeyboardType.Decimal,
                        textStyle = androidx.compose.ui.text.TextStyle(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "tnum",
                        ),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (amountError != null) {
                    Text(
                        text = amountError!!,
                        fontSize = 12.sp,
                        color = Expense,
                        modifier = Modifier.padding(top = 6.dp, start = 4.dp),
                    )
                }

                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectChip(
                        text = "支出",
                        selected = !isIncome,
                        selectedColor = Expense,
                        onClick = { isIncome = false },
                    )
                    SelectChip(
                        text = "收入",
                        selected = isIncome,
                        selectedColor = Accent,
                        onClick = { isIncome = true },
                    )
                }

                Spacer(Modifier.height(12.dp))
                LedgerTextField(
                    value = title,
                    onValueChange = { title = it.take(64) },
                    placeholder = "名称（可选）",
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(12.dp))
                Row {
                    SmallOutlineButton(
                        text = DateTimeFmt.date(dayMs, zone),
                        onClick = { calendarOpen = true },
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    SmallOutlineButton(
                        text = "%02d:%02d".format(hour, minute),
                        onClick = { timeOpen = true },
                    )
                }

                Spacer(Modifier.height(12.dp))
                LedgerTextField(
                    value = note,
                    onValueChange = { note = it.take(200) },
                    placeholder = "备注（可选）",
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectChip("微信", source == LedgerSource.WECHAT, Accent) { source = LedgerSource.WECHAT }
                    SelectChip("支付宝", source == LedgerSource.ALIPAY, Accent) { source = LedgerSource.ALIPAY }
                    SelectChip("其他", source == LedgerSource.OTHER, Accent) { source = LedgerSource.OTHER }
                }
                if (source == LedgerSource.OTHER) {
                    Spacer(Modifier.height(10.dp))
                    LedgerTextField(
                        value = sourceApp,
                        onValueChange = { sourceApp = it.take(32) },
                        placeholder = "软件名称（可选）",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth()) {
                    PanelButton(text = "取消", primary = false, enabled = true, onClick = onDismiss)
                    Spacer(Modifier.weight(1f))
                    PanelButton(text = "保存", primary = true, enabled = true, onClick = ::submit)
                }
            }
        }
    }

    if (calendarOpen) {
        LedgerCalendarDialog(
            initialDayMs = dayMs,
            rangeMode = false,
            onDismiss = { calendarOpen = false },
            onApplySingle = {
                dayMs = it
                calendarOpen = false
            },
        )
    }

    if (timeOpen) {
        TimeWheelDialog(
            initialHour = hour,
            initialMinute = minute,
            onDismiss = { timeOpen = false },
            onConfirm = { h, m ->
                hour = h
                minute = m
                timeOpen = false
            },
        )
    }
}

/** 组合自然日 0 点与「时:分」为绝对毫秒。 */
private fun combineDateTime(dayMs: Long, hour: Int, minute: Int, zone: TimeZone): Long =
    Calendar.getInstance(zone).apply {
        timeInMillis = dayMs
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

@Composable
private fun SelectChip(
    text: String,
    selected: Boolean,
    selectedColor: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(6.dp),
        color = if (selected) AccentSoft else PaperSurface,
        border = BorderStroke(1.dp, if (selected) selectedColor else PaperBorder),
        contentColor = if (selected) selectedColor else Ink,
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, fontSize = 13.sp)
        }
    }
}

@Composable
private fun SmallOutlineButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = PaperSurface,
        border = BorderStroke(1.dp, PaperBorder),
        contentColor = Ink,
        modifier = modifier,
    ) {
        Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text,
                fontSize = 13.sp,
                style = androidx.compose.material3.LocalTextStyle.current
                    .copy(fontFeatureSettings = "tnum"),
            )
        }
    }
}