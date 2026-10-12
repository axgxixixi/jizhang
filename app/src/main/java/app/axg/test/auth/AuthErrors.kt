package app.axg.test.auth

import app.axg.test.network.ApiError
import app.axg.test.network.ErrorCodes

/** 一条错误提示应该挂在哪个位置。 */
enum class AuthField {
    EMAIL,
    PASSWORD,
    CONFIRM,
    CODE,

    /** 不属于任何输入框，用页面顶部的横幅展示。 */
    BANNER,
}

data class AuthError(val message: String, val field: AuthField) {
    companion object {
        fun banner(message: String) = AuthError(message, AuthField.BANNER)
    }
}

/**
 * 把后端的错误码翻译成"该显示在哪、显示什么"。
 *
 * 文案直接用后端返回的 `message`——后端已经把话说清楚了，客户端再维护一份
 * 文案表只会两边不同步。这里只负责**归类到字段**，让 UI 知道往哪放。
 */
object AuthErrors {

    fun from(error: ApiError): AuthError {
        val field = if (error is ApiError.Business) {
            when (error.code) {
                ErrorCodes.INVALID_EMAIL,
                ErrorCodes.EMAIL_TAKEN,
                -> AuthField.EMAIL

                ErrorCodes.WEAK_PASSWORD -> AuthField.PASSWORD

                ErrorCodes.INVALID_CODE,
                ErrorCodes.CODE_SEND_TOO_OFTEN,
                -> AuthField.CODE

                // 凭据错误、限流、会话问题都放横幅：它们不属于某个输入框
                else -> AuthField.BANNER
            }
        } else {
            // 网络/协议层失败一律走横幅
            AuthField.BANNER
        }
        return AuthError(error.display, field)
    }

    /** 本地校验（其实不是"错误"，是还没提交的表单问题）。 */
    fun local(message: String, field: AuthField): AuthError = AuthError(message, field)
}