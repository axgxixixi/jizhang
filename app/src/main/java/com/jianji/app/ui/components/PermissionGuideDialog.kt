package com.jianji.app.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 首次打开时的权限引导弹窗。
 *
 * 自动记账依赖「通知读取权限」，而它只能在系统设置里手动开启，应用内无法代劳。
 * 与其让用户自己发现「我的」页里的开关，不如第一次打开就说清楚：
 * 去哪里开、开了能得到什么。只弹一次，关掉或前往后都不再打扰。
 *
 * 容器与其余弹窗统一走 [JianjiDialog]。
 */
@Composable
fun PermissionGuideDialog(
    onOpenMe: () -> Unit,
    onDismiss: () -> Unit,
) {
    JianjiDialog(title = "先花十秒，让记账自动发生", onDismiss = onDismiss) {
        Text(
            text = "在「我的」里开启通知读取权限，微信和支付宝的每一笔收支，简记都会替你悄悄记下。",
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp),
        )
        JianjiDialogPrimaryButton(
            text = "去「我的」开启",
            onClick = onOpenMe,
            modifier = Modifier.padding(top = 16.dp),
        )
        // 次要出口：不强迫用户当场设置，关闭同样算「已展示」
        TextButton(
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "先逛逛",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
