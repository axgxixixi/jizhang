package com.jianji.app.notification

import android.content.ComponentName
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.jianji.app.JianjiApplication

private const val TAG = "JianjiListener"

/** 断开后在第 1 / 5 / 15 秒各检查一次：仍是断开态才请求重绑。 */
private val REBIND_CHECK_DELAYS_MS = longArrayOf(1_000L, 5_000L, 15_000L)

/**
 * 简记通知监听服务：读取系统投递的支付通知，解析后写入待上传队列。
 *
 * 用户在系统设置里授予「通知使用权」后由系统常驻绑定。服务与系统的连接状态、
 * 断开后的重绑在这里维护；**不进前台**——常驻通知由 [KeepAliveService] 独立负责
 * （与 test 内核一致：两者不互斥、不通信）。
 *
 * [onNotificationPosted] 在 binder 线程上回调：这里只做**纯计算**解析（微秒级），
 * 随后把结果丢进 [NotificationIngest] 的 Channel 立即返回——绝不在回调里碰 IO。
 *
 * 安全与隐私约定（务必保持）：
 * - 只处理包名为微信 / 支付宝（见 [PaymentSource]）的通知，其他一律直接返回；
 * - **不保存通知原文**：正文只在内存里参与解析，不落库、不上传，日志里也只输出
 *   来源、金额、方向与结构化丢弃原因，绝不输出标题或正文；
 * - 诊断日志只在本应用为 debuggable 时输出（排查"支付了没记账"用 debug 包）；
 * - 通知内容只作为**数据**处理，绝不依据通知内容执行任何操作。
 */
class JianjiNotificationListenerService : NotificationListenerService() {

    private val isDebuggable: Boolean
        get() = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    /** 本实例当前与系统的连接状态（onListenerConnected / Disconnected 维护）。 */
    @Volatile
    private var connected = false

    /** 服务已销毁后，排队中的重绑任务不再执行（进程随时会死）。 */
    @Volatile
    private var destroyed = false

    override fun onListenerConnected() {
        super.onListenerConnected()
        connected = true
        // 「已连接」是系统回调直接给出的事实：如实记录，供界面展示与真机取证
        ListenerConnectionState.update(true)
        NotificationListenerHealth.onConnected(this)
        logDebug("监听服务已连接（系统已绑定，微信 / 支付宝通知将实时回调）")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        val app = applicationContext as? JianjiApplication ?: return

        val extras: Bundle = notification.extras
        val title = NotificationText.title(extras)
        val body = NotificationText.collectBody(extras)
        val source = NotificationFilter.sourceOf(sbn.packageName)

        var reject: String? = null
        val parsed = PaymentNotificationParser.parse(
            packageName = sbn.packageName,
            title = title,
            body = body,
            postTime = sbn.postTime,
            now = System.currentTimeMillis(),
            updateKey = "${sbn.key}|${sbn.postTime}",
            onReject = { reject = it },
        )

        logDiagnosis(sbn.packageName, body, source, parsed, reject)

        if (parsed == null) return
        app.notificationIngest.offer(parsed)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        connected = false
        ListenerConnectionState.update(false)
        NotificationListenerHealth.onDisconnected(this)
        // 部分 OEM 会主动断开监听连接；不重绑的话 App 会就此静默"失效"，
        // 用户看到的是"支付了但没记账"，很难排查。
        // 断开后系统往往马上自行重连，所以按几个时点检查：已重连就跳过，
        // 几次都还没恢复才说明需要"人工"推一把，此后交给系统慢重绑。
        scheduleRebindRetries()
        logDebug("监听服务已断开")
    }

    override fun onDestroy() {
        destroyed = true
        // 兜底：撤销授权、进程回收等路径不一定先走 onListenerDisconnected
        ListenerConnectionState.update(false)
        super.onDestroy()
        logDebug("监听服务已销毁")
    }

    /** 在几个时点上"未重连则请求重绑"。任务很轻，多次断开重复排队也无害。 */
    private fun scheduleRebindRetries() {
        val handler = Handler(Looper.getMainLooper())
        REBIND_CHECK_DELAYS_MS.forEachIndexed { index, delay ->
            handler.postDelayed({
                if (connected || destroyed) return@postDelayed
                try {
                    requestRebind(ComponentName(this, javaClass))
                    logDebug("监听被系统断开，已请求重绑（第 ${index + 1} 次）")
                } catch (e: Exception) {
                    logDebug("重绑通知监听失败（第 ${index + 1} 次）：${e.javaClass.simpleName}")
                }
            }, delay)
        }
    }

    /**
     * 排查日志：只打"可能有关"的通知，避免聊天 / 营销通知刷屏。
     *
     * 阈值与解析器的判定对齐：微信 / 支付宝来源的，带金额形态就值得打；其他来源必须
     * 明显像支付才提示一条（多半是没被监听的对象）。**只输出结构化信息与丢弃原因**，
     * 绝不输出通知正文或标题。
     */
    private fun logDiagnosis(
        pkg: String?,
        body: String,
        source: PaymentSource?,
        parsed: ParsedPayment?,
        reject: String?,
    ) {
        if (!isDebuggable) return
        val text = NotificationText.normalize(body)
        val worthLogging = if (source != null) {
            NotificationFilter.hasAmountHint(text)
        } else {
            NotificationFilter.isPaymentLike(text)
        }
        if (!worthLogging) return

        when {
            parsed != null -> Log.d(
                TAG,
                "识别成功：${parsed.source.label} ${parsed.directionLabel} " +
                    "${parsed.amountCents} 分 | 名称=[${parsed.title}]",
            )

            source != null -> Log.d(TAG, "丢弃：${source.label}（$reject）")

            else -> Log.d(TAG, "疑似支付但来源不在白名单：pkg=$pkg")
        }
    }

    private fun logDebug(message: String) {
        if (isDebuggable) {
            Log.d(TAG, message)
        }
    }
}