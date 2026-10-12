package app.axg.test.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.axg.test.auth.AuthErrors
import app.axg.test.auth.AuthField
import app.axg.test.auth.AuthValidation
import app.axg.test.data.SessionManager
import app.axg.test.network.toApiError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 登录页状态。
 *
 * 登录成功后**不在这里导航**——`SessionManager` 的状态变成 LoggedIn 后，
 * MainActivity 会自己切到首页。ViewModel 关心"提交结果"，不关心"去哪"，
 * 这样会话过期的被动跳转和主动登录走的是同一条路。
 */
class LoginViewModel(private val sessionManager: SessionManager) : ViewModel() {

    private val _state = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    fun onEmailChange(value: String) {
        _state.update { it.copy(email = value, emailError = null) }
    }

    fun onPasswordChange(value: String) {
        _state.update { it.copy(password = value, passwordError = null) }
    }

    fun dismissBanner() {
        _state.update { it.copy(banner = null) }
    }

    /** 会话被动失效时由外部（MainActivity）塞进来的提示。 */
    fun showBanner(message: String) {
        _state.update { it.copy(banner = message) }
    }

    /**
     * 点「登录」时先本地校验：都过了才该弹点选验证码弹窗。
     * 返回 true 表示"可以进入验证码这一步"。
     */
    fun prepareSubmit(): Boolean = validate(_state.value)

    /**
     * 真正的提交。[captchaToken] 由点选验证码弹窗签发（服务端强制、一次一用）——
     * 不带或已失效时后端返回 2011，走横幅提示。
     */
    fun submit(captchaToken: String?) {
        val current = _state.value
        if (current.submitting) return
        if (!validate(current)) return

        _state.update { it.copy(submitting = true, banner = null) }

        viewModelScope.launch {
            try {
                sessionManager.login(
                    email = AuthValidation.normalizeEmail(current.email),
                    password = current.password,
                    captchaToken = captchaToken,
                )
                // 成功：状态机已经切到 LoggedIn，MainActivity 会接管跳转
                _state.update { it.copy(submitting = false, password = "") }
            } catch (e: Throwable) {
                val error = AuthErrors.from(e.toApiError())
                _state.update {
                    it.copy(
                        submitting = false,
                        emailError = if (error.field == AuthField.EMAIL) error.message else null,
                        passwordError = if (error.field == AuthField.PASSWORD) error.message else null,
                        banner = if (error.field == AuthField.BANNER) error.message else null,
                    )
                }
            }
        }
    }

    /** 表单本地校验：不过时写好错误提示并返回 false。 */
    private fun validate(current: LoginUiState): Boolean {
        val emailProblem = AuthValidation.emailProblem(current.email)
        val passwordProblem = AuthValidation.loginPasswordProblem(current.password)
        if (emailProblem != null || passwordProblem != null) {
            _state.update {
                it.copy(emailError = emailProblem, passwordError = passwordProblem)
            }
            return false
        }
        return true
    }

    companion object {
        fun factory(sessionManager: SessionManager): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    LoginViewModel(sessionManager) as T
            }
    }
}