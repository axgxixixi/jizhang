package app.axg.test.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.axg.test.ui.theme.AnthropicAccent
import app.axg.test.ui.theme.AnthropicBg
import app.axg.test.ui.theme.AnthropicBorder
import app.axg.test.ui.theme.AnthropicDanger
import app.axg.test.ui.theme.AnthropicDangerSoft
import app.axg.test.ui.theme.AnthropicInfoSoft
import app.axg.test.ui.theme.AnthropicInk
import app.axg.test.ui.theme.AnthropicInkDim
import app.axg.test.ui.theme.AnthropicSurface

/**
 * 认证页（登录 / 注册 / 忘记密码）的共享组件，Anthropic 风格。
 *
 * 与主界面刻意不同的一套皮：象牙白底、陶土橙主色、衬线标题、圆角 12。
 * 全部手写（BasicTextField + border + Canvas 箭头），不引 M3 的表单组件
 * ——它们的浮动 label、大内边距改起来比自己画还费。
 */

/** 输入框 / 按钮统一圆角。 */
private val FieldShape = RoundedCornerShape(12.dp)

/** 无涟漪的点击：这套皮里所有可点元素都保持克制，不要 Material 水波纹。 */
@Composable
private fun Modifier.quietClick(enabled: Boolean = true, onClick: () -> Unit): Modifier =
    this.clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        enabled = enabled,
        onClick = onClick,
    )

/**
 * 认证页骨架：象牙白底 + 垂直滚动 + 内容居中。
 *
 * [onBack] 非空时在**页面左上角**显示返回箭头（固定在顶部，不随内容滚动或
 * 居中移动）。内容不满一屏时整体居中；超高时（注册页）自然滚动。
 */
@Composable
fun AuthPage(
    onBack: (() -> Unit)? = null,
    backDescription: String = "返回",
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = AnthropicBg) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            // 滚动容器里 Arrangement.Center 需要已知最小高度才能居中，
            // 用视口高度兜底：内容短则居中，内容长则从顶部排布、可以滚
            val viewportHeight = maxHeight
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = viewportHeight)
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                content()
            }
            if (onBack != null) {
                BackArrowButton(
                    onClick = onBack,
                    contentDescription = backDescription,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .padding(start = 12.dp, top = 4.dp),
                )
            }
        }
    }
}

/** 左上角返回小箭头（Canvas 自绘，避免为一条线引整套图标依赖）。 */
@Composable
fun BackArrowButton(
    onClick: () -> Unit,
    contentDescription: String = "返回",
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(38.dp)
            .clip(CircleShape)
            .quietClick(onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(18.dp)) {
            val stroke = 1.7.dp.toPx()
            val w = size.width
            val h = size.height
            val midY = h / 2f
            drawLine(AnthropicInk, Offset(w * 0.06f, midY), Offset(w * 0.94f, midY), stroke, StrokeCap.Round)
            drawLine(AnthropicInk, Offset(w * 0.36f, h * 0.18f), Offset(w * 0.06f, midY), stroke, StrokeCap.Round)
            drawLine(AnthropicInk, Offset(w * 0.36f, h * 0.82f), Offset(w * 0.06f, midY), stroke, StrokeCap.Round)
        }
    }
}

/** 衬线大标题 + 可选副标题（Anthropic 的 Copernicus 用系统衬线近似）。 */
@Composable
fun AuthHeader(title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = title,
            fontFamily = FontFamily.Serif,
            fontSize = 30.sp,
            fontWeight = FontWeight.Medium,
            color = AnthropicInk,
            letterSpacing = (-0.4).sp,
        )
        if (subtitle != null) {
            Spacer(Modifier.height(8.dp))
            Text(text = subtitle, fontSize = 14.sp, color = AnthropicInkDim, lineHeight = 21.sp)
        }
    }
}

/**
 * 自绘输入框：白底 + 1dp 暖灰边，聚焦变陶土橙、错误变砖红。
 *
 * [trailing] 挂在输入行右侧（密码的显示/隐藏、验证码按钮等）。
 * 框下提示三取一（错误 > 聚焦提醒 > 常态说明）：[errorText] 红字；
 * [focusHint] 聚焦时才显示的红字（如密码强度规则），失焦即消失；
 * [supportingText] 是常显的灰色说明。
 */
@Composable
fun AuthTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    errorText: String? = null,
    focusHint: String? = null,
    supportingText: String? = null,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val borderColor = when {
        isError -> AnthropicDanger
        focused -> AnthropicAccent
        else -> AnthropicBorder
    }

    Column(modifier = modifier) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = TextStyle(fontSize = 15.sp, color = AnthropicInk),
            cursorBrush = SolidColor(AnthropicAccent),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            visualTransformation = visualTransformation,
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused }
                .background(AnthropicSurface, FieldShape)
                .border(1.dp, borderColor, FieldShape)
                .padding(horizontal = 14.dp, vertical = 13.dp),
            decorationBox = { innerTextField ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        if (value.isEmpty()) {
                            Text(placeholder, fontSize = 15.sp, color = AnthropicInkDim)
                        }
                        innerTextField()
                    }
                    if (trailing != null) {
                        Spacer(Modifier.width(8.dp))
                        trailing()
                    }
                }
            },
        )

        val focusHintShown = errorText == null && focused && focusHint != null
        val hint = errorText ?: if (focusHintShown) focusHint else supportingText
        if (hint != null) {
            Text(
                text = hint,
                fontSize = 12.sp,
                color = if (errorText != null || focusHintShown) AnthropicDanger else AnthropicInkDim,
                modifier = Modifier.padding(start = 4.dp, top = 6.dp),
            )
        }
    }
}

/** 密码框：内置「显示 / 隐藏」切换。 */
@Composable
fun AuthPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    errorText: String? = null,
    focusHint: String? = null,
    supportingText: String? = null,
    imeAction: ImeAction = ImeAction.Next,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    var visible by remember { mutableStateOf(false) }
    AuthTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        modifier = modifier,
        isError = isError,
        errorText = errorText,
        focusHint = focusHint,
        supportingText = supportingText,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            imeAction = imeAction,
        ),
        keyboardActions = keyboardActions,
        visualTransformation = if (visible) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        trailing = {
            Icon(
                imageVector = if (visible) {
                    Icons.Filled.VisibilityOff
                } else {
                    Icons.Filled.Visibility
                },
                contentDescription = if (visible) "隐藏密码" else "显示密码",
                tint = AnthropicInkDim,
                modifier = Modifier
                    .size(20.dp)
                    .quietClick { visible = !visible },
            )
        },
    )
}

/** 主按钮：陶土橙实底、白字、圆角 12。 */
@Composable
fun AuthPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val active = enabled && !loading
    Surface(
        onClick = onClick,
        enabled = active,
        shape = FieldShape,
        color = if (active) AnthropicAccent else AnthropicAccent.copy(alpha = 0.45f),
        contentColor = Color.White,
        modifier = modifier.fillMaxWidth(),
    ) {
        Box(modifier = Modifier.padding(vertical = 15.dp), contentAlignment = Alignment.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = Color.White,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** 次要按钮：暖灰描边、无底色（注册 / 忘记密码页的「返回登录」）。 */
@Composable
fun AuthGhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = FieldShape,
        color = Color.Transparent,
        contentColor = AnthropicInk,
        border = BorderStroke(1.dp, AnthropicBorder),
        modifier = modifier.fillMaxWidth(),
    ) {
        Box(modifier = Modifier.padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
            Text(text, fontSize = 15.sp)
        }
    }
}

/** 验证码按钮：与主按钮同款配色（陶土橙实底、白字），与输入框同高。 */
@Composable
fun AuthSmsButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = FieldShape,
        color = if (enabled) AnthropicAccent else AnthropicAccent.copy(alpha = 0.45f),
        contentColor = Color.White,
        modifier = modifier.defaultMinSize(minWidth = 104.dp),
    ) {
        Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp), contentAlignment = Alignment.Center) {
            Text(text, fontSize = 13.sp, maxLines = 1)
        }
    }
}

/** 居中文字链接（「忘记密码？」「立即注册」这类行内入口）。 */
@Composable
fun AuthTextLink(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Text(
        text = text,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        color = if (enabled) AnthropicAccent else AnthropicInkDim,
        textAlign = TextAlign.Center,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .quietClick(enabled, onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
    )
}

/** 横幅：错误（浅红底红字）/ 中性信息（浅米灰底）。 */
@Composable
fun AuthBanner(text: String, modifier: Modifier = Modifier, isError: Boolean = true) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = if (isError) AnthropicDangerSoft else AnthropicInfoSoft,
        shape = RoundedCornerShape(10.dp),
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = if (isError) AnthropicDanger else AnthropicInk,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
        )
    }
}