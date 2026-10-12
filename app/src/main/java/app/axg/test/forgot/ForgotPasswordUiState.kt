package app.axg.test.forgot

/**
 * 忘记密码页状态。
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

    /** 发送按钮上的文字。 */
    val sendCodeLabel: String
        get() = when {
            sendingCode -> "发送中…"
            cooldownSeconds > 0 -> "${cooldownSeconds}s"
            else -> "获取验证码"
        }

    /** 与注册页同理：不禁用按钮，点了之后由 submit() 指出具体哪里没填对。 */
    val canSubmit: Boolean get() = !submitting
}