package com.jianji.app.ui.auth

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.jianji.app.data.SessionManager
import com.jianji.app.network.ApiError
import com.jianji.app.network.CaptchaPoint
import com.jianji.app.network.ErrorCodes
import com.jianji.app.network.toApiError
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 点选验证码弹窗（登录 / 注册发码 / 找回密码发码三处的"闸门"）。
 *
 * 与原型有一处**必然差异**：答案（每个字的 bbox）只在服务端，客户端无从知道
 * 哪一次点击是对的——所以红闪提示在第 4 个点提交后才出现，提示行的字也不做
 * "点对变灰"。换来的是脚本必须 OCR + 定位才能破解，光看客户端代码拿不到答案。
 *
 * 交互：点完第 4 个自动提交；点错红闪并自动换一组；「看不清，换一张」手动换；
 * 取消 / 点弹窗外空白关闭。验证通过后停 450ms（让最后一个序号可见）再回调。
 *
 * [onPass] 拿到的是**一次性凭证**，调用方应立即把它带进登录 / 发码请求。
 */
@Composable
fun CaptchaDialog(
    sessionManager: SessionManager,
    onDismiss: () -> Unit,
    onPass: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme

    var challenge by remember { mutableStateOf<Challenge?>(null) }
    var loading by remember { mutableStateOf(true) }
    // 已点位置（**图片像素坐标系**，提交给服务端的就是它；显示时按比例换算回来）
    var taps by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var verifying by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var flash by remember { mutableStateOf(false) }
    var passed by remember { mutableStateOf(false) }

    suspend fun load(clearError: Boolean = true) {
        loading = true
        challenge = null // 旧题（可能已被服务端作废）先撤下，避免用户对着死图点击
        taps = emptyList()
        if (clearError) error = null
        try {
            val dto = sessionManager.fetchCaptcha()
            val bitmap = decodeImage(dto.image)
            if (bitmap == null) {
                error = "验证码图片解析失败，请重试"
            } else {
                challenge = Challenge(
                    captchaId = dto.captchaId,
                    bitmap = bitmap,
                    tipsChars = parseTips(dto.tips),
                    imageWidth = dto.width,
                    imageHeight = dto.height,
                    count = dto.count,
                )
            }
        } catch (e: Throwable) {
            error = e.toApiError().display
        }
        loading = false
    }

    /** 短暂红闪（点错时给一次明确的视觉反馈）。 */
    fun flashArea() {
        scope.launch {
            flash = true
            delay(600)
            flash = false
        }
    }

    /** 显示一条会自动消失的错误文案；期间不被同文案覆盖时清除。 */
    fun transientError(message: String) {
        error = message
        scope.launch {
            delay(2200)
            if (error == message) error = null
        }
    }

    suspend fun submit() {
        val ch = challenge ?: return
        if (verifying || passed) return
        verifying = true
        error = null
        try {
            val token = sessionManager.verifyCaptcha(
                ch.captchaId,
                taps.map { CaptchaPoint(it.x.toDouble(), it.y.toDouble()) },
            )
            passed = true
            delay(450) // 让用户看到最后一个序号再关闭
            onPass(token.captchaToken)
        } catch (e: Throwable) {
            val api = e.toApiError()
            when ((api as? ApiError.Business)?.code) {
                ErrorCodes.CAPTCHA_INVALID -> {
                    // 点错即作废（服务端已销毁题目），红闪后自动换一组
                    transientError("验证失败，请重试")
                    flashArea()
                    scope.launch {
                        delay(750)
                        load(clearError = false)
                    }
                }

                ErrorCodes.CAPTCHA_EXPIRED -> {
                    transientError("安全验证已过期，已为你换一组")
                    scope.launch {
                        delay(300)
                        load(clearError = false)
                    }
                }

                // 网络失败 / 限流等：如实展示，用户可用「换一张」重试
                else -> error = api.display
            }
        } finally {
            verifying = false
        }
    }

    LaunchedEffect(Unit) { load() }

    val canInteract = !loading && !verifying && !passed
    val borderColor by animateColorAsState(
        targetValue = if (flash) colors.error else colors.outline,
        animationSpec = tween(150),
        label = "captchaBorder",
    )

    Dialog(
        onDismissRequest = { if (!verifying && !passed) onDismiss() },
        // 自定义宽度：默认宽度会把图片与点击坐标的映射搞坏，不能改成 AlertDialog
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val view = LocalView.current
        LaunchedEffect(Unit) {
            (view.parent as? DialogWindowProvider)?.window?.setDimAmount(0.28f)
        }

        // 验证码卡片**刻意保持实色**：验证码图上的字要靠用户肉眼辨认，
        // 玻璃的半透明底色会把背景色晕透上来干扰读图（这与可读性直接冲突）。
        // 圆角与色调跟随玻璃体系（更大的圆角 + 冷色描边）。
        Surface(
            modifier = Modifier.width(320.dp),
            shape = RoundedCornerShape(20.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.outline),
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "安全验证",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                )
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("请依次点击：", fontSize = 12.sp, color = colors.onSurfaceVariant)
                    challenge?.tipsChars?.forEach { ch ->
                        Spacer(Modifier.width(8.dp))
                        TipChar(ch)
                    }
                }

                Spacer(Modifier.height(10.dp))
                ImageArea(
                    challenge = challenge,
                    loading = loading,
                    taps = taps,
                    borderColor = borderColor,
                    interactive = canInteract,
                    onTap = { imagePoint ->
                        val ch = challenge ?: return@ImageArea
                        if (taps.size >= ch.count) return@ImageArea
                        // 同一处反复点没意义（手指抖动），近邻视为同一次
                        if (taps.any { (it - imagePoint).getDistance() < MIN_TAP_DISTANCE }) {
                            return@ImageArea
                        }
                        val next = taps + imagePoint
                        taps = next
                        if (next.size == ch.count) scope.launch { submit() }
                    },
                )

                val hint = when {
                    verifying -> "验证中…"
                    else -> error
                }
                if (hint != null) {
                    Text(
                        text = hint,
                        fontSize = 12.sp,
                        color = if (verifying) colors.onSurfaceVariant else colors.error,
                        modifier = Modifier.padding(start = 4.dp, top = 6.dp),
                    )
                }

                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "看不清，换一张",
                        fontSize = 13.sp,
                        color = colors.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                enabled = canInteract,
                            ) { scope.launch { load() } }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss, enabled = !verifying && !passed) {
                        Text("取消")
                    }
                }
            }
        }
    }
}

/** 提示行里的目标字（32×32 白底描边小方块，衬线字体）。 */
@Composable
private fun TipChar(ch: String) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(32.dp)
            .background(colors.surface, RoundedCornerShape(8.dp))
            .border(1.dp, colors.outline, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = ch,
            fontFamily = FontFamily.Serif,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
        )
    }
}

/**
 * 图片区：显示验证码图 + 已点位置的序号徽标 + 点击采集。
 *
 * 点击坐标在这里换算成图片像素坐标系（服务端的判定坐标系）再交给 [onTap]。
 */
@Composable
private fun ImageArea(
    challenge: Challenge?,
    loading: Boolean,
    taps: List<Offset>,
    borderColor: Color,
    interactive: Boolean,
    onTap: (Offset) -> Unit,
) {
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val colors = MaterialTheme.colorScheme
    val ch = challenge
    val ratio = ch?.let { it.imageWidth.toFloat() / it.imageHeight } ?: DEFAULT_RATIO

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surfaceVariant)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .onSizeChanged { boxSize = it }
            .pointerInput(ch, interactive) {
                if (ch == null || !interactive) return@pointerInput
                detectTapGestures { offset ->
                    onTap(
                        Offset(
                            x = offset.x / size.width * ch.imageWidth,
                            y = offset.y / size.height * ch.imageHeight,
                        )
                    )
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        when {
            ch != null -> Image(
                bitmap = ch.bitmap,
                contentDescription = "点选验证码图片",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds,
            )

            loading -> CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = colors.primary,
            )

            else -> Text("加载失败，点「换一张」重试", fontSize = 12.sp, color = colors.onSurfaceVariant)
        }

        // 已点位置：圆底 + 序号，位置按 图片坐标 → 显示坐标 的比例换算
        if (ch != null && boxSize != IntSize.Zero) {
            val density = LocalDensity.current
            val badgeSize = 16.dp
            val halfPx = with(density) { badgeSize.toPx() / 2f }
            taps.forEachIndexed { index, p ->
                val centerX = p.x / ch.imageWidth * boxSize.width
                val centerY = p.y / ch.imageHeight * boxSize.height
                Box(
                    modifier = Modifier
                        // 必须显式 align(TopStart)：外层 Box 是 contentAlignment = Center，
                        // 子元素的基准位置在容器中心，offset 只是相对该基准的偏移。
                        // 不钉住左上角的话，序号会整体偏右下约半个图片宽高。
                        .align(Alignment.TopStart)
                        .offset {
                            IntOffset(
                                (centerX - halfPx).roundToInt(),
                                (centerY - halfPx).roundToInt(),
                            )
                        }
                        .size(badgeSize)
                        .clip(CircleShape)
                        .background(colors.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "${index + 1}",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(
                            // contentAlignment 居中的是文本「行框」而非数字墨迹：
                            // 行框含字体 ascent/descent 留白（还可能继承外层大行高），
                            // 数字看起来就偏上。把行高裁到字形附近 + 去掉 font padding，
                            // 布局框收缩后，圆内的居中才是视觉正中。
                            lineHeight = 10.sp,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                            lineHeightStyle = LineHeightStyle(
                                alignment = LineHeightStyle.Alignment.Center,
                                trim = LineHeightStyle.Trim.Both,
                            ),
                        ),
                    )
                }
            }
        }
    }
}

/** 一次出题。答案不在这里——只有 id、图和提示。 */
private class Challenge(
    val captchaId: String,
    val bitmap: ImageBitmap,
    val tipsChars: List<String>,
    val imageWidth: Int,
    val imageHeight: Int,
    val count: Int,
)

/** 两次点击相距小于该值（图片像素）视为同一次，忽略后一次。 */
private const val MIN_TAP_DISTANCE = 16f

/** 出题完成前的占位宽高比（与服务端默认 360×200 一致）。 */
private const val DEFAULT_RATIO = 360f / 200f

/** 从「请依次点击：船 露 心 大」里解析出目标字（按点击顺序）。 */
internal fun parseTips(tips: String): List<String> =
    tips.substringAfter('：').trim().split(Regex("\\s+")).filter(String::isNotEmpty)

/** 解码 `data:image/png;base64,…`；失败返回 null（视为服务端数据异常）。 */
private fun decodeImage(dataUrl: String): ImageBitmap? = runCatching {
    val b64 = dataUrl.substringAfter(',', missingDelimiterValue = "")
    if (b64.isEmpty()) return@runCatching null
    val bytes = Base64.decode(b64, Base64.DEFAULT)
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
}.getOrNull()