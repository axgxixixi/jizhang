package app.axg.test.data.ledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyTest {

    @Test
    fun `格式化带千分位与两位小数`() {
        assertEquals("8.80", Money.format(880))
        assertEquals("12,345.00", Money.format(1_234_500))
        assertEquals("1,000,000.00", Money.format(100_000_000))
        assertEquals("0.05", Money.format(5))
        assertEquals("0.00", Money.format(0))
    }

    @Test
    fun `带方向符号`() {
        assertEquals("+3,500.00", Money.formatSigned(350_000, isIncome = true))
        assertEquals("-32.00", Money.formatSigned(3_200, isIncome = false))
    }

    @Test
    fun `解析常规输入`() {
        assertEquals(123_450L, Money.parseInput("1234.5"))
        assertEquals(123_456L, Money.parseInput("1,234.56"))
        assertEquals(880L, Money.parseInput("¥8.8"))
        assertEquals(0L, Money.parseInput("0"))
    }

    @Test
    fun `解析全角输入`() {
        assertEquals(1_230L, Money.parseInput("１２．３"))
    }

    @Test
    fun `拒绝非法输入`() {
        assertNull(Money.parseInput(""))
        assertNull(Money.parseInput("abc"))
        assertNull(Money.parseInput("1.2.3"))
        assertNull(Money.parseInput("1.234"))
        assertNull(Money.parseInput("12."))
        assertNull(Money.parseInput("."))
    }
}