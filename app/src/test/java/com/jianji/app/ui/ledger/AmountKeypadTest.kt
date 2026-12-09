package com.jianji.app.ui.ledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [AmountKeypad] 的输入过滤与解析测试。
 *
 * 输入来自系统输入法（不再是自绘键盘）：[AmountKeypad.sanitize] 逐次过滤原始
 * 文本（整数 7 位、小数 2 位、一个小数点），[AmountKeypad.toCents] 负责
 * "什么算合法金额"（>0、上限 100 万，与表单校验同一规则）。
 */
class AmountKeypadTest {

    // ---------------- sanitize：输入过滤 ----------------

    @Test
    fun `普通输入原样保留`() {
        assertEquals("12", AmountKeypad.sanitize("12"))
        assertEquals("12.3", AmountKeypad.sanitize("12.3"))
        assertEquals("0.05", AmountKeypad.sanitize("0.05"))
    }

    @Test
    fun `小数位最多两位`() {
        assertEquals("12.34", AmountKeypad.sanitize("12.345"))
    }

    @Test
    fun `整数位最多七位`() {
        assertEquals("1234567", AmountKeypad.sanitize("12345678"))
    }

    @Test
    fun `只认第一个小数点`() {
        assertEquals("12.34", AmountKeypad.sanitize("12.3.4"))
    }

    @Test
    fun `中文句号与全角点折成半角`() {
        assertEquals("12.5", AmountKeypad.sanitize("12。5"))
        assertEquals("12.5", AmountKeypad.sanitize("12．5"))
    }

    @Test
    fun `非法字符被剔除`() {
        assertEquals("12", AmountKeypad.sanitize("1a2"))
        assertEquals("1234.5", AmountKeypad.sanitize("1,234.5"))
    }

    @Test
    fun `以小数点开头补前导零`() {
        assertEquals("0.5", AmountKeypad.sanitize(".5"))
    }

    @Test
    fun `结尾的小数点保留`() {
        // "12." 是"正在输入小数"的中间态，不能吃掉
        assertEquals("12.", AmountKeypad.sanitize("12."))
        assertEquals("0.", AmountKeypad.sanitize("."))
    }

    @Test
    fun `空串保持为空`() {
        assertEquals("", AmountKeypad.sanitize(""))
    }

    // ---------------- toCents：解析与校验 ----------------

    @Test
    fun `转分 - 整数与小数`() {
        assertEquals(1200L, AmountKeypad.toCents("12"))
        assertEquals(1230L, AmountKeypad.toCents("12.3"))
        assertEquals(1234L, AmountKeypad.toCents("12.34"))
        assertEquals(1200L, AmountKeypad.toCents("12."))
        assertEquals(5L, AmountKeypad.toCents("0.05"))
    }

    @Test
    fun `空与零不可提交`() {
        assertNull(AmountKeypad.toCents(""))
        assertNull(AmountKeypad.toCents("0"))
        assertNull(AmountKeypad.toCents("0.00"))
        assertNull(AmountKeypad.toCents("."))
    }

    @Test
    fun `超过上限不可提交`() {
        // 输入允许 7 位整数，但金额上限是 100 万元（与表单校验同一规则）
        assertNull(AmountKeypad.toCents("9999999"))
        assertEquals(100_000_000L, AmountKeypad.toCents("1000000"))
    }
}