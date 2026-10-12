package app.axg.test

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.axg.test.data.SessionState
import app.axg.test.forgot.ForgotPasswordScreen
import app.axg.test.login.LoginScreen
import app.axg.test.signup.SignUpScreen
import app.axg.test.ui.components.BottomNavBar
import app.axg.test.ui.components.MainTab
import app.axg.test.ui.components.ToastBar
import app.axg.test.ui.ledger.LedgerScreen
import app.axg.test.ui.ledger.LedgerViewModel
import app.axg.test.ui.profile.ProfileScreen
import app.axg.test.ui.profile.ProfileViewModel
import app.axg.test.ui.theme.AnthropicBg
import app.axg.test.ui.theme.TestTheme
import kotlinx.coroutines.delay

/**
 * 导航结构（两层，都是状态驱动，不引导航框架）：
 *
 * 1. **主界面**（记录 / 我的 + 底部导航）——**不强制登录**：无论有没有会话
 *    都直接进这里。未登录时数据先存本地，登录入口在「我的」页。
 * 2. **全屏认证覆盖层**——从「我的」页点「登录 / 注册 / 修改密码」打开，
 *    随时可取消；登录成功后由 [SessionState] 变 LoggedIn 自动收起（主动
 *    登录与被动会话失效走同一条状态路径）。「修改密码」复用重置密码页：
 *    邮箱验证码通过后重设密码，与"忘记密码"是同一条后端流程。
 *
 * 会话被动失效（换设备登录、被撤销）不再把人踢去登录页，只弹一条提示：
 * 本地数据完好，重新登录后自动续传。
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 主题固定浅色（记录页面.html 的纸感风格，不做深色）：状态栏/导航栏图标
        // 必须锁成深色，否则深色系统主题的手机上会出现"浅色图标 + 浅色背景"不可见
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )

        setContent {
            TestTheme {
                val app = application as TestApplication
                val sessionManager = app.sessionManager
                val sessionState by sessionManager.state.collectAsState()

                // 非空 = 显示全屏认证页
                var authScreen by remember { mutableStateOf<Screen?>(null) }
                // 登录后的主页面：记录页 / 我的页
                var mainTab by remember { mutableStateOf(MainTab.LEDGER) }
                // 会话被动失效的一次性提示（不强制跳登录页）
                var expiredNotice by remember { mutableStateOf<String?>(null) }
                // ① tab 切换「微位移」的位移量（26dp）
                val shiftPx = with(LocalDensity.current) { 26.dp.roundToPx() }

                LaunchedEffect(Unit) {
                    sessionManager.expired.collect { message -> expiredNotice = message }
                }
                val notice = expiredNotice
                LaunchedEffect(notice) {
                    if (notice != null) {
                        delay(2500)
                        expiredNotice = null
                    }
                }

                LaunchedEffect(sessionState) {
                    // 登录成功 → 收起认证页
                    if (sessionState is SessionState.LoggedIn) authScreen = null
                    // 登出即重置主页面：重新登录一定回到记录页
                    // （令牌静默刷新也会发出新的 LoggedIn，不能在这里重置 tab）
                    if (sessionState is SessionState.LoggedOut) mainTab = MainTab.LEDGER
                }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        when (sessionState) {
                            // 本地会话还没读完，先别急着渲染，避免闪一下
                            SessionState.Loading -> LoadingScreen()

                            // 有无会话都进主界面：未登录不是错误态
                            else -> Column(Modifier.fillMaxSize()) {
                                // ① tab 切换：淡入 + 微位移（见 tabTransition）
                                AnimatedContent(
                                    targetState = mainTab,
                                    transitionSpec = { tabTransition(targetState, shiftPx) },
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    label = "mainTab",
                                ) { tab ->
                                    when (tab) {
                                        MainTab.LEDGER -> LedgerScreen(
                                            viewModel = viewModel(factory = LedgerViewModel.factory(app)),
                                        )

                                        MainTab.PROFILE -> ProfileScreen(
                                            viewModel = viewModel(factory = ProfileViewModel.factory(app)),
                                            onOpenAuth = { authScreen = Screen.LOGIN },
                                            onOpenChangePassword = { authScreen = Screen.CHANGE_PASSWORD },
                                        )
                                    }
                                }
                                BottomNavBar(selected = mainTab, onSelect = { mainTab = it })
                            }
                        }

                        // ② 认证层铺底：先淡入一层认证页底色——内容从 94% 缩放浮现时，
                        // 四角露出的应是底色而不是下层主界面
                        AnimatedVisibility(
                            visible = authScreen != null,
                            modifier = Modifier.fillMaxSize(),
                            enter = fadeIn(tween(140, easing = FastOutSlowInEasing)),
                            exit = fadeOut(tween(140, easing = FastOutSlowInEasing)),
                        ) {
                            Box(Modifier.fillMaxSize().background(AnthropicBg))
                        }

                        // 全屏认证覆盖层：② 进出（淡入 + 缩放）与 ③ 互跳（横向滑动）
                        AnimatedContent(
                            targetState = authScreen,
                            transitionSpec = { authTransition(initialState, targetState) },
                            modifier = Modifier.fillMaxSize(),
                            label = "authScreen",
                        ) { screen ->
                            when (screen) {
                                Screen.LOGIN -> LoginScreen(
                                    onNavigateToSignUp = { authScreen = Screen.SIGN_UP },
                                    onNavigateToForgot = { authScreen = Screen.FORGOT_PASSWORD },
                                    onCancel = { authScreen = null },
                                )

                                Screen.SIGN_UP -> SignUpScreen(
                                    onNavigateToLogin = { authScreen = Screen.LOGIN },
                                )

                                Screen.FORGOT_PASSWORD -> ForgotPasswordScreen(
                                    onBack = { authScreen = Screen.LOGIN },
                                )

                                // 「我的」页「修改密码」入口：同一条重置流程，
                                // 返回主界面、预填当前邮箱
                                Screen.CHANGE_PASSWORD -> ForgotPasswordScreen(
                                    onBack = { authScreen = null },
                                    backLabel = "返回",
                                    initialEmail = (sessionState as? SessionState.LoggedIn)
                                        ?.session?.email.orEmpty(),
                                )

                                // 收起态：留空占位，保证进出动画期间内容尺寸恒定
                                null -> Box(Modifier.fillMaxSize())
                            }
                        }

                        if (notice != null) {
                            ToastBar(
                                text = notice,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 96.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * ① 底部 tab 切换：新页从切换方向滑入 26dp 并淡入（240ms，晚 30ms 起步），
 * 旧页同时淡出（190ms）。记录在左、我的在右——切到「我的」从右滑入，切回「记录」从左滑入。
 */
private fun tabTransition(target: MainTab, shiftPx: Int): ContentTransform {
    val dir = if (target == MainTab.PROFILE) 1 else -1
    val enter = fadeIn(tween(240, delayMillis = 30, easing = FastOutSlowInEasing)) +
        slideInHorizontally(tween(240, delayMillis = 30, easing = FastOutSlowInEasing)) { shiftPx * dir }
    return enter togetherWith fadeOut(tween(190, easing = FastOutSlowInEasing))
}

/**
 * ② 认证层显现 / 隐去：淡入 + 从 94% 缩放浮现（260ms）；
 * ③ 认证页互跳：横向滑动（登录 → 注册 / 忘记 为右进，返回反向，300ms）。
 */
private fun authTransition(initial: Screen?, target: Screen?): ContentTransform = when {
    // 进场：从主界面之上浮现
    initial == null ->
        (fadeIn(tween(260, easing = FastOutSlowInEasing)) +
            scaleIn(tween(260, easing = FastOutSlowInEasing), initialScale = 0.94f)) togetherWith
            fadeOut(tween(140, easing = FastOutSlowInEasing))

    // 退场：缩回并淡出，露出主界面
    target == null ->
        fadeIn(tween(140, easing = FastOutSlowInEasing)) togetherWith
            (fadeOut(tween(260, easing = FastOutSlowInEasing)) +
                scaleOut(tween(260, easing = FastOutSlowInEasing), targetScale = 0.94f))

    // 互跳：带方向的横向滑动
    else -> {
        val dir = if (initial == Screen.LOGIN) 1 else -1
        slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it * dir } togetherWith
            slideOutHorizontally(tween(300, easing = FastOutSlowInEasing)) { -it * dir }
    }
}

@Composable
private fun LoadingScreen() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

private enum class Screen { LOGIN, SIGN_UP, FORGOT_PASSWORD, CHANGE_PASSWORD }