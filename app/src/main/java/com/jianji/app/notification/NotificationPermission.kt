package com.jianji.app.notification

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

/**
 * 「显示通知」的权限状态（POST_NOTIFICATIONS）。
 *
 * 别和 [NotificationAccess] 弄混：
 * - [NotificationAccess] 管的是**读取**通知的授权（通知使用权），只能在系统设置里手动开；
 * - 这里管的是**显示**简记自己通知的授权，Android 13 起是运行时权限。
 *
 * 两者互相独立：读取授权到手后自动记账就能工作；显示授权被拒绝，只影响常驻通知是否可见，
 * 服务进入前台的状态不受影响，所以绝不把「拒绝」说成「自动记账已停用」。
 *
 * 版本分支惯例（本项目第一处 Build.VERSION 使用，供后续沿用）：
 * 用 `Build.VERSION.SDK_INT >= Build.VERSION_CODES.XXX` 显式比较，
 * 常量名自带版本含义，比裸数字可读。
 */
object NotificationPermission {

    /** Android 13（API 33）起发通知需要运行时权限；更低版本安装即允许，无需请求。 */
    val isRuntimePermissionRequired: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /**
     * 通知当前是否可见。统一用 areNotificationsEnabled 作为口径：
     * API 33+ 反映 POST_NOTIFICATIONS 授权，更低版本反映应用级通知开关，
     * 用户事后在系统设置里关掉通知也能如实反映。
     */
    fun isGranted(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** 跳转本应用的「通知」设置页；API 26 以下没有该页面，退回到应用详情页。 */
    fun settingsIntent(context: Context): Intent {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.fromParts("package", context.packageName, null))
        }
        return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /**
     * 点击「通知权限」行应该做什么。纯函数，便于在 JVM 单测里锁定行为：
     * 只有「Android 13+ 且尚未授权」才发起运行时请求，其余一律跳设置页
     * （已授权时让用户能去调整；Android 13 以下没有可请求的权限）。
     */
    fun actionFor(runtimeRequired: Boolean, granted: Boolean): NotificationPermissionAction =
        if (runtimeRequired && !granted) {
            NotificationPermissionAction.REQUEST_PERMISSION
        } else {
            NotificationPermissionAction.OPEN_NOTIFICATION_SETTINGS
        }
}

/** 点击行为判定结果，见 [NotificationPermission.actionFor]。 */
enum class NotificationPermissionAction { REQUEST_PERMISSION, OPEN_NOTIFICATION_SETTINGS }