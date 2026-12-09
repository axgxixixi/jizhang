package com.jianji.app.data.ledger

import com.jianji.app.data.PendingItem
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [BillPaging] 的游标分页测试。
 *
 * 这层逻辑守护的是"镜像 + 队列两段合并后不漏不重"：全序、游标、去重、
 * 归属过滤任何一处写错，分页都会出现重复行或丢失行。
 */
class BillPagingTest {

    private fun entry(
        key: String,
        atMs: Long,
        income: Boolean = false,
        category: BillCategory = BillCategory.PENDING,
    ) = LedgerEntry(
        clientKey = key,
        serverId = null,
        amountCents = 100,
        isIncome = income,
        title = "t",
        source = LedgerSource.WECHAT,
        sourceApp = "",
        note = "",
        occurredAt = atMs,
        pendingUpload = true,
        origin = "notification",
        rawText = "",
        category = category,
    )

    private fun pending(
        key: String,
        atMs: Long,
        userId: Long = 3,
        income: Boolean = false,
        category: BillCategory = BillCategory.PENDING,
    ) = PendingItem(
        clientKey = key,
        userId = userId,
        amountCents = 100,
        direction = if (income) "income" else "expense",
        title = "t",
        source = "wechat",
        occurredAt = atMs,
        category = category,
    )

    private val all = BillQuery(bounds = Bounds(null, null), categories = emptySet(), direction = null)

    @Test
    fun `归并把两侧交错时间按全序取前 limit 条`() {
        val mirror = listOf(entry("m1", 500), entry("m2", 300), entry("m3", 100))
        val pend = listOf(entry("p1", 400), entry("p2", 200))

        val merged = BillPaging.merge(mirror, pend, limit = 4)

        assertEquals(listOf("m1", "p1", "m2", "p2"), merged.map { it.clientKey })
    }

    @Test
    fun `同刻按 clientKey 倒序且不重不漏`() {
        val mirror = listOf(entry("m9", 500), entry("m5", 500))
        val pend = listOf(entry("p7", 500), entry("p3", 500))

        val merged = BillPaging.merge(mirror, pend, limit = 4)

        // 全序（clientKey 字典序倒排）：p7 > p3 > m9 > m5
        assertEquals(listOf("p7", "p3", "m9", "m5"), merged.map { it.clientKey })
    }

    @Test
    fun `游标之后只取更旧的记录`() {
        val queue = listOf(
            pending("a", 3_000), pending("b", 2_000),
            pending("c", 1_000), pending("d", 1_000),
        )
        // 全序：a(3000) > b(2000) > d(1000,"d") > c(1000,"c")
        val cursor = BillCursor.of(entry("b", 2_000))
        val page = BillPaging.pendingPage(queue, 3, all, emptySet(), cursor, limit = 10)

        assertEquals(listOf("d", "c"), page.map { it.clientKey })
    }

    @Test
    fun `同刻游标按 clientKey 严格向后`() {
        val queue = listOf(pending("c", 1_000), pending("d", 1_000))
        // 第一条是 d（"d" > "c"）；游标取 d → 下一页只剩 c，且 c 不再重复
        val cursor = BillCursor(occurredAt = 1_000, clientKey = "d")
        val page = BillPaging.pendingPage(queue, 3, all, emptySet(), cursor, limit = 10)

        assertEquals(listOf("c"), page.map { it.clientKey })

        // 游标取 c（更靠后）→ 没有更多
        val tail = BillPaging.pendingPage(
            queue, 3, all, emptySet(),
            BillCursor(occurredAt = 1_000, clientKey = "c"),
            limit = 10,
        )
        assertEquals(emptyList<String>(), tail.map { it.clientKey })
    }

    @Test
    fun `已被镜像覆盖的 key 从队列剔除`() {
        val queue = listOf(pending("k1", 2_000), pending("k2", 1_000))
        val page = BillPaging.pendingPage(queue, 3, all, setOf("k1"), cursor = null, limit = 10)

        assertEquals(listOf("k2"), page.map { it.clientKey })
    }

    @Test
    fun `归属过滤 - 只显示本人与未归属条目`() {
        val queue = listOf(
            pending("mine", 3_000, userId = 3),
            pending("orphan", 2_000, userId = 0),
            pending("other", 1_000, userId = 9),
        )
        val page = BillPaging.pendingPage(queue, 3, all, emptySet(), cursor = null, limit = 10)

        assertEquals(listOf("mine", "orphan"), page.map { it.clientKey })
    }

    @Test
    fun `未登录时只显示未归属条目`() {
        val queue = listOf(
            pending("mine", 2_000, userId = 3),
            pending("orphan", 1_000, userId = 0),
        )
        val page = BillPaging.pendingPage(queue, null, all, emptySet(), cursor = null, limit = 10)

        assertEquals(listOf("orphan"), page.map { it.clientKey })
    }

    @Test
    fun `空侧参与归并不出错`() {
        assertEquals(listOf("m1"), BillPaging.merge(listOf(entry("m1", 1)), emptyList(), 5).map { it.clientKey })
        assertEquals(listOf("p1"), BillPaging.merge(emptyList(), listOf(entry("p1", 1)), 5).map { it.clientKey })
        assertEquals(emptyList<LedgerEntry>(), BillPaging.merge(emptyList(), emptyList(), 5))
    }

    @Test
    fun `pendingCount 与 pendingPage 的筛选口径一致`() {
        val queue = listOf(
            pending("a", 3_000, category = BillCategory.FOOD),
            pending("b", 2_000, category = BillCategory.SHOP),
            pending("c", 1_000, category = BillCategory.FOOD),
        )
        val query = all.copy(categories = setOf(BillCategory.FOOD))

        assertEquals(2, BillPaging.pendingCount(queue, 3, query, emptySet()))
        assertEquals(2, BillPaging.pendingPage(queue, 3, query, emptySet(), null, 10).size)
    }
}