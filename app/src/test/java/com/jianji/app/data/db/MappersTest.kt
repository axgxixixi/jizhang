package com.jianji.app.data.db

import com.jianji.app.data.LedgerCacheState
import com.jianji.app.data.PendingItem
import com.jianji.app.data.PendingQueueState
import com.jianji.app.data.ledger.BillCategory
import com.jianji.app.network.SummaryDto
import com.jianji.app.network.TransactionDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * JOIN 行 → 领域状态的映射测试（[toQueueState] / [toCacheState] / [PendingItem.toEntity]）。
 *
 * 队列的幂等、丢最旧、认领等语义已下沉到 Room 的 SQL 事务（见
 * [PendingQueueDao] / [LedgerCacheDao]），SQLite 在纯 JVM 单测里跑不起来；
 * 这里覆盖 SQL 行回来之后的最后一层——字段搬运、可空列回落、行序保持，
 * 以及「meta 行存在但条目为空」这种 LEFT JOIN 组合态。
 * SQL 语句本身的语义（INSERT OR IGNORE 幂等、DELETE ... LIMIT 丢最旧）
 * 以真机验证为准。
 */
class MappersTest {

    // ---------------- 构造辅助 ----------------

    private fun queueRow(seq: Long, key: String, userId: Long = 3) = QueueRow(
        dropped = 0,
        seq = seq,
        clientKey = key,
        userId = userId,
        amountCents = 100,
        direction = "expense",
        title = "t",
        source = "wechat",
        sourceApp = "com.tencent.mm",
        note = "n",
        occurredAt = 1_700_000_000_000L,
        origin = "notification",
        rawText = "raw",
        createdAt = 1_700_000_000_001L,
        category = "pending",
    )

    /** meta 行存在、条目为空（LEFT JOIN 全空侧）的查询行。 */
    private fun emptyQueueRow(dropped: Int) = QueueRow(
        dropped = dropped,
        seq = null,
        clientKey = null,
        userId = null,
        amountCents = null,
        direction = null,
        title = null,
        source = null,
        sourceApp = null,
        note = null,
        occurredAt = null,
        origin = null,
        rawText = null,
        createdAt = null,
        category = null,
    )

    private fun cacheRow(
        seq: Long,
        serverId: Long,
        key: String,
        summary: SummaryDto? = SummaryDto(
            incomeCents = 500,
            expenseCents = 300,
            balanceCents = 200,
            count = 2,
        ),
    ) = CacheRow(
        userId = 3,
        rangeStartMs = 1_000L,
        rangeEndMs = 2_000L,
        fetchedAt = 2_500L,
        summaryIncomeCents = summary?.incomeCents,
        summaryExpenseCents = summary?.expenseCents,
        summaryBalanceCents = summary?.balanceCents,
        summaryCount = summary?.count,
        seq = seq,
        serverId = serverId,
        clientKey = key,
        amountCents = 100,
        direction = "expense",
        title = "t",
        source = "manual",
        sourceApp = "",
        note = "",
        occurredAt = 1_700_000_000_000L,
        origin = "manual",
        rawText = "",
        createdAt = 1_700_000_000_001L,
        category = "other",
    )

    /** meta 行存在、缓存条目为空（LEFT JOIN 全空侧）的查询行。 */
    private fun emptyCacheRow() = CacheRow(
        userId = 3,
        rangeStartMs = 1_000L,
        rangeEndMs = 2_000L,
        fetchedAt = 2_500L,
        summaryIncomeCents = null,
        summaryExpenseCents = null,
        summaryBalanceCents = null,
        summaryCount = null,
        seq = null,
        serverId = null,
        clientKey = null,
        amountCents = null,
        direction = null,
        title = null,
        source = null,
        sourceApp = null,
        note = null,
        occurredAt = null,
        origin = null,
        rawText = null,
        createdAt = null,
        category = null,
    )

    // ---------------- 队列映射 ----------------

    @Test
    fun `空查询结果回落默认空态`() {
        // 表从未写过 ⇒ 查询返回 0 行；dropped=0 在此语义正确（dropped 只可能由 append 溢出产生）
        assertEquals(PendingQueueState(), emptyList<QueueRow>().toQueueState())
        assertEquals(LedgerCacheState(), emptyList<CacheRow>().toCacheState())
    }

    @Test
    fun `队列条目按行序保持插入顺序`() {
        val rows = listOf(queueRow(1, "k1"), queueRow(2, "k2"), queueRow(3, "k3"))
        assertEquals(listOf("k1", "k2", "k3"), rows.toQueueState().items.map { it.clientKey })
    }

    @Test
    fun `队列条目字段完整回读`() {
        val state = listOf(queueRow(seq = 7, key = "k1")).toQueueState()
        assertEquals(
            PendingItem(
                clientKey = "k1",
                userId = 3,
                amountCents = 100,
                direction = "expense",
                title = "t",
                source = "wechat",
                sourceApp = "com.tencent.mm",
                note = "n",
                occurredAt = 1_700_000_000_000L,
                origin = "notification",
                rawText = "raw",
                createdAt = 1_700_000_000_001L,
                category = BillCategory.PENDING,
            ),
            state.items.single(),
        )
    }

    @Test
    fun `队列的未知分类 wire 回落待确认`() {
        val row = queueRow(1, "k1").copy(category = "unknown-wire")
        assertEquals(BillCategory.PENDING, listOf(row).toQueueState().items.single().category)
    }

    @Test
    fun `meta 行存在但队列为空时 dropped 仍可读`() {
        val state = listOf(emptyQueueRow(dropped = 5)).toQueueState()
        assertEquals(0, state.items.size)
        assertEquals(5, state.dropped)
    }

    @Test
    fun `队列条目可空列回落默认值`() {
        val row = queueRow(1, "k1").copy(
            origin = null,
            sourceApp = null,
            note = null,
            rawText = null,
            createdAt = null,
            category = null,
        )
        val item = listOf(row).toQueueState().items.single()
        assertEquals("notification", item.origin)
        assertEquals("", item.sourceApp)
        assertEquals("", item.note)
        assertEquals("", item.rawText)
        assertEquals(0L, item.createdAt)
        assertEquals(BillCategory.PENDING, item.category)
    }

    // ---------------- 缓存映射 ----------------

    @Test
    fun `缓存条目与范围汇总完整回读`() {
        val state = listOf(cacheRow(1, 11, "k1"), cacheRow(2, 12, "k2")).toCacheState()
        assertEquals(3L, state.userId)
        assertEquals(1_000L, state.rangeStartMs)
        assertEquals(2_000L, state.rangeEndMs)
        assertEquals(2_500L, state.fetchedAt)
        assertEquals(listOf("k1", "k2"), state.items.map { it.clientKey })
        assertEquals(SummaryDto(500, 300, 200, 2), state.summary)
        assertEquals(
            TransactionDto(
                id = 11,
                clientKey = "k1",
                amountCents = 100,
                direction = "expense",
                title = "t",
                source = "manual",
                sourceApp = "",
                note = "",
                occurredAt = 1_700_000_000_000L,
                origin = "manual",
                rawText = "",
                createdAt = 1_700_000_000_001L,
                // 缓存行带着本地分类，回填进 DTO 供合并视图读取
                category = "other",
            ),
            state.items.first(),
        )
    }

    @Test
    fun `缓存汇总四列全空时 summary 为 null`() {
        val state = listOf(cacheRow(1, 11, "k1", summary = null)).toCacheState()
        assertNull(state.summary)
    }

    @Test
    fun `缓存条目为空但范围信息仍有效`() {
        // 范围校验（buildView 防"切筛选后显示旧数据"）依赖这两个字段，空缓存也必须读出
        val state = listOf(emptyCacheRow()).toCacheState()
        assertEquals(0, state.items.size)
        assertEquals(3L, state.userId)
        assertEquals(1_000L, state.rangeStartMs)
        assertEquals(2_000L, state.rangeEndMs)
        assertEquals(2_500L, state.fetchedAt)
    }

    // ---------------- 写入方向 ----------------

    @Test
    fun `toEntity 完整搬运待上传条目字段`() {
        assertEquals(
            PendingItemEntity(
                clientKey = "k1",
                userId = 3,
                amountCents = 100,
                direction = "expense",
                title = "t",
                source = "wechat",
                sourceApp = "com.tencent.mm",
                note = "n",
                occurredAt = 1_700_000_000_000L,
                origin = "notification",
                rawText = "raw",
                createdAt = 1_700_000_000_001L,
                category = "food",
            ),
            PendingItem(
                clientKey = "k1",
                userId = 3,
                amountCents = 100,
                direction = "expense",
                title = "t",
                source = "wechat",
                sourceApp = "com.tencent.mm",
                note = "n",
                occurredAt = 1_700_000_000_000L,
                origin = "notification",
                rawText = "raw",
                createdAt = 1_700_000_000_001L,
                category = BillCategory.FOOD,
            ).toEntity(),
        )
    }

    @Test
    fun `缓存条目 toEntity 按参数写入分类`() {
        val entity = TransactionDto(
            id = 11,
            clientKey = "k1",
            amountCents = 100,
            direction = "expense",
            title = "t",
            source = "manual",
            occurredAt = 1_700_000_000_000L,
        ).toEntity(category = BillCategory.SHOP)

        assertEquals("shop", entity.category)
        assertEquals("k1", entity.clientKey)
    }
}