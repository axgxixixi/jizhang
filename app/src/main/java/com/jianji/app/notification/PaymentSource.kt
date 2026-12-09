package com.jianji.app.notification

/**
 * 受支持的支付来源应用。
 *
 * 重要：只依据通知的 **包名** 判断来源，绝不依据标题/正文里出现「微信」「支付宝」等文字，
 * 因为任何应用都可以伪造通知文案，只有包名来自系统投递时不可伪造。
 *
 * 包名集中在此处维护。如需扩展（例如某些分发渠道的变体包名），请先在真机上确认
 * 该包名确实会投递支付通知后再添加，不要凭猜测扩充列表。
 */
enum class PaymentSource(
    /** 应用包名（系统投递的通知 sbn.packageName） */
    val packageName: String,
    /** 与云端同步接口 source 字段一致的线格式 */
    val wire: String,
    /** 展示名称（界面文案与日志用） */
    val label: String,
) {
    WECHAT("com.tencent.mm", "wechat", "微信"),
    ALIPAY("com.eg.android.AlipayGphone", "alipay", "支付宝"),
    ;

    companion object {
        /**
         * 根据包名反查来源；非受支持应用返回 null（调用方应直接忽略该通知）。
         *
         * 匹配**忽略大小写**：官方包名大小写固定（如支付宝带大写 G），宽容匹配兜住潜在的
         * 大小写差异；代价仅是"包名仅大小写不同"的包会被视为同一来源。
         */
        fun of(packageName: String?): PaymentSource? =
            entries.firstOrNull { it.packageName.equals(packageName, ignoreCase = true) }
    }
}