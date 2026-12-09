package com.jianji.app.ui.me

/**
 * 「我的」页的两段纯文案逻辑（不依赖 Compose，可用 JVM 单测锁住行为）。
 */

/**
 * 同步开关一行的状态文案。
 *
 * 开关语义：关闭后应用完全不访问网络（本地记账与回看不受影响）；
 * 未登录时打开开关会先引导登录。这里如实呈现当前状态与进度。
 */
internal fun syncDetailText(loggedIn: Boolean, enabled: Boolean, pending: Int): String = when {
    !loggedIn -> "未登录"
    !enabled -> "已暂停"
    pending > 0 -> "待上传 $pending 条"
    else -> "自动同步中"
}

/** 相对时间（"刚刚 / N 分钟前 / N 小时前 / N 天前"），用于「上次连接」这类状态文案。 */
internal fun formatAgo(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    val elapsed = nowMs - timestampMs
    return when {
        elapsed < 60_000L -> "刚刚"
        elapsed < 60 * 60_000L -> "${elapsed / 60_000L} 分钟前"
        elapsed < 24 * 60 * 60_000L -> "${elapsed / (60 * 60_000L)} 小时前"
        else -> "${elapsed / (24 * 60 * 60_000L)} 天前"
    }
}