package com.jianji.app.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 液态玻璃（Liquid Glass）材质系统。
 *
 * 本项目**不引入任何第三方模糊库**（离线可构建、零依赖风险），
 * 玻璃感由四层叠加模拟：
 *
 * 1. **半透明底**：低透明度填充，让下层 [LiquidGlassBackground] 的色晕透上来；
 * 2. **镜面高光**：左上到右下的对角渐变，模拟玻璃表面的环境反射；
 * 3. **边缘光描边**：1dp 渐变描边——上亮下暗，模拟玻璃厚度的折射边缘（iOS 26 的标志性细节）；
 * 4. **柔和投影**：带色相的软阴影，让玻璃体从背景中「浮起来」。
 *
 * 令牌按深浅模式各一组，通过 [LocalGlassTokens] 注入；组件里**不要**硬编码颜色，
 * 统一读 [glassTokens]。
 *
 * 用法：
 * ```
 * Box(Modifier.glassSurface(shape = RoundedCornerShape(24.dp))) { ... }
 * ```
 *
 * 注意：[glassSurface] 是 `@Composable` 扩展函数（要在组合期读令牌），
 * 所以只能写在组合上下文里，不能放进 `Modifier.then {}` 之类的非组合位置。
 */

/** 玻璃材质的三档强度：越重越不透明、越亮。 */
enum class GlassLevel {
    /** 薄：列表行、chips 等大面积重复元素（透出最多背景，最通透）。 */
    THIN,

    /** 常规：卡片、面板、输入框。 */
    REGULAR,

    /** 厚：弹窗、底部导航等需要强可读性的浮层（背景再花也不影响文字）。 */
    THICK,
}

/** 一套玻璃材质令牌（深浅模式各一份，值在 [LightGlassTokens] / [DarkGlassTokens] 里定义）。 */
@Immutable
data class GlassTokens(
    /** 页面最底层背景（玻璃后面透出来的颜色）。 */
    val background: Color,
    /** 玻璃填充主色（低透明度使用）。 */
    val fill: Color,
    /** 玻璃高光（镜面反射）颜色。 */
    val highlight: Color,
    /** 描边亮侧颜色（顶部 / 左上）。 */
    val rimLight: Color,
    /** 描边暗侧颜色（底部 / 右下）。 */
    val rimDark: Color,
    /** 投影颜色（带一点色相，不用纯黑）。 */
    val shadow: Color,
    /** 玻璃上的主文字色。 */
    val ink: Color,
    /** 玻璃上的次要文字色。 */
    val inkMuted: Color,
    /** 玻璃上的分隔线。 */
    val hairline: Color,
    /** 强调色（主色，用于可点击文字 / 选中态）。 */
    val accent: Color,
    /** 强调色上的文字。 */
    val onAccent: Color,
    /** 强调色的浅底（选中态 chip 背景）。 */
    val accentSoft: Color,
    /** 收入色。 */
    val income: Color,
    /** 支出 / 危险色。 */
    val expense: Color,
    /** 警告色（状态异常）。 */
    val warning: Color,
    /** 输入框填充。 */
    val fieldFill: Color,
    /** 输入框描边。 */
    val fieldBorder: Color,
    /** 占位符 / 弱图标。 */
    val faint: Color,
    /** 表单错误描边与文字。 */
    val errorInk: Color,
    /** 表单错误底色。 */
    val errorFill: Color,
    /** 背景里漂移的色球。 */
    val blobA: Color,
    val blobB: Color,
    val blobC: Color,
)

/** 浅色玻璃：冷白 + 银灰中性色调，强调色保留植物绿（品牌识别）。 */
val LightGlassTokens = GlassTokens(
    background = Color(0xFFE9EDF4),
    fill = Color(0xFFFFFFFF),
    highlight = Color(0xFFFFFFFF),
    rimLight = Color(0xFFFFFFFF),
    rimDark = Color(0xFF7C8798),
    shadow = Color(0xFF4A5B7A),
    ink = Color(0xFF14171C),
    inkMuted = Color(0xFF59616E),
    hairline = Color(0xFF14171C),
    accent = Color(0xFF2F6B4F),
    onAccent = Color(0xFFFFFFFF),
    accentSoft = Color(0xFFD5E6DD),
    income = Color(0xFF8A6A1F),
    expense = Color(0xFFB5503F),
    warning = Color(0xFFB86A2E),
    fieldFill = Color(0xFFFFFFFF),
    fieldBorder = Color(0xFFAEB6C4),
    faint = Color(0xFF939BA8),
    errorInk = Color(0xFFB23C26),
    errorFill = Color(0xFFFBE9E5),
    blobA = Color(0xFF8FB2EA),
    blobB = Color(0xFF9FDCC0),
    blobC = Color(0xFFDDB7EE),
)

/** 深色玻璃：近黑蓝 + 更亮的高光描边（深色下靠边缘光体现玻璃感）。 */
val DarkGlassTokens = GlassTokens(
    background = Color(0xFF0B0D11),
    fill = Color(0xFF1A1E26),
    highlight = Color(0xFFFFFFFF),
    rimLight = Color(0xFFFFFFFF),
    rimDark = Color(0xFF000000),
    shadow = Color(0xFF000000),
    ink = Color(0xFFF2F4F7),
    inkMuted = Color(0xFFA0A8B4),
    hairline = Color(0xFFFFFFFF),
    accent = Color(0xFF7FC6A0),
    onAccent = Color(0xFF06231A),
    accentSoft = Color(0xFF22372D),
    income = Color(0xFFE0C078),
    expense = Color(0xFFE89A8C),
    warning = Color(0xFFE3A467),
    fieldFill = Color(0xFF1A1E26),
    fieldBorder = Color(0xFF3A424F),
    faint = Color(0xFF7C8592),
    errorInk = Color(0xFFE8917A),
    errorFill = Color(0xFF3A221D),
    blobA = Color(0xFF2A3F66),
    blobB = Color(0xFF1F4A3A),
    blobC = Color(0xFF4A2F5E),
)

/** 当前生效的玻璃令牌。 */
val LocalGlassTokens = staticCompositionLocalOf { LightGlassTokens }

/** 读取当前玻璃令牌（`glassTokens.accent` 这样用）。 */
val glassTokens: GlassTokens
    @Composable
    @ReadOnlyComposable
    get() = LocalGlassTokens.current

/** 各档玻璃的填充透明度。 */
private fun GlassLevel.fillAlpha(): Float = when (this) {
    GlassLevel.THIN -> 0.40f
    GlassLevel.REGULAR -> 0.55f
    GlassLevel.THICK -> 0.72f
}

/** 各档玻璃的高光强度。 */
private fun GlassLevel.highlightAlpha(): Float = when (this) {
    GlassLevel.THIN -> 0.28f
    GlassLevel.REGULAR -> 0.40f
    GlassLevel.THICK -> 0.52f
}

/** 各档玻璃的投影高度。 */
private fun GlassLevel.elevation(): Dp = when (this) {
    GlassLevel.THIN -> 3.dp
    GlassLevel.REGULAR -> 10.dp
    GlassLevel.THICK -> 22.dp
}

/** 各档玻璃的投影透明度（配合 [GlassTokens.shadow] 的色相）。 */
private fun GlassLevel.shadowAlpha(): Float = when (this) {
    GlassLevel.THIN -> 0.06f
    GlassLevel.REGULAR -> 0.12f
    GlassLevel.THICK -> 0.20f
}

/** 各档玻璃的描边亮度。 */
private fun GlassLevel.rimAlpha(): Float = when (this) {
    GlassLevel.THIN -> 0.45f
    GlassLevel.REGULAR -> 0.65f
    GlassLevel.THICK -> 0.80f
}

/**
 * 液态玻璃表面：投影 + 半透明底 + 镜面高光 + 渐变边缘光。
 *
 * 四层都跟随 [shape]（用标准 [background] / [border]，形状圆角由它们负责），
 * 内容是否裁切由调用方自己 `clip`（本函数已 `clip(shape)`，内容会被裁到形状内）。
 *
 * 投影用 [shadow]（API 28+ 才有带色阴影，更早的系统退化为灰色软影，不影响可读性）。
 *
 * @param shape 玻璃体形状。
 * @param level 玻璃厚度档位。
 * @param borderWidth 边缘光宽度（0 = 不描边）。
 * @param shadow 是否投影（列表里大量重复的行可关掉以省绘制）。
 */
@Composable
fun Modifier.glassSurface(
    shape: Shape = RoundedCornerShape(24.dp),
    level: GlassLevel = GlassLevel.REGULAR,
    borderWidth: Dp = 1.dp,
    shadow: Boolean = true,
): Modifier {
    val tokens = glassTokens
    return this
        .then(
            if (shadow) {
                Modifier.shadow(
                    elevation = level.elevation(),
                    shape = shape,
                    clip = false,
                    ambientColor = tokens.shadow.copy(alpha = level.shadowAlpha()),
                    spotColor = tokens.shadow.copy(alpha = level.shadowAlpha()),
                )
            } else {
                Modifier
            },
        )
        .clip(shape)
        // 1) 半透明底：让下层背景色晕透上来
        .background(tokens.fill.copy(alpha = level.fillAlpha()))
        // 2) 镜面高光：左上 → 右下，强到弱。
        //    端点用 Offset.Infinite（Brush.linearGradient 的默认 end 值）：
        //    它表示「铺到绘制区域的右下角」，Modifier.background(brush) 会按组件实际
        //    尺寸解析——不能用 Offset(1f, 1f)，那是 1 像素坐标，渐变会退化。
        .background(
            Brush.linearGradient(
                colors = listOf(
                    tokens.highlight.copy(alpha = level.highlightAlpha()),
                    tokens.highlight.copy(alpha = level.highlightAlpha() * 0.25f),
                    tokens.highlight.copy(alpha = 0f),
                ),
                start = Offset.Zero,
                end = Offset.Infinite,
            ),
        )
        // 3) 边缘光：上亮下暗，模拟玻璃厚度的折射
        .border(
            width = borderWidth,
            brush = Brush.linearGradient(
                colors = listOf(
                    tokens.rimLight.copy(alpha = level.rimAlpha()),
                    tokens.rimDark.copy(alpha = level.rimAlpha() * 0.35f),
                ),
                start = Offset.Zero,
                end = Offset.Infinite,
            ),
            shape = shape,
        )
}

/**
 * 玻璃容器：等价于 `Box(Modifier.glassSurface(...))`。
 */
@Composable
fun GlassBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    level: GlassLevel = GlassLevel.REGULAR,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier = modifier.glassSurface(shape = shape, level = level), content = content)
}

/**
 * 玻璃胶囊（chips / 标签）：圆角 99 的 [GlassBox] 简写。
 */
@Composable
fun GlassPill(
    modifier: Modifier = Modifier,
    level: GlassLevel = GlassLevel.THIN,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.glassSurface(shape = RoundedCornerShape(99.dp), level = level),
        content = content,
    )
}

/** 注入玻璃令牌：主题根部调用一次。 */
@Composable
fun ProvideGlass(dark: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalGlassTokens provides if (dark) DarkGlassTokens else LightGlassTokens,
        content = content,
    )
}

/** 色球漂移一圈的时长（毫秒）。周期很长，只为让背景「活」着，不抢注意力。 */
private const val BLOB_DRIFT_MILLIS = 46_000

/**
 * 液态玻璃背景层：底层纯色 + 三个缓慢漂移的柔光色球。
 *
 * 玻璃材质必须「有东西可透」才有意义：页面最底下铺一层缓慢流动的柔和色晕，
 * 上面所有玻璃体都会染上它的颜色——这是液态玻璃观感的关键。
 *
 * 动画值在 [background] 的绘制 lambda 里读取（读 State 会让该绘制节点按帧失效重绘，
 * 不触发重组）；三个色球是超大径向渐变，绘制开销与普通渐变相同。
 */
@Composable
fun LiquidGlassBackground(modifier: Modifier = Modifier) {
    val tokens = glassTokens
    val transition = rememberInfiniteTransition(label = "glassBlobs")
    // 一个 0→1 的相位，三个色球各自用不同的三角函数采样，看起来互不相关
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(BLOB_DRIFT_MILLIS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "glassBlobPhase",
    )

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(tokens.background)
                // 绘制里读 phase（State）→ 每帧只让这一个绘制节点失效重绘，不触发重组。
                // 三个色球是超大径向渐变，绘制开销与普通渐变相同。
                .drawBehind {
                    val a = phase * 2f * Math.PI.toFloat()
                    val w = size.width
                    val h = size.height

                    fun blob(color: Color, cx: Float, cy: Float, r: Float) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    color.copy(alpha = 0.50f),
                                    color.copy(alpha = 0.16f),
                                    color.copy(alpha = 0f),
                                ),
                                center = Offset(cx, cy),
                                radius = r,
                            ),
                            radius = r,
                            center = Offset(cx, cy),
                        )
                    }

                    blob(
                        color = tokens.blobA,
                        cx = w * (0.18f + 0.10f * kotlin.math.cos(a)),
                        cy = h * (0.14f + 0.06f * kotlin.math.sin(a)),
                        r = w * 0.85f,
                    )
                    blob(
                        color = tokens.blobB,
                        cx = w * (0.85f + 0.09f * kotlin.math.sin(a * 0.7f)),
                        cy = h * (0.42f + 0.08f * kotlin.math.cos(a * 0.7f)),
                        r = w * 0.80f,
                    )
                    blob(
                        color = tokens.blobC,
                        cx = w * (0.30f + 0.12f * kotlin.math.cos(a * 0.5f + 1.3f)),
                        cy = h * (0.86f + 0.06f * kotlin.math.sin(a * 0.5f + 1.3f)),
                        r = w * 0.90f,
                    )
                },
        )
    }
}
