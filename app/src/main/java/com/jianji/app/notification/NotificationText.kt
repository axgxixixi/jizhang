package com.jianji.app.notification

import android.app.Notification
import android.os.Bundle

/**
 * 通知文本的收集与归一。
 *
 * 正文可能落在任意一个文本槽里（不同 ROM / 应用版本各异），所以除了标题，
 * 把 [Notification.EXTRA_TEXT] / BIG_TEXT / SUB_TEXT / INFO_TEXT / TEXT_LINES
 * 全部收集起来一起判断——只有"看起来像钱的摘要"才会进入后续解析。
 *
 * 隐私约定：这里收集到的文本**只在内存里用于当次解析**，不落库、不上传、不进日志
 * （见 [PaymentNotificationParser] 的说明）。
 */
object NotificationText {

    /** MessagingStyle 消息 bundle 里文本的 key（= MessagingStyle.Message.KEY_TEXT）。 */
    private const val MESSAGE_TEXT = "text"

    /** 会话历史消息（API 26+ 的常量值，手写以避免版本门槛）。 */
    private const val EXTRA_HISTORIC_MESSAGES = "android.messages.historic"

    /** 收集正文并拼接。 */
    fun collectBody(extras: Bundle): String {
        val parts = ArrayList<CharSequence>(8)
        extras.getCharSequence(Notification.EXTRA_TEXT)?.let(parts::add)
        extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.let(parts::add)
        extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.let(parts::add)
        extras.getCharSequence(Notification.EXTRA_INFO_TEXT)?.let(parts::add)
        extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach(parts::add)
        // MessagingStyle 的通知（聊天式排版）正文只落在 EXTRA_MESSAGES 里，
        // 上面的槽位全是空的——不收集的话这类通知永远"不像钱"
        collectMessages(extras, Notification.EXTRA_MESSAGES, parts)
        collectMessages(extras, EXTRA_HISTORIC_MESSAGES, parts)
        return parts.joinToString(" ")
    }

    @Suppress("DEPRECATION")
    private fun collectMessages(extras: Bundle, key: String, parts: MutableList<CharSequence>) {
        extras.getParcelableArrayList<Bundle>(key)?.forEach { message ->
            message.getCharSequence(MESSAGE_TEXT)?.let(parts::add)
        }
    }

    /** 标题（EXTRA_TITLE）。 */
    fun title(extras: Bundle): String? =
        extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    /**
     * 全角数字 / 小数点 / 货币符号归一。
     * 部分定制 ROM 的通知确实会出现「１２．３４ 元」这样的文本。
     */
    fun normalize(raw: String): String = buildString(raw.length) {
        for (c in raw) {
            append(
                when {
                    c in '０'..'９' -> '0' + (c - '０')
                    c == '．' -> '.'
                    c == '￥' -> '¥'
                    else -> c
                }
            )
        }
    }
}