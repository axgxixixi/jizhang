package com.jianji.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jianji.app.R
import com.jianji.app.data.MonthSummary
import com.jianji.app.data.budget.BudgetRules
import com.jianji.app.data.ledger.DayGrouping
import com.jianji.app.data.ledger.LedgerListRow
import com.jianji.app.ui.components.DayHeaderRow
import com.jianji.app.ui.components.RollingAmountText
import com.jianji.app.ui.components.SwipeToRevealRow
import com.jianji.app.ui.components.entranceRise
import com.jianji.app.ui.theme.AccentGreen
import com.jianji.app.ui.theme.BudgetBarGold
import com.jianji.app.ui.theme.GlassLevel
import com.jianji.app.ui.theme.GreenOnDark
import com.jianji.app.ui.theme.GreenSoft
import com.jianji.app.ui.theme.HeroGreenDeep
import com.jianji.app.ui.theme.HeroGreenMid
import com.jianji.app.ui.theme.HeroGreenTop
import com.jianji.app.ui.theme.glassSurface
import com.jianji.app.util.MoneyFormat
import java.util.TimeZone

/**
 * 首页（原「记账页」的后继）。
 *
 * 结构：标题 → 本月概览 hero 卡（含预算进度）→「最近记录」（最近 7 天内
 * 最多 10 条，日期分组头吸顶带当日小计）→ 底部 78dp 安全垫高（FAB 不遮挡最后一行）。
 *
 * 列表支持左滑删除（一次只开一条）；「账单 ›」快捷入口跳到账单 Tab，
 * 主入口仍是底部导航。
 */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenBills: () -> Unit,
    onDeleteFailed: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** 底部导航重复点击当前页签时递增；> 0 后每次变化都滚回顶部。 */
    scrollToTopTick: Int = 0,
    /** 启动页揭示完成后的入场信号：各块依次浮上来（见 [entranceRise]）。默认 true = 不播入场。 */
    entranceStarted: Boolean = true,
) {
    val summary by viewModel.monthSummary.collectAsStateWithLifecycle()
    val recent by viewModel.recent.collectAsStateWithLifecycle()
    val budget by viewModel.budget.collectAsStateWithLifecycle()
    val dateLabel by viewModel.dateLabel.collectAsStateWithLifecycle()

    val listState = rememberLazyListState()
    LaunchedEffect(scrollToTopTick) {
        if (scrollToTopTick > 0) {
            listState.animateScrollToItem(0)
        }
    }

    // 回到前台补一次刷新（服务端可能在别处有变化）；失败静默，已有数据继续显示
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshOnResume()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 最近记录 → 行列表（日期分组头 + 当日小计）；「今天/昨天」标签随渲染保持新鲜
    val rows = remember(recent) {
        DayGrouping.rows(recent, System.currentTimeMillis(), TimeZone.getDefault())
    }

    // 当前滑开删除按钮的那一条：由列表统一持有，保证一次只展开一条
    var expandedBillKey by remember { mutableStateOf<String?>(null) }
    // 当前展开分类选择条的那一条：同样一次只开一条；选完 / 记录不再是待确认即收起
    var categoryPickerKey by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 32.dp),
    ) {
        // 启动入场：0 标题 / 1 hero 卡 / 2「最近记录」标题 / 3 列表整体，
        // 依次间隔 60ms 浮上来（[entranceRise]；非启动场景 entranceStarted 直接为 true，不播）
        item(key = "header") {
            HomeHeader(dateLabel = dateLabel, modifier = Modifier.entranceRise(entranceStarted, 0))
        }

        item(key = "hero") {
            HeroCard(
                summary = summary,
                budget = budget,
                modifier = Modifier.entranceRise(entranceStarted, 1),
            )
        }

        item(key = "recent-title") {
            RecentTitle(
                onOpenBills = onOpenBills,
                modifier = Modifier.entranceRise(entranceStarted, 2),
            )
        }

        if (rows.isEmpty()) {
            item(key = "empty") {
                EmptyHint(modifier = Modifier.entranceRise(entranceStarted, 3))
            }
        }

        rows.forEach { row ->
            when (row) {
                is LedgerListRow.DayHeader -> stickyHeader(key = row.key) {
                    Box(Modifier.fillMaxWidth().entranceRise(entranceStarted, 3)) {
                        DayHeaderRow(label = row.label, expenseCents = row.expenseCents)
                    }
                }

                is LedgerListRow.Bill -> item(key = row.key) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .entranceRise(entranceStarted, 3)
                            // 每条记录是一块玻璃卡：左右留 2dp 让玻璃边缘光透出背景
                            .padding(vertical = 3.dp),
                    ) {
                        SwipeToRevealRow(
                            entry = row.entry,
                            rowKey = row.key,
                            expandedKey = expandedBillKey,
                            onExpandedChange = { key, expanded ->
                                // 展开时接管；收起时只有「当前展开的是我」才清空，
                                // 避免收起动作把别人的展开状态抹掉
                                expandedBillKey =
                                    if (expanded) key else expandedBillKey?.takeIf { it != key }
                                // 滑开删除按钮时收起分类选择条，两个展开态不同时出现
                                if (expanded) categoryPickerKey = null
                            },
                            onDelete = { onResult -> viewModel.deleteEntry(row.entry, onResult) },
                            onDeleteFailed = onDeleteFailed,
                            // 点击任意记录展开横向分类条改类别（一次只开一条）。
                            // 滑开删除按钮时顺手收起分类条，两个展开态不打架
                            pickerExpanded = categoryPickerKey == row.key,
                            onTogglePicker = {
                                expandedBillKey = null
                                categoryPickerKey =
                                    if (categoryPickerKey == row.key) null else row.key
                            },
                            onCategorySelected = { category ->
                                categoryPickerKey = null
                                viewModel.updateCategory(row.entry, category, onDeleteFailed)
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 顶栏：眉标 + 标题 + 日期胶囊。 */
@Composable
private fun HomeHeader(dateLabel: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "今天，记了什么",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        Text(
            text = dateLabel,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .glassSurface(
                    shape = RoundedCornerShape(12.dp),
                    level = GlassLevel.THIN,
                    shadow = false,
                )
                .padding(horizontal = 11.dp, vertical = 8.dp),
        )
    }
}

/**
 * 本月概览卡：玻璃卡 + 冷灰蓝渐变底上的大号支出金额 + 收入 / 结余两列 + 预算进度行。
 *
 * 三个数字都是 [RollingAmountText]：记账或删除后金额会在 680ms 内滚到新值，
 * 收入与结余还会闪一下高亮，让「金额变了」这件事看得见。
 * 未设置预算时不显示进度行（「我的」页有设置引导）。
 *
 * 玻璃版：卡体是厚玻璃，叠一层中性冷色渐变（不再是深绿实底），
 * 文字仍用浅色，在冷灰底上对比度足够。
 */
@Composable
private fun HeroCard(
    summary: MonthSummary,
    budget: BudgetRules.BudgetProgress,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .glassSurface(shape = RoundedCornerShape(24.dp), level = GlassLevel.THICK),
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.linearGradient(
                        colors = listOf(HeroGreenTop, HeroGreenMid, HeroGreenDeep),
                    ),
                )
                .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(GreenSoft, CircleShape),
                )
                Text(
                    text = "本月支出",
                    style = MaterialTheme.typography.labelMedium,
                    color = GreenOnDark,
                    modifier = Modifier.padding(start = 7.dp),
                )
            }

            RollingAmountText(
                amountMinor = summary.expenseMinor,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 40.sp,
                modifier = Modifier.padding(top = 8.dp, bottom = 14.dp),
            )

            HorizontalDivider(color = Color(0x33FFFFFF))

            Row(modifier = Modifier.padding(top = 12.dp)) {
                HeroMetric(
                    label = "本月收入",
                    amountMinor = summary.incomeMinor,
                    // 收入是浅黄绿，闪到纯白更亮一档
                    valueColor = com.jianji.app.ui.theme.IncomeOnDark,
                    highlightColor = Color.White,
                    modifier = Modifier.weight(1f),
                )
                HeroMetric(
                    label = "结余",
                    amountMinor = summary.balanceMinor,
                    valueColor = Color.White,
                    // 结余本来是纯白，闪到收入那一档浅黄绿
                    highlightColor = com.jianji.app.ui.theme.IncomeOnDark,
                    modifier = Modifier.weight(1f),
                )
            }

            if (budget.configured) {
                BudgetRow(budget = budget, modifier = Modifier.padding(top = 14.dp))
            }
        }
    }
}

/** hero 卡内的预算进度行：「月预算 ¥2,000」+「已用 12% · 还剩 ¥1,767.06」+ 金色进度条。 */
@Composable
private fun BudgetRow(budget: BudgetRules.BudgetProgress, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "月预算 " + MoneyFormat.formatMinorWithSymbol(budget.targetCents),
                style = MaterialTheme.typography.labelSmall,
                color = GreenOnDark,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (budget.exceeded) {
                    "已用 ${budget.percent}% · 已超出 " +
                        MoneyFormat.formatMinorWithSymbol(-budget.remainingCents)
                } else {
                    "已用 ${budget.percent}% · 还剩 " +
                        MoneyFormat.formatMinorWithSymbol(budget.remainingCents)
                },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
        }
        LinearProgressIndicator(
            progress = { budget.ratio },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 7.dp)
                .height(6.dp),
            color = BudgetBarGold,
            trackColor = Color(0x38FFFFFF),
        )
    }
}

@Composable
private fun HeroMetric(
    label: String,
    amountMinor: Long,
    valueColor: Color,
    highlightColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = GreenOnDark,
        )
        RollingAmountText(
            amountMinor = amountMinor,
            color = valueColor,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            highlightColor = highlightColor,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** 「最近记录」标题行 +「账单 ›」快捷入口。 */
@Composable
private fun RecentTitle(onOpenBills: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 22.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "最近记录",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        Row(
            modifier = Modifier
                .clickable(role = Role.Button, onClick = onOpenBills)
                .padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "全部账单",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = AccentGreen,
            )
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = AccentGreen,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/** 没有记录时的引导文案：只提示去哪儿记，不展示任何示例数据。 */
@Composable
private fun EmptyHint(modifier: Modifier = Modifier) {
    Text(
        text = "点击 ＋ 号，开始你的记录吧",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 34.dp, bottom = 12.dp),
    )
}