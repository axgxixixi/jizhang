package com.jianji.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import com.jianji.app.util.MoneyFormat
import kotlin.math.roundToLong
import kotlinx.coroutines.launch

/**
 * 会「滚动」到新值的金额文字。
 *
 * 复刻原型 code.html 里 `bump()` 的数字补间：金额变化时用 680ms、easeOutCubic
 * 从旧值滚到新值；传了 [highlightColor] 时再叠一次强调色高亮
 * （原型 `.sub b.flash`：900ms，其中 30% 处最亮）。
 *
 * 金额本身始终以整数分参与计算，滚动只影响「显示」：中间帧换算成 Float
 * 最多差不到 1 分，一旦滚到目标值就立刻回到精确值，所以界面上不会出现
 * 对不上账的数字。
 *
 * @param highlightColor 变化时闪一下的颜色，不传则只滚动不闪。
 */
@Composable
fun RollingAmountText(
    amountMinor: Long,
    color: Color,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    fontWeight: FontWeight? = null,
    fontSize: TextUnit? = null,
    highlightColor: Color? = null,
) {
    // 承载滚动中的值。初值就是当前金额，所以首次组合、列表回收后重建都不会播动画
    val roll = remember { Animatable(amountMinor.toFloat()) }
    val highlight = remember { Animatable(0f) }

    LaunchedEffect(amountMinor) {
        val target = amountMinor.toFloat()
        // 值没变（首次组合、回收重建）就不播；滚到一半被打断时，这里会接着滚向新目标
        if (roll.value == target) return@LaunchedEffect

        if (highlightColor != null) {
            launch {
                highlight.snapTo(0f)
                highlight.animateTo(1f, tween(FLASH_RISE_MILLIS, easing = FlashEasing))
                highlight.animateTo(0f, tween(FLASH_FALL_MILLIS, easing = FlashEasing))
            }
        }
        roll.animateTo(target, tween(ROLL_DURATION_MILLIS, easing = RollEasing))
    }

    // 只有当浮点值正好落在目标上时才用精确的整数分；滚动中间的帧允许不到 1 分的显示误差
    val shownMinor =
        if (roll.value == amountMinor.toFloat()) amountMinor else roll.value.roundToLong()

    Text(
        text = MoneyFormat.formatMinorWithSymbol(shownMinor),
        modifier = modifier,
        color = if (highlightColor != null) lerp(color, highlightColor, highlight.value) else color,
        fontSize = fontSize ?: TextUnit.Unspecified,
        fontWeight = fontWeight,
        style = style,
    )
}

/** 原型 `bump()` 里的补间时长 `tw(..., 680, ...)` */
private const val ROLL_DURATION_MILLIS = 680

/** 原型 `.sub b.flash` 的 `animation: flash .9s`，其中 30% 那一帧最亮 */
private const val FLASH_RISE_MILLIS = 270
private const val FLASH_FALL_MILLIS = 630

/** 原型补间的缓动 `1-(1-p)^3`（easeOutCubic） */
private val RollEasing = Easing { fraction ->
    val rest = 1f - fraction
    1f - rest * rest * rest
}

/** CSS 动画默认的缓动 `ease`，即 cubic-bezier(.25,.1,.25,1) */
private val FlashEasing = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)