package app.axg.test.login

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.axg.test.TestApplication
import app.axg.test.ui.components.AuthBanner
import app.axg.test.ui.components.AuthHeader
import app.axg.test.ui.components.AuthPage
import app.axg.test.ui.components.AuthPasswordField
import app.axg.test.ui.components.AuthPrimaryButton
import app.axg.test.ui.components.AuthTextField
import app.axg.test.ui.components.AuthTextLink
import app.axg.test.ui.components.CaptchaDialog
import app.axg.test.ui.theme.AnthropicInkDim

/**
 * 登录页（Anthropic 风格：象牙白底、衬线标题、陶土橙主按钮）。
 *
 * 登录成功不在这里导航——`SessionManager` 变 LoggedIn 后 MainActivity
 * 自己收起本页。左上角返回箭头与系统返回键都调 [onCancel]（回「我的」页）。
 */
@Composable
fun LoginScreen(
    onNavigateToSignUp: () -> Unit,
    onNavigateToForgot: () -> Unit,
    /** 非 null 时显示左上角返回箭头（从未登录的主界面进来时可用）。 */
    onCancel: (() -> Unit)? = null,
    /** 会话被动失效时带过来的原因，进页面展示一次。 */
    initialError: String? = null,
    onInitialErrorShown: () -> Unit = {},
) {
    val app = LocalContext.current.applicationContext as TestApplication
    val viewModel: LoginViewModel = viewModel(factory = LoginViewModel.factory(app.sessionManager))
    val state by viewModel.state.collectAsState()

    // 点「登录」先弹点选验证码；通过后带着一次性凭证才真正提交
    var captchaOpen by remember { mutableStateOf(false) }

    LaunchedEffect(initialError) {
        if (!initialError.isNullOrBlank()) {
            viewModel.showBanner(initialError)
            onInitialErrorShown()
        }
    }

    // 系统返回键与左上角箭头同一去向（关闭登录页回主界面）
    BackHandler(enabled = onCancel != null) { onCancel?.invoke() }

    AuthPage(onBack = onCancel, backDescription = "返回我的页面") {
        AuthHeader(
            title = "欢迎回来",
            subtitle = "登录后，记账数据将同步到云端。",
        )
        Spacer(Modifier.height(28.dp))

        val banner = state.banner
        if (banner != null) {
            AuthBanner(banner)
            Spacer(Modifier.height(16.dp))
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

        AuthPasswordField(
            value = state.password,
            onValueChange = viewModel::onPasswordChange,
            placeholder = "密码",
            isError = state.passwordError != null,
            errorText = state.passwordError,
            imeAction = ImeAction.Done,
            // 键盘上直接回车 = 点「登录」：先过验证码，再提交
            keyboardActions = KeyboardActions(onDone = {
                if (viewModel.prepareSubmit()) captchaOpen = true
            }),
        )
        Spacer(Modifier.height(22.dp))

        AuthPrimaryButton(
            text = if (state.submitting) "登录中…" else "登录",
            onClick = { if (viewModel.prepareSubmit()) captchaOpen = true },
            enabled = state.canSubmit,
            loading = state.submitting,
        )
        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            AuthTextLink(
                text = "忘记密码？",
                onClick = onNavigateToForgot,
                enabled = !state.submitting,
            )
        }
        Spacer(Modifier.height(18.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("还没有账号？", fontSize = 14.sp, color = AnthropicInkDim)
            AuthTextLink(
                text = "立即注册",
                onClick = onNavigateToSignUp,
                enabled = !state.submitting,
            )
        }
        Spacer(Modifier.height(8.dp))
    }

    if (captchaOpen) {
        CaptchaDialog(
            sessionManager = app.sessionManager,
            onDismiss = { captchaOpen = false },
            onPass = { token ->
                captchaOpen = false
                viewModel.submit(token)
            },
        )
    }
}