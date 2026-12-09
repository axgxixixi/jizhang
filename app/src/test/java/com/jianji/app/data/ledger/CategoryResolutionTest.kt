package com.jianji.app.data.ledger

import com.jianji.app.network.TransactionDto
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [CategoryResolution] 的决议优先级测试。
 *
 * 这层逻辑守护的是"刷新不许抹掉本地分类"：服务端目前没有分类字段，
 * 若决议写错，用户手动选的分类会在一次刷新后消失。
 */
class CategoryResolutionTest {

    private fun dto(
        key: String = "k1",
        origin: String = "notification",
        category: String? = null,
    ) = TransactionDto(
        id = 1,
        clientKey = key,
        amountCents = 100,
        direction = "expense",
        title = "t",
        source = "wechat",
        occurredAt = 1_000,
        origin = origin,
        category = category,
    )

    @Test
    fun `本地明确分类优先于一切`() {
        val local = mapOf("k1" to BillCategory.FOOD)
        assertEquals(BillCategory.FOOD, CategoryResolution.resolve(local, dto(category = "shop")))
    }

    @Test
    fun `本地待确认不阻挡服务端下发值`() {
        val local = mapOf("k1" to BillCategory.PENDING)
        assertEquals(BillCategory.SHOP, CategoryResolution.resolve(local, dto(category = "shop")))
    }

    @Test
    fun `本地待确认且服务端无值时沿用待确认`() {
        val local = mapOf("k1" to BillCategory.PENDING)
        assertEquals(BillCategory.PENDING, CategoryResolution.resolve(local, dto(origin = "manual")))
    }

    @Test
    fun `无本地值时用服务端下发值`() {
        assertEquals(
            BillCategory.TRANS,
            CategoryResolution.resolve(emptyMap(), dto(category = "trans")),
        )
    }

    @Test
    fun `全新手动记录回落其他`() {
        assertEquals(
            BillCategory.OTHER,
            CategoryResolution.resolve(emptyMap(), dto(origin = "manual")),
        )
    }

    @Test
    fun `全新通知记录回落待确认`() {
        assertEquals(
            BillCategory.PENDING,
            CategoryResolution.resolve(emptyMap(), dto(origin = "notification")),
        )
    }

    @Test
    fun `服务端未知 wire 等同于无值`() {
        assertEquals(
            BillCategory.OTHER,
            CategoryResolution.resolve(emptyMap(), dto(origin = "manual", category = "unknown")),
        )
    }

    @Test
    fun `本地值与 key 绑定不串行`() {
        val local = mapOf("k1" to BillCategory.FOOD)
        assertEquals(
            BillCategory.PENDING,
            CategoryResolution.resolve(local, dto(key = "k2")),
        )
    }
}