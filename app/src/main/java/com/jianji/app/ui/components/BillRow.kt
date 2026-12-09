package com.jianji.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jianji.app.R
import com.jianji.app.data.ledger.BillCategory
import com.jianji.app.data.ledger.BillDirection
import com.jianji.app.data.ledger.LedgerEntry
import com.jianji.app.data.ledger.LedgerSource
import com.jianji.app.ui.theme.IncomeGold
import com.jianji.app.ui.theme.NeutralTagBg
import com.jianji.app.ui.theme.NeutralTagText
import com.jianji.app.ui.theme.PendingBadgeBg
import com.jianji.app.ui.theme.PendingBadgeFg
import com.jianji.app.ui.theme.GlassLevel
import com.jianji.app.ui.theme.glassSurface
import com.jianji.app.util.MoneyFormat
import com.jianji.app.util.TimeUtils
import kotlinx.coroutines.delay

/** 分类选择条展开 / 收起的时长。 */
private const val PICKER_ANIM_MILLIS = 220

/** 相邻分类 chip 的入场间隔：从左到右依次冒出来。 */
private const val PICKER_CHIP_STAGGER_MILLIS = 32L

/** 单个分类 chip 的入场时长。 */
private const val PICKER_CHIP_DURATION_MILLIS = 190

/**
 * 单条记录。
 *
 * 无障碍说明：整行合并为一个语义节点，读屏时输出
 * 「名称 · 分类 · 来源 · 时间 · 支出 18.50 元」，
 * 金额方向同时用符号（− / ＋）与文字表达，不只靠颜色区分。
 *
 * 左侧是双层图标：46dp 圆形渠道标（微信 / 支付宝 / 现金 / 银行卡用图标，
 * 手动 / 其他用色底字标），右下角叠 19dp 分类小徽标——扫一眼就知道钱花在哪类；
 * 「待确认」用暖橙底突出。
 *
 * 第二行的「分类 · 来源」来自 [LedgerEntry.subtitle]：未同步到服务端的行会带上
 * 「待上传」，让"还没传上去"这件事在列表里就看得见。
 *
 * **点一下任意一行**（[onTogglePicker]）会在行下方展开一排横向分类：
 * 待确认的记录是补一个分类，已有分类的是改掉它（当前分类高亮）。
 * 选中后交给 [onCategorySelected] 落库；展开 / 收起是高度 + 淡入淡出动画，
 * 各分类 chip 依次错开冒出来（见 [CategoryPickerRow]）。
 *
 * @param onDelete 传入后会在语义节点上挂一个「删除这笔记录」的无障碍操作，
 *   让读屏用户不必依赖左滑手势也能删除。
 * @param pickerExpanded 分类选择条是否展开。
 * @param onTogglePicker 点击行：展开 / 收起分类选择条。
 * @param onCategorySelected 在分类选择条里选中某个分类。
 */
@Composable
fun BillRow(
    entry: LedgerEntry,
    modifier: Modifier = Modifier,
    showDivider: Boolean = true,
    onDelete: (() -> Unit)? = null,
    pickerExpanded: Boolean = false,
    onTogglePicker: (() -> Unit)? = null,
    onCategorySelected: ((BillCategory) -> Unit)? = null,
) {
    val sourceLabel = entry.source.displayLabel(entry.sourceApp)
    val categoryLabel = entry.category.label
    val typeLabel = if (entry.isIncome) "收入" else "支出"
    val titleLabel = entry.displayTitle()
    val amountText = MoneyFormat.formatMinor(entry.amountCents)
    val timeText = TimeUtils.formatTimeOfDay(entry.occurredAt)
    val sign = if (entry.isIncome) "＋" else "−"

    // 任何一条记录都能点开分类条改类别：待确认的是「补一个分类」，
    // 已有分类的是「改掉它」。回调没接时不提供入口，组件保持可复用
    val canPickCategory = onTogglePicker != null && onCategorySelected != null
    val showPicker = canPickCategory && pickerExpanded

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // 先清语义、再挂点击：clearAndSetSemantics 清掉的是**内层**节点的语义，
                // clickable 放在它之后（内层）时手势照常工作、语义却不会多出一个
                // 空的"可点击"节点——整行始终只被读屏聚焦一次
                .clearAndSetSemantics {
                    contentDescription =
                        "$titleLabel，$categoryLabel，$sourceLabel，$timeText，$typeLabel $amountText 元"
                    if (canPickCategory) {
                        val toggle = requireNotNull(onTogglePicker)
                        // 读屏的点击动作说明随状态变化：展开时是收起，收起时按
                        // 「有没有分类」分成「设置分类 / 修改分类」
                        onClick(
                            label = when {
                                pickerExpanded -> "收起分类选择"
                                entry.category.isPending -> "设置分类"
                                else -> "修改分类"
                            },
                        ) {
                            toggle()
                            true
                        }
                    }
                    onDelete?.let { delete ->
                        customActions = listOf(
                            CustomAccessibilityAction("删除这笔记录") {
                                delete()
                                true
                            },
                        )
                    }
                }
                .then(
                    if (canPickCategory) {
                        Modifier.clickable(role = Role.Button, onClick = { onTogglePicker?.invoke() })
                    } else {
                        Modifier
                    },
                )
                // 左右内边距：每条记录是一块玻璃卡，内容不贴卡片边缘
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelBadge(source = entry.source, category = entry.category)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp),
            ) {
                Text(
                    text = titleLabel,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${entry.subtitle()} · $timeText",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Text(
                text = "$sign ¥$amountText",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                // 收入暖金 / 支出墨色：与 ＋/− 符号双通道表达方向
                color = if (entry.isIncome) IncomeGold else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                modifier = Modifier.padding(start = 8.dp),
            )
        }

        // 分类确认条：展开时把这一行「推进去」，下方让出一排横向分类。
        // 选中后 entry.category 不再是待确认，visible 转 false 自动收起
        AnimatedVisibility(
            visible = showPicker,
            enter = expandVertically(
                animationSpec = tween(PICKER_ANIM_MILLIS, easing = FastOutSlowInEasing),
            ) + fadeIn(animationSpec = tween(PICKER_ANIM_MILLIS)),
            exit = shrinkVertically(
                animationSpec = tween(PICKER_ANIM_MILLIS, easing = FastOutSlowInEasing),
            ) + fadeOut(animationSpec = tween(PICKER_ANIM_MILLIS / 2)),
        ) {
            CategoryPickerRow(
                isIncome = entry.isIncome,
                selected = entry.category,
                onSelect = { category ->
                    // 点已选中的那一个等于「算了」：直接收起，不重复落库
                    if (category == entry.category) onTogglePicker?.invoke()
                    else onCategorySelected?.invoke(category)
                },
            )
        }

        if (showDivider) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

/**
 * 记录下方展开的一排横向分类（可左右滑）。当前分类以主色实底高亮。
 *
 * 分类按记录方向过滤（与「记一笔」的宫格同一条规则），「待确认」本身不在选项里
 * ——点它等于没选。每个 chip 挂一点入场动画：淡入 + 轻微上浮 + 放大，
 * 按顺序错开 [PICKER_CHIP_STAGGER_MILLIS]，整排像依次亮起来。
 */
@Composable
private fun CategoryPickerRow(
    isIncome: Boolean,
    selected: BillCategory,
    onSelect: (BillCategory) -> Unit,
    modifier: Modifier = Modifier,
) {
    val direction = if (isIncome) BillDirection.INCOME else BillDirection.EXPENSE
    val choices = remember(direction) { BillCategory.choicesFor(direction) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, bottom = 11.dp)
            .clip(RoundedCornerShape(16.dp))
            .glassSurface(shape = RoundedCornerShape(16.dp), level = GlassLevel.THIN, shadow = false)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        choices.forEachIndexed { index, category ->
            PickerChip(
                category = category,
                index = index,
                selected = category == selected,
                onClick = { onSelect(category) },
            )
        }
    }
}

/**
 * 分类选择条里的一个 chip：圆角白底 + 分类图标 + 名称；
 * [selected] 时换主色实底，让"现在归在哪一类"一眼可见。
 */
@Composable
private fun PickerChip(
    category: BillCategory,
    index: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 每次展开都会重新组合（AnimatedVisibility 收起后内容离开组合），
    // 所以动画从头播放；错开的时间用 index 计算
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(index * PICKER_CHIP_STAGGER_MILLIS)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(PICKER_CHIP_DURATION_MILLIS, easing = FastOutSlowInEasing),
        )
    }
    // 选中态的颜色切换比入场动画慢一点，点下去能看清是哪一项被选中。
    // 未选中 = 透明（露出玻璃胶囊本体）；选中 = 主色实底
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = 160),
        label = "pickerChipContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = tween(durationMillis = 160),
        label = "pickerChipContent",
    )

    Row(
        modifier = modifier
            // 只在绘制层读动画值：不触发重组与重新布局
            .graphicsLayer {
                val p = progress.value
                alpha = p
                val scale = 0.86f + 0.14f * p
                scaleX = scale
                scaleY = scale
                translationY = (1f - p) * 10.dp.toPx()
            }
            .clip(RoundedCornerShape(99.dp))
            // 玻璃胶囊：未选 = 玻璃薄层；选中 = 叠主色实底（保留边缘光）
            .glassSurface(
                shape = RoundedCornerShape(99.dp),
                level = GlassLevel.THIN,
                shadow = false,
            )
            .background(containerColor)
            // 读屏：选中态单独播报，不必靠颜色分辨
            .semantics { this.selected = selected }
            .clickable(
                role = Role.Button,
                onClickLabel = if (selected) "当前分类${category.label}" else "归到${category.label}",
                onClick = onClick,
            )
            .padding(start = 9.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(category.iconRes),
            contentDescription = null,
            tint = if (selected) contentColor else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = category.label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            modifier = Modifier.padding(start = 5.dp),
        )
    }
}

/**
 * 双层图标：46dp 圆形渠道标 + 右下角（略出界 3dp）19dp 分类小徽标。
 * 渠道含义同时由副标题文字表达，分类同理——不依赖颜色与图形辨识。
 */
@Composable
private fun ChannelBadge(
    source: LedgerSource,
    category: BillCategory,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.size(46.dp)) {
        when (source) {
            LedgerSource.WECHAT -> Image(
                painter = painterResource(R.drawable.ic_wechat),
                // 整行的语义节点已包含来源文字，图标不重复播报
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
            )

            LedgerSource.ALIPAY -> Image(
                painter = painterResource(R.drawable.ic_alipay),
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
            )

            LedgerSource.CASH -> Image(
                painter = painterResource(R.drawable.cash),
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
            )

            LedgerSource.CARD -> Image(
                painter = painterResource(R.drawable.bank_card),
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
            )

            // 手动 / 其他：没有图标素材，用色底圆 + 字标
            else -> {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(NeutralTagBg, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = source.tag,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = NeutralTagText,
                    )
                }
            }
        }

        CategoryBadge(
            category = category,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 3.dp, y = 3.dp),
        )
    }
}

/** 分类小徽标：白底圆 + 分类图标；「待确认」用暖橙底突出。 */
@Composable
private fun CategoryBadge(category: BillCategory, modifier: Modifier = Modifier) {
    val pending = category.isPending
    Box(
        modifier = modifier
            .size(19.dp)
            .background(if (pending) PendingBadgeBg else MaterialTheme.colorScheme.surface, CircleShape)
            .border(1.5.dp, MaterialTheme.colorScheme.background, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(category.iconRes),
            contentDescription = null,
            tint = if (pending) PendingBadgeFg else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(11.dp),
        )
    }
}