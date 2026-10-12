package app.axg.test.forgot

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.axg.test.auth.AuthErrors
import app.axg.test.auth.AuthField
import app.axg.test.auth.AuthValidation
import app.axg.test.data.SessionManager
import app.axg.test.network.ApiError
import app.axg.test.network.toApiError
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 忘记密码页状态机（验证码发送 + 倒计时 + 重置提交）。
 *
 * 与注册页同一套模式；重置成功后不在这里导航——`SessionManager` 变成
 * LoggedIn 后 MainActivity 会收起认证页（改密即登录，后端直接返回会话）。
 */
class ForgotPasswordViewModel(private val sessionManager: SessionManager) : ViewModel() {

    private val _state = MutableStateFlow(ForgotPasswordUiState())
    val state: StateFlow<ForgotPasswordUiState> = _state.asStateFlow()

    private var cooldownJob: Job? = null

    fun onEmailChange(value: String) {
        _state.update { it.copy(email = value, emailError = null) }
    }

    fun onCodeChange(value: String) {
        // 只留数字，粘贴带空格的内容也能用
        val digits = value.filter(Char::isDigit).take(AuthValidation.CODE_LENGTH)
        _state.update { it.copy(code = digits, codeError = null) }
    }

    fun onPasswordChange(value: String) {
        _state.update { it.copy(password = value, passwordError = null) }
    }

    fun onConfirmChange(value: String) {
        _state.update { it.copy(confirm = value, confirmError = null) }
    }

    fun dismissNotice() {
        _state.update { it.copy(banner = null, info = null) }
    }

    /**
     * 点「获取验证码」时先本地校验：都过了才该弹点选验证码弹窗。
     * 返回 true 表示"可以进入验证码这一步"。
     */
    fun prepareSendCode(): Boolean {
        val current = _state.value
        if (!current.canSendCode) return false
        val emailProblem = AuthValidation.emailProblem(current.email)
        if (emailProblem != null) {
            _state.update { it.copy(emailError = emailProblem) }
            return false
        }
        return true
    }

    /**
     * 真正发送验证码。[captchaToken] 由点选验证码弹窗签发（服务端强制、一次一用）——
     * 不带或已失效时后端返回 2011，走横幅提示。
     */
    fun sendCode(captchaToken: String?) {
        val current = _state.value
        if (!current.canSendCode) return

        val emailProblem = AuthValidation.emailProblem(current.email)
        if (emailProblem != null) {
            _state.update { it.copy(emailError = emailProblem) }
            return
        }

        _state.update { it.copy(sendingCode = true, banner = null, info = null) }

        viewModelScope.launch {
            try {
                sessionManager.sendResetCode(
                    AuthValidation.normalizeEmail(current.email),
                    captchaToken,
                )
                // 后端对未注册邮箱静默成功：这里永远提示"已发送"，不发信只有
                // 邮箱主人等不到——服务端刻意不给"该邮箱是否注册过"的信号
                _state.update { it.copy(sendingCode = false, info = "验证码已发送，请查收邮件") }
                startCooldown(DEFAULT_COOLDOWN_SECONDS)
            } catch (e: Throwable) {
                val error = AuthErrors.from(e.toApiError())
                _state.update {
                    it.copy(
                        sendingCode = false,
                        emailError = if (error.field == AuthField.EMAIL) error.message else null,
                        banner = if (error.field == AuthField.BANNER) error.message else null,
                    )
                }
                // 后端说"N 秒后再试"，就按它说的倒计时，别让用户反复撞墙
                if (e is ApiError.Business) {
                    retryAfterSeconds(e.display)?.let { startCooldown(it) }
                }
            }
        }
    }

    fun submit() {
        val current = _state.value
        if (current.submitting) return

        val emailProblem = AuthValidation.emailProblem(current.email)
        val codeProblem = AuthValidation.codeProblem(current.code)
        val passwordProblem = AuthValidation.passwordProblem(current.password)
        val confirmProblem = AuthValidation.confirmProblem(current.password, current.confirm)

        if (emailProblem != null || codeProblem != null ||
            passwordProblem != null || confirmProblem != null
        ) {
            _state.update {
                it.copy(
                    emailError = emailProblem,
                    codeError = codeProblem,
                    passwordError = passwordProblem,
                    confirmError = confirmProblem,
                )
            }
            return
        }

        _state.update { it.copy(submitting = true, banner = null, info = null) }

        viewModelScope.launch {
            try {
                sessionManager.resetPassword(
                    email = AuthValidation.normalizeEmail(current.email),
                    code = current.code,
                    newPassword = current.password,
                )
                // 成功：状态机切到 LoggedIn（改密即登录），MainActivity 接管
                _state.update { it.copy(submitting = false, password = "", confirm = "") }
            } catch (e: Throwable) {
                val error = AuthErrors.from(e.toApiError())
                _state.update {
                    it.copy(
                        submitting = false,
                        emailError = if (error.field == AuthField.EMAIL) error.message else null,
                        codeError = if (error.field == AuthField.CODE) error.message else null,
                        passwordError = if (error.field == AuthField.PASSWORD) error.message else null,
                        banner = if (error.field == AuthField.BANNER) error.message else null,
                    )
                }
            }
        }
    }

    // ---------------- 倒计时 ----------------

    private fun startCooldown(seconds: Int) {
        cooldownJob?.cancel()
        cooldownJob = viewModelScope.launch {
            for (remaining in seconds downTo 1) {
                _state.update { it.copy(cooldownSeconds = remaining) }
                delay(1000)
            }
            _state.update { it.copy(cooldownSeconds = 0) }
        }
    }

    /** 从 "…请 45 秒后再试" 里抠出秒数；抠不到就返回 null。 */
    private fun retryAfterSeconds(message: String): Int? =
        Regex("(\\d+)\\s*秒").find(message)?.groupValues?.get(1)?.toIntOrNull()

    companion object {
        private const val DEFAULT_COOLDOWN_SECONDS = 60

        fun factory(sessionManager: SessionManager): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    ForgotPasswordViewModel(sessionManager) as T
            }
    }
}