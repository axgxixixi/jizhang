package com.jianji.app.notification

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

/**
 * 通知访问权限检查。
 *
 * 通知访问**不是**普通运行时权限，无法在应用内弹窗授予，用户必须到系统设置里手动开启。
 * 这里只做两件事：查询真实状态 + 提供跳转入口，绝不伪造「已授权」。
 *
 * 注意区分两个状态：
 * - 已授权：[isGranted] 为 true，说明系统允许本应用读取通知；
 * - 已连接：监听服务当前是否与系统绑定成功，见 [ListenerConnectionState]。
 *   两者可能不一致（例如授权后服务尚未被系统拉起）。
 */
object NotificationAccess {

    /** 是否需要显示跳转引导（未授权时为 true）。 */
    fun isGranted(context: Context): Boolean {
        val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(context)
        return enabledPackages.contains(context.packageName)
    }

    /**
     * 打开系统「通知使用权」设置页，尽量直达本应用的授权开关页。
     *
     * Android 11（API 30）起系统支持 ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS：
     * 携带组件名可直接打开「简记」自己的授权页，用户不必在应用列表里再找一遍
     * （一加 / ColorOS 等主流 ROM 均基于 Android 11+ 实现该标准接口）。
     * 个别定制 ROM 可能裁掉详情页，此时回退到系统「通知使用权」列表页，由用户自行找到本应用；
     * 两级都打不开时抛出异常，由调用方如实提示，不静默失败。
     */
    fun openSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val detailIntent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    listenerComponent(context).flattenToString(),
                )
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            // 详情页能打开就不再走列表页；打开失败（ActivityNotFoundException 等）静默回退
            if (runCatching { context.startActivity(detailIntent) }.isSuccess) return
        }
        // Android 11 以下没有详情页接口；列表页也打不开时让异常抛给调用方
        context.startActivity(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** 本应用监听服务的组件名（用于直达授权详情页等操作）。 */
    fun listenerComponent(context: Context): ComponentName =
        ComponentName(context.packageName, JianjiNotificationListenerService::class.java.name)
}