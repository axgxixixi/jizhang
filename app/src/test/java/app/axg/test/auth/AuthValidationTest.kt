package app.axg.test.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AuthValidationTest {

    @Test
    fun `accepts ordinary emails`() {
        assertNull(AuthValidation.emailProblem("a@b.com"))
        assertNull(AuthValidation.emailProblem("first.last+tag@sub.example.cn"))
        // 前后空格应当被容忍——用户从别处粘贴时很常见
        assertNull(AuthValidation.emailProblem("  a@b.com  "))
    }

    @Test
    fun `rejects malformed emails`() {
        assertNotNull(AuthValidation.emailProblem(""))
        assertNotNull(AuthValidation.emailProblem("   "))
        assertNotNull(AuthValidation.emailProblem("notanemail"))
        assertNotNull(AuthValidation.emailProblem("a@b"))        // 没有顶级域
        assertNotNull(AuthValidation.emailProblem("a b@c.com"))  // 含空格
        assertNotNull(AuthValidation.emailProblem("@b.com"))
    }

    @Test
    fun `normalises email to lowercase and trims`() {
        assertEquals("a@b.com", AuthValidation.normalizeEmail("  A@B.CoM "))
    }

    @Test
    fun `password must be 8+ chars with upper and lower case`() {
        assertNull(AuthValidation.passwordProblem("Abcd1234"))
        assertNull(AuthValidation.passwordProblem("aB345678"))
        assertNotNull(AuthValidation.passwordProblem(""))
        assertNotNull(AuthValidation.passwordProblem("Abc1234"))   // 不足 8 位
        assertNotNull(AuthValidation.passwordProblem("abcdefgh"))  // 没有大写
        assertNotNull(AuthValidation.passwordProblem("ABCDEFGH"))  // 没有小写
        assertNotNull(AuthValidation.passwordProblem("12345678"))  // 没有字母
    }

    /**
     * 登录时不校验密码长度：旧账号可能是在更宽松的规则下注册的，
     * 用当前规则把它们挡在门外会让人无法登录，交给后端判定。
     */
    @Test
    fun `login password only checks for emptiness`() {
        assertNull(AuthValidation.loginPasswordProblem("1"))
        assertNotNull(AuthValidation.loginPasswordProblem(""))
    }

    @Test
    fun `confirm must match password`() {
        assertNull(AuthValidation.confirmProblem("abc123", "abc123"))
        assertNotNull(AuthValidation.confirmProblem("abc123", "abc124"))
        assertNotNull(AuthValidation.confirmProblem("abc123", ""))
    }

    @Test
    fun `code must be exactly six digits`() {
        assertNull(AuthValidation.codeProblem("123456"))
        assertNull(AuthValidation.codeProblem(" 123456 "))
        assertNotNull(AuthValidation.codeProblem(""))
        assertNotNull(AuthValidation.codeProblem("12345"))
        assertNotNull(AuthValidation.codeProblem("1234567"))
        assertNotNull(AuthValidation.codeProblem("12345a"))
    }
}