package com.jianji.app.notification

/**
 * 解析流程用到的**文本规则**（纯函数，可直接用 JUnit 测试）。
 *
 * 这里只放两件"非决策性"的事——它们要么只增加拒收、要么只做富化，
 * 都不参与"是不是钱""钱往哪个方向"的判定（判定在 [PaymentNotificationParser] 与
 * [NotificationFilter] 里，规则更严格）：
 *
 * - [normalizeRoleWords]：把「收款方/付款方」这类描述**对方身份**的词抹平，
 *   避免它们干扰方向判定（「付款成功 ¥8.80 收款方 张三」本该是支出）；
 * - [extractMerchant]：尽力提取商户名，取不到返回 null，**不阻断记账**。
 *
 * 验证码排除不在这里——由 [NotificationFilter.codeHintIn] 统一负责（那份词表
 * 还要供诊断日志说明"是哪个词挡的"）。
 */
internal object PaymentNotificationRules {

    /**
     * 角色词：出现在「收款方」「付款方」这类描述对方身份的位置，
     * 其中的「收款」「付款」并不表示本人资金方向，方向判定前先归一化掉，
     * 否则「付款成功 ¥8.80 收款方 张三」会被误判为方向歧义而拒记。
     */
    private val ROLE_WORDS = listOf(
        "收款方", "付款方", "收款人", "付款人", "收款账户", "付款账户", "收款账号", "付款账号",
    )

    /** 把「收款方」「付款方」等角色词替换为中性占位符，避免干扰方向判断。 */
    fun normalizeRoleWords(text: String): String {
        var result = text
        ROLE_WORDS.forEach { word -> result = result.replace(word, "◆") }
        return result
    }

    /** 从文本中尽力提取商户/摘要，取不到返回 null（允许为空，不阻断解析）。 */
    fun extractMerchant(text: String): String? {
        MERCHANT_PATTERNS.forEach { regex ->
            val candidate = regex.find(text)?.groupValues?.getOrNull(1)
            val cleaned = candidate?.trim()?.trim('，', ',', '。', '.', ':', '：')
            if (!cleaned.isNullOrEmpty() && cleaned.length <= 24) {
                return cleaned
            }
        }
        return null
    }

    /** 商户提取规则，按优先级尝试；只匹配表达清晰的句式。 */
    private val MERCHANT_PATTERNS = listOf(
        Regex("""向(.{1,24}?)(?:付款|支付|转账)"""),
        Regex("""在(.{1,24}?)(?:消费|支付|付款)"""),
        Regex("""(?:收款方|收款人|付款方|对方|商户)\s*[:：]\s*(.{1,24})"""),
        Regex("""(?:来自|收到)\s*(.{1,24}?)\s*(?:的)?(?:转账|付款|退款)"""),
    )
}