package com.jianji.app.auth

/**
 * 本地表单校验。
 *
 * 与后端 `schemas.py` / `services/auth.py` 的规则保持一致，但**不替代**后端校验
 * ——这里只是让用户不必等一次网络往返才知道邮箱少了个 @。
 * 后端才是权威，两边不一致时以后端为准。
 */
object AuthValidation {

    /** 与后端 PASSWORD_MIN_LENGTH 保持一致 */
    const val MIN_PASSWORD_LENGTH = 8

    /** 验证码位数，与后端 CODE_LENGTH 保持一致 */
    const val CODE_LENGTH = 6

    // 务实的邮箱正则：真正的有效性只有发信才知道，这里只拦明显不像的
    private val EMAIL = Regex("^[^@\\s]+@[^@\\s.]+(\\.[^@\\s.]+)+$")

    /** 密码强度：至少一个大写 + 一个小写（与后端 security.py 的 [A-Z]/[a-z] 口径一致）。 */
    private val HAS_UPPER = Regex("[A-Z]")
    private val HAS_LOWER = Regex("[a-z]")

    fun normalizeEmail(raw: String): String = raw.trim().lowercase()

    /** 返回不合规的原因；合规返回 null。 */
    fun emailProblem(raw: String): String? {
        val email = raw.trim()
        return when {
            email.isEmpty() -> "请输入邮箱"
            email.length > 255 -> "邮箱过长"
            !EMAIL.matches(email) -> "邮箱格式不正确"
            else -> null
        }
    }

    fun passwordProblem(raw: String): String? = when {
        raw.isEmpty() -> "请输入密码"
        raw.length < MIN_PASSWORD_LENGTH -> "密码至少 $MIN_PASSWORD_LENGTH 位"
        !HAS_UPPER.containsMatchIn(raw) || !HAS_LOWER.containsMatchIn(raw) ->
            "密码需同时包含大写和小写字母"

        else -> null
    }

    fun confirmProblem(password: String, confirm: String): String? = when {
        confirm.isEmpty() -> "请再次输入密码"
        confirm != password -> "两次输入的密码不一致"
        else -> null
    }

    /** 登录时不校验密码长度——旧账号的密码规则可能已经变了，交给后端判定。 */
    fun loginPasswordProblem(raw: String): String? =
        if (raw.isEmpty()) "请输入密码" else null

    fun codeProblem(raw: String): String? {
        val code = raw.trim()
        return when {
            code.isEmpty() -> "请输入验证码"
            code.length != CODE_LENGTH -> "验证码为 $CODE_LENGTH 位数字"
            !code.all(Char::isDigit) -> "验证码只能是数字"
            else -> null
        }
    }
}