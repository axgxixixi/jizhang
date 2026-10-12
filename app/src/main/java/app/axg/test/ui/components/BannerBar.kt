package app.axg.test.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.axg.test.ui.theme.DangerSoft
import app.axg.test.ui.theme.Expense

/**
 * 软红底错误横幅（带关闭）。用于"有缓存数据时的网络错误"这类
 * 不打断操作、只在顶部提示一次的场景。
 */
@Composable
fun BannerBar(text: String, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = DangerSoft,
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                fontSize = 13.sp,
                color = Expense,
                modifier = Modifier.weight(1f),
            )
            Surface(
                onClick = onDismiss,
                shape = CircleShape,
                color = DangerSoft,
                contentColor = Expense,
            ) {
                Box(Modifier.padding(6.dp)) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "关闭提示",
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}