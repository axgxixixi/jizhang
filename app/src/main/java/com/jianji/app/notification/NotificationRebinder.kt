package com.jianji.app.notification

import android.content.Context
import android.service.notification.NotificationListenerService
import android.util.Log

private const val TAG = "NlsRebinder"

/**
 * 「已授权但未连接」时的主动重绑请求。
 *
 * 系统绑定 [NotificationListenerService] 是**异步且不可控**的：刚授权、冷启动、
 * 被 OEM 省电策略杀掉进程后，授权列表里仍有本应用，但服务可能迟迟没有被系统绑回来。
 * 此时用官方 API [NotificationListenerService.requestRebind] 请求系统重绑一次，
 * 比等用户手动去设置里关开开关更省事（API 24 起可用，与 minSdk 一致）。
 *
 * 节流是**跨进程持久化**的：NLS 重绑本身会拉起 Application，如果只在进程内计时，
 * 每次进程重建都会再请求一次。这里 60 秒窗口内最多请求一次；调用方应再留
 * [GRACE_MS] 的宽限，让系统已有的绑定回调先到达，避免把正在进行的绑定打断。
 */
object NotificationRebinder {

    /** 调用方在冷启动 / 回前台后延迟这么久再判断，避开系统绑定回调尚未到达的窗口。 */
    const val GRACE_MS = 3_000L

    private const val PREFS_NAME = "nls_rebind"
    private const val KEY_LAST_REQUEST_AT = "last_request_at"

    /** 同一台设备上两次主动重绑之间的最小间隔。 */
    private const val MIN_INTERVAL_MS = 60_000L

    /**
     * 若「已授权但未连接」，请求系统重绑一次（带节流）。
     *
     * 未授权时不做任何事；已连接时也不打扰系统。调用本身失败（组件被禁用、
     * ROM 限制等）只记日志——下次回到前台还会再试。
     */
    fun requestIfNeeded(context: Context) {
        if (!NotificationAccess.isGranted(context)) return
        if (ListenerConnectionState.connected.value) return

        val now = System.currentTimeMillis()
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val last = prefs.getLong(KEY_LAST_REQUEST_AT, 0L)
        // 时钟回拨（now < last）时按"太久没请求"处理，不把用户卡在节流窗口里
        if (last in 1..now && now - last < MIN_INTERVAL_MS) return

        // 先落盘再请求：即使 requestRebind 抛异常，也不至于马上重复请求
        prefs.edit().putLong(KEY_LAST_REQUEST_AT, now).apply()
        try {
            NotificationListenerService.requestRebind(NotificationAccess.listenerComponent(context))
            Log.i(TAG, "已请求系统重绑通知监听服务")
        } catch (e: Exception) {
            Log.i(TAG, "请求重绑失败：${e.javaClass.simpleName}")
        }
    }
}
