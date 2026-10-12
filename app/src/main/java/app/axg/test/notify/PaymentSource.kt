package app.axg.test.notify

/** 被监听的支付来源。只认这两家，其余包名一律不收。 */
enum class PaymentSource(
    val packageName: String,
    /** 与后端 source 字段一致的线格式 */
    val wire: String,
    val label: String,
    /** 方形标签里的字 */
    val tag: String,
) {
    WECHAT("com.tencent.mm", "wechat", "微信", "微"),
    ALIPAY("com.eg.android.AlipayGphone", "alipay", "支付宝", "支"),
    ;

    companion object {
        /**
         * 按包名找来源；匹配**忽略大小写**。官方包名大小写固定（如支付宝带
         * 大写 G），宽容匹配兜住潜在的大小写差异；代价仅是"包名仅大小写
         * 不同"的包会被视为同一来源。
         */
        fun of(packageName: String?): PaymentSource? =
            entries.firstOrNull { it.packageName.equals(packageName, ignoreCase = true) }
    }
}