package app.axg.test.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * 固定浅色主题——设计稿（记录页面.html）只有「纸感浅色」一种形态。
 *
 * 刻意关掉动态取色：系统取色会引入任意色相，和墨绿/砖红体系冲突。
 * 深色模式暂不支持——半套深色板比没有更糟。因为固定浅色，状态栏与导航栏
 * 图标必须由 MainActivity 的 `SystemBarStyle.light` 固定为深色，
 * 否则深色系统主题的手机会出现「浅色图标 + 浅色背景」，肉眼不可见。
 */
private val LightColors = lightColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    secondary = Accent,
    onSecondary = Color.White,
    background = PaperBg,
    onBackground = Ink,
    surface = PaperSurface,
    onSurface = Ink,
    surfaceVariant = TagBg,
    onSurfaceVariant = InkDim,
    secondaryContainer = AccentSoft,
    onSecondaryContainer = Accent,
    outline = PaperBorder,
    outlineVariant = PaperBorder,
    error = Expense,
    onError = Color.White,
    errorContainer = DangerSoft,
    onErrorContainer = Expense,
)

@Composable
fun TestTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        typography = Typography,
        content = content,
    )
}