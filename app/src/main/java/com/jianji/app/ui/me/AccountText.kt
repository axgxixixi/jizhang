package com.jianji.app.ui.me

/**
 * 邮箱脱敏：列表页没必要露出完整号码（设计稿：3063•••@qq.com）。
 *
 * 规则：本地部分保留前 4 位 + 「•••」+ 完整域名；
 * 本地部分不足 4 位时原样保留（本来就不长）；
 * 不是邮箱（没有 @ 或 @ 在开头）时原样返回。
 */
internal fun maskEmail(email: String): String {
    val at = email.indexOf('@')
    if (at <= 0) return email
    val local = email.substring(0, at)
    val domain = email.substring(at)
    return local.take(4) + "•••" + domain
}