package com.jianji.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** 浮入的起始下移量（从下方 24dp 处浮到位）。 */
private val EntranceRiseOffset = 24.dp

/** 单块浮入时长。 */
private const val ENTRANCE_DURATION_MILLIS = 300

/** 相邻块启动的间隔：首页内容依次登场的节奏。 */
private const val ENTRANCE_STAGGER_MILLIS = 60L

/**
 * 启动页揭示完成后，首页各块的「从下往上依次浮上来」（淡入 + 上浮 24dp）。
 *
 * 只在启动流程中播一次：
 * - 组合时 [started] 已是 true（旋转重建、切页签回来、揭示早已完成）→ 直接呈现
 *   最终状态，不重播（这也让懒加载的列表项滚到时天然就是可见的）；
 * - [started] 由 false 变 true 的那一刻起，第 [index] 块延迟 index×60ms 后开始浮入。
 *
 * 动画值在 graphicsLayer 内读取：每帧只更新绘制层，不触发重组与重新布局；
 * translationY 是绘制变换，触摸命中测试会跟随变换后的坐标，不影响滑动手势。
 */
@Composable
fun Modifier.entranceRise(started: Boolean, index: Int): Modifier {
    val progress = remember { Animatable(if (started) 1f else 0f) }
    LaunchedEffect(started) {
        if (started && progress.value < 1f) {
            delay(index * ENTRANCE_STAGGER_MILLIS)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(ENTRANCE_DURATION_MILLIS, easing = FastOutSlowInEasing),
            )
        }
    }
    return graphicsLayer {
        val p = progress.value
        alpha = p
        translationY = (1f - p) * EntranceRiseOffset.toPx()
    }
}