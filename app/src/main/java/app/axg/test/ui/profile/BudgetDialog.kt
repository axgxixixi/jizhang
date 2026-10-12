package app.axg.test.ui.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import app.axg.test.data.budget.BudgetKind
import app.axg.test.data.budget.BudgetPeriod
import app.axg.test.data.budget.BudgetRules
import app.axg.test.data.budget.BudgetSetting
import app.axg.test.ui.components.PanelButton
import app.axg.test.ui.theme.Accent
import app.axg.test.ui.theme.AccentSoft
import app.axg.test.ui.theme.DangerSoft
import app.axg.test.ui.theme.Expense
import app.axg.test.ui.theme.Ink
import app.axg.test.ui.theme.InkDim
import app.axg.test.ui.theme.PaperBorder
import app.axg.test.ui.theme.PaperSurface

/** 默认金额（未设置过的类型首次打开时的预填，与设计原型一致）。 */
private const val DEFAULT_EXPENSE_YUAN = "3000"
private const val DEFAULT_INCOME_YUAN = "8000"

/** 弹窗里每项的编辑草稿（元整数文本 + 周期 + 阈值）。 */
private data class BudgetDraft(val amountYuan: String, val period: BudgetPeriod, val threshold: Int)

/**
 * 「预算设置」弹窗（样式按 preview 原型）。
 *
 * 两种提醒各自独立一份草稿，切换类型时互不影响；已设置的项回填现值，
 * 未设置的项预填默认值。保存后菜单行变为摘要；已设置的类型可「关闭提醒」。
 *
 * [onSave] 返回 false 表示校验未过（金额为空等），弹窗保持打开。
 */
@Composable
internal fun BudgetDialog(
    initial: Map<BudgetKind, BudgetSetting>,
    onDismiss: () -> Unit,
    onSave: (kind: BudgetKind, amountCents: Long, period: BudgetPeriod, threshold: Int) -> Boolean,
    onRemove: (kind: BudgetKind) -> Unit,
) {
    // 初始选中：优先已设置的类型；都没设置 → 支出（与原型默认一致）
    var kind by remember {
        mutableStateOf(
            when {
                initial.containsKey(BudgetKind.EXPENSE) -> BudgetKind.EXPENSE
                initial.containsKey(BudgetKind.INCOME) -> BudgetKind.INCOME
                else -> BudgetKind.EXPENSE
            }
        )
    }
    var drafts by remember { mutableStateOf(initialDrafts(initial)) }

    val draft = drafts.getValue(kind)
    val alreadySet = initial.containsKey(kind)
    val selectedColor = if (kind == BudgetKind.EXPENSE) Expense else Accent
    val selectedBg = if (kind == BudgetKind.EXPENSE) DangerSoft else AccentSoft
    val amountCents = (draft.amountYuan.toLongOrNull() ?: 0L) * 100

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        // 与「数据导入」弹层一致的 0.28 遮罩
        val view = LocalView.current
        LaunchedEffect(Unit) {
            (view.parent as? DialogWindowProvider)?.window?.setDimAmount(0.28f)
        }

        Surface(
            modifier = Modifier.width(340.dp),
            shape = RoundedCornerShape(10.dp),
            color = PaperSurface,
            border = BorderStroke(1.dp, PaperBorder),
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text("预算设置", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                Spacer(Modifier.height(4.dp))
                Text(
                    "设定周期与金额，达到阈值时通过通知提醒你",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = InkDim,
                )

                FieldLabel("提醒类型")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BudgetKind.entries.forEach { k ->
                        val selected = k == kind
                        // 选中态跟随类型色：支出砖红 / 收入墨绿
                        SegButton(
                            text = "${k.label}提醒",
                            selected = selected,
                            modifier = Modifier.weight(1f),
                            selectedColor = if (k == BudgetKind.EXPENSE) Expense else Accent,
                            selectedBg = if (k == BudgetKind.EXPENSE) DangerSoft else AccentSoft,
                        ) { kind = k }
                    }
                }

                FieldLabel("周期")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BudgetPeriod.entries.forEach { p ->
                        SegButton(
                            text = p.label,
                            selected = p == draft.period,
                            modifier = Modifier.weight(1f),
                        ) { drafts = drafts + (kind to draft.copy(period = p)) }
                    }
                }

                FieldLabel("预算金额")
                AmountField(
                    text = draft.amountYuan,
                    onTextChange = { raw ->
                        // 只留数字（整数元、最多 9 位，Long 无溢出）
                        val digits = raw.filter { it.isDigit() }.take(9)
                        drafts = drafts + (kind to draft.copy(amountYuan = digits))
                    },
                    suffix = draft.period.per,
                )

                FieldLabel("提醒时机")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BudgetRules.THRESHOLDS.forEach { t ->
                        SegButton(
                            text = "$t%",
                            selected = t == draft.threshold,
                            modifier = Modifier.weight(1f),
                        ) { drafts = drafts + (kind to draft.copy(threshold = t)) }
                    }
                }

                Spacer(Modifier.height(16.dp))
                PreviewBar(kind = kind, draft = draft, amountCents = amountCents)

                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (alreadySet) {
                        Text(
                            "关闭提醒",
                            fontSize = 13.sp,
                            color = Expense,
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .clickable { onRemove(kind); onDismiss() }
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    PanelButton(text = "取消", primary = false, enabled = true, onClick = onDismiss)
                    Spacer(Modifier.width(10.dp))
                    PanelButton(
                        text = "保存",
                        primary = true,
                        enabled = true,
                        primaryColor = selectedColor,
                        onClick = {
                            if (onSave(kind, amountCents, draft.period, draft.threshold)) onDismiss()
                        },
                    )
                }
            }
        }
    }
}

/** 首次打开时的草稿：已设置回填现值，未设置预填默认。 */
private fun initialDrafts(initial: Map<BudgetKind, BudgetSetting>): Map<BudgetKind, BudgetDraft> =
    BudgetKind.entries.associateWith { kind ->
        val setting = initial[kind]
        if (setting != null) {
            BudgetDraft(
                amountYuan = (setting.amountCents / 100).toString(),
                period = setting.period,
                threshold = setting.threshold,
            )
        } else {
            BudgetDraft(
                amountYuan = if (kind == BudgetKind.EXPENSE) DEFAULT_EXPENSE_YUAN else DEFAULT_INCOME_YUAN,
                period = BudgetPeriod.MONTHLY,
                threshold = BudgetRules.DEFAULT_THRESHOLD,
            )
        }
    }

@Composable
private fun FieldLabel(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        color = InkDim,
        letterSpacing = 0.4.sp,
        modifier = Modifier.padding(top = 14.dp, bottom = 8.dp),
    )
}

/** 分段选择按钮（类型 / 周期 / 阈值共用）。 */
@Composable
private fun SegButton(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    selectedColor: Color = Accent,
    selectedBg: Color = AccentSoft,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(9.dp),
        color = if (selected) selectedBg else PaperSurface,
        border = BorderStroke(1.dp, if (selected) selectedColor else PaperBorder),
        contentColor = if (selected) selectedColor else InkDim,
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }
}

/** 金额输入：¥ 前缀 + 数字 + 周期单位后缀。 */
@Composable
private fun AmountField(text: String, onTextChange: (String) -> Unit, suffix: String) {
    val shape = RoundedCornerShape(9.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(PaperSurface)
            .border(1.dp, PaperBorder, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("¥", fontSize = 15.sp, color = InkDim)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (text.isEmpty()) {
                Text("请输入金额", fontSize = 17.sp, color = InkDim.copy(alpha = 0.6f))
            }
            BasicTextField(
                value = text,
                onValueChange = onTextChange,
                singleLine = true,
                textStyle = TextStyle(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Ink,
                    fontFeatureSettings = "tnum",
                ),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                cursorBrush = SolidColor(Accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text(suffix, fontSize = 12.sp, color = InkDim)
    }
}

/** 实时预览条：目标金额加粗，与原型一致。 */
@Composable
private fun PreviewBar(kind: BudgetKind, draft: BudgetDraft, amountCents: Long) {
    val text: String
    val highlight: String
    if (amountCents > 0) {
        text = BudgetRules.previewText(kind, draft.period, amountCents, draft.threshold)
        highlight = BudgetRules.amountText(amountCents * draft.threshold / 100)
    } else {
        text = "填写金额后，这里会显示具体的提醒时机"
        highlight = ""
    }
    val annotated = remember(text, highlight) {
        buildAnnotatedString {
            append(text)
            val idx = if (highlight.isEmpty()) -1 else text.indexOf(highlight)
            if (idx >= 0) {
                addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), idx, idx + highlight.length)
            }
        }
    }
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = AccentSoft,
        border = BorderStroke(1.dp, Accent.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            annotated,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = Accent,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}