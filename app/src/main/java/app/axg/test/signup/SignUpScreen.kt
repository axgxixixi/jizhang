package app.axg.test.signup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.axg.test.TestApplication
import app.axg.test.auth.AuthValidation
import app.axg.test.ui.components.AuthBanner
import app.axg.test.ui.components.AuthGhostButton
import app.axg.test.ui.components.AuthHeader
import app.axg.test.ui.components.AuthPage
import app.axg.test.ui.components.AuthPasswordField
import app.axg.test.ui.components.AuthPrimaryButton
import app.axg.test.ui.components.AuthSmsButton
import app.axg.test.ui.components.AuthTextField
import app.axg.test.ui.components.CaptchaDialog

/**
 * 注册页（Anthropic 风格）。
 *
 * 注册即登录：成功后 `SessionManager` 变 LoggedIn，MainActivity 收起本页。
 * 页面内「返回登录」按钮与系统返回键都回登录页。
 */
@Composable
fun SignUpScreen(onNavigateToLogin: () -> Unit) {
    val app = LocalContext.current.applicationContext as TestApplication
    val viewModel: SignUpViewModel = viewModel(factory = SignUpViewModel.factory(app.sessionManager))
    val state by viewModel.state.collectAsState()

    // 点「获取验证码」先弹点选验证码；通过后带着一次性凭证才真正发送
    var captchaOpen by remember { mutableStateOf(false) }

    BackHandler(onBack = onNavigateToLogin)

    AuthPage {
        AuthHeader(
            title = "创建账号",
            subtitle = "注册后记账数据将同步到云端，换设备也不丢。",
        )
        Spacer(Modifier.height(26.dp))

        val banner = state.banner
        if (banner != null) {
            AuthBanner(banner)
            Spacer(Modifier.height(14.dp))
        }
        val info = state.info
        if (info != null) {
            AuthBanner(info, isError = false)
            Spacer(Modifier.height(14.dp))
        }

        AuthTextField(
            value = state.email,
            onValueChange = viewModel::onEmailChange,
            placeholder = "邮箱",
            isError = state.emailError != null,
            errorText = state.emailError,
            focusHint = "请输入您的电子邮箱",
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Next,
            ),
        )
        Spacer(Modifier.height(12.dp))

        // 验证码 + 获取按钮同一行：两者是一件事
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            AuthTextField(
                value = state.code,
                onValueChange = viewModel::onCodeChange,
                placeholder = "验证码",
                isError = state.codeError != null,
                errorText = state.codeError,
                focusHint = "${AuthValidation.CODE_LENGTH} 位数字验证码",
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.NumberPassword,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            AuthSmsButton(
                text = state.sendCodeLabel,
                onClick = { if (viewModel.prepareSendCode()) captchaOpen = true },
                enabled = state.canSendCode,
            )
        }
        Spacer(Modifier.height(12.dp))

        AuthPasswordField(
            value = state.password,
            onValueChange = viewModel::onPasswordChange,
            placeholder = "密码",
            isError = state.passwordError != null,
            errorText = state.passwordError,
            focusHint = "至少 ${AuthValidation.MIN_PASSWORD_LENGTH} 位，含大小写字母",
        )
        Spacer(Modifier.height(12.dp))

        AuthPasswordField(
            value = state.confirm,
            onValueChange = viewModel::onConfirmChange,
            placeholder = "确认密码",
            isError = state.confirmError != null,
            errorText = state.confirmError,
            focusHint = "需与上方密码一致",
            imeAction = ImeAction.Done,
            keyboardActions = KeyboardActions(onDone = { viewModel.submit() }),
        )
        Spacer(Modifier.height(24.dp))

        AuthPrimaryButton(
            text = if (state.submitting) "注册中…" else "注册并登录",
            onClick = viewModel::submit,
            enabled = state.canSubmit,
            loading = state.submitting,
        )
        Spacer(Modifier.height(12.dp))

        AuthGhostButton(
            text = "返回登录",
            onClick = onNavigateToLogin,
            enabled = !state.submitting,
        )
        Spacer(Modifier.height(8.dp))
    }

    if (captchaOpen) {
        CaptchaDialog(
            sessionManager = app.sessionManager,
            onDismiss = { captchaOpen = false },
            onPass = { token ->
                captchaOpen = false
                viewModel.sendCode(token)
            },
        )
    }
}