package app.axg.test.ui.ledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.axg.test.data.ledger.DateTimeFmt
import app.axg.test.data.ledger.LedgerEntry
import app.axg.test.data.ledger.Money
import app.axg.test.ui.components.PanelButton
import app.axg.test.ui.theme.Accent
import app.axg.test.ui.theme.Expense
import app.axg.test.ui.theme.Ink
import app.axg.test.ui.theme.InkDim
import app.axg.test.ui.theme.PaperBorder
import app.axg.test.ui.theme.PaperSurface
import app.axg.test.ui.theme.TagBg
import java.util.TimeZone

/**
 * 记录详情弹窗（列表行单击/长按打开）。
 *
 * 内容：金额、名称、来源、时间、方式、备注，以及自动记录的通知原文
 * （通知文本识别万一出错，这里是用户核对与删改的地方）。删除需二次确认。
 */
@Composable
fun TransactionDetailDialog(
    entry: LedgerEntry,
    onDismiss: () -> Unit,
    onDelete: (LedgerEntry) -> Unit,
) {
    val zone = remember { TimeZone.getDefault() }
    var confirming by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.width(340.dp),
            shape = RoundedCornerShape(10.dp),
            color = PaperSurface,
            border = BorderStroke(1.dp, PaperBorder),
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                // 金额 + 方向
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = Money.formatSigned(entry.amountCents, entry.isIncome),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (entry.isIncome) Accent else Expense,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (entry.isIncome) "收入" else "支出",
                        fontSize = 12.sp,
                        color = InkDim,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(entry.displayTitle(), fontSize = 15.sp, color = Ink)

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(thickness = 1.dp, color = PaperBorder)
                Spacer(Modifier.height(12.dp))

                InfoRow("来源", entry.source.displayLabel(entry.sourceApp))
                InfoRow("时间", DateTimeFmt.full(entry.occurredAt, zone))
                InfoRow(
                    "方式",
                    if (entry.origin == "notification") "通知自动记录" else "手动记录",
                )
                if (entry.pendingUpload) InfoRow("状态", "待上传")
                if (entry.note.isNotBlank()) InfoRow("备注", entry.note)

                if (entry.rawText.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text("通知原文", fontSize = 12.sp, color = InkDim)
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(TagBg, RoundedCornerShape(6.dp))
                            .padding(10.dp),
                    ) {
                        Text(entry.rawText, fontSize = 12.sp, color = InkDim)
                    }
                }

                Spacer(Modifier.height(18.dp))
                if (!confirming) {
                    Row(Modifier.fillMaxWidth()) {
                        DeleteOutlineButton { confirming = true }
                        Spacer(Modifier.weight(1f))
                        PanelButton(text = "关闭", primary = false, enabled = true, onClick = onDismiss)
                    }
                } else {
                    Text("确认删除这条记录？", fontSize = 13.sp, color = Ink)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth()) {
                        PanelButton(text = "取消", primary = false, enabled = true, onClick = { confirming = false })
                        Spacer(Modifier.weight(1f))
                        PanelButton(
                            text = "删除",
                            primary = true,
                            enabled = true,
                            primaryColor = Expense,
                            onClick = { onDelete(entry) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.padding(bottom = 8.dp)) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = InkDim,
            modifier = Modifier.width(56.dp),
        )
        Text(value, fontSize = 13.sp, color = Ink, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun DeleteOutlineButton(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(7.dp),
        color = PaperSurface,
        border = BorderStroke(1.dp, Expense),
        contentColor = Expense,
    ) {
        Box(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
            Text("删除", fontSize = 13.sp)
        }
    }
}