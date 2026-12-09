package com.jianji.app.data.ledger

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [BillPaging.matches] 的筛选谓词测试。
 *
 * 该谓词必须与 `LedgerCacheDao.pageRows` 的 WHERE 一一对应（左闭右开、
 * 空类别 = 全部、null 方向 = 全部）——队列侧走内存、镜像侧走 SQL，
 * 语义分叉会导致同一条记录在两段里筛选结果不一致。
 */
class BillFiltersTest {

    private fun entry(
        atMs: Long,
        income: Boolean = false,
        category: BillCategory = BillCategory.FOOD,
    ) = LedgerEntry(
        clientKey = "k",
        serverId = null,
        amountCents = 100,
        isIncome = income,
        title = "t",
        source = LedgerSource.WECHAT,
        sourceApp = "",
        note = "",
        occurredAt = atMs,
        pendingUpload = false,
        origin = "notification",
        rawText = "",
        category = category,
    )

    @Test
    fun `区间左闭右开`() {
        val query = BillQuery(Bounds(1_000, 2_000), emptySet(), null)

        assertTrue(BillPaging.matches(entry(1_000), query))
        assertTrue(BillPaging.matches(entry(1_999), query))
        assertFalse(BillPaging.matches(entry(999), query))
        assertFalse(BillPaging.matches(entry(2_000), query))
    }

    @Test
    fun `两侧不限时全部通过`() {
        val query = BillQuery(Bounds(null, null), emptySet(), null)
        assertTrue(BillPaging.matches(entry(0), query))
        assertTrue(BillPaging.matches(entry(Long.MAX_VALUE), query))
    }

    @Test
    fun `类别空集表示全部`() {
        val query = BillQuery(Bounds(null, null), emptySet(), null)
        assertTrue(BillPaging.matches(entry(1, category = BillCategory.SHOP), query))
        assertTrue(BillPaging.matches(entry(1, category = BillCategory.PENDING), query))
    }

    @Test
    fun `类别集合可含待确认`() {
        val query = BillQuery(
            Bounds(null, null),
            setOf(BillCategory.PENDING, BillCategory.FOOD),
            null,
        )
        assertTrue(BillPaging.matches(entry(1, category = BillCategory.PENDING), query))
        assertTrue(BillPaging.matches(entry(1, category = BillCategory.FOOD), query))
        assertFalse(BillPaging.matches(entry(1, category = BillCategory.SHOP), query))
    }

    @Test
    fun `方向过滤`() {
        val expense = BillQuery(Bounds(null, null), emptySet(), BillDirection.EXPENSE)
        val income = BillQuery(Bounds(null, null), emptySet(), BillDirection.INCOME)

        assertTrue(BillPaging.matches(entry(1, income = false), expense))
        assertFalse(BillPaging.matches(entry(1, income = true), expense))
        assertTrue(BillPaging.matches(entry(1, income = true), income))
        assertFalse(BillPaging.matches(entry(1, income = false), income))
    }

    @Test
    fun `三维组合`() {
        val query = BillQuery(
            Bounds(1_000, 2_000),
            setOf(BillCategory.FOOD),
            BillDirection.EXPENSE,
        )
        assertTrue(BillPaging.matches(entry(1_500, category = BillCategory.FOOD), query))
        assertFalse(BillPaging.matches(entry(1_500, income = true, category = BillCategory.FOOD), query))
        assertFalse(BillPaging.matches(entry(1_500, category = BillCategory.SHOP), query))
        assertFalse(BillPaging.matches(entry(500, category = BillCategory.FOOD), query))
    }
}