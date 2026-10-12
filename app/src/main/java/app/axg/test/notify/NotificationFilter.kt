package app.axg.test.notify

/**
 * 三级门过滤（防误收，宁缺毋滥）：
 *
 * 1. 包名白名单——只认微信与支付宝两个包
 * 2. 摘要必须"像钱"：命中**金额形态**（¥ 前缀或"元"后缀）且命中支付语义词
 * 3. 负向词排除：聊天、系统、营销类通知直接丢弃
 *
 * 第 3 级只是加分项——这些词会随应用版本变化，真正的兜底是
 * [PaymentNotificationParser] 里"方向判定不明确就丢弃"。
 */
object NotificationFilter {

    /** 金额形态：`¥12` / `12.34元` 一类。 */
    private val AMOUNT_HINT = Regex("""¥\s*\d|\d(?:\.\d{1,2})?\s*元""")

    /** 支付语境词（宽进：由方向判定做严出）。 */
    private val PAYMENT_WORDS = Regex("付款|支付|收款|到账|转账|红包|退款|扣款|支出|收入|已收钱|成功")

    /**
     * 命中任一即丢弃。「立减金到账」带"到账"带金额，但它是营销券，不是钱进出。
     *
     * 别放太宽的词：「积分」曾在表里，把真实交易提醒的**营销尾巴**整条误杀
     * （「你有一笔0.01元的支出，点击领取3个支付宝积分。」）。纯积分类通知
     * 不带金额形态，在 [isPaymentLike] 关卡就被挡住，不需要负向词兜底——
     * 往表里加词时先问：这个通知会不会恰好出现在一笔真交易的末尾？
     */
    private val NEGATIVE_WORDS = listOf(
        "新的朋友", "拍了拍", "撤回了一条消息", "邀请你", "加入了群聊",
        "语音通话", "视频通话", "赞了你", "评论了", "给你发来一条消息",
        "订阅号", "服务号", "已过期", "优惠券", "立减金到账",
        "红包封面", "你收到一个",
    )

    fun sourceOf(packageName: String?): PaymentSource? = PaymentSource.of(packageName)

    /** 是否带金额形态（¥ 前缀或"元"后缀）。诊断日志用它决定"值不值得打"。 */
    fun hasAmountHint(text: String): Boolean = AMOUNT_HINT.containsMatchIn(text)

    /** 文本是否"像一笔支付"（金额形态 + 支付语义词）。 */
    fun isPaymentLike(text: String): Boolean =
        hasAmountHint(text) && PAYMENT_WORDS.containsMatchIn(text)

    /** 命中的负向词（诊断日志能直接说出是哪个词挡的）；没命中返回 null。 */
    fun negativeWordIn(text: String): String? = NEGATIVE_WORDS.firstOrNull(text::contains)
}