package com.jianji.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.jianji.app.notification.KeepAliveService
import com.jianji.app.notification.NotificationRebinder
import com.jianji.app.settings.ThemeMode
import com.jianji.app.ui.JianjiRoot
import com.jianji.app.ui.splash.SplashGate
import com.jianji.app.ui.theme.JianjiTheme
import com.jianji.app.ui.theme.NoIndication
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 应用唯一的 Activity。
 *
 * 界面全部由 Compose 实现，页面切换在 [JianjiRoot] 内部完成。
 *
 * 深色模式取自用户偏好（「我的 → 深色模式」）；偏好存在 DataStore 里，
 * 首帧读到之前先按 [ThemeMode.SYSTEM] 渲染。
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // **不要**在这里 setTheme 切回 Theme.Jianji：那样会把窗口背景从启动深色
        // 立刻换成 window_background（浅色模式是暖白），而此刻 Compose 首帧还没画出来，
        // 屏幕上就是一块近白色的空窗——这正是「开屏中间闪一下」的来源。
        //
        // 改为全程沿用启动主题（Theme.Jianji.Splash，深色底 + logo）：系统启动屏退场后
        // 窗口背景仍是同一幅深色画面，Compose 首帧（同样深色底 + 同尺寸 logo）直接接上，
        // 直到 SplashGate 揭示完成才让内容铺满——启动全程没有任何一段"换了底色"的空窗。
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val themePreferences = (application as JianjiApplication).themePreferences
        setContent {
            val themeMode by themePreferences.themeMode
                .collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
            JianjiTheme(themeMode = themeMode) {
                // 全局关闭自绘组件的点击高亮（见 [NoIndication] 的注释：默认的
                // DefaultDebugIndication 是不跟随形状的灰框，看起来像"暴露可点击
                // 范围的白色方框"）；弹窗经 subcomposition 同样继承。
                CompositionLocalProvider(LocalIndication provides NoIndication) {
                    // 启动门包裹整个主界面：冷启动先播"呼吸 → 圆形揭示"，首页在幕后
                    // 完成首帧渲染，揭示完成后再让内容依次浮上来（entranceRise）
                    SplashGate { homeEntered ->
                        JianjiRoot(entranceStarted = homeEntered)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 保活自愈：进程被系统在后台重拉（监听服务重绑）时，Application 里那次启动会被
        // Android 12+ 的后台启动限制拒绝、静默吞掉，此后进程就失去了前台优先级；
        // 回到前台必然合法，补一次。服务已在运行时重复 start 幂等（只刷新同一条常驻通知）。
        KeepAliveService.start(this)
        // 从系统设置返回（刚授权 / 关开开关）或从后台回前台时，若「已授权但未连接」，
        // 请求系统重绑一次。延迟 GRACE_MS 避开系统绑定回调尚未到达的窗口；
        // 请求器内部有跨进程节流，频繁 resume 不会反复打扰系统
        lifecycleScope.launch {
            delay(NotificationRebinder.GRACE_MS)
            NotificationRebinder.requestIfNeeded(applicationContext)
        }
    }
}