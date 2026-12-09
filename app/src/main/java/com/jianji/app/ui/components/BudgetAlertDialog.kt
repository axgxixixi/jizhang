package com.jianji.app.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jianji.app.notification.BudgetAlert

/**
 * 预算达标提醒弹窗（App 内反馈，与系统通知同一份文案）。
 *
 * 只有一个「知道了」出口——提醒是一次性的信息传达，不承载任何操作；
 * 文案由 [BudgetAlert] 携带（在 BudgetRules 里渲染），改文案去那里。
 *
 * 容器与其余弹窗统一走 [JianjiDialog]。
 */
@Composable
fun BudgetAlertDialog(alert: BudgetAlert, onDismiss: () -> Unit) {
    JianjiDialog(title = alert.title, onDismiss = onDismiss) {
        Text(
            text = alert.body,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp),
        )
        JianjiDialogPrimaryButton(
            text = "知道了",
            onClick = onDismiss,
            modifier = Modifier.padding(top = 16.dp),
        )
    }
}