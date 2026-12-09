package com.jianji.app.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.jianji.app.R
import kotlin.math.hypot
import kotlin.math.pow

/** 呼吸的半程时长：放大 300ms + 收回 300ms，共 600ms。 */
private const val BREATH_HALF_MILLIS = 300

/** 呼吸幅度：轻轻一次，别做成"心跳"。 */
private const val BREATH_SCALE = 1.06f

/**
 * 呼吸收回后的停靠值（略大于 1，不回到底）。
 *
 * 紧接着的揭示会让 Logo 继续膨胀（见 SplashCurtain 的 vanish），
 * 从略张的状态起步，两段动画之间没有"缩回去再弹开"的顿挫。
 */
private const val BREATH_REST = 1.015f

/** 圆形揭示时长（平滑缓出，起步即有速度、收尾平缓）。 */
private const val REVEAL_DURATION_MILLIS = 620

/**
 * 揭示的缓动曲线：指数缓出（近似 `easeOutExpo`）。
 *
 * 原来的 `FastOutLinearInEasing` 是"先慢后快"——圆以最高速戛然而止，
 * 铺满的那一帧有明显急停感。改为起步就有速度、收尾平缓收敛，
 * 圆是"滑"到铺满而不是"撞"到铺满。
 */
private val RevealEasing = Easing { fraction ->
    if (fraction >= 1f) 1f else 1f - 2f.pow(-10f * fraction)
}

/** 揭示前段中 Logo「膨胀着淡出」所占的比例：在这段进度内放大到 1.35 倍并淡到透明。 */
private const val LOGO_VANISH_FRACTION = 0.4f

/**
 * Logo 显示尺寸：品牌图标用标准 adaptive 前景位图（108dp 画布），112dp 显示几乎无损。
 *
 * 画的是 `mipmap/ic_launcher_foreground`（方形前景图 + 圆形裁切），
 * 而不是 `drawable/splash_logo`——后者的画布是 240dp、内容只占 112dp，
 * 按画布 1:1 画会把图标压到约 52dp；缩到 112dp 又会让整张画布等比缩小，
 * 两者都不是「图标本身 112dp」。
 */
private val LogoSize = 112.dp

/** 启动页底色：微暖的近黑，与图标的奶油底色同色温（与 res/values/colors.xml 的 splash_background 一致）。 */
private val SplashBackground = Color(0xFF12100D)

/**
 * 启动门：打开应用时的"拉开幕布"。
 *
 * 时间线（仅冷启动播放一次）：
 * 1. 深色底 + 圆形品牌 Logo 静止（首帧与系统启动屏同底色同图形，无缝接管）；
 * 2. Logo 轻轻呼吸一次（600ms）；
 * 3. 以 Logo 为圆心的圆形遮罩放大到铺满（700ms，先慢后快），**同期**首页各块
 *    依次浮上来（各 300ms、间隔 60ms）——圆里露出的是"正在浮现的内容"，
 *    Logo 在这段前 40% 内膨胀着淡出，像"Logo 放大变成了门"；
 *
 * **为什么内容必须与揭示同步而不是揭示后再浮入**：深色模式下幕布底色与首页
 * 背景色几乎一致，圆里若是"还没入场（全透明）的首页"，圆扩大就毫无对比、
 * 肉眼看不到这个过程（只剩 Logo 消失）；内容与圆一起出现后，洞内始终有可辨的
 * 内容，圆形边界清晰可见——"首页从圆里露出来"才成立。
 *
 * 底层 [content] 从第一帧起就参与组合：首页数据在幕后加载、首帧在幕后渲染，
 * 揭示开始时直接"透过圆"露出——不存在"揭示完才开始加载"的空窗，全程无白屏、
 * 无硬切（冷启动的窗口第一帧由 Theme.Jianji.Splash / 系统启动屏保证同色同图形，
 * 见 drawable/splash_window_background）。
 *
 * 进程内重建（旋转屏幕、从最近任务回来）由 [rememberSaveable] 恢复为已完成态，
 * 不重播；从桌面图标冷启动才播。
 */
@Composable
fun SplashGate(
    modifier: Modifier = Modifier,
    content: @Composable (homeEntered: Boolean) -> Unit,
) {
    // 跨重建保留：非冷启动不重播启动动画
    var finished by rememberSaveable { mutableStateOf(false) }
    // 首页内容的入场信号；已播过（finished 恢复为 true）时从一开始就是 true
    var homeEntered by remember { mutableStateOf(finished) }

    val breath = remember { Animatable(1f) }
    val reveal = remember { Animatable(if (finished) 1f else 0f) }

    LaunchedEffect(Unit) {
        if (finished) return@LaunchedEffect
        // 1) 呼吸一次：轻轻放大再收回。
        //    收回只回落到 BREATH_REST（略大于 1）而不是 1——紧接着的揭示会让 Logo
        //    继续膨胀，从这个略张的状态起步，两段动画之间没有"缩回去再弹开"的顿挫。
        breath.animateTo(BREATH_SCALE, tween(BREATH_HALF_MILLIS, easing = FastOutSlowInEasing))
        breath.animateTo(BREATH_REST, tween(BREATH_HALF_MILLIS, easing = FastOutSlowInEasing))
        // 2) 揭示与内容浮入**同步**进行：先发入场信号让首页各块开始依次浮上，
        //    再启动圆形遮罩。深色模式下幕布与首页背景都是深色——圆里若是"空首页"，
        //    整段揭示没有任何对比、肉眼等于不存在；内容随圆一起出现，圆内始终有
        //    可辨的东西（白字、hero 卡…），"首页从圆里露出来"才真的看得见。
        homeEntered = true
        // 揭示用 Expo 风格的缓出曲线：起步就有速度、收尾平缓收敛。
        // 原来的 FastOutLinearIn 是"先慢后快"——末尾以最高速戛然而止，
        // 圆铺满的那一帧会有明显的急停感。
        reveal.animateTo(1f, tween(REVEAL_DURATION_MILLIS, easing = RevealEasing))
        // 3) 圆已铺满，移除幕布（此刻无视觉差）
        finished = true
    }

    Box(modifier.fillMaxSize()) {
        // 底层：主界面（从头到尾完整绘制）。揭示时透过上层幕布的"圆洞"逐渐露出。
        // 注意结构不能反过来（"裁剪内容层 + 盖上整幅幕布"）：不透明的幕布会把
        // 洞连同里面的内容一起盖住——视觉上揭示全程不可见（曾经的 bug）。
        content(homeEntered)

        // 顶层幕布：深色底 + Logo，以 Logo 为圆心挖一个随揭示扩大的洞；完成即移除
        if (!finished) {
            SplashCurtain(breath = breath, reveal = reveal)
        }
    }
}

/**
 * 幕布：深色底（中心一点微光的径向渐变）+ 居中的圆形 Logo。
 *
 * 以 Logo 为圆心挖一个随揭示扩大的圆洞（EvenOdd 路径：全屏矩形减去圆），
 * 洞外是幕布、洞内露出下层主界面——这就是"以 Logo 为圆心从中间放大铺满"的揭示。
 */
@Composable
private fun SplashCurtain(
    breath: Animatable<Float, *>,
    reveal: Animatable<Float, *>,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawWithContent {
                val p = reveal.value
                if (p >= 1f) {
                    // 洞已铺满：幕布整幅被裁空，等价于不画
                    return@drawWithContent
                }
                if (p <= 0f) {
                    // 还没有洞：整幅幕布
                    drawContent()
                    return@drawWithContent
                }
                // 圆心 = 屏幕中心（Logo 圆心）；终点半径取对角线一半，保证完全覆盖
                val cover = hypot(size.width, size.height) / 2f * 1.02f
                val center = Offset(size.width / 2f, size.height / 2f)
                // EvenOdd：矩形与圆重叠的部分被"挖掉"——洞内透出下层的主界面
                val hole = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(Rect(0f, 0f, size.width, size.height))
                    addOval(circleRect(center, cover * p))
                }
                clipPath(hole) {
                    this@drawWithContent.drawContent()
                }
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                // **纯色**底，与窗口背景（drawable/splash_window_background 的
                // @color/splash_background）完全一致。
                // 原来这里是一圈径向渐变（中心 #262019 → 边缘 #12100D）：窗口背景
                // 是纯色，两者中心亮度不同——窗口背景换成 Compose 首帧的那一帧，
                // 整个底色会跳一下（图标周围变亮再变暗）。纯色 + 同一张 logo，
                // 切换时才是真正无缝的。
                .background(SplashBackground),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.mipmap.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier
                    .size(LogoSize)
                    // 图标是"奶油底 + 笔记本"的方形前景图：圆形裁切后即是品牌的圆形记号
                    .clip(CircleShape)
                    .graphicsLayer {
                        // 呼吸缩放；揭示前段再"膨胀着淡出"，像 Logo 化成门。
                        // 淡出进度用平方（缓入）：前段 Logo 几乎不动、圆已经在张开，
                        // 后段才一起加速消失——两者的速度曲线对齐，没有
                        // "Logo 静止着、圆却先跑了"的割裂感。
                        val linear = (reveal.value / LOGO_VANISH_FRACTION).coerceIn(0f, 1f)
                        val vanish = linear * linear
                        val scale = breath.value * (1f + 0.35f * vanish)
                        scaleX = scale
                        scaleY = scale
                        alpha = 1f - vanish
                    },
            )
        }
    }
}

/** 以 [center] 为圆心、[radius] 为半径的圆的外接矩形（每帧重建，动画一次性、开销可忽略）。 */
private fun circleRect(center: Offset, radius: Float): Rect =
    Rect(center.x - radius, center.y - radius, center.x + radius, center.y + radius)