package com.jianji.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/**
 * 按压反馈：按下缩到 [pressedScale]，松手用弹簧回弹。
 *
 * 项目全局 `LocalIndication = NoIndication`（自绘组件没有涟漪），
 * 这个 Modifier 给按钮补上即时反馈。只走绘制层（graphicsLayer），
 * 不触发重新布局，因此可以安全地加在 `weight` 之后。
 *
 * 用法：同一条 [interactionSource] 同时交给它和 `clickable`，
 * 点击态才会被感知到。
 */
@Composable
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.96f,
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        // 按下要快（跟手），松手稍微弹一下，避免"黏住"的感觉
        animationSpec = if (pressed) {
            tween(durationMillis = 90)
        } else {
            spring(dampingRatio = 0.55f, stiffness = 650f)
        },
        label = "pressScale",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
