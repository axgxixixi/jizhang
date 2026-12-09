package com.jianji.app.data.ledger

import com.jianji.app.data.PendingItem
import com.jianji.app.data.db.CachedTransactionEntity
import com.jianji.app.network.SummaryDto
import com.jianji.app.network.TransactionDto
import java.util.TimeZone

/** 合并后的页面数据。 */
data class LedgerView(
    val sections: List<DaySection>,
    val incomeCents: Long,
    val expenseCents: Long,
    val balanceCents: Long,
    val count: Int,
    /** 当前筛选范围内、还没上传成功的条数 */
    val pendingCount: Int,
) {
    companion object {
        val Empty = LedgerView(emptyList(), 0, 0, 0, 0, 0)
    }
}

/**
 * 服务端缓存 ∪ 本地待上传队列 → 页面行（纯函数，可 JVM 单测）。
 *
 * - 以 clientKey 去重，**服务端版本胜**（待上传条目同步成功后队列副本被删，
 *   这里天然只剩服务端版本）
 * - 待上传条目按筛选范围过滤（服务端条目已由接口过滤过了）
 * - 显示汇总 = 服务端汇总 + 队列里"服务端当前页没有"的条目
 * - 按 occurredAt 倒序，再按自然日分组
 */
object LedgerMerge {

    fun view(
        serverItems: List<TransactionDto>,
        serverSummary: SummaryDto?,
        pendingItems: List<PendingItem>,
        bounds: Bounds,
        zone: TimeZone,
    ): LedgerView {
        val serverKeys = serverItems.mapTo(HashSet()) { it.clientKey }
        val pendingInRange = pendingItems.filter { inBounds(it.occurredAt, bounds) }
        val extraPending = pendingInRange.filter { it.clientKey !in serverKeys }

        val entries = ArrayList<LedgerEntry>(serverItems.size + extraPending.size)
        serverItems.forEach { entries += it.toEntry() }
        extraPending.forEach { entries += it.toEntry() }

        val sorted = entries.sortedByDescending { it.occurredAt }
        val sections = sorted
            .groupBy { DateRanges.startOfDay(it.occurredAt, zone) }
            .map { (day, rows) ->
                DaySection(
                    dayMs = day,
                    rows = rows,
                    // 当日小计只算支出（收入不冲抵），与分组头「支出 ¥xx」的语义一致
                    expenseCents = rows.sumOf { if (it.isIncome) 0L else it.amountCents },
                )
            }
            .sortedByDescending { it.dayMs }

        var income = serverSummary?.incomeCents ?: 0
        var expense = serverSummary?.expenseCents ?: 0
        var count = serverSummary?.count ?: 0
        extraPending.forEach {
            if (it.direction == "income") income += it.amountCents else expense += it.amountCents
            count += 1
        }

        return LedgerView(
            sections = sections,
            incomeCents = income,
            expenseCents = expense,
            balanceCents = income - expense,
            count = count,
            pendingCount = pendingInRange.size,
        )
    }

    private fun inBounds(ms: Long, bounds: Bounds): Boolean {
        val start = bounds.startMs
        val end = bounds.endMs
        return (start == null || ms >= start) && (end == null || ms < end)
    }
}

// ---------------- 数据模型 → 展示模型（LedgerMerge 与 BillPaging 共用） ----------------

internal fun TransactionDto.toEntry(): LedgerEntry = LedgerEntry(
    clientKey = clientKey,
    serverId = id,
    amountCents = amountCents,
    isIncome = direction == "income",
    title = title,
    source = LedgerSource.fromWire(source),
    sourceApp = sourceApp,
    note = note,
    occurredAt = occurredAt,
    pendingUpload = false,
    origin = origin,
    rawText = rawText,
    category = BillCategory.fromWireOrPending(category),
)

internal fun PendingItem.toEntry(): LedgerEntry = LedgerEntry(
    clientKey = clientKey,
    serverId = null,
    amountCents = amountCents,
    isIncome = direction == "income",
    title = title,
    source = LedgerSource.fromWire(source),
    sourceApp = sourceApp,
    note = note,
    occurredAt = occurredAt,
    pendingUpload = true,
    origin = origin,
    rawText = rawText,
    category = category,
)

/** 缓存实体（账单页 SQL 分页的行）→ 展示模型。 */
internal fun CachedTransactionEntity.toEntry(): LedgerEntry = LedgerEntry(
    clientKey = clientKey,
    serverId = serverId,
    amountCents = amountCents,
    isIncome = direction == "income",
    title = title,
    source = LedgerSource.fromWire(source),
    sourceApp = sourceApp,
    note = note,
    occurredAt = occurredAt,
    pendingUpload = false,
    origin = origin,
    rawText = rawText,
    category = BillCategory.fromWireOrPending(category),
)