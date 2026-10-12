package app.axg.test.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.axg.test.ui.theme.Ink

/** 底部轻提示（"已记一笔" / "已上传 3 条"）。 */
@Composable
fun ToastBar(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = Ink,
        contentColor = androidx.compose.ui.graphics.Color.White,
    ) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 9.dp)) {
            Text(text, fontSize = 13.sp)
        }
    }
}