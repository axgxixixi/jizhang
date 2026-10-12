package app.axg.test.login

data class LoginUiState(
    val email: String = "",
    val password: String = "",
    val emailError: String? = null,
    val passwordError: String? = null,
    /** 页面顶部横幅：凭据错误、限流、网络失败等不属于某个输入框的错误。 */
    val banner: String? = null,
    val submitting: Boolean = false,
) {
    /** 提交按钮是否可点。允许留空时点了给提示，所以这里只看是否正在提交。 */
    val canSubmit: Boolean get() = !submitting
}