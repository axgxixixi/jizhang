package com.jianji.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 金额格式化与输入解析测试。
 * 重点：全程整数运算、边界拒绝、千分位展示。
 */
class MoneyFormatTest {

    @Test
    fun `格式化为两位小数并加千分位`() {
        assertEquals("0.00", MoneyFormat.formatMinor(0))
        assertEquals("0.05", MoneyFormat.formatMinor(5))
        assertEquals("0.50", MoneyFormat.formatMinor(50))
        assertEquals("20.00", MoneyFormat.formatMinor(2000))
        assertEquals("1,234.56", MoneyFormat.formatMinor(123456))
        assertEquals("1,000,000.00", MoneyFormat.formatMinor(100_000_000))
    }

    @Test
    fun `带符号格式化`() {
        assertEquals("¥18.50", MoneyFormat.formatMinorWithSymbol(1850))
    }

    @Test
    fun `负数格式化`() {
        assertEquals("-20.00", MoneyFormat.formatMinor(-2000))
        assertEquals("-1,234.56", MoneyFormat.formatMinor(-123456))
    }

    @Test
    fun `解析用户输入`() {
        assertEquals(1200L, MoneyFormat.parseUserInputToMinor("12"))
        assertEquals(1200L, MoneyFormat.parseUserInputToMinor("12.0"))
        assertEquals(1250L, MoneyFormat.parseUserInputToMinor("12.5"))
        assertEquals(1250L, MoneyFormat.parseUserInputToMinor("12.50"))
        assertEquals(1L, MoneyFormat.parseUserInputToMinor("0.01"))
        assertEquals(2000L, MoneyFormat.parseUserInputToMinor(" 20 "))
    }

    @Test
    fun `拒绝非法输入`() {
        assertNull(MoneyFormat.parseUserInputToMinor(""))
        assertNull(MoneyFormat.parseUserInputToMinor("   "))
        assertNull(MoneyFormat.parseUserInputToMinor("0"))
        assertNull(MoneyFormat.parseUserInputToMinor("0.00"))
        assertNull(MoneyFormat.parseUserInputToMinor("-5"))
        assertNull(MoneyFormat.parseUserInputToMinor("abc"))
        assertNull(MoneyFormat.parseUserInputToMinor("12.345"))
        assertNull(MoneyFormat.parseUserInputToMinor("1,000"))
        assertNull(MoneyFormat.parseUserInputToMinor("¥20"))
        assertNull(MoneyFormat.parseUserInputToMinor("1000001"))
    }

    @Test
    fun `金额上限边界`() {
        // 100 万元是可以接受的输入上限
        assertEquals(100_000_000L, MoneyFormat.parseUserInputToMinor("1000000"))
        assertNull(MoneyFormat.parseUserInputToMinor("1000000.01"))
    }

    @Test
    fun `金额累加不产生浮点误差`() {
        // 三次 0.10 元相加应当正好是 0.30 元
        val unit = MoneyFormat.parseUserInputToMinor("0.10")!!
        val total = unit + unit + unit
        assertEquals("0.30", MoneyFormat.formatMinor(total))
    }
}