package com.jianji.app.data.import

import com.jianji.app.data.ContentRecord
import java.util.Locale
import kotlin.math.abs

/**
 * 账单导入的内容级去重。
 *
 * 通知自动记账通常拿不到交易单号，client_key 是「来源 + 时间 + 金额 + 方向 + 名称」
 * 的哈希；账单文件里则带真实交易单号。两边的键对不上，所以同一笔交易
 * 「通知记过一次、导入又出现」时，只靠 client_key 是挡不住的。
 *
 * 这里用内容特征判断：
 * - 来源、金额、方向必须完全一致；
 * - 交易时间相差不超过 [CONTENT_WINDOW_MS]（通知投递时间与账单交易时间通常只差几秒）；
 * - 名称相近（互相包含），或者已有记录的名称是「微信 / 支付宝」这类通用名
 *   （通知里提取不到商户时只能退到来源名，此时不再用名称排除）。
 *
 * 调用方必须做**一对一消费**：匹配到一条已有记录就把它移出候选集，
 * 否则同一笔通知记录会被两笔同金额的导入记录重复匹配。
 */
internal object BillDuplicateMatcher {

    /** 通知投递时间与账单交易时间允许的偏差。 */
    const val CONTENT_WINDOW_MS = 10 * 60_000L

    /** 通知里拿不到商户名时的兜底标题：这类名称不参与「名称是否相近」的排除。 */
    private val GENERIC_TITLES = setOf(
        "微信", "微信支付", "支付宝", "支付宝通知", "服务通知", "支付通知",
        "微信收款助手", "收款小账本",
    )

    fun matches(existing: ContentRecord, bill: ImportedBill, source: BillImportSource): Boolean {
        if (existing.source != source.wire) return false
        if (existing.amountCents != bill.amountCents) return false
        if (existing.direction != bill.direction.wire) return false
        if (abs(existing.occurredAt - bill.occurredAt) > CONTENT_WINDOW_MS) return false
        return titlesLikelySame(existing.title, bill.title)
    }

    private fun titlesLikelySame(existing: String, imported: String): Boolean {
        val a = normalize(existing)
        val b = normalize(imported)
        if (a.isEmpty() || b.isEmpty()) return true
        if (a in GENERIC_TITLES || b in GENERIC_TITLES) return true
        // 账单的「交易对方」常带备注后缀，通知里只有主体名：
        // 「玉柳」与「玉柳(李玉柳)」、「刘涵」与「刘涵 (啊)」都按同一笔处理
        return a.contains(b) || b.contains(a)
    }

    private fun normalize(title: String): String =
        title.lowercase(Locale.ROOT)
            .filterNot { char ->
                char.isWhitespace() || char in "()（）[]【】{}·.,，。:：;；/-—_"
            }
}
