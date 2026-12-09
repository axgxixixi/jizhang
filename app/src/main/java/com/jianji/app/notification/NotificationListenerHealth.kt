package com.jianji.app.notification

import android.content.Context

/**
 * 通知监听服务真实连接状态的落地（SharedPreferences）。
 *
 * [NotificationAccess.isGranted] 查的是"系统设置里授权开着"，**不反映服务实际是否被系统绑定**
 * ——授权在、服务没跑时界面仍会显示"已开启"，排查"支付了没记账"时无法区分
 * "服务没跑"和"解析漏记"。这里由 [JianjiNotificationListenerService] 在
 * onListenerConnected / onListenerDisconnected 时落一份状态快照，供界面展示与取证：
 *
 * ```
 * adb shell run-as com.jianji.app cat shared_prefs/nls_health.xml
 * ```
 *
 * 注意：这是"最后已知状态"——进程被直接杀死时断开回调不会触发，connected 可能残留 true，
 * 所以要结合 [lastConnectedAt] 的新鲜度一起看（界面文案也据此写，不给绝对判断）。
 */
object NotificationListenerHealth {

    private const val PREFS_NAME = "nls_health"

    // KEY_CONNECTED 与 KEY_LAST_DISCONNECTED_AT 只写入快照（代码不读取）——
    // 保留写入是为了上面的 adb 取证命令能直接看到 XML 里的完整状态。
    private const val KEY_CONNECTED = "connected"
    private const val KEY_LAST_CONNECTED_AT = "last_connected_at"
    private const val KEY_LAST_DISCONNECTED_AT = "last_disconnected_at"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun onConnected(context: Context) {
        // apply 异步落盘：连接回调在主线程，且 NLS 重绑常与冷启动同时发生——
        // 同步 commit 的 fsync 会落进"启动前几秒"的卡顿窗口。
        // 代价是进程在写入真正落盘前被杀时可能丢一次「已连接」快照（界面显示
        // 「未运行」+ 上次连接时间偏旧）——属"最后已知状态"语义允许的偏差（见类注释）。
        // 断开快照相反（onDisconnected）：多发生在设置页在前台/App 后台，
        // 主线程不敏感，保留 commit 的同步语义。
        prefs(context).edit()
            .putBoolean(KEY_CONNECTED, true)
            .putLong(KEY_LAST_CONNECTED_AT, System.currentTimeMillis())
            .apply()
    }

    fun onDisconnected(context: Context) {
        prefs(context).edit()
            .putBoolean(KEY_CONNECTED, false)
            .putLong(KEY_LAST_DISCONNECTED_AT, System.currentTimeMillis())
            .commit()
    }

    /** 最后连接上的时间（界面据此显示"上次连接 x 前"）。 */
    fun lastConnectedAt(context: Context): Long =
        prefs(context).getLong(KEY_LAST_CONNECTED_AT, 0L)
}