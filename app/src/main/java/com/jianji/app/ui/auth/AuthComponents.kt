package com.jianji.app.ui.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jianji.app.R
import com.jianji.app.ui.theme.DarkFaint
import com.jianji.app.ui.theme.DarkFieldBorder
import com.jianji.app.ui.theme.DarkFieldErrorInk
import com.jianji.app.ui.theme.DarkFieldErrorSurface
import com.jianji.app.ui.theme.DarkFieldSurface
import com.jianji.app.ui.theme.Faint
import com.jianji.app.ui.theme.FieldBorder
import com.jianji.app.ui.theme.FieldErrorInk
import com.jianji.app.ui.theme.FieldErrorSurface
import com.jianji.app.ui.theme.FieldSurface
import com.jianji.app.ui.theme.GlassLevel
import com.jianji.app.ui.theme.LiquidGlassBackground
import com.jianji.app.ui.theme.LocalDarkTheme
import com.jianji.app.ui.theme.glassSurface
import com.jianji.app.ui.theme.glassTokens

/**
 * 认证页共用零件（登录 / 注册 / 重置密码）。
 *
 * 视觉照「登录注册设计稿」：米白纸感底 + 深绿主色；输入框 54dp 高、16dp 圆角、
 * 1.5dp 描边，聚焦时描边变绿并带一圈 3dp 光圈，错误时整体转砖橙、提示就近落在
 * 字段下方；主按钮 54dp 高、16dp 圆角，带一层绿色投影。
 *
 * 三个页面仍然只是"表单 + 提交"：不做导航、不做拦截，收起由会话状态驱动
 * （见 JianjiRoot），未登录也能继续本地记账。
 */

/** 认证表单的颜色令牌：这几个色 M3 色板没有对应档位，深浅模式各取一组。 */
private data class AuthFormColors(
    val fieldSurface: Color,
    val fieldBorder: Color,
    val faint: Color,
    val errorInk: Color,
    val errorSurface: Color,
)

@Composable
private fun authFormColors(): AuthFormColors {
    val dark = LocalDarkTheme.current
    return remember(dark) {
        if (dark) {
            AuthFormColors(
                fieldSurface = DarkFieldSurface,
                fieldBorder = DarkFieldBorder,
                faint = DarkFaint,
                errorInk = DarkFieldErrorInk,
                errorSurface = DarkFieldErrorSurface,
            )
        } else {
            AuthFormColors(
                fieldSurface = FieldSurface,
                fieldBorder = FieldBorder,
                faint = Faint,
                errorInk = FieldErrorInk,
                errorSurface = FieldErrorSurface,
            )
        }
    }
}

/**
 * 认证页外壳：液态玻璃背景 + 顶部圆形返回键 + 可滚动内容。
 *
 * @param centerVertically 内容在剩余空间里垂直居中（设计稿登录页的行为）；
 *   内容溢出时正常滚动，不会被裁掉顶部。注册 / 重置密码页不居中。
 */
@Composable
internal fun AuthScaffold(
    title: String,
    onBack: () -> Unit,
    backDescription: String,
    subtitle: String? = null,
    centerVertically: Boolean = false,
    content: @Composable () -> Unit,
) {
    // 认证页是整屏覆盖层：自己铺一层液态玻璃背景（与主界面同款色晕），
    // 内容直接浮在玻璃底上——输入框等玻璃体才有东西可透
    Box(modifier = Modifier.fillMaxSize()) {
        LiquidGlassBackground(modifier = Modifier.matchParentSize())
        // 认证页是整屏覆盖层，不在 Scaffold 里，系统栏内边距要自己处理；
        // imePadding 保证软键盘弹起时表单可滚动到可见位置（与记一笔弹层同款处理）
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            AuthTopBar(onBack = onBack, backDescription = backDescription)
            Spacer(Modifier.height(10.dp))

            if (centerVertically) {
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            // 内容不足一屏时至少撑满剩余高度 → Arrangement.Center 才有效；
                            // 超过一屏时以内容高度为准，从顶部开始正常滚动
                            .heightIn(min = maxHeight)
                            .padding(horizontal = 24.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        AuthTitle(title)
                        content()
                        // 设计稿 .login-content 的 padding-bottom：让居中块整体略偏上
                        Spacer(Modifier.height(40.dp))
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp),
                ) {
                    AuthTitle(title)
                    if (subtitle != null) AuthSubtitle(subtitle)
                    content()
                    Spacer(Modifier.height(40.dp))
                }
            }
        }
    }
}

/** 顶部返回键：38dp 圆形触控区，左移 8dp 让图标视觉上贴齐 24dp 内容边。 */
@Composable
private fun AuthTopBar(
    onBack: () -> Unit,
    backDescription: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .offset(x = (-8).dp)
                .size(38.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_arrow_back),
                contentDescription = backDescription,
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun AuthTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        fontSize = 27.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.3.sp,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = modifier.padding(bottom = 8.dp),
    )
}

@Composable
private fun AuthSubtitle(subtitle: String, modifier: Modifier = Modifier) {
    Text(
        text = subtitle,
        fontSize = 14.sp,
        lineHeight = 23.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(bottom = 28.dp),
    )
}

/**
 * 表单字段：标签 + 输入框 +（可选）尾部按钮 + 就近错误提示。
 *
 * 验证码一行用 [trailing] 放「获取验证码」按钮——按钮在输入框外并排（设计稿 .code-row），
 * 所以错误提示仍然只落在输入框下方。
 */
@Composable
internal fun AuthField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    error: String?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
    trailing: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 18.dp),
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            AuthInputBox(
                value = value,
                onValueChange = onValueChange,
                placeholder = placeholder,
                enabled = enabled,
                keyboardType = keyboardType,
                isPassword = isPassword,
                imeAction = imeAction,
                hasError = error != null,
                modifier = Modifier.weight(1f),
            )
            if (trailing != null) {
                Spacer(Modifier.width(10.dp))
                trailing()
            }
        }
        if (error != null) {
            Text(
                text = error,
                fontSize = 12.5.sp,
                lineHeight = 19.sp,
                color = authFormColors().errorInk,
                modifier = Modifier.padding(top = 7.dp),
            )
        }
    }
}

/** 输入框本体：自绘描边/底色/光圈，密码字段自带明暗切换。 */
@Composable
private fun AuthInputBox(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    enabled: Boolean,
    keyboardType: KeyboardType,
    isPassword: Boolean,
    imeAction: ImeAction,
    hasError: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = authFormColors()
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    val focusManager = LocalFocusManager.current

    // 明文/密文：留在页面本地状态里，跟着表单一起被 rememberSaveable 保住
    var revealed by rememberSaveable { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()

    val borderColor = when {
        hasError -> colors.errorInk
        focused -> scheme.primary
        else -> colors.fieldBorder
    }
    // 输入框本体：玻璃薄层 + 描边（聚焦主色、错误转砖橙）
    val glassField = Modifier
        .glassSurface(
            shape = shape,
            level = GlassLevel.THIN,
            shadow = false,
        )

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        singleLine = true,
        textStyle = TextStyle(fontSize = 16.sp, color = scheme.onSurface),
        cursorBrush = SolidColor(scheme.primary),
        visualTransformation = if (isPassword && !revealed) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = if (isPassword) KeyboardType.Password else keyboardType,
            imeAction = imeAction,
        ),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        interactionSource = interactionSource,
        modifier = modifier,
        decorationBox = { innerTextField ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .drawBehind {
                        // 聚焦光圈：近似设计稿的 box-shadow 0 0 0 3px（主色 16%），
                        // 画在边界外半圈，不占布局空间
                        if (focused && !hasError) {
                            val ring = 3.dp.toPx()
                            drawRoundRect(
                                color = scheme.primary.copy(alpha = 0.16f),
                                topLeft = Offset(-ring / 2f, -ring / 2f),
                                size = Size(size.width + ring, size.height + ring),
                                cornerRadius = CornerRadius(16.dp.toPx() + ring / 2f),
                                style = Stroke(width = ring),
                            )
                        }
                    }
                    // 玻璃底：平时透出背景色晕；错误态叠一层错误底色
                    .then(glassField)
                    .then(
                        if (hasError) {
                            Modifier.background(colors.errorSurface.copy(alpha = 0.7f), shape)
                        } else {
                            Modifier
                        },
                    )
                    .border(1.5.dp, borderColor, shape)
                    // 右内边距 6dp：给密码眼睛按钮留位（设计稿 .input-box padding:0 6px 0 16px）
                    .padding(start = 16.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            fontSize = 15.sp,
                            color = colors.faint,
                            maxLines = 1,
                        )
                    }
                    innerTextField()
                }
                if (isPassword) {
                    PasswordToggle(
                        revealed = revealed,
                        onToggle = { revealed = !revealed },
                    )
                }
            }
        },
    )
}

/** 密码框尾部的眼睛按钮：40dp 触控区，隐藏态是划掉的闭眼，显示态变主色。 */
@Composable
private fun PasswordToggle(
    revealed: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = authFormColors()
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(
                if (revealed) R.drawable.ic_eye_on else R.drawable.ic_eye_off,
            ),
            contentDescription = if (revealed) "隐藏密码" else "显示密码",
            tint = if (revealed) MaterialTheme.colorScheme.primary else colors.faint,
            modifier = Modifier.size(21.dp),
        )
    }
}

/**
 * 主操作按钮（登录 / 注册 / 重置密码）：54dp 高、16dp 圆角，主色实底 + 白色文字，
 * 带一层主色投影；禁用态整体降透明度（提交中）。
 */
@Composable
internal fun AuthPrimaryButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = scheme.primary,
            contentColor = scheme.onPrimary,
            disabledContainerColor = scheme.primary.copy(alpha = 0.45f),
            disabledContentColor = scheme.onPrimary.copy(alpha = 0.6f),
        ),
        contentPadding = PaddingValues(horizontal = 16.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .height(54.dp)
            // 主色投影：API 28+ 生效；更早的系统上退化为灰色软影，不影响可读性
            .shadow(
                elevation = 10.dp,
                shape = shape,
                clip = false,
                ambientColor = scheme.primary.copy(alpha = 0.55f),
                spotColor = scheme.primary.copy(alpha = 0.55f),
            ),
    ) {
        Text(
            text = text,
            fontSize = 16.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
        )
    }
}

/**
 * 「获取验证码」按钮：118dp × 54dp，与输入框同高并排。
 * 可用时玻璃薄层 + 主色描边，倒计时/发送中禁用时整体降透明度。
 */
@Composable
internal fun AuthSendCodeButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .width(118.dp)
            .height(54.dp)
            .glassSurface(shape = shape, level = GlassLevel.THIN, shadow = false)
            .then(
                if (enabled) {
                    Modifier.background(scheme.primaryContainer.copy(alpha = 0.55f), shape)
                } else {
                    Modifier
                },
            )
            .border(1.5.dp, if (enabled) scheme.primary else scheme.outlineVariant, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) scheme.onPrimaryContainer else glassTokens.faint,
            maxLines = 1,
        )
    }
}

/**
 * 文本链接：绿色强调（去注册 / 去登录 / 忘记密码）与灰色弱化（「已有账号？」旁的辅助态）。
 * 点击区域上下各加 6dp，避免 14sp 文字本身太小点不中。
 */
@Composable
internal fun AuthTextLink(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    plain: Boolean = false,
) {
    Text(
        text = text,
        fontSize = 14.sp,
        fontWeight = if (plain) FontWeight.Medium else FontWeight.SemiBold,
        color = if (plain) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.secondary
        },
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 6.dp),
    )
}

/** 顶部提示条：网络失败、凭据错误、限流、限流倒计时等不属于单个输入框的提示，点一下消失。 */
@Composable
internal fun AuthBanner(
    message: String?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (message == null) return
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
            .glassSurface(shape = RoundedCornerShape(14.dp), level = GlassLevel.THIN),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                fontSize = 12.5.sp,
                lineHeight = 19.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 5.dp),
            )
            Spacer(Modifier.width(8.dp))
            AuthTextLink(text = "知道了", plain = true, onClick = onDismiss)
        }
    }
}