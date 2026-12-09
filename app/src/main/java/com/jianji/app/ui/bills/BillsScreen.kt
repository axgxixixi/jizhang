package com.jianji.app.ui.bills

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jianji.app.R
import com.jianji.app.data.BILL_PAGE_SIZE
import com.jianji.app.data.ledger.DayGrouping
import com.jianji.app.data.ledger.LedgerListRow
import com.jianji.app.ui.components.DayHeaderRow
import com.jianji.app.ui.components.SwipeToRevealRow
import com.jianji.app.ui.theme.AccentGreen
import com.jianji.app.ui.theme.GlassLevel
import com.jianji.app.ui.theme.glassSurface
import java.util.TimeZone

/** 触底加载的触发距离（设计稿：距底约 240px 时请求下一页）。 */
private val LoadMoreThreshold = 240.dp

/**
 * 账单页：打开就是全量列表（默认「全部」），无统计框。
 *
 * - 右上「筛选」下拉面板（时间 / 类别 / 类型 + 自定义日期），生效条件数显示为角标；
 * - 滚动分页：每页 20 条，距底 240dp 自动加载下一页；
 *   加载中骨架屏、到底显示「已加载全部 N 笔」、空结果有专门空状态；
 * - 日期分组头吸顶并带当日支出小计；跨页同日天然合并（DayGrouping 按自然日分组）。
 */
@Composable
fun BillsScreen(
    viewModel: BillsViewModel,
    onDeleteFailed: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** 底部导航重复点击当前页签时递增；> 0 后每次变化都滚回顶部。 */
    scrollToTopTick: Int = 0,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()

    var panelOpen by remember { mutableStateOf(false) }
    var expandedBillKey by remember { mutableStateOf<String?>(null) }
    // 当前展开分类选择条的那一条（待确认记录再次点击）；一次只开一条
    var categoryPickerKey by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(scrollToTopTick) {
        if (scrollToTopTick > 0) {
            listState.animateScrollToItem(0)
        }
    }

    // 已加载条目 → 行列表（日期分组头 + 小计）；跨页同日合并由分组天然完成
    val rows = remember(state.entries) {
        DayGrouping.rows(state.entries, System.currentTimeMillis(), TimeZone.getDefault())
    }

    // 触底加载：距底 [LoadMoreThreshold] 内触发（重复触发由 ViewModel 状态拦住）
    val density = LocalDensity.current
    val thresholdPx = remember(density) { with(density) { LoadMoreThreshold.toPx() } }
    val nearBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull() ?: return@derivedStateOf false
            info.viewportEndOffset - (last.offset + last.size) < thresholdPx
        }
    }
    LaunchedEffect(nearBottom, state.entries.size, state.endReached) {
        if (nearBottom) viewModel.loadMore()
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 32.dp),
    ) {
        item(key = "topbar") {
            BillsTopBar(
                filter = filter,
                panelOpen = panelOpen,
                onToggleFilter = { panelOpen = !panelOpen },
                onDismissPanel = { panelOpen = false },
                onApplyFilter = { next -> viewModel.applyFilter(next) },
            )
        }

        // （标题区与列表之间不画分隔线：卡片化之后列表行自带间隙）

        if (rows.isEmpty()) {
            when {
                state.loading -> item(key = "loading") { LoadingBlock() }
                state.empty -> item(key = "empty") { EmptyBills() }
            }
        }

        rows.forEach { row ->
            when (row) {
                is LedgerListRow.DayHeader -> stickyHeader(key = row.key) {
                    DayHeaderRow(label = row.label, expenseCents = row.expenseCents)
                }

                is LedgerListRow.Bill -> item(key = row.key) {
                    Box(modifier = Modifier.padding(vertical = 3.dp)) {
                        SwipeToRevealRow(
                            entry = row.entry,
                            rowKey = row.key,
                            expandedKey = expandedBillKey,
                            onExpandedChange = { key, expanded ->
                                expandedBillKey =
                                    if (expanded) key else expandedBillKey?.takeIf { it != key }
                                // 滑开删除按钮时收起分类选择条，两个展开态不同时出现
                                if (expanded) categoryPickerKey = null
                            },
                            onDelete = { onResult -> viewModel.deleteEntry(row.entry, onResult) },
                            onDeleteFailed = onDeleteFailed,
                            // 点击任意记录展开横向分类条改类别（一次只开一条）；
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

        if (rows.isNotEmpty()) {
            item(key = "footer") { LoadFooter(state = state) }
        }
    }
}

/** 顶栏：眉标 + 标题 + 右侧「筛选」按钮（含下拉面板）。 */
@Composable
private fun BillsTopBar(
    filter: BillFilterState,
    panelOpen: Boolean,
    onToggleFilter: () -> Unit,
    onDismissPanel: () -> Unit,
    onApplyFilter: (BillFilterState) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "每一笔都有迹可循",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "账单",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 3.dp),
            )
        }

        Box {
            FilterButton(
                activeCount = filter.activeCount,
                open = panelOpen,
                onClick = onToggleFilter,
            )
            if (panelOpen) {
                Popup(
                    alignment = Alignment.BottomEnd,
                    offset = IntOffset(0, with(LocalDensity.current) { 8.dp.roundToPx() }),
                    onDismissRequest = onDismissPanel,
                    properties = PopupProperties(focusable = true),
                ) {
                    BillFilterPanel(
                        filter = filter,
                        onDone = { next ->
                            // 「完成」= 应用草稿 + 关闭面板；点面板外关闭（onDismissRequest）则草稿作废
                            onApplyFilter(next)
                            onDismissPanel()
                        },
                    )
                }
            }
        }
    }
}

/** 「筛选」按钮：漏斗 + 文案 + 生效条件数角标 + chevron（展开时朝上）。 */
@Composable
private fun FilterButton(
    activeCount: Int,
    open: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (open) 270f else 90f,
        animationSpec = tween(220),
        label = "filterChevron",
    )
    Row(
        modifier = modifier
            .glassSurface(shape = RoundedCornerShape(99.dp), level = GlassLevel.REGULAR)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 14.dp, end = 9.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_filter),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = "筛选",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 6.dp),
        )
        if (activeCount > 0) {
            Box(
                modifier = Modifier
                    .padding(start = 6.dp)
                    .size(17.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "$activeCount",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(start = 4.dp)
                .size(13.dp)
                .graphicsLayer { rotationZ = chevronRotation },
        )
    }
}

/** 首屏加载：转圈 + 文案 + 3 行骨架（脉冲）。 */
@Composable
private fun LoadingBlock(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 20.dp, bottom = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(20.dp),
            strokeWidth = 2.5.dp,
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )
        Text(
            text = "正在从本地账本加载…",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
        )
        repeat(3) { SkeletonRow() }
    }
}

@Composable
private fun SkeletonRow(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.5f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
        label = "skeletonAlpha",
    )
    // 骨架行与真实行同形：玻璃卡 + 圆角 + 相同的内外边距，切换时不会跳
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .glassSurface(shape = RoundedCornerShape(20.dp), level = GlassLevel.THICK, shadow = false)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha), CircleShape),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.45f)
                    .height(13.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha), RoundedCornerShape(8.dp)),
            )
            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .fillMaxWidth(0.3f)
                    .height(11.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha), RoundedCornerShape(8.dp)),
            )
        }
    }
}

/** 列表底部：翻页转圈 / 总量脚注 / 继续下滑提示。 */
@Composable
private fun LoadFooter(state: BillsUiState, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            state.loadingMore -> Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
                Text(
                    text = "正在加载…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            state.endReached -> Text(
                text = "— 已加载全部 ${state.total} 笔 · 每页 $BILL_PAGE_SIZE 条 —",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            else -> Text(
                text = "已显示 ${state.entries.size} / ${state.total} 笔 · 继续下滑加载更多",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 空状态：明确说清「没有数据」而不是留白屏。 */
@Composable
private fun EmptyBills(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 56.dp, bottom = 60.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .glassSurface(shape = CircleShape, level = GlassLevel.REGULAR),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_nav_bill),
                contentDescription = null,
                tint = AccentGreen,
                modifier = Modifier.size(30.dp),
            )
        }
        Text(
            text = "这段时间还没有账单",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 14.dp),
        )
        Text(
            text = "换个时间范围看看，或先去记一笔",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 5.dp),
        )
    }
}