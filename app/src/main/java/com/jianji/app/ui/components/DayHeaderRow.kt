package com.jianji.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jianji.app.ui.theme.GlassLevel
import com.jianji.app.ui.theme.glassSurface
import com.jianji.app.ui.theme.glassTokens
import com.jianji.app.util.MoneyFormat

/** 日期分组头的圆角：与账单卡（[SwipeToRevealRow] 的 20dp）一致。 */
private val DayHeaderCorner = 20.dp

/** 日期分组头的左右内边距：与 [BillRow] 的内容内边距一致，文字才能对齐。 */
private val DayHeaderHorizontalPadding = 14.dp

/**
 * 日期分组头：左侧「今天 · 10月17日」，右侧当日支出小计（无支出时不显示）。
 *
 * 用作 LazyColumn 的 stickyHeader，**必须完全不透明**——
 * 吸顶时要盖住从下面滚上来的行，否则两组内容会叠在一起。
 *
 * 玻璃版：厚玻璃（THICK）本身只有 0.72 的填充透明度，单用会让下层行隐约透上来，
 * 所以先垫一层不透明的玻璃填充色负责遮挡，再叠玻璃层负责高光与边缘光。
 *
 * 内边距与账单卡对齐（左右各 14dp）：日期文字与右侧小计都落在玻璃盒内，
 * 与下方每条账单的图标/文字同一条垂直基准线。
 */
@Composable
fun DayHeaderRow(
    label: String,
    expenseCents: Long,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            // 外侧间距：padding 在 background 之前 → 是玻璃盒外的空白，
            // 让分组头与上方内容拉开一点，不与上一组贴在一起
            .padding(top = 6.dp)
            .background(glassTokens.fill, RoundedCornerShape(DayHeaderCorner))
            .glassSurface(
                shape = RoundedCornerShape(DayHeaderCorner),
                level = GlassLevel.THICK,
                shadow = false,
                borderWidth = 0.dp,
            )
            .padding(
                start = DayHeaderHorizontalPadding,
                end = DayHeaderHorizontalPadding,
                top = 9.dp,
                bottom = 9.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (expenseCents > 0) {
            Text(
                text = "支出 " + MoneyFormat.formatMinorWithSymbol(expenseCents),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
