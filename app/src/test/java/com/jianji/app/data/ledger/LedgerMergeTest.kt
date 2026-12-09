package com.jianji.app.data.ledger

import com.jianji.app.data.PendingItem
import com.jianji.app.network.SummaryDto
import com.jianji.app.network.TransactionDto
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerMergeTest {

    private val zone: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")

    private fun at(year: Int, month: Int, day: Int, hour: Int = 0): Long =
        Calendar.getInstance(zone).apply {
            clear()
            set(year, month - 1, day, hour, 0, 0)
        }.timeInMillis

    private fun server(key: String, cents: Long, dir: String = "expense", atMs: Long) =
        TransactionDto(
            id = 1,
            clientKey = key,
            amountCents = cents,
            direction = dir,
            title = "t",
            source = "wechat",
            occurredAt = atMs,
        )

    private fun pending(key: String, cents: Long, dir: String = "expense", atMs: Long) =
        PendingItem(
            clientKey = key,
            userId = 3,
            amountCents = cents,
            direction = dir,
            title = "t",
            source = "alipay",
            occurredAt = atMs,
        )

    private val october = Bounds(at(2026, 10, 1), at(2026, 11, 1))

    @Test
    fun `同一 clientKey 服务端版本胜出`() {
        val view = LedgerMerge.view(
            serverItems = listOf(server("k1", 100, atMs = at(2026, 10, 5))),
            serverSummary = SummaryDto(0, 100, -100, 1),
            pendingItems = listOf(pending("k1", 999, atMs = at(2026, 10, 5))),
            bounds = october,
            zone = zone,
        )
        assertEquals(1, view.count)
        val row = view.sections.first().rows.first()
        assertEquals(100L, row.amountCents)
        assertFalse(row.pendingUpload)
    }

    @Test
    fun `待上传条目按区间过滤并计入汇总`() {
        val view = LedgerMerge.view(
            serverItems = listOf(server("k1", 100, atMs = at(2026, 10, 5))),
            serverSummary = SummaryDto(0, 100, -100, 1),
            pendingItems = listOf(
                pending("k2", 200, atMs = at(2026, 10, 6)), // 范围内
                pending("k3", 300, atMs = at(2026, 9, 30)), // 范围外（9 月）
            ),
            bounds = october,
            zone = zone,
        )
        assertEquals(2, view.count) // k1 + k2，k3 被过滤
        assertEquals(300L, view.expenseCents)
        assertEquals(1, view.pendingCount)
        assertEquals(2, view.sections.size)
    }

    @Test
    fun `按日分组且倒序、同日按时间倒序`() {
        val view = LedgerMerge.view(
            serverItems = listOf(
                server("k1", 100, atMs = at(2026, 10, 5, 9)),
                server("k2", 200, atMs = at(2026, 10, 6, 9)),
                server("k3", 300, atMs = at(2026, 10, 5, 20)),
            ),
            serverSummary = SummaryDto(0, 600, -600, 3),
            pendingItems = emptyList(),
            bounds = october,
            zone = zone,
        )
        assertEquals(2, view.sections.size)
        assertEquals(at(2026, 10, 6), view.sections[0].dayMs)
        assertEquals(1, view.sections[0].rows.size)
        assertEquals(2, view.sections[1].rows.size)
        assertEquals("k3", view.sections[1].rows[0].clientKey)
        assertEquals("k1", view.sections[1].rows[1].clientKey)
    }

    @Test
    fun `没有服务端数据时纯待上传也能出汇总`() {
        val view = LedgerMerge.view(
            serverItems = emptyList(),
            serverSummary = null,
            pendingItems = listOf(
                pending("k1", 100, "expense", at(2026, 10, 5)),
                pending("k2", 250, "income", at(2026, 10, 5)),
            ),
            bounds = october,
            zone = zone,
        )
        assertEquals(250L, view.incomeCents)
        assertEquals(100L, view.expenseCents)
        assertEquals(150L, view.balanceCents)
        assertEquals(2, view.count)
        assertTrue(view.sections.first().rows.all { it.pendingUpload })
    }

    @Test
    fun `当日小计只累计支出`() {
        val view = LedgerMerge.view(
            serverItems = listOf(
                server("k1", 100, atMs = at(2026, 10, 5, 9)),
                server("k2", 250, dir = "income", atMs = at(2026, 10, 5, 10)),
                server("k3", 300, atMs = at(2026, 10, 5, 20)),
            ),
            serverSummary = SummaryDto(250, 400, -150, 3),
            pendingItems = emptyList(),
            bounds = october,
            zone = zone,
        )
        // 5 号的小计 = 100 + 300（收入不冲抵），与分组头「支出 ¥xx」的语义一致
        assertEquals(400L, view.sections.first().expenseCents)
    }

    @Test
    fun `分类从服务端与待上传两侧透传到行`() {
        val view = LedgerMerge.view(
            serverItems = listOf(
                server("k1", 100, atMs = at(2026, 10, 5)).copy(category = "food"),
            ),
            serverSummary = SummaryDto(0, 100, -100, 1),
            pendingItems = listOf(
                pending("k2", 200, atMs = at(2026, 10, 6)), // 通知默认「待确认」
            ),
            bounds = october,
            zone = zone,
        )
        val rows = view.sections.flatMap { it.rows }
        assertEquals(BillCategory.FOOD, rows.first { it.clientKey == "k1" }.category)
        assertEquals(BillCategory.PENDING, rows.first { it.clientKey == "k2" }.category)
    }
}