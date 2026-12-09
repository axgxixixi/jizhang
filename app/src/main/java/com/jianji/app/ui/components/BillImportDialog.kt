package com.jianji.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jianji.app.R
import com.jianji.app.data.import.BillImportSource
import com.jianji.app.ui.theme.GlassLevel
import com.jianji.app.ui.theme.glassSurface

/**
 * 导入账单：先选来源，再交给系统文件选择器挑文件。
 *
 * 不自己解析文件路径：统一走 SAF（OpenDocument），不需要存储权限，
 * 也能覆盖各厂商文件管理器的实现。
 *
 * 导入期间保持弹窗、禁用选择入口并显示「正在导入…」——文件解析与写库
 * 都在后台线程，用户能看到明确的进行中状态。
 */
@Composable
fun BillImportDialog(
    importing: Boolean,
    onSelect: (BillImportSource) -> Unit,
    onDismiss: () -> Unit,
) {
    JianjiDialog(
        title = "导入账单",
        onDismiss = if (importing) ({}) else onDismiss,
        dismissOnClickOutside = !importing,
    ) {
        Text(
            text = "选择账单来源。导入的记录会追加到账本，重复导入不会产生重复账单。",
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp),
        )

        BillImportSource.entries.forEach { source ->
            ImportSourceRow(
                source = source,
                enabled = !importing,
                onClick = { onSelect(source) },
            )
        }

        if (importing) {
            Text(
                text = "正在导入…",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp, bottom = 4.dp),
            )
        } else {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            ) {
                Text(
                    text = "取消",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ImportSourceRow(
    source: BillImportSource,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .glassSurface(shape = RoundedCornerShape(16.dp), level = GlassLevel.THIN, shadow = false)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = source.label,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "选择 ${source.fileHint} 文件",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
