package app.axg.test.ui.ledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.axg.test.R
import app.axg.test.data.ledger.DaySection
import app.axg.test.data.ledger.DateTimeFmt
import app.axg.test.data.ledger.LedgerEntry
import app.axg.test.data.ledger.LedgerSource
import app.axg.test.data.ledger.LedgerView
import app.axg.test.data.ledger.Money
import app.axg.test.ui.theme.Accent
import app.axg.test.ui.theme.Expense
import app.axg.test.ui.theme.Ink
import app.axg.test.ui.theme.InkDim
import app.axg.test.ui.theme.PaperBorder
import app.axg.test.ui.theme.PaperSurface
import app.axg.test.ui.theme.TagBg
import java.util.TimeZone

/**
 * 汇总卡：收入 / 支出 / 结余 三格（对应设计稿 .summary）。
 *
 * 三格之间的 1px 缝隙靠"背景色露出"实现：外层 Surface 底色 = 边框色，
 * 三个白格子按 1dp 间隔摆放即可，不需要画分隔线。
 */
@Composable
fun SummaryCard(
    view: LedgerView,
    prefix: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = PaperBorder,
        border = BorderStroke(1.dp, PaperBorder),
    ) {
        Row(
            modifier = Modifier.height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            SummaryCell(prefix + "收入", "¥" + Money.format(view.incomeCents), Accent, Modifier.weight(1f))
            SummaryCell(prefix + "支出", "¥" + Money.format(view.expenseCents), Expense, Modifier.weight(1f))
            SummaryCell("结余", balanceText(view.balanceCents), Ink, Modifier.weight(1f))
        }
    }
}

/** 负数写成 -¥8.00（比 ¥-8.00 自然）。 */
private fun balanceText(cents: Long): String =
    if (cents < 0) "-¥" + Money.format(-cents) else "¥" + Money.format(cents)

@Composable
private fun SummaryCell(label: String, value: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(PaperSurface)
            .padding(horizontal = 12.dp, vertical = 14.dp),
    ) {
        Text(label, fontSize = 12.sp, color = InkDim)
        Spacer(Modifier.height(6.dp))
        Text(
            text = value,
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
        )
    }
}

/**
 * 一天一个卡片：卡外日期小标签 + 卡内该天的行（行间 1px 分隔）。
 *
 * 设计稿是一张大卡片装下所有天；拆成"每天一卡"是滚动实现上的取舍——
 * 整页一个 LazyColumn，卡片跟着内容自然展开，长列表不会一次性组合全部行。
 */
@Composable
fun DaySectionCard(
    section: DaySection,
    zone: TimeZone,
    onOpen: (LedgerEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(
            text = DateTimeFmt.dayLabel(section.dayMs, zone),
            fontSize = 12.sp,
            color = InkDim,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = PaperSurface,
            border = BorderStroke(1.dp, PaperBorder),
        ) {
            Column {
                section.rows.forEachIndexed { index, entry ->
                    if (index > 0) {
                        HorizontalDivider(thickness = 1.dp, color = PaperBorder)
                    }
                    LedgerRow(entry, onClick = { onOpen(entry) })
                }
            }
        }
    }
}

@Composable
private fun LedgerRow(entry: LedgerEntry, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 来源标识：微信/支付宝用应用图标（drawable-nodpi 里的 200px 原图缩放），
// 其它来源用首字方形标签（手 / 其）
        when (entry.source) {
            LedgerSource.WECHAT -> Image(
                painter = painterResource(R.drawable.ic_wechat),
                contentDescription = "微信",
                modifier = Modifier.size(34.dp),
            )

            LedgerSource.ALIPAY -> Image(
                painter = painterResource(R.drawable.ic_alipay),
                contentDescription = "支付宝",
                modifier = Modifier.size(34.dp),
            )

            else -> Box(
                modifier = Modifier
                    .size(34.dp)
                    .background(TagBg, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = entry.source.tag,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = InkDim,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = entry.displayTitle(),
                fontSize = 14.sp,
                color = Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = entry.subtitle(),
                fontSize = 12.sp,
                color = InkDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = Money.formatSigned(entry.amountCents, entry.isIncome),
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = if (entry.isIncome) Accent else Expense,
            maxLines = 1,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
        )
    }
}

/** 空态：没有记录时取代列表卡片。 */
@Composable
fun EmptyLedger(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("还没有记录", fontSize = 14.sp, color = Ink)
        Spacer(Modifier.height(8.dp))
        Text(
            text = "支付时留意通知，或点右下角 + 手动记一笔",
            fontSize = 12.sp,
            color = InkDim,
        )
    }
}