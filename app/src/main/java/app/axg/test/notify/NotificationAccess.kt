package app.axg.test.notify

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

/**
 * 「通知使用权」授权状态的查询与系统设置跳转。
 *
 * 这是让记账生效的关键一步：没有它 NotificationListenerService 不会被系统绑定，
 * 微信/支付宝的通知一条都收不到。
 *
 * 另有[通知权限]（POST_NOTIFICATIONS，Android 13+ 的运行时权限）：它不影响
 * 监听（NLS 是系统绑定的），只决定**本应用自己的通知**是否可见——前台服务
 * 的常驻通知没有它就会被系统静默，用户看不到"正在运行"的提示。
 */
object NotificationAccess {

    /** 本应用的通知监听是否已授权。 */
    fun isGranted(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context)
            .contains(context.packageName)

    /**
     * 跳到系统设置。API 30+ 可直达本应用的授权条目；更低版本只能到
     * 「通知使用权」列表页，用户需要手动找到「记账」。
     */
    fun settingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
                putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(context, PaymentNotificationListenerService::class.java)
                        .flattenToString(),
                )
            }
        } else {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        }

    /** 本应用的通知是否允许显示（POST_NOTIFICATIONS / 用户手动关闭都会反映在这里）。 */
    fun areNotificationsEnabled(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled()

    /**
     * 跳到本应用的「通知」设置页（API 26+；更低版本退回应用详情页）。
     *
     * 不走应用内请求弹窗：申请一次被拒后系统不再弹，跳设置页是唯一
     * 永远有效的通道，与「通知使用权」的交互也保持一致。
     */
    fun notificationSettingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.parse("package:${context.packageName}"))
        }
}