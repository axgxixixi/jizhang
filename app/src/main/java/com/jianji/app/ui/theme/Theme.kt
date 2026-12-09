package com.jianji.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import com.jianji.app.settings.ThemeMode

/**
 * 简记主题（液态玻璃版）。
 *
 * 深色与否由 [ThemeMode] 决定：[ThemeMode.SYSTEM]（默认）跟随系统，
 * 另外两种是用户在「我的 → 深色模式」里的明确选择。
 *
 * M3 色板在这里**只做一件事：把 [glassTokens] 映射成 M3 组件能读的角色**
 * （primary / surface / outline…）。这样没被单独改造的 M3 组件（Switch、TextButton、
 * DatePicker、Snackbar 等）也自动跟随玻璃色调，不会残留旧的暖白纸感。
 *
 * 玻璃材质本身（半透明底 / 高光 / 边缘光 / 投影）见 [Glass.kt]，
 * 页面最底层的色晕背景见 [LiquidGlassBackground]。
 *
 * 刻意**不启用** Material You 动态取色：玻璃的色调体系是成套设计的，
 * 跟随系统壁纸变色会破坏整体的冷白 / 银灰气质。
 */
private val LightColors = lightColorScheme(
    primary = LightGlassTokens.accent,
    onPrimary = LightGlassTokens.onAccent,
    primaryContainer = LightGlassTokens.accentSoft,
    onPrimaryContainer = LightGlassTokens.accent,

    secondary = LightGlassTokens.accent,
    onSecondary = LightGlassTokens.onAccent,
    secondaryContainer = LightGlassTokens.accentSoft,
    onSecondaryContainer = LightGlassTokens.accent,

    background = LightGlassTokens.background,
    onBackground = LightGlassTokens.ink,

    // surface 用玻璃填充色：未单独改造的 M3 组件因此拿到「玻璃白」而不是纯白纸感
    surface = LightGlassTokens.fill,
    onSurface = LightGlassTokens.ink,
    surfaceVariant = LightGlassTokens.fill.copy(alpha = 0.30f),
    onSurfaceVariant = LightGlassTokens.inkMuted,

    outline = LightGlassTokens.fieldBorder,
    outlineVariant = LightGlassTokens.hairline.copy(alpha = 0.10f),

    error = LightGlassTokens.expense,
    onError = LightGlassTokens.onAccent,
)

private val DarkColors = darkColorScheme(
    primary = DarkGlassTokens.accent,
    onPrimary = DarkGlassTokens.onAccent,
    primaryContainer = DarkGlassTokens.accentSoft,
    onPrimaryContainer = DarkGlassTokens.accent,

    secondary = DarkGlassTokens.accent,
    onSecondary = DarkGlassTokens.onAccent,
    secondaryContainer = DarkGlassTokens.accentSoft,
    onSecondaryContainer = DarkGlassTokens.accent,

    background = DarkGlassTokens.background,
    onBackground = DarkGlassTokens.ink,

    surface = DarkGlassTokens.fill,
    onSurface = DarkGlassTokens.ink,
    surfaceVariant = DarkGlassTokens.fill.copy(alpha = 0.45f),
    onSurfaceVariant = DarkGlassTokens.inkMuted,

    outline = DarkGlassTokens.fieldBorder,
    outlineVariant = DarkGlassTokens.hairline.copy(alpha = 0.12f),

    error = DarkGlassTokens.expense,
    onError = DarkGlassTokens.onAccent,
)

/**
 * 当前是否为深色主题。
 *
 * 供个别需要"按深浅模式各取一组设计稿色值"的组件使用（认证页表单、「我的」页输入框）。
 * 不能改用 [isSystemInDarkTheme]：用户可以在「我的 → 深色模式」里强制指定，
 * 那时系统值会和实际生效的主题不一致。
 */
val LocalDarkTheme = staticCompositionLocalOf { false }

@Composable
fun JianjiTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    CompositionLocalProvider(LocalDarkTheme provides darkTheme) {
        // 玻璃令牌注入在 MaterialTheme 之内：M3 组件与自绘玻璃组件读同一套色
        ProvideGlass(dark = darkTheme) {
            MaterialTheme(
                colorScheme = if (darkTheme) DarkColors else LightColors,
                typography = JianjiTypography,
                content = content,
            )
        }
    }
}
