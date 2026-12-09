package com.jianji.app.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** 表单校验规则测试（移植自 test 项目，用例名按本项目风格改成中文）。 */
class AuthValidationTest {

    @Test
    fun `接受常见邮箱格式`() {
        assertNull(AuthValidation.emailProblem("a@b.com"))
        assertNull(AuthValidation.emailProblem("first.last+tag@sub.example.cn"))
        // 前后空格应当被容忍——用户从别处粘贴时很常见
        assertNull(AuthValidation.emailProblem("  a@b.com  "))
    }

    @Test
    fun `拒绝明显不合法的邮箱`() {
        assertNotNull(AuthValidation.emailProblem(""))
        assertNotNull(AuthValidation.emailProblem("   "))
        assertNotNull(AuthValidation.emailProblem("notanemail"))
        assertNotNull(AuthValidation.emailProblem("a@b"))        // 没有顶级域
        assertNotNull(AuthValidation.emailProblem("a b@c.com"))  // 含空格
        assertNotNull(AuthValidation.emailProblem("@b.com"))
    }

    @Test
    fun `邮箱归一化为小写并去空格`() {
        assertEquals("a@b.com", AuthValidation.normalizeEmail("  A@B.CoM "))
    }

    @Test
    fun `密码至少八位且含大小写`() {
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
    fun `登录密码只检查是否为空`() {
        assertNull(AuthValidation.loginPasswordProblem("1"))
        assertNotNull(AuthValidation.loginPasswordProblem(""))
    }

    @Test
    fun `两次密码必须一致`() {
        assertNull(AuthValidation.confirmProblem("abc123", "abc123"))
        assertNotNull(AuthValidation.confirmProblem("abc123", "abc124"))
        assertNotNull(AuthValidation.confirmProblem("abc123", ""))
    }

    @Test
    fun `验证码必须是六位数字`() {
        assertNull(AuthValidation.codeProblem("123456"))
        assertNull(AuthValidation.codeProblem(" 123456 "))
        assertNotNull(AuthValidation.codeProblem(""))
        assertNotNull(AuthValidation.codeProblem("12345"))
        assertNotNull(AuthValidation.codeProblem("1234567"))
        assertNotNull(AuthValidation.codeProblem("12345a"))
    }
}