package app.axg.test.notify

import android.content.ComponentName
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import app.axg.test.TestApplication
import app.axg.test.data.ledger.Money

private const val TAG = "PaymentNLS"

/** 断开后重绑的延迟。 */
private const val REBIND_DELAY_MS = 1_000L

/**
 * 支付通知监听服务。用户在系统设置里授予「通知使用权」后由系统常驻绑定。
 *
 * [onNotificationPosted] 在 binder 线程上回调：这里只做纯计算解析（微秒级），
 * 随后把结果丢进 [NotificationIngest] 的 Channel 立即返回——绝不在回调里碰 IO。
 *
 * 诊断日志（排查"支付了没记账"，logcat 过滤标签 `PaymentNLS`）：
 * - 服务连接 / 被断开重绑各打一条——没有"已连接"说明「通知使用权」没生效；
 * - 微信 / 支付宝**带金额形态**的通知：识别成功，或丢弃原因 + 标题正文原文；
 * - 其他来源只在"明显像支付"时提示一条（多半是没被监听的对象）。
 * 聊天 / 营销类通知不命中金额形态，不会刷屏。
 */
class PaymentNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        Log.i(TAG, "通知监听已连接（系统已绑定，微信 / 支付宝通知将实时回调）")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        val app = applicationContext as? TestApplication ?: return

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

        logDiagnosis(sbn.packageName, title, body, source, parsed, reject)

        if (parsed == null) return
        app.notificationIngest.offer(parsed)
    }

    /** 排查日志：只打"可能有关"的通知，避免聊天 / 营销通知刷屏。 */
    private fun logDiagnosis(
        pkg: String?,
        title: String?,
        body: String,
        source: PaymentSource?,
        parsed: ParsedPayment?,
        reject: String?,
    ) {
        val text = NotificationText.normalize(body)
        val worthLogging = if (source != null) {
            NotificationFilter.hasAmountHint(text) // 微信 / 支付宝：带金额形态就够
        } else {
            NotificationFilter.isPaymentLike(text) // 其他来源：必须明显像支付
        }
        if (!worthLogging) return

        val details = "title=[${title.orEmpty()}] body=[$body]"
        when {
            parsed != null -> Log.i(
                TAG,
                "识别成功：${parsed.source.label} ${parsed.directionLabel} " +
                    "¥${Money.format(parsed.amountCents)} | $details",
            )

            source != null -> Log.i(TAG, "丢弃：${source.label}（$reject） | $details")

            else -> Log.i(TAG, "疑似支付但来源不在白名单：pkg=$pkg | $details")
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        // 部分 OEM 会主动断开监听连接；不重绑的话 App 会就此静默"失效"，
        // 用户看到的是"支付了但没记账"，很难排查
        Handler(Looper.getMainLooper()).postDelayed({
            try {
                requestRebind(ComponentName(this, javaClass))
                Log.i(TAG, "监听被系统断开，已请求重绑")
            } catch (e: Exception) {
                Log.w(TAG, "重绑通知监听失败", e)
            }
        }, REBIND_DELAY_MS)
    }
}