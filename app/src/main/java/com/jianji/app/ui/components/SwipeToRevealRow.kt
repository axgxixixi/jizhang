package com.jianji.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.jianji.app.data.ledger.BillCategory
import com.jianji.app.data.ledger.LedgerEntry
import com.jianji.app.ui.theme.GlassLevel
import com.jianji.app.ui.theme.glassSurface
import com.jianji.app.ui.theme.glassTokens
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** 行的横向停留位置。 */
private enum class RevealValue { Collapsed, Expanded }

/** 滑开后露出的删除按钮宽度。 */
private val RevealButtonWidth = 88.dp

/** 删除按钮右侧的圆角半径，与列表里其他圆角元素一致；左侧是滑出的前沿，保持直角。 */
private val RevealButtonCorner = 16.dp

/** 删除按钮的形状：左边缘直角，右边缘圆角。 */
private val RevealButtonShape = RoundedCornerShape(
    topStart = 0.dp,
    topEnd = RevealButtonCorner,
    bottomEnd = RevealButtonCorner,
    bottomStart = 0.dp,
)

/** 点「删除」后整行滑出屏幕的时长。 */
private const val DELETE_EXIT_DURATION_MILLIS = 220

/** 滑出屏幕的缓动 `p^3`（easeInCubic）：起步慢、收尾快，像被抽走 */
private val DeleteExitEasing = Easing { fraction -> fraction * fraction * fraction }

/**
 * 可左滑露出删除按钮的一条账单（首页与账单页共用）。
 *
 * 只往左滑（[RevealValue.Expanded] 在负方向）：松手时超过一半就固定展开，否则弹回原位，
 * 阈值用的是 [AnchoredDraggableDefaults] 的默认值「动画距离的二分之一」。
 * 手势只认水平方向，页面上下滚动由父级 LazyColumn 接管，不会误触。
 *
 * 删除分两步：整行先向左滑出屏幕，再落库删除；
 * 删库失败会把这一行滑回原位并如实提示（[onDeleteFailed]），不会留下
 * 「看起来删掉了、其实还在库里」的状态。
 * 读屏用户不走手势，走 [BillRow] 上的「删除这笔记录」无障碍操作。
 *
 * @param expandedKey 当前滑开的那一条的 key，用于保证列表里同时只有一条是展开的。
 * @param onDelete 回调参数 `failure`：null = 删除成功（行保持滑出），
 *   非 null = 失败原因（行滑回并如实提示）。
 * @param pickerExpanded 分类选择条是否展开（见 [BillRow]）。
 * @param onTogglePicker 点击行：展开 / 收起分类选择条。
 * @param onCategorySelected 在分类选择条里选中某个分类。
 */
@Composable
fun SwipeToRevealRow(
    entry: LedgerEntry,
    rowKey: String,
    expandedKey: String?,
    onExpandedChange: (key: String, expanded: Boolean) -> Unit,
    onDelete: ((String?) -> Unit) -> Unit,
    onDeleteFailed: (String) -> Unit,
    modifier: Modifier = Modifier,
    pickerExpanded: Boolean = false,
    onTogglePicker: (() -> Unit)? = null,
    onCategorySelected: ((BillCategory) -> Unit)? = null,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val dragState = remember { AnchoredDraggableState(RevealValue.Collapsed) }

    // 两个锚点都是固定值、不随布局尺寸变化，放在副作用里更新即可；updateAnchors 自身是幂等的
    val anchors = remember(density) {
        val distance = with(density) { RevealButtonWidth.toPx() }
        DraggableAnchors {
            RevealValue.Collapsed at 0f
            RevealValue.Expanded at -distance
        }
    }
    SideEffect { dragState.updateAnchors(anchors) }

    // 点删除后整行滑出屏幕的位移：与拖动状态分开，互不干扰
    val exitOffset = remember { Animatable(0f) }
    var rowWidthPx by remember { mutableFloatStateOf(0f) }
    var deleting by remember { mutableStateOf(false) }

    // 拖动结算后把结果同步给列表：展开时告诉列表「开着的是我」
    LaunchedEffect(dragState.settledValue) {
        onExpandedChange(rowKey, dragState.settledValue == RevealValue.Expanded)
    }

    // 别的记录滑开了，我自动收起
    LaunchedEffect(expandedKey) {
        if (expandedKey != rowKey && dragState.settledValue == RevealValue.Expanded) {
            dragState.animateTo(RevealValue.Collapsed)
        }
    }

    val requestDelete: () -> Unit = {
        if (!deleting) {
            deleting = true
            scope.launch {
                exitOffset.animateTo(
                    targetValue = -rowWidthPx,
                    animationSpec = tween(DELETE_EXIT_DURATION_MILLIS, easing = DeleteExitEasing),
                )
                onDelete { failure ->
                    if (failure == null) {
                        onExpandedChange(rowKey, false)
                    } else {
                        // 滑回来并保持展开，用户可以再点一次
                        deleting = false
                        scope.launch {
                            exitOffset.animateTo(
                                targetValue = 0f,
                                animationSpec = tween(
                                    DELETE_EXIT_DURATION_MILLIS,
                                    easing = DeleteExitEasing,
                                ),
                            )
                        }
                        onDeleteFailed(failure)
                    }
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { rowWidthPx = it.width.toFloat() },
    ) {
        // 背景：右侧的红色删除按钮。行收起时被前景完全盖住，也收不到触摸事件。
        // 按卡片同样的 20dp 圆角裁切：否则折叠时前景卡片的圆角会露出红钮的两个边角
        // （表现为"删除按钮从卡片圆角里透出来"）。
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.CenterEnd,
        ) {            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(RevealButtonWidth)
                    .clip(RevealButtonShape)
                    .background(MaterialTheme.colorScheme.error)
                    .clickable(
                        enabled = !deleting,
                        onClickLabel = "删除这笔记录",
                        role = Role.Button,
                        onClick = requestDelete,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "删除",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onError,
                )
            }
        }

        // 前景：账单本体。offset 必须在 background 之前：
        // background 是绘制节点、不参与布局，排在 offset 后面才不会跟着滑动，
        // 那样行滑开后原位会留一块不透明底色，正好盖住红色按钮。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset {
                    // 偏移量在布局阶段读取，只走重绘不触发重组
                    val dragged = if (dragState.offset.isNaN()) 0f else dragState.offset
                    IntOffset((dragged + exitOffset.value).roundToInt(), 0)
                }
                // 必须**完全不透明**，否则会透出后面的红色删除按钮。
                //
                // 玻璃本身是半透明的（THICK 也只有 0.72），单独用 glassSurface 时
                // 红钮会隐约透上来——所以先垫一层不透明的玻璃填充色，再叠玻璃层：
                // 底色负责遮挡，高光与边缘光负责玻璃质感。
                .background(glassTokens.fill, RoundedCornerShape(20.dp))
                .glassSurface(
                    shape = RoundedCornerShape(20.dp),
                    level = GlassLevel.THICK,
                    shadow = false,
                )
                .anchoredDraggable(
                    state = dragState,
                    orientation = Orientation.Horizontal,
                    // 分类选择条展开时禁用左滑：那一排本身要横向滚动，
                    // 两个横向手势叠在一起会互相抢；收起后删除手势照旧
                    enabled = !deleting && !pickerExpanded,
                    flingBehavior = AnchoredDraggableDefaults.flingBehavior(state = dragState),
                ),
        ) {
            BillRow(
                entry = entry,
                // 每条记录是独立玻璃卡，卡内不再画分隔线（卡片间隙已经是分隔）
                showDivider = false,
                onDelete = requestDelete,
                pickerExpanded = pickerExpanded,
                onTogglePicker = onTogglePicker,
                onCategorySelected = onCategorySelected,
            )
        }
    }
}