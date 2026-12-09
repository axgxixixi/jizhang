package com.jianji.app.ui.ledger

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jianji.app.data.ledger.BillCategory
import com.jianji.app.data.ledger.BillDirection
import com.jianji.app.data.ledger.LedgerSource
import com.jianji.app.ui.components.JianjiDialog
import com.jianji.app.ui.components.JianjiDialogPrimaryButton
import com.jianji.app.ui.components.pressScale
import com.jianji.app.ui.theme.Green
import com.jianji.app.ui.theme.GreenSoft
import com.jianji.app.ui.theme.GlassLevel
import com.jianji.app.ui.theme.glassSurface
import kotlinx.coroutines.delay

/** 弹窗里可选的手动渠道（设计稿：支付宝 / 微信 / 现金 / 银行卡）。 */
private val SheetSources = listOf(
    LedgerSource.ALIPAY,
    LedgerSource.WECHAT,
    LedgerSource.CASH,
    LedgerSource.CARD,
)

/** 分类宫格的列数（设计稿：4 列）。 */
private const val CATEGORY_COLUMNS = 4

/**
 * 「记一笔」居中弹窗（设计稿版）。
 *
 * 支出 / 收入分段 → 金额输入（**系统输入法**，打开弹窗即聚焦弹出）→
 * 分类宫格（按方向过滤）→ 渠道 chips → 提交按钮（金额非法时禁用）。
 * 弹窗没有名称输入：记录名称直接用分类名。
 *
 * 金额的输入过滤与校验由 [AmountKeypad] 完成（最多 2 位小数、整数 7 位、
 * > 0 且不超过上限才可提交，与表单校验同一规则）。
 *
 * 容器与其余弹窗统一走 [JianjiDialog]（圆角卡片 + ✕ + 键盘避让 + 内容可滚）。
 *
 * @param saving 保存中（防重复提交，按钮显示「保存中…」并禁用）。
 */
@Composable
fun AddBillSheet(
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: (ManualBillInput) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 表单状态：枚举存 name（与项目既有风格一致，进程重建后仍可恢复）
    var isIncome by rememberSaveable { mutableStateOf(false) }
    var amountInput by rememberSaveable { mutableStateOf("") }
    var categoryName by rememberSaveable { mutableStateOf(BillCategory.FOOD.name) }
    var sourceName by rememberSaveable { mutableStateOf(LedgerSource.WECHAT.name) }

    val direction = if (isIncome) BillDirection.INCOME else BillDirection.EXPENSE
    val categories = BillCategory.choicesFor(direction)
    // 方向切换后原分类可能不适用 → 回落到该方向的第一个（派生，不写回状态）
    val selectedCategory = categories.firstOrNull { it.name == categoryName } ?: categories.first()
    val source = LedgerSource.entries.firstOrNull { it.name == sourceName } ?: LedgerSource.WECHAT

    val amountCents = AmountKeypad.toCents(amountInput)
    val canSubmit = amountCents != null && !saving

    // 打开弹窗即聚焦金额输入框：系统输入法随之弹出，少一次点击。
    // 稍等一小段再请求焦点——弹窗刚组合时窗口尚未完全附上，
    // 立即请求会静默失败（键盘不弹）
    val amountFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(200)
        amountFocus.requestFocus()
    }

    JianjiDialog(
        title = "记一笔",
        onDismiss = onDismiss,
        modifier = modifier,
        dismissOnClickOutside = !saving,
    ) {
        // 支出 / 收入 分段（居中）：白色滑块随选中项平移
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.Center,
        ) {
            DirectionSegment(
                isIncome = isIncome,
                enabled = !saving,
                onChange = { isIncome = it },
            )
        }

        // 金额输入（系统输入法；输入过滤见 AmountKeypad.sanitize）。
        // ¥ 是常显前缀：与金额整体居中，光标出现在它右侧（不重叠），
        // 输入数字后也保持显示
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "¥",
                fontSize = 33.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BasicTextField(
                value = amountInput,
                onValueChange = { amountInput = AmountKeypad.sanitize(it) },
                enabled = !saving,
                singleLine = true,
                textStyle = TextStyle(
                    fontSize = 33.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier
                    // 空文本时输入框宽度为 0，给光标留一点空间（不与 ¥ 贴死）
                    .widthIn(min = 2.dp)
                    .padding(start = 5.dp)
                    .focusRequester(amountFocus),
            )
        }

        // 分类宫格
        SheetLabel("分类")
        // 固定两行：支出 8 个正好两行，收入 3 个补空位。切换方向时弹窗高度不跳，
        // 底部遮罩不会忽隐忽现（收入方向第二行是留白，不是缺失）
        val categoryRows = categories.chunked(CATEGORY_COLUMNS)
        repeat(maxOf(categoryRows.size, 2)) { rowIndex ->
            val rowCategories = categoryRows.getOrNull(rowIndex).orEmpty()
            Row(modifier = Modifier.fillMaxWidth()) {
                rowCategories.forEach { category ->
                    CategoryButton(
                        category = category,
                        selected = category == selectedCategory,
                        onClick = { categoryName = category.name },
                        modifier = Modifier.weight(1f),
                    )
                }
                // 末行不足 4 个时用空位撑住网格
                repeat(CATEGORY_COLUMNS - rowCategories.size) {
                    Box(modifier = Modifier.weight(1f))
                }
            }
        }

        // 渠道
        SheetLabel("渠道", modifier = Modifier.padding(top = 6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SheetSources.forEach { option ->
                PayChip(
                    label = option.label,
                    selected = option == source,
                    onClick = { sourceName = option.name },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // 提交：文案固定「记一笔」，方向由上面的分段表达
        JianjiDialogPrimaryButton(
            text = if (saving) "保存中…" else "记一笔",
            enabled = canSubmit,
            onClick = {
                val cents = amountCents ?: return@JianjiDialogPrimaryButton
                onSave(
                    ManualBillInput(
                        amountCents = cents,
                        isIncome = isIncome,
                        category = selectedCategory,
                        source = source,
                    ),
                )
            },
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

/**
 * 支出 / 收入分段：白色滑块在两项之间平移。
 *
 * 固定尺寸而不是按文字自适应：滑块需要知道平移距离，固定 78dp 一项后
 * 位移就等于一项的宽度，动画不会因文案变化而抖动。
 */
@Composable
private fun DirectionSegment(
    isIncome: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val optionWidth = 78.dp
    val thumbOffset by animateDpAsState(
        targetValue = if (isIncome) optionWidth else 0.dp,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "segmentThumb",
    )
    Box(
        modifier = Modifier
            .glassSurface(shape = RoundedCornerShape(99.dp), level = GlassLevel.THIN, shadow = false)
            .padding(2.dp),
    ) {
        // 滑块在下层，选项文字在上层；滑块是一块更亮的玻璃片
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .width(optionWidth)
                .height(30.dp)
                .glassSurface(shape = RoundedCornerShape(99.dp), level = GlassLevel.REGULAR),
        )
        Row {
            SegmentOption(
                label = "支出",
                selected = !isIncome,
                enabled = enabled,
                onClick = { onChange(false) },
                width = optionWidth,
            )
            SegmentOption(
                label = "收入",
                selected = isIncome,
                enabled = enabled,
                onClick = { onChange(true) },
                width = optionWidth,
            )
        }
    }
}

/** 分段里的单个选项：文字颜色随选中态过渡，按下轻微缩放。 */
@Composable
private fun SegmentOption(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    width: Dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = 200),
        label = "segmentContent",
    )
    Box(
        modifier = Modifier
            .width(width)
            .height(30.dp)
            .pressScale(interaction, pressedScale = 0.96f)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
        )
    }
}

@Composable
private fun SheetLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(top = 5.dp, bottom = 2.dp),
    )
}

/** 分类宫格按钮：圆形图标 + 名称，选中绿色。 */
@Composable
private fun CategoryButton(
    category: BillCategory,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    // 选中时底色 / 图标 / 文字一起过渡，点选不会"闪"一下。
    // 未选 = 透明（露出玻璃圆片）；选中 = 主色浅底
    val circleColor by animateColorAsState(
        targetValue = if (selected) GreenSoft else Color.Transparent,
        animationSpec = tween(durationMillis = 180),
        label = "categoryCircle",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) Green else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(durationMillis = 180),
        label = "categoryContent",
    )
    Column(
        modifier = modifier
            .pressScale(interaction, pressedScale = 0.93f)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .glassSurface(shape = CircleShape, level = GlassLevel.THIN, shadow = false)
                .background(circleColor, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(category.iconRes),
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(19.dp),
            )
        }
        Text(
            text = category.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = contentColor,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/** 渠道 chip：选中绿底白字。 */
@Composable
private fun PayChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val background by animateColorAsState(
        targetValue = if (selected) Green else MaterialTheme.colorScheme.surface,
        animationSpec = tween(durationMillis = 180),
        label = "chipBackground",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) Green else MaterialTheme.colorScheme.outlineVariant,
        animationSpec = tween(durationMillis = 180),
        label = "chipBorder",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(durationMillis = 180),
        label = "chipContent",
    )
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = contentColor,
        textAlign = TextAlign.Center,
        modifier = modifier
            .pressScale(interaction, pressedScale = 0.95f)
            .glassSurface(shape = RoundedCornerShape(11.dp), level = GlassLevel.THIN, shadow = false)
            .background(
                color = background,
                shape = RoundedCornerShape(11.dp),
            )
            .border(
                width = 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(11.dp),
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(vertical = 6.dp),
    )
}