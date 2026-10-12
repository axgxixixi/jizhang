package app.axg.test.ui.ledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import app.axg.test.ui.components.PanelButton
import app.axg.test.ui.theme.Accent
import app.axg.test.ui.theme.AccentSoft
import app.axg.test.ui.theme.Ink
import app.axg.test.ui.theme.InkDim
import app.axg.test.ui.theme.PaperBorder
import app.axg.test.ui.theme.PaperSurface

/**
 * 自绘的时刻选择弹窗：两列数字（时 / 分）。
 *
 * 约 60 行代码、零依赖；刻意不用 Material3 的 TimePicker（表盘大色块，
 * 与"克制 细边框"的体系冲突）。每列是 LazyColumn，只会组合可见的几项。
 */
@Composable
fun TimeWheelDialog(
    initialHour: Int,
    initialMinute: Int,
    onDismiss: () -> Unit,
    onConfirm: (hour: Int, minute: Int) -> Unit,
) {
    var hour by remember { mutableIntStateOf(initialHour) }
    var minute by remember { mutableIntStateOf(initialMinute) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.width(240.dp),
            shape = RoundedCornerShape(10.dp),
            color = PaperSurface,
            border = BorderStroke(1.dp, PaperBorder),
        ) {
            Column(Modifier.padding(14.dp)) {
                Text(
                    text = "选择时间",
                    fontSize = 13.sp,
                    color = InkDim,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    WheelColumn(
                        values = 0..23,
                        selected = hour,
                        onSelect = { hour = it },
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = ":",
                        fontSize = 16.sp,
                        color = InkDim,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                    WheelColumn(
                        values = 0..59,
                        selected = minute,
                        onSelect = { minute = it },
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth()) {
                    PanelButton(text = "取消", primary = false, enabled = true, onClick = onDismiss)
                    Spacer(Modifier.weight(1f))
                    PanelButton(
                        text = "确定",
                        primary = true,
                        enabled = true,
                        onClick = { onConfirm(hour, minute) },
                    )
                }
            }
        }
    }
}

@Composable
private fun WheelColumn(
    values: IntRange,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val items = remember(values) { values.toList() }
    // 打开时把选中项滚到中部附近；之后不再自动滚动（避免和用户的手势打架）
    val state = rememberLazyListState(
        initialFirstVisibleItemIndex = (selected - 2).coerceAtLeast(0),
    )

    LazyColumn(
        state = state,
        modifier = modifier.height(180.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(items.size, key = { items[it] }) { index ->
            val value = items[index]
            val isSelected = value == selected
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (isSelected) AccentSoft else PaperSurface)
                    .clickable { onSelect(value) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = value.toString().padStart(2, '0'),
                    fontSize = 15.sp,
                    fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                    color = if (isSelected) Accent else Ink,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}