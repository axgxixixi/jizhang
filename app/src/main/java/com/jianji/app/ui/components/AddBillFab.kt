package com.jianji.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.jianji.app.R
import com.jianji.app.ui.theme.GlassLevel
import com.jianji.app.ui.theme.glassSurface
import kotlinx.coroutines.launch

/** 按下时缩到多小（0.92 = 轻微内收，不夸张）。 */
private const val PRESS_SCALE = 0.92f

/** 按下收小的时长（要快，手指一落就有反馈）。 */
private const val PRESS_IN_MILLIS = 90

/** 按下时图标侧转的角度（＋ 好像被"按歪"了一点，松开弹正）。 */
private const val PRESS_ICON_ROTATION = 18f

/** 点击后扩散一圈的时长。 */
private const val BURST_MILLIS = 420

/** 点击后扩散圈的最终放大倍率。 */
private const val BURST_SCALE = 1.9f

/** 扩散圈的起始不透明度（再高就抢主体了）。 */
private const val BURST_ALPHA = 0.26f

/** FAB 直径（对齐 M3 标准 FAB 的 56dp）。 */
private val FabSize = 56.dp

/**
 * 「记一笔」FAB（首页 / 账单页右下角）。
 *
 * 全局 `LocalIndication` 被换成了 [com.jianji.app.ui.theme.NoIndication]
 * （自绘组件不要方形调试涟漪），所以这里自己给按下反馈：
 *
 * 1. **按下**：按钮在 90ms 内收小到 [PRESS_SCALE]，图标同时侧转
 *    [PRESS_ICON_ROTATION]°——指尖一落就知道点上了；
 * 2. **松开**：走弹簧回弹（带一点过冲），不是生硬的线性回位；
 * 3. **点击成立**：从按钮中心向外交出一圈半透明圆环，扩散到
 *    [BURST_SCALE] 倍并淡出，像"弹层的门被推开"；
 * 4. 启动流程里的浮入（[entranceRise]）由调用方通过 [modifier] 传入——
 *    它作用于整个 Box，和按压动画互不干扰。
 *
 * 所有动画值都只在 `graphicsLayer` 里读取：每帧只更新绘制层，
 * 不触发重组与重新布局。
 */
@Composable
fun AddBillFab(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    // 显式把交互源交给 FAB：按压状态从这里来（同时保留 M3 自带的形状涟漪）
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    // 按压缩放：按下快速收，松开弹簧回弹（dampingRatio < 1 才有轻微过冲）
    val pressScale = remember { Animatable(1f) }
    LaunchedEffect(pressed) {
        if (pressed) {
            pressScale.animateTo(
                targetValue = PRESS_SCALE,
                animationSpec = tween(PRESS_IN_MILLIS, easing = FastOutLinearInEasing),
            )
        } else {
            pressScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        }
    }

    // 图标侧转：与缩放分开一条弹簧，回弹时比外壳稍慢一点，看起来有"惯性"
    val iconRotation = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        iconRotation.animateTo(
            targetValue = if (pressed) PRESS_ICON_ROTATION else 0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium,
            ),
        )
    }

    // 点击扩散圈：0 → 1 播一遍；从 0 起步让重复点击每次都从头扩散
    val burst = remember { Animatable(0f) }

    // 外层 Box 必须有确定尺寸：两个子项都用 matchParentSize（不参与父尺寸计算），
    // 不给尺寸的话整个 FAB 会塌成 0×0（原 M3 FloatingActionButton 自带 56dp 固有尺寸）
    Box(
        modifier = modifier.size(FabSize),
        contentAlignment = Alignment.Center,
    ) {
        // 扩散圈：垫在按钮下层、与按钮同尺寸；平时被不透明的按钮完全遮住，
        // 只有动画期间放大的部分才露出来
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    val p = burst.value
                    val s = 1f + (BURST_SCALE - 1f) * p
                    scaleX = s
                    scaleY = s
                    alpha = BURST_ALPHA * (1f - p)
                }
                .background(MaterialTheme.colorScheme.primary, CircleShape),
        )

        // 玻璃 FAB：主色实心玻璃（高不透明度保证白色 ＋ 号可读）+ 边缘光
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = pressScale.value
                    scaleY = pressScale.value
                }
                .glassSurface(shape = CircleShape, level = GlassLevel.THICK)
                // 主色铺底：玻璃体染成主色（保留玻璃的高光与边缘光）
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.88f), CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = {
                        // 先起扩散再回调：弹层出现的那一帧，圈已经在往外走了
                        scope.launch {
                            burst.snapTo(0f)
                            burst.animateTo(1f, tween(BURST_MILLIS, easing = FastOutSlowInEasing))
                        }
                        onClick()
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_add),
                contentDescription = "记一笔",
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.graphicsLayer { rotationZ = iconRotation.value },
            )
        }
    }
}
