package com.jianji.app.data.import

import com.jianji.app.data.PendingItem
import com.jianji.app.data.TransactionsRepository
import com.jianji.app.data.ledger.BillCategory
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 账单文件 → 待上传队列。
 *
 * 导入与手动记账、通知记账走同一条写入路径（[TransactionsRepository.enqueue]）：
 * - 未登录也照常入队（`userId = ORPHAN_USER_ID`），登录后自动认领上传；
 * - `client_key` 与通知链路一致，重复导入 / 通知已记过的同一笔不会重复；
 * - 分类统一落到「其他」：账单文件里的分类与简记的分类体系不是一一对应，
 *   不猜；用户可以在列表里自行改。
 *
 * 解析与写库都在 IO 线程完成；调用方负责在结束后触发一次上传。
 */
class BillImporter(private val repository: TransactionsRepository) {

    suspend fun import(source: BillImportSource, input: InputStream): BillImportSummary =
        withContext(Dispatchers.IO) {
            val parsed = when (source) {
                BillImportSource.WECHAT -> WechatXlsxParser.parse(input)
                BillImportSource.ALIPAY -> AlipayCsvParser.parse(input)
            }
            if (parsed.items.isEmpty()) {
                return@withContext BillImportSummary(source, 0, parsed.skipped, 0)
            }

            // 一次取回导入时间范围附近的所有已有记录（队列 ∪ 本地镜像）：
            // - 精确键：重复导入 / 通知已用同一交易单号记过
            // - 内容特征：通知没拿到交易单号时，靠来源+金额+方向+时间+名称识别
            val fromMs = parsed.items.minOf { it.occurredAt } - BillDuplicateMatcher.CONTENT_WINDOW_MS
            val toMs = parsed.items.maxOf { it.occurredAt } + BillDuplicateMatcher.CONTENT_WINDOW_MS
            val existing = repository.existingRecords(fromMs, toMs)
            val existingKeys = existing.mapTo(HashSet()) { it.clientKey }
            // 一对一消费：一笔已有记录只能抵消一笔导入，避免同金额多笔被重复匹配
            val contentCandidates = existing.toMutableList()

            val seenKeys = HashSet<String>()
            val ownerId = repository.currentOwnerId()
            val now = System.currentTimeMillis()

            var imported = 0
            var duplicates = 0
            for (bill in parsed.items) {
                if (!seenKeys.add(bill.clientKey) || bill.clientKey in existingKeys) {
                    duplicates++
                    continue
                }
                val matchIndex = contentCandidates.indexOfFirst { candidate ->
                    BillDuplicateMatcher.matches(candidate, bill, source)
                }
                if (matchIndex >= 0) {
                    contentCandidates.removeAt(matchIndex)
                    duplicates++
                    continue
                }
                repository.enqueue(
                    PendingItem(
                        clientKey = bill.clientKey,
                        userId = ownerId,
                        amountCents = bill.amountCents,
                        direction = bill.direction.wire,
                        title = bill.title,
                        source = source.wire,
                        note = bill.note,
                        occurredAt = bill.occurredAt,
                        // 与手动记账同一口径：服务端按 origin=manual 回落「其他」分类
                        origin = "manual",
                        rawText = "",
                        createdAt = now,
                        category = BillCategory.OTHER,
                    )
                )
                imported++
            }
            BillImportSummary(
                source = source,
                imported = imported,
                skipped = parsed.skipped,
                duplicates = duplicates,
            )
        }
}
