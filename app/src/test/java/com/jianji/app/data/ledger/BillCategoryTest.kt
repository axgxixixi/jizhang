package com.jianji.app.data.ledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [BillCategory] / [BillDirection] 的枚举语义测试。
 *
 * wire 值是与设计稿及将来网络契约共享的稳定标识（food / shop / … / pending），
 * 这些断言就是"不许随手改名"的锁。
 */
class BillCategoryTest {

    @Test
    fun `wire 往返一致`() {
        BillCategory.entries.forEach { category ->
            assertEquals(category, BillCategory.fromWire(category.wire))
        }
        BillDirection.entries.forEach { direction ->
            assertEquals(direction, BillDirection.fromWire(direction.wire))
        }
    }

    @Test
    fun `未知 wire 返回 null 或回落待确认`() {
        assertNull(BillCategory.fromWire("unknown"))
        assertNull(BillCategory.fromWire(null))
        assertEquals(BillCategory.PENDING, BillCategory.fromWireOrPending("unknown"))
        assertEquals(BillCategory.PENDING, BillCategory.fromWireOrPending(null))
    }

    @Test
    fun `手动可选分类不含待确认`() {
        assertFalse(BillCategory.PENDING in BillCategory.expenseChoices)
        assertFalse(BillCategory.PENDING in BillCategory.incomeChoices)
    }

    @Test
    fun `支出分类集与收入分类集各自正确`() {
        assertEquals(
            listOf(
                BillCategory.FOOD, BillCategory.SHOP, BillCategory.TRANS,
                BillCategory.HOME, BillCategory.FUN, BillCategory.MED,
                BillCategory.EDU, BillCategory.OTHER,
            ),
            BillCategory.expenseChoices,
        )
        assertEquals(
            listOf(BillCategory.WORK, BillCategory.RED, BillCategory.OTHER),
            BillCategory.incomeChoices,
        )
    }

    @Test
    fun `工资与红包只属于收入`() {
        assertFalse(BillDirection.EXPENSE in BillCategory.WORK.directions)
        assertFalse(BillDirection.EXPENSE in BillCategory.RED.directions)
        assertTrue(BillDirection.INCOME in BillCategory.WORK.directions)
        assertTrue(BillDirection.INCOME in BillCategory.RED.directions)
    }

    @Test
    fun `choicesFor 按方向分派`() {
        assertEquals(BillCategory.expenseChoices, BillCategory.choicesFor(BillDirection.EXPENSE))
        assertEquals(BillCategory.incomeChoices, BillCategory.choicesFor(BillDirection.INCOME))
    }

    @Test
    fun `只有待确认 isPending`() {
        assertEquals(listOf(BillCategory.PENDING), BillCategory.entries.filter { it.isPending })
    }

    @Test
    fun `方向的符号与表中一致`() {
        assertEquals("−", BillDirection.EXPENSE.sign)
        assertEquals("＋", BillDirection.INCOME.sign)
    }
}