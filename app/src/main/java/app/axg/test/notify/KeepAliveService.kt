package app.axg.test.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.axg.test.MainActivity
import app.axg.test.R

/**
 * 前台保活服务：用一条常驻通知把进程保持在"前台优先级"，
 * 降低被系统内存回收 / 省电策略杀掉导致支付通知漏记的概率。
 *
 * 与 [PaymentNotificationListenerService] 的关系：NLS 由系统绑定、随时可能
 * 解绑重连，本服务独立并行，只负责"让进程活着"，两者不通信。
 *
 * 启动时机：Application.onCreate 里尝试拉起——从桌面点开时进程必然在前台，
 * 合法启动；由系统（NLS rebind）在后台拉起进程时，Android 12+ 会拒绝
 * 后台启动前台服务，[start] 静默吞掉（保活是尽力而为，不能因此崩溃）。
 * 不注册开机广播（BOOT_COMPLETED 启动 FGS 同样受后台限制），
 * START_STICKY 交给系统在回收后尽量重建。
 */
class KeepAliveService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        // Android 8+：startForegroundService 后必须尽快走到这里，否则 ANR
        startForeground(NOTIFICATION_ID, buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 重复拉起时刷新通知（幂等），别把已有服务再叠一份
        startForeground(NOTIFICATION_ID, buildNotification())
        return START_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "后台运行",
            // LOW：状态栏有图标、无声无震动——常驻可见但不打扰
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "保持记账在后台监听微信 / 支付宝支付通知"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ledger)
            .setContentTitle("记账正在后台运行")
            .setContentText("监听微信 / 支付宝支付通知，不漏记每一笔")
            .setContentIntent(open)
            .setOngoing(true) // 划不掉，明确告诉用户服务在跑
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "keep_alive"
        private const val NOTIFICATION_ID = 4001

        /**
         * 尝试拉起保活服务。
         *
         * 失败静默：Android 12+ 后台启动限制、厂商省电策略都可能直接拒绝
         * （ForegroundServiceStartNotAllowedException），保活失败只是"少一层
         * 保险"，绝不能把冷启动拖崩。
         */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, KeepAliveService::class.java),
                )
            } catch (_: Exception) {
                // 尽力而为
            }
        }
    }
}