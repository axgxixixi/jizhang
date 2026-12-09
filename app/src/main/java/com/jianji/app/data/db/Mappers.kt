package com.jianji.app.data.db

import com.jianji.app.data.LedgerCacheState
import com.jianji.app.data.PendingItem
import com.jianji.app.data.PendingQueueState
import com.jianji.app.data.budget.BudgetKind
import com.jianji.app.data.budget.BudgetPeriod
import com.jianji.app.data.budget.BudgetSetting
import com.jianji.app.data.ledger.BillCategory
import com.jianji.app.network.SummaryDto
import com.jianji.app.network.TransactionDto

/**
 * Room 实体 / JOIN 行 ⇄ 领域模型的映射（纯函数，可 JVM 单测）。
 *
 * JOIN 行里条目侧的字段全部可空：[QueueRow.seq] / [CacheRow.seq] 为 null
 * 表示"meta 行存在、条目为空"；非 null 时其余条目字段必然非 null
 * （同一条 SELECT 出来的同一行数据）。
 */

internal fun PendingItem.toEntity(): PendingItemEntity = PendingItemEntity(
    clientKey = clientKey,
    userId = userId,
    amountCents = amountCents,
    direction = direction,
    title = title,
    source = source,
    sourceApp = sourceApp,
    note = note,
    occurredAt = occurredAt,
    origin = origin,
    rawText = rawText,
    createdAt = createdAt,
    category = category.wire,
)

/**
 * 服务端条目 → 缓存实体。
 *
 * [category] 由调用方（LedgerCache）经 `CategoryResolution` 决议后传入——
 * 直接搬运服务端下发值会覆盖掉用户在本机的显式选择（本地明确分类优先）。
 */
internal fun TransactionDto.toEntity(category: BillCategory): CachedTransactionEntity =
    CachedTransactionEntity(
        serverId = id,
        clientKey = clientKey,
        amountCents = amountCents,
        direction = direction,
        title = title,
        source = source,
        sourceApp = sourceApp,
        note = note,
        occurredAt = occurredAt,
        origin = origin,
        rawText = rawText,
        createdAt = createdAt,
        category = category.wire,
    )

internal fun BudgetSetting.toEntity(): BudgetSettingEntity = BudgetSettingEntity(
    kind = kind.wire,
    amountCents = amountCents,
    period = period.wire,
    threshold = threshold,
    lastNotifiedKey = lastNotifiedKey,
)

/**
 * 预算设置行 → 领域模型。wire 值不认识的行走弃（表只由本 app 写，
 * 不认识意味着降级安装，宁可当"未设置"也不崩）。
 */
internal fun List<BudgetSettingEntity>.toBudgetSettings(): Map<BudgetKind, BudgetSetting> =
    buildMap {
        for (row in this@toBudgetSettings) {
            val kind = BudgetKind.fromWire(row.kind) ?: continue
            val period = BudgetPeriod.fromWire(row.period) ?: continue
            put(
                kind,
                BudgetSetting(
                    kind = kind,
                    amountCents = row.amountCents,
                    period = period,
                    threshold = row.threshold,
                    lastNotifiedKey = row.lastNotifiedKey,
                ),
            )
        }
    }

/**
 * 队列 JOIN 行 → 领域状态。
 * - 空列表 = 表从未写过（无 meta 行）→ 默认空态（dropped=0 语义正确：
 *   dropped 只可能由 append 溢出产生，而 append 必先建 meta 行）
 * - 有行但 seq 为 null = meta 存在、队列为空 → dropped 照常读出
 */
internal fun List<QueueRow>.toQueueState(): PendingQueueState {
    if (isEmpty()) return PendingQueueState()
    val head = first()
    val items = filter { it.seq != null }.map { row ->
        PendingItem(
            clientKey = requireNotNull(row.clientKey),
            userId = requireNotNull(row.userId),
            amountCents = requireNotNull(row.amountCents),
            direction = requireNotNull(row.direction),
            title = requireNotNull(row.title),
            source = requireNotNull(row.source),
            sourceApp = row.sourceApp.orEmpty(),
            note = row.note.orEmpty(),
            occurredAt = requireNotNull(row.occurredAt),
            origin = row.origin ?: "notification",
            rawText = row.rawText.orEmpty(),
            createdAt = row.createdAt ?: 0,
            category = BillCategory.fromWireOrPending(row.category),
        )
    }
    return PendingQueueState(items = items, dropped = head.dropped)
}

/**
 * 缓存 JOIN 行 → 领域状态。summary 四列同写同空，以收入列为准判断有无；
 * 空列表 = 从未缓存过（clear 后或全新安装）→ 默认空态。
 */
internal fun List<CacheRow>.toCacheState(): LedgerCacheState {
    if (isEmpty()) return LedgerCacheState()
    val head = first()
    val items = filter { it.seq != null }.map { row ->
        TransactionDto(
            id = requireNotNull(row.serverId),
            clientKey = requireNotNull(row.clientKey),
            amountCents = requireNotNull(row.amountCents),
            direction = requireNotNull(row.direction),
            title = requireNotNull(row.title),
            source = requireNotNull(row.source),
            sourceApp = row.sourceApp.orEmpty(),
            note = row.note.orEmpty(),
            occurredAt = requireNotNull(row.occurredAt),
            origin = row.origin ?: "manual",
            rawText = row.rawText.orEmpty(),
            createdAt = row.createdAt ?: 0,
            // 缓存行带着决议后的分类：回填进 DTO，供合并视图读取
            // （读取方按本地优先；服务端下发值在写入时已参与决议）
            category = row.category,
        )
    }
    val summary = head.summaryIncomeCents?.let { income ->
        SummaryDto(
            incomeCents = income,
            expenseCents = requireNotNull(head.summaryExpenseCents),
            balanceCents = requireNotNull(head.summaryBalanceCents),
            count = requireNotNull(head.summaryCount),
        )
    }
    return LedgerCacheState(
        userId = head.userId,
        items = items,
        summary = summary,
        rangeStartMs = head.rangeStartMs,
        rangeEndMs = head.rangeEndMs,
        fetchedAt = head.fetchedAt,
    )
}