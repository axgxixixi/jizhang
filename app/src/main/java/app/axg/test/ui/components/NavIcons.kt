package app.axg.test.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke

/**
 * 底部导航的自绘线条图标（24dp 画布、纯 Canvas，不用图片也不引图标库）。
 *
 * 两个函数都按"线宽 1.8 / 圆头端点"的比例画（u = 1dp 单位），
 * 与整体细线条风格一致。
 */

/** 「记录」：列表符号——三行"圆点 + 横线"。 */
@Composable
fun LedgerNavIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val u = size.minDimension / 24f
        val strokeW = 1.8f * u
        listOf(6f, 12f, 18f).forEach { cy ->
            drawCircle(color, radius = 1.3f * u, center = Offset(5f * u, cy * u))
            drawLine(
                color = color,
                start = Offset(10f * u, cy * u),
                end = Offset(19f * u, cy * u),
                strokeWidth = strokeW,
                cap = StrokeCap.Round,
            )
        }
    }
}

/** 「我的」：人形——头部圆 + 肩膀弧。 */
@Composable
fun ProfileNavIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val u = size.minDimension / 24f
        val strokeW = 1.8f * u
        drawCircle(
            color = color,
            radius = 3.2f * u,
            center = Offset(12f * u, 8f * u),
            style = Stroke(width = strokeW),
        )
        // 0° → 180° 顺时针经过下方，得到"∪"形肩膀
        val r = 6f * u
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(12f * u - r, 20f * u - r),
            size = Size(2 * r, 2 * r),
            style = Stroke(width = strokeW, cap = StrokeCap.Round),
        )
    }
}