package com.jianji.app.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jianji.app.data.SessionManager

/**
 * 认证页（全屏覆盖层）。
 *
 * 为什么用全屏而不是弹窗：注册 / 找回密码都是四个输入框的表单，弹窗在软键盘弹起时
 * 会被挤到变形或裁切；全屏页可以直接滚动，输入体验与其它原生应用一致。
 * 三个页面都只是"表单 + 提交"，登录成功后由 [com.jianji.app.ui.JianjiRoot] 观察
 * 会话状态自动收起，页面自己不负责导航。
 *
 * 版式照「登录注册设计稿」：登录页内容垂直居中、只留一句标题（"未登录也能记账"
 * 的说明沉到页面底部）；注册 / 重置页是标题 + 一句副标题 + 四个字段的正常流式布局。
 */
enum class AuthScreen {
    LOGIN,
    SIGN_UP,
    FORGOT_PASSWORD,

    /** 「我的」页的「修改密码」：复用找回密码页（改密即登录），预填当前邮箱。 */
    CHANGE_PASSWORD,
}

@Composable
fun LoginScreen(
    viewModel: LoginViewModel,
    sessionManager: SessionManager,
    onNavigateToSignUp: () -> Unit,
    onNavigateToForgot: () -> Unit,
    onClose: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showCaptcha by remember { mutableStateOf(false) }

    AuthScaffold(
        title = "欢迎回来",
        onBack = onClose,
        backDescription = "返回我的页面",
        centerVertically = true,
    ) {
        AuthBanner(message = state.banner, onDismiss = viewModel::dismissBanner)

        AuthField(
            value = state.email,
            onValueChange = viewModel::onEmailChange,
            label = "邮箱",
            placeholder = "请输入邮箱地址",
            error = state.emailError,
            enabled = !state.submitting,
            keyboardType = KeyboardType.Email,
        )
        AuthField(
            value = state.password,
            onValueChange = viewModel::onPasswordChange,
            label = "密码",
            placeholder = "请输入密码",
            error = state.passwordError,
            enabled = !state.submitting,
            isPassword = true,
            imeAction = ImeAction.Done,
        )

        AuthPrimaryButton(
            text = if (state.submitting) "登录中…" else "登录",
            onClick = { if (viewModel.prepareSubmit()) showCaptcha = true },
            enabled = state.canSubmit,
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AuthTextLink(
                text = "忘记密码？",
                plain = true,
                enabled = !state.submitting,
                onClick = onNavigateToForgot,
            )
            AuthTextLink(
                text = "没有账号，去注册",
                enabled = !state.submitting,
                onClick = onNavigateToSignUp,
            )
        }

        LoginNote(modifier = Modifier.padding(top = 30.dp))
    }

    if (showCaptcha) {
        CaptchaDialog(
            sessionManager = sessionManager,
            onDismiss = { showCaptcha = false },
            onPass = { token ->
                showCaptcha = false
                viewModel.submit(token)
            },
        )
    }
}

@Composable
fun SignUpScreen(
    viewModel: SignUpViewModel,
    sessionManager: SessionManager,
    onNavigateToLogin: () -> Unit,
    onClose: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showCaptcha by remember { mutableStateOf(false) }

    AuthScaffold(
        title = "注册账号",
        subtitle = "使用邮箱注册，注册成功即登录；我们会发送一封验证码邮件确认是你在操作。",
        onBack = onClose,
        backDescription = "返回登录页",
    ) {
        AuthBanner(message = state.banner ?: state.info, onDismiss = viewModel::dismissNotice)

        AuthField(
            value = state.email,
            onValueChange = viewModel::onEmailChange,
            label = "邮箱",
            placeholder = "请输入邮箱地址",
            error = state.emailError,
            enabled = !state.submitting,
            keyboardType = KeyboardType.Email,
        )
        AuthField(
            value = state.code,
            onValueChange = viewModel::onCodeChange,
            label = "邮箱验证码",
            placeholder = "6 位验证码",
            error = state.codeError,
            enabled = !state.submitting,
            keyboardType = KeyboardType.NumberPassword,
            trailing = {
                AuthSendCodeButton(
                    label = state.sendCodeLabel,
                    enabled = state.canSendCode && !state.submitting,
                    onClick = { if (viewModel.prepareSendCode()) showCaptcha = true },
                )
            },
        )
        AuthField(
            value = state.password,
            onValueChange = viewModel::onPasswordChange,
            label = "设置密码",
            // 文案与后端规则一致（至少 8 位 + 大小写），比设计稿的"至少 6 位"更严，
            // 不能为了好看写一条用户会撞墙的提示
            placeholder = "至少 8 位，含大小写字母",
            error = state.passwordError,
            enabled = !state.submitting,
            isPassword = true,
        )
        AuthField(
            value = state.confirm,
            onValueChange = viewModel::onConfirmChange,
            label = "确认密码",
            placeholder = "再输入一次密码",
            error = state.confirmError,
            enabled = !state.submitting,
            isPassword = true,
            imeAction = ImeAction.Done,
        )

        AuthPrimaryButton(
            text = if (state.submitting) "注册中…" else "注册",
            onClick = viewModel::submit,
            enabled = state.canSubmit,
        )

        CenteredLinks(
            prompt = "已有账号？",
            linkText = "直接登录",
            enabled = !state.submitting,
            onClick = onNavigateToLogin,
        )
    }

    if (showCaptcha) {
        CaptchaDialog(
            sessionManager = sessionManager,
            onDismiss = { showCaptcha = false },
            onPass = { token ->
                showCaptcha = false
                viewModel.sendCode(token)
            },
        )
    }
}

/**
 * 忘记密码 / 修改密码。
 *
 * 两个入口共用同一个页面：忘记密码（未登录可达）与「我的 → 修改密码」
 * （已登录可达，预填当前邮箱）。重置成功后后端直接返回新会话，界面自动收起。
 *
 * @param backToLogin 非空时在底部显示「想起密码了？返回登录」（设计稿的居中链接行）；
 *   「修改密码」入口传 null——那时用户已登录，跳回登录页没有意义。
 */
@Composable
fun ForgotPasswordScreen(
    viewModel: ForgotPasswordViewModel,
    sessionManager: SessionManager,
    initialEmail: String,
    backDescription: String,
    onClose: () -> Unit,
    backToLogin: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showCaptcha by remember { mutableStateOf(false) }

    // 每次进入都清空上一次流程留下的验证码/密码/倒计时，邮箱重设为入口预填值
    LaunchedEffect(initialEmail) { viewModel.resetForNewEntry(initialEmail) }

    AuthScaffold(
        title = "重置密码",
        subtitle = "输入注册时用的邮箱，验证码通过后即可设置新密码。",
        onBack = onClose,
        backDescription = backDescription,
    ) {
        AuthBanner(message = state.banner ?: state.info, onDismiss = viewModel::dismissNotice)

        AuthField(
            value = state.email,
            onValueChange = viewModel::onEmailChange,
            label = "邮箱",
            placeholder = "请输入注册邮箱",
            error = state.emailError,
            enabled = !state.submitting,
            keyboardType = KeyboardType.Email,
        )
        AuthField(
            value = state.code,
            onValueChange = viewModel::onCodeChange,
            label = "邮箱验证码",
            placeholder = "6 位验证码",
            error = state.codeError,
            enabled = !state.submitting,
            keyboardType = KeyboardType.NumberPassword,
            trailing = {
                AuthSendCodeButton(
                    label = state.sendCodeLabel,
                    enabled = state.canSendCode && !state.submitting,
                    onClick = { if (viewModel.prepareSendCode()) showCaptcha = true },
                )
            },
        )
        AuthField(
            value = state.password,
            onValueChange = viewModel::onPasswordChange,
            label = "新密码",
            placeholder = "至少 8 位，含大小写字母",
            error = state.passwordError,
            enabled = !state.submitting,
            isPassword = true,
        )
        AuthField(
            value = state.confirm,
            onValueChange = viewModel::onConfirmChange,
            label = "确认新密码",
            placeholder = "再输入一次新密码",
            error = state.confirmError,
            enabled = !state.submitting,
            isPassword = true,
            imeAction = ImeAction.Done,
        )

        AuthPrimaryButton(
            text = if (state.submitting) "提交中…" else "重置密码",
            onClick = viewModel::submit,
            enabled = state.canSubmit,
        )

        if (backToLogin != null) {
            CenteredLinks(
                prompt = "想起密码了？",
                linkText = "返回登录",
                enabled = !state.submitting,
                onClick = backToLogin,
            )
        }
    }

    if (showCaptcha) {
        CaptchaDialog(
            sessionManager = sessionManager,
            onDismiss = { showCaptcha = false },
            onPass = { token ->
                showCaptcha = false
                viewModel.sendCode(token)
            },
        )
    }
}

/** 登录页底部说明：先说清"不登录也能用"，避免用户把登录当成强制门槛。 */
@Composable
private fun LoginNote(modifier: Modifier = Modifier) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = muted, fontWeight = FontWeight.Medium)) {
                append("未登录也能记账。")
            }
            append("账单先存在本机，登录后再同步到账号；返回「我的」页面即可继续使用。")
        },
        fontSize = 12.5.sp,
        lineHeight = 21.sp,
        color = muted,
        modifier = modifier.padding(horizontal = 2.dp),
    )
}

/** 居中的链接行：提示文字 + 绿色链接（注册页「已有账号？直接登录」同款）。 */
@Composable
private fun CenteredLinks(
    prompt: String,
    linkText: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 20.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = prompt,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 6.dp),
        )
        Spacer(Modifier.width(4.dp))
        AuthTextLink(text = linkText, enabled = enabled, onClick = onClick)
    }
}