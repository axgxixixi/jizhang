package app.axg.test.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.axg.test.ui.theme.Accent
import app.axg.test.ui.theme.InkDim
import app.axg.test.ui.theme.PaperBorder
import app.axg.test.ui.theme.PaperSurface

/** 登录后的主页面标签。 */
enum class MainTab { LEDGER, PROFILE }

/**
 * 底部导航栏：白底 + 顶部 1dp 分隔线，两个等宽项（自绘图标 + 文字）。
 *
 * 刻意不带阴影、不带动画指示条——与设计稿"克制 细边框"的体系一致；
 * 点击也不放涟漪（indication = null），切换本身已是即时反馈。
 */
@Composable
fun BottomNavBar(
    selected: MainTab,
    onSelect: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().background(PaperSurface)) {
        HorizontalDivider(thickness = 1.dp, color = PaperBorder)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(54.dp),
        ) {
            NavItem(
                text = "记录",
                selected = selected == MainTab.LEDGER,
                onClick = { onSelect(MainTab.LEDGER) },
                modifier = Modifier.weight(1f),
                icon = { color -> LedgerNavIcon(color, Modifier.size(22.dp)) },
            )
            NavItem(
                text = "我的",
                selected = selected == MainTab.PROFILE,
                onClick = { onSelect(MainTab.PROFILE) },
                modifier = Modifier.weight(1f),
                icon = { color -> ProfileNavIcon(color, Modifier.size(22.dp)) },
            )
        }
    }
}

@Composable
private fun NavItem(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable (Color) -> Unit,
) {
    val color = if (selected) Accent else InkDim
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        icon(color)
        Spacer(Modifier.height(3.dp))
        Text(text, fontSize = 11.sp, color = color)
    }
}