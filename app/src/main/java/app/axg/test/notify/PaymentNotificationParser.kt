package app.axg.test.notify

import java.security.MessageDigest

/** 解析成功的一条支付通知。 */
data class ParsedPayment(
    val source: PaymentSource,
    /** "income" | "expense" */
    val direction: String,
    val amountCents: Long,
    val title: String,
    val occurredAt: Long,
    val rawText: String,
    /** 服务端幂等去重键（client_key） */
    val dedupKey: String,
    /** 进程内快速去重键：同一条通知的多次更新（key + postTime 不变） */
    val updateKey: String,
) {
    /** 中文方向（诊断日志用）。 */
    val directionLabel: String get() = if (direction == "income") "收入" else "支出"
}

/**
 * 支付通知解析（**纯函数**，可 JVM 单测）。
 *
 * 原则——宽松识别"是不是钱"，严格判定"钱的方向"：
 * - 金额解析失败、或同时出现多个不同金额 → 放弃（"付款 8.80 余额 1234.56"
 *   取错一个就是笔错账）
 * - 方向必须**恰好命中**支出词或收入词其中一类；两类都命中或都不命中 → 丢弃。
 *   宁可漏记（用户能在设置页看到丢弃情况、可手动补），也不要记错方向。
 *
 * 解析规则会随微信/支付宝改版失效，所以每条记录都带 [ParsedPayment.rawText]
 * 原文兜底（详情里可见），改版时按单测用例改词表/正则即可。
 */
object PaymentNotificationParser {

    private const val MAX_TEXT = 512
    private const val FUTURE_LEEWAY_MS = 5 * 60_000L
    private const val MAX_AGE_MS = 30L * 24 * 3600_000

    private val EXPENSE_WORDS = listOf(
        "付款成功", "支付成功", "已支付", "成功付款", "已付款", "付款给",
        "扣款", "支出", "支付了", "付款",
    )
    private val INCOME_WORDS = listOf(
        "收款", "收款成功", "已收钱", "到账", "收入", "退款", "转入",
    )

    // 注意：不能用裸「支付」做支出词——"微信支付"这个标题里就有它，会全线误报
    private val AMOUNT_SYMBOL = Regex("""¥\s*(\d{1,3}(?:,\d{3})*|\d{1,9})(?:\.(\d{1,2}))?""")
    private val AMOUNT_YUAN = Regex("""(\d{1,3}(?:,\d{3})*|\d{1,9})(?:\.(\d{1,2}))?\s*元""")

    private val GENERIC_TITLES = setOf(
        "微信支付", "微信", "支付宝", "服务通知", "支付通知",
        "微信收款助手", "收款小账本", "支付宝通知",
    )

    /**
     * @param body       已由 [NotificationText.collectBody] 收集、归一化的正文
     * @param postTime   系统投递时间（毫秒）
     * @param now        当前时间（毫秒，注入以便测试）
     * @param updateKey  "sbn.key|postTime"，用于挡同一条通知的多次更新
     * @param onReject   诊断用：解析被拒时回调**具体原因**（Logcat 排查）。
     *                   不改变解析行为，默认 null 时与以往完全一致
     */
    fun parse(
        packageName: String?,
        title: String?,
        body: String,
        postTime: Long,
        now: Long,
        updateKey: String,
        onReject: ((String) -> Unit)? = null,
    ): ParsedPayment? {
        val source = NotificationFilter.sourceOf(packageName) ?: return null
        val text = NotificationText.normalize(body).take(MAX_TEXT)
        if (!NotificationFilter.isPaymentLike(text)) {
            onReject?.invoke("不像支付：缺金额形态（¥ 前缀 / \"元\"后缀）或缺支付语义词")
            return null
        }
        val negative = NotificationFilter.negativeWordIn(text)
        if (negative != null) {
            onReject?.invoke("命中负向词「$negative」（聊天 / 营销类）")
            return null
        }

        val direction = directionOf(text)
        if (direction == null) {
            onReject?.invoke("方向不明确：收支词同时命中或都不命中")
            return null
        }
        val cents = parseAmountCents(text)
        if (cents == null) {
            onReject?.invoke("金额不唯一或解析失败（全文出现多个不同金额）")
            return null
        }

        val name = titleOf(title, source)
        return ParsedPayment(
            source = source,
            direction = direction,
            amountCents = cents,
            title = name,
            occurredAt = sanitizeTime(postTime, now),
            rawText = text,
            dedupKey = dedupKey(packageName.orEmpty(), postTime, cents, direction, name),
            updateKey = updateKey,
        )
    }

    /** 恰好命中一类方向词才返回；都命中或都不命中返回 null（丢弃）。 */
    private fun directionOf(text: String): String? {
        val expense = EXPENSE_WORDS.any(text::contains)
        val income = INCOME_WORDS.any(text::contains)
        return when {
            expense && !income -> "expense"
            income && !expense -> "income"
            else -> null
        }
    }

    /**
     * 收集全文本的所有金额；**出现多个不同值就放弃**。
     * 同一处的 `¥8.80元` 会命中两个正则，但值相同，去重后仍是一条。
     */
    fun parseAmountCents(text: String): Long? {
        val found = LinkedHashSet<Long>()
        for (m in AMOUNT_SYMBOL.findAll(text)) found += m.toCents() ?: continue
        for (m in AMOUNT_YUAN.findAll(text)) found += m.toCents() ?: continue
        // 唯一且为正才算数：0 元不是一笔账
        return if (found.size == 1) found.first().takeIf { it > 0 } else null
    }

    private fun MatchResult.toCents(): Long? {
        val yuan = groupValues[1].replace(",", "").toLongOrNull() ?: return null
        val frac = groupValues[2]
        val fen = if (frac.isEmpty()) 0L else frac.padEnd(2, '0').toLong()
        return yuan * 100 + fen
    }

    /**
     * 只用系统投递时间（本机绝对时间，与手机时区无关，跨时区旅行也不会错位）。
     * 明显异常（0、未来、过旧）时回落到 now。
     */
    private fun sanitizeTime(postTime: Long, now: Long): Long =
        if (postTime <= 0 || postTime > now + FUTURE_LEEWAY_MS || postTime < now - MAX_AGE_MS) {
            now
        } else {
            postTime
        }

    /** 名称：标题不是「微信支付」这类通用名时用它，否则落到来源名。 */
    private fun titleOf(title: String?, source: PaymentSource): String {
        val t = title?.trim().orEmpty()
        return if (t.isEmpty() || t in GENERIC_TITLES) source.label else t.take(32)
    }

    /**
     * 幂等键。用 postTime（原始值）而非 occurredAt：同一通知被系统重发时
     * postTime 不变，键稳定；不同笔支付落在同一毫秒的概率可忽略。
     */
    fun dedupKey(
        packageName: String,
        postTime: Long,
        cents: Long,
        direction: String,
        title: String,
    ): String =
        sha1Hex("$packageName|$postTime|$cents|$direction|${title.take(32)}").take(32)

    private fun sha1Hex(s: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(s.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}