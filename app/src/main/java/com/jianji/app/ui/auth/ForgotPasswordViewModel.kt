package com.jianji.app.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.jianji.app.auth.AuthErrors
import com.jianji.app.auth.AuthField
import com.jianji.app.auth.AuthValidation
import com.jianji.app.data.SessionManager
import com.jianji.app.network.ApiError
import com.jianji.app.network.toApiError
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 忘记密码 / 修改密码页状态。
 *
 * 字段与注册页同构（邮箱 / 验证码 / 新密码 / 确认），区别只在提交动作：
 * 重置成功后后端直接返回新会话，用户以新密码进入登录态。
 */
data class ForgotPasswordUiState(
    val email: String = "",
    val code: String = "",
    /** 新密码 */
    val password: String = "",
    val confirm: String = "",
    val emailError: String? = null,
    val codeError: String? = null,
    val passwordError: String? = null,
    val confirmError: String? = null,
    /** 顶部横幅：凭据/限流/网络等不属于单个输入框的错误。 */
    val banner: String? = null,
    /** 中性提示（如"验证码已发送"），与错误区分开。 */
    val info: String? = null,
    val sendingCode: Boolean = false,
    val submitting: Boolean = false,
    /** 重发倒计时剩余秒数，> 0 时按钮禁用。 */
    val cooldownSeconds: Int = 0,
) {
    val canSendCode: Boolean get() = !sendingCode && cooldownSeconds <= 0 && email.isNotBlank()

    /** 发送按钮上的文字（倒计时期间带「重新发送」前缀，与设计稿一致）。 */
    val sendCodeLabel: String
        get() = when {
            sendingCode -> "发送中…"
            cooldownSeconds > 0 -> "重新发送 ${cooldownSeconds}s"
            else -> "获取验证码"
        }

    /** 与注册页同理：不禁用按钮，点了之后由 submit() 指出具体哪里没填对。 */
    val canSubmit: Boolean get() = !submitting
}

/**
 * 忘记密码页状态机（验证码发送 + 倒计时 + 重置提交）。
 *
 * 重置成功后不在这里导航——会话变成 LoggedIn 后界面自动收起认证页
 * （改密即登录，后端直接返回会话）。
 */
class ForgotPasswordViewModel(private val sessionManager: SessionManager) : ViewModel() {

    private val _state = MutableStateFlow(ForgotPasswordUiState())
    val state: StateFlow<ForgotPasswordUiState> = _state.asStateFlow()

    private var cooldownJob: Job? = null

    /**
     * 每次从入口进入页面时调用：清空上一次流程留下的全部状态
     * （验证码 / 密码 / 错误 / 横幅 / 倒计时），邮箱重设为入口预填值。
     *
     * 两个入口（登录页「忘记密码」与「我的」页「修改密码」）复用同一个
     * ViewModel 实例——不重置的话，上一次填过的验证码会"穿越"到下一次进入，
     * 页面看起来像没清理过。
     */
    fun resetForNewEntry(initialEmail: String) {
        cooldownJob?.cancel()
        _state.value = ForgotPasswordUiState(email = initialEmail)
    }

    fun onEmailChange(value: String) {
        _state.update { it.copy(email = value, emailError = null) }
    }

    fun onCodeChange(value: String) {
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

    /** 真正发送验证码。[captchaToken] 由点选验证码弹窗签发（服务端强制、一次一用）。 */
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
                _state.update { it.copy(submitting = false) }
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