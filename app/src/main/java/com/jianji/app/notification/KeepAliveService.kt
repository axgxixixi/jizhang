package com.jianji.app.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.jianji.app.MainActivity
import com.jianji.app.R

private const val TAG = "KeepAlive"

/**
 * 保活前台服务：用一条常驻通知把进程保持在"前台优先级"，降低被系统内存回收 / 省电策略杀掉
 * 导致支付通知漏记的概率。
 *
 * 启动时机（无条件、幂等，与 test 内核一致）：
 * - [com.jianji.app.JianjiApplication.onCreate]：进程刚起来就拉起——从桌面进入时进程在前台，
 *   启动必然合法；被系统在后台拉起（NLS rebind）时会被 Android 12+ 拒绝，这里静默吞掉；
 * - [com.jianji.app.MainActivity.onResume]：回到前台必然合法，补一次（服务已在运行时
 *   重复 start 幂等，只刷新同一条常驻通知）。
 *
 * 与通知监听服务的分工：监听服务由系统绑定、随时可能解绑重连，本服务独立并行，
 * 只负责"让进程活着"——两者不互斥、不通信（test 内核语义）。
 * 不注册开机广播（BOOT_COMPLETED 启动前台服务同样受后台限制），
 * START_STICKY 交给系统在回收后尽量重建。
 *
 * 文案纪律：不出现任何交易信息，也不承诺「不漏记」——自动记账依赖系统投递，无法保证 100%。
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
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "后台运行",
                // LOW：状态栏有图标、无声无震动——常驻可见但不打扰
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "保持简记在后台运行，接收微信 / 支付宝支付通知"
                setShowBadge(false)
            }
            manager?.createNotificationChannel(channel)
            // 旧版「监听服务前台通知」的渠道已弃用：清掉系统设置里的残留（渠道创建后不可改，只能删）
            runCatching { manager?.deleteNotificationChannel("jianji_auto_record") }
        }
    }

    private fun buildNotification(): Notification {
        // 点按回到已有的简记界面，而不是叠一个新的 Activity
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            ),
            // targetSdk 31+ 要求显式声明可变性；本 Intent 无外部输入，用 IMMUTABLE
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("简记在后台运行")
            .setContentText("保持通知监听服务运行，用于自动记账")
            .setContentIntent(open)
            // 常驻不可滑除；Android 13 起系统允许用户划掉前台服务通知，属系统行为，不阻止
            .setOngoing(true)
            // 常驻状态没有「时间」含义
            .setShowWhen(false)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            // API 26 以下生效；26+ 的实际重要度由渠道决定
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "keep_alive"
        private const val NOTIFICATION_ID = 4001

        /**
         * 拉起保活服务（无条件、幂等）。
         *
         * 失败静默：Android 12+ 的后台启动限制、厂商省电策略都可能直接拒绝
         * （ForegroundServiceStartNotAllowedException）。保活失败只是"少一层保险"，
         * 绝不能把冷启动拖崩——回到前台时 MainActivity 会再补一次。
         */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, KeepAliveService::class.java),
                )
            } catch (e: Exception) {
                // 尽力而为：后台启动前台服务被系统拒绝是常态，不是错误
                Log.i(TAG, "保活服务未能启动：${e.javaClass.simpleName}")
            }
        }
    }
}