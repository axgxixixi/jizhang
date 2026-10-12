package app.axg.test.forgot

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
 * 重置密码页：邮箱 + 验证码 + 新密码。
 *
 * 两个入口共用：登录页「忘记密码」（[onBack] 去登录页、按钮文案「返回登录」）
 * 与「我的」页「修改密码」（[onBack] 回主界面、[initialEmail] 预填当前邮箱）。
 * 两条路的重置机制相同——验证邮箱控制权后重设密码。重置成功后后端直接
 * 签发会话（改密即登录），由 MainActivity 收起本页，这里不处理"成功后去哪"。
 */
@Composable
fun ForgotPasswordScreen(
    onBack: () -> Unit,
    backLabel: String = "返回登录",
    initialEmail: String = "",
) {
    val app = LocalContext.current.applicationContext as TestApplication
    val viewModel: ForgotPasswordViewModel =
        viewModel(factory = ForgotPasswordViewModel.factory(app.sessionManager))
    val state by viewModel.state.collectAsState()

    // 点「获取验证码」先弹点选验证码；通过后带着一次性凭证才真正发送
    var captchaOpen by remember { mutableStateOf(false) }

    // 「修改密码」入口预填当前邮箱；用户已手动改过（含清空）就不覆盖。
    // 读 ViewModel 的当前值而不是组合状态：两个入口复用同一个 Activity 级
    // 缓存的 ViewModel 实例，首帧状态未必是空
    LaunchedEffect(Unit) {
        if (initialEmail.isNotEmpty() && viewModel.state.value.email.isEmpty()) {
            viewModel.onEmailChange(initialEmail)
        }
    }

    // 系统返回键与页面内返回按钮同一去向，不直接退出
    BackHandler(onBack = onBack)

    AuthPage {
        AuthHeader(
            title = "重置密码",
            subtitle = "输入注册邮箱，我们会发送验证码；验证通过后即可设置新密码。",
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
            placeholder = "新密码",
            isError = state.passwordError != null,
            errorText = state.passwordError,
            focusHint = "至少 ${AuthValidation.MIN_PASSWORD_LENGTH} 位，含大小写字母",
        )
        Spacer(Modifier.height(12.dp))

        AuthPasswordField(
            value = state.confirm,
            onValueChange = viewModel::onConfirmChange,
            placeholder = "确认新密码",
            isError = state.confirmError != null,
            errorText = state.confirmError,
            focusHint = "需与上方密码一致",
            imeAction = ImeAction.Done,
            // 键盘上直接回车提交，省一次"收起键盘再点按钮"
            keyboardActions = KeyboardActions(onDone = { viewModel.submit() }),
        )
        Spacer(Modifier.height(24.dp))

        AuthPrimaryButton(
            text = if (state.submitting) "重置中…" else "重置密码",
            onClick = viewModel::submit,
            enabled = state.canSubmit,
            loading = state.submitting,
        )
        Spacer(Modifier.height(12.dp))

        AuthGhostButton(
            text = backLabel,
            onClick = onBack,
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