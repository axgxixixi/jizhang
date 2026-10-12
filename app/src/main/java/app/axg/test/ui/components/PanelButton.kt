package app.axg.test.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.axg.test.ui.theme.Accent
import app.axg.test.ui.theme.InkDim
import app.axg.test.ui.theme.PaperBorder
import app.axg.test.ui.theme.PaperSurface

/**
 * 弹窗/面板底部按钮：纸质风格（描边灰字 / 实底白字），与设计稿的 重置·应用 一致。
 * 实底色默认墨绿；危险操作（如删除确认）传 [primaryColor] = Expense。
 */
@Composable
fun PanelButton(
    text: String,
    primary: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    primaryColor: Color = Accent,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(7.dp)
    if (primary) {
        Surface(
            onClick = onClick,
            enabled = enabled,
            shape = shape,
            color = if (enabled) primaryColor else primaryColor.copy(alpha = 0.4f),
            contentColor = Color.White,
            modifier = modifier,
        ) {
            Box(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
                Text(text, fontSize = 13.sp)
            }
        }
    } else {
        Surface(
            onClick = onClick,
            enabled = enabled,
            shape = shape,
            color = PaperSurface,
            border = BorderStroke(1.dp, PaperBorder),
            contentColor = InkDim,
            modifier = modifier,
        ) {
            Box(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
                Text(text, fontSize = 13.sp)
            }
        }
    }
}