package com.jianji.app.ui.bills

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jianji.app.data.ledger.BillCategory
import com.jianji.app.data.ledger.BillDirection
import com.jianji.app.data.ledger.DateRanges
import com.jianji.app.data.ledger.DateTimeFmt
import com.jianji.app.data.ledger.LedgerFilter
import com.jianji.app.data.ledger.QuickRange
import com.jianji.app.ui.theme.AccentGreen
import com.jianji.app.ui.theme.GlassLevel
import com.jianji.app.ui.theme.glassSurface
import java.util.TimeZone

/** 设计稿的筛选面板时间 chips（含「全部」与「近7天」，不含记录页的其他档位）。 */
private val PanelTimeRanges = listOf(
    QuickRange.ALL,
    QuickRange.THIS_MONTH,
    QuickRange.LAST_MONTH,
    QuickRange.LAST_30D,
    QuickRange.LAST_7D,
)

/**
 * 账单页的筛选下拉面板（时间 / 类别 / 类型三维组合 + 自定义起止日期）。
 *
 * **点选只改面板内的草稿，点「完成」才把草稿交给 [onDone] 应用**——
 * 查询重载由 [BillsViewModel.applyFilter] 完成；未点「完成」就关闭面板
 * （点面板外）= 改动作废。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun BillFilterPanel(
    /** 当前已应用的筛选：打开面板时以它为草稿初值。 */
    filter: BillFilterState,
    /** 「完成」：把草稿交出去应用（外层随后关闭面板）。 */
    onDone: (BillFilterState) -> Unit,
    modifier: Modifier = Modifier,
) {
    val zone = remember { TimeZone.getDefault() }
    val todayStart = remember { DateRanges.startOfDay(System.currentTimeMillis(), zone) }

    // 草稿：面板关闭后本组件整体离开组合，草稿随之丢弃（下次打开重新取已应用值）
    var draft by remember { mutableStateOf(filter) }

    val activeQuick = (draft.time as? LedgerFilter.Quick)?.range
    var customExpanded by remember { mutableStateOf(draft.time is LedgerFilter.Custom) }
    var customStart by remember {
        mutableLongStateOf((draft.time as? LedgerFilter.Custom)?.startDayMs ?: DateRanges.plusDays(todayStart, -29, zone))
    }
    var customEnd by remember {
        mutableLongStateOf((draft.time as? LedgerFilter.Custom)?.endDayMs ?: todayStart)
    }
    // 正在编辑的日期端点：0 = 起，1 = 止；null = 无弹窗
    var pickerTarget by remember { mutableStateOf<Int?>(null) }

    Box(
        modifier = modifier
            .width(296.dp)
            .glassSurface(shape = RoundedCornerShape(18.dp), level = GlassLevel.THICK),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // ---- 时间 ----
            PanelLabel("时间")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                PanelTimeRanges.forEach { range ->
                    FilterChip(
                        label = range.label,
                        selected = activeQuick == range,
                        onClick = {
                            customExpanded = false
                            draft = draft.copy(time = LedgerFilter.Quick(range))
                        },
                    )
                }
                FilterChip(
                    label = "自定义",
                    selected = draft.time is LedgerFilter.Custom || customExpanded,
                    onClick = { customExpanded = true },
                )
            }

            if (customExpanded) {
                Row(
                    modifier = Modifier.padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    DateCell(
                        text = DateTimeFmt.shortDay(customStart, zone),
                        onClick = { pickerTarget = 0 },
                        modifier = Modifier.weight(1f),
                    )
                    Text("至", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    DateCell(
                        text = DateTimeFmt.shortDay(customEnd, zone),
                        onClick = { pickerTarget = 1 },
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "确定",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button) {
                                // 顺序颠倒也能取正（DateRanges.bounds 会归一）
                                draft = draft.copy(time = LedgerFilter.Custom(customStart, customEnd))
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            // ---- 类别 ----
            PanelLabel("类别", modifier = Modifier.padding(top = 14.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                FilterChip(
                    label = "全部",
                    selected = draft.categories.isEmpty(),
                    onClick = { draft = draft.copy(categories = emptySet()) },
                )
                BillCategory.entries.forEach { category ->
                    FilterChip(
                        label = category.label,
                        selected = category in draft.categories,
                        onClick = {
                            // 多选：点一下切换选中
                            val next = draft.categories.toMutableSet()
                            if (!next.add(category)) next.remove(category)
                            draft = draft.copy(categories = next)
                        },
                    )
                }
            }

            // ---- 类型 ----
            PanelLabel("类型", modifier = Modifier.padding(top = 14.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                FilterChip(
                    label = "全部",
                    selected = draft.direction == null,
                    onClick = { draft = draft.copy(direction = null) },
                )
                BillDirection.entries.forEach { direction ->
                    FilterChip(
                        label = direction.label,
                        selected = draft.direction == direction,
                        onClick = { draft = draft.copy(direction = direction) },
                    )
                }
            }

            // ---- 底部 ----
            HorizontalDivider(
                modifier = Modifier.padding(top = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "重置",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .weight(1f)
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(11.dp))
                        .clickable(role = Role.Button) {
                            // 重置同样只改草稿：恢复默认条件，点「完成」才生效
                            draft = BillFilterState()
                            customExpanded = false
                        }
                        .padding(vertical = 9.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Text(
                    text = "完成",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .weight(2f)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(11.dp))
                        .clickable(role = Role.Button, onClick = { onDone(draft) })
                        .padding(vertical = 9.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }

    // 日期选择对话框（选择端点 → 更新本地草稿 → 「确定」才应用筛选）
    val target = pickerTarget
    if (target != null) {
        val initial = if (target == 0) customStart else customEnd
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initial)
        DatePickerDialog(
            onDismissRequest = { pickerTarget = null },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { picked ->
                            if (target == 0) customStart = picked else customEnd = picked
                        }
                        pickerTarget = null
                    },
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { pickerTarget = null }) { Text("取消") }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}

@Composable
private fun PanelLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(bottom = 8.dp),
    )
}

/** 面板里的选择 chip（选中 = 玻璃胶囊 + 主色描边 + 主色字）。 */
@Composable
private fun FilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) AccentGreen else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .glassSurface(shape = RoundedCornerShape(99.dp), level = GlassLevel.THIN, shadow = false)
            .then(
                if (selected) {
                    Modifier.background(
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        RoundedCornerShape(99.dp),
                    )
                } else {
                    Modifier
                },
            )
            .border(
                width = 1.dp,
                color = if (selected) AccentGreen else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(99.dp),
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** 自定义区间的日期格（点开日期选择对话框）。 */
@Composable
private fun DateCell(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = modifier
            .glassSurface(shape = RoundedCornerShape(10.dp), level = GlassLevel.THIN, shadow = false)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
    )
}