package app.axg.test.notify

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * 耗电控制状态的查询与应用详情页跳转。
 *
 * 背景：NLS 监听和前台服务都挡不住厂商的"省电管控"——一加 / OPPO（ColorOS）
 * 有自己的「耗电行为控制 / 应用耗电管理」，把 App 限制成"智能省电/后台冻结"
 * 时，通知到达也会被压住，记账就漏了。
 *
 * 跳转策略：**统一跳应用详情页（系统设置 → 应用信息），让用户自己在
 * 电池设置里改**。厂商耗电管理页没有公开入口，各 ColorOS 版本的组件名
 * 都不一样（旧版探测方案已废弃），应用详情页则是所有机型的标准页面，
 * 一加的「电池」入口（含「允许完全后台行为」）就在这个页面里。
 *
 * 检测只能做**尽力而为**：[PowerManager.isIgnoringBatteryOptimizations]
 * 只反映标准 Doze 白名单，与厂商的额外管控不完全一致（放开标准白名单后
 * 一加仍可能单独限制），所以 UI 文案不写"已优化/未优化"的绝对判断，
 * 只给"已放开 / 受限制"的参考，并提供跳转入口让用户亲眼确认。
 */
object PowerControl {

    /** 一加 / OPPO 系（ColorOS / OxygenOS / 氢 OS）：耗电管控尤其激进。 */
    val isOnePlusFamily: Boolean by lazy {
        val maker = Build.MANUFACTURER.lowercase() + Build.BRAND.lowercase()
        "oneplus" in maker || "oppo" in maker || "oplus" in maker
    }

    /**
     * 标准电池优化（Doze 白名单）是否已对本应用放开。
     *
     * 查询异常时返回 true（"已放开"）：宁可漏报也不误报红字——
     * 真假难辨时吓唬用户没有意义。
     */
    fun isIgnoringBatteryOptimizations(context: Context): Boolean =
        try {
            (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .isIgnoringBatteryOptimizations(context.packageName)
        } catch (_: Exception) {
            true
        }

    /**
     * 应用详情页（系统设置 → 应用信息）的跳转意图。
     *
     * 用户在这里可以自行进入电池 / 耗电管理，调整后台行为。
     * 带 NEW_TASK：不挑调用方是 Activity 还是 Application context。
     */
    fun settingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}