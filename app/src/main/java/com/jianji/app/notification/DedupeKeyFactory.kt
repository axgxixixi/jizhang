package com.jianji.app.notification

/**
 * 交易单号提取（**本地去重/云端幂等的最强依据**）。
 *
 * 通知正文里出现「交易单号 / 订单号 / 交易号」等关键词时，提取其后的长编号，
 * 与来源绑定后作为 [ParsedPayment.clientKey]——同一次支付即便先后来了两条不同通知
 * （"付款成功" + "余额变动"），只要带同一个单号就会被判为同一笔。
 *
 * 提取不到单号时由 [PaymentNotificationParser] 用"来源+时间+金额+方向+标题"的哈希兜底。
 */
internal object DedupeKeyFactory {

    /**
     * 编号长度取 12~40，兼容数字与字母（不同渠道的单号格式不一致，这里只做保守的宽匹配，
     * 宁可不提取（退回哈希键）也不要误提取到无关数字串）。
     */
    private val TRANSACTION_ID = Regex(
        """(?:交易单号|交易号|订单号|转账单号|流水号|凭证号)\s*[:：]?\s*([0-9A-Za-z]{12,40})"""
    )

    /** 从通知正文提取交易单号；找不到返回 null。 */
    fun extractTransactionId(text: String): String? =
        TRANSACTION_ID.find(text)?.groupValues?.get(1)

    /** 带单号的键，绑定来源，避免不同应用的单号撞车。 */
    fun fromTransactionId(source: PaymentSource, transactionId: String): String =
        "tx:${source.name}:$transactionId"
}