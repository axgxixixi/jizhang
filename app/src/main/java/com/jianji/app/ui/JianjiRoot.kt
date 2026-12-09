package com.jianji.app.ui

import android.Manifest
import android.annotation.SuppressLint
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jianji.app.JianjiApplication
import com.jianji.app.R
import com.jianji.app.data.SessionState
import com.jianji.app.notification.BudgetAlert
import com.jianji.app.notification.KeepAliveService
import com.jianji.app.notification.NotificationAccess
import com.jianji.app.notification.NotificationPermission
import com.jianji.app.notification.NotificationPermissionAction
import com.jianji.app.ui.auth.AuthScreen
import com.jianji.app.ui.bills.BillsScreen
import com.jianji.app.ui.bills.BillsViewModel
import com.jianji.app.ui.components.AddBillFab
import com.jianji.app.ui.components.BudgetAlertDialog
import com.jianji.app.ui.components.PermissionGuideDialog
import com.jianji.app.ui.components.entranceRise
import com.jianji.app.ui.auth.ForgotPasswordScreen
import com.jianji.app.ui.auth.ForgotPasswordViewModel
import com.jianji.app.ui.auth.LoginScreen
import com.jianji.app.ui.auth.LoginViewModel
import com.jianji.app.ui.auth.SignUpScreen
import com.jianji.app.ui.auth.SignUpViewModel
import com.jianji.app.ui.home.HomeScreen
import com.jianji.app.ui.home.HomeViewModel
import com.jianji.app.ui.ledger.AddBillSheet
import com.jianji.app.ui.ledger.AddBillViewModel
import com.jianji.app.ui.ledger.ManualSaveResult
import com.jianji.app.ui.me.MeScreen
import com.jianji.app.ui.me.MeViewModel
import com.jianji.app.ui.theme.GlassLevel
import com.jianji.app.ui.theme.LiquidGlassBackground
import com.jianji.app.ui.theme.glassSurface
import com.jianji.app.ui.theme.glassTokens
import com.jianji.app.util.MoneyFormat
import kotlinx.coroutines.launch

/** 底部导航的三个页签。 */
private enum class Tab(val label: String, @param:DrawableRes val iconRes: Int) {
    HOME("首页", R.drawable.ic_nav_home),
    BILLS("账单", R.drawable.ic_nav_bill),
    ME("我的", R.drawable.ic_nav_me),
}

/**
 * 应用根界面：底部三个页签（首页 / 账单 / 我的）+ 记一笔 FAB + 轻量提示 + 认证全屏覆盖层。
 *
 * 页面切换用简单状态实现（三个页签无需引入 Navigation 依赖），
 * 方向滑动过渡见 [PageTransition]：往右边的页签切换从右滑入，反之从左滑入。
 * 重复点击当前页签不切换，而是让页面滚回顶部（[reselectTick]）。
 * FAB 在「我的」页隐藏（那里没有记账入口的语境）。
 *
 * 跳转系统设置统一走 [NotificationAccess.openSettings]（通知使用权，尽量直达本应用）
 * 与 [NotificationPermission.settingsIntent]（本应用的通知设置页），
 * 应用内不会也不能代替用户授权。
 *
 * 认证页（登录 / 注册 / 重置密码）作为全屏覆盖层叠在主界面之上：
 * 登录成功后由会话状态变化自动收起，**绝不强制登录**——未登录也能完整记账。
 */
@Composable
fun JianjiRoot(
    modifier: Modifier = Modifier,
    /**
     * 首页内容的入场信号（[com.jianji.app.ui.splash.SplashGate] 揭示完成时置 true）：
     * 底部导航与 FAB 作为最后两块依次浮上来（见 [entranceRise]）。
     * 默认 true = 不播入场、内容直接可见——只有启动流程会显式传 false→true。
     */
    entranceStarted: Boolean = true,
) {
    var currentTab by rememberSaveable { mutableIntStateOf(Tab.HOME.ordinal) }
    // 切换方向：目标页签序号更大 = 向右（新页从右滑入）；初始值任意（首帧不播动画）
    var slideDirection by rememberSaveable { mutableIntStateOf(1) }
    // 重复点击当前页签的累计次数：变化即让对应页面滚回顶部
    var reselectTick by rememberSaveable { mutableIntStateOf(0) }
    var showAddSheet by rememberSaveable { mutableStateOf(false) }
    // 非空 = 正在显示认证覆盖层
    var authScreen by rememberSaveable { mutableStateOf<AuthScreen?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val app = context.applicationContext as JianjiApplication

    val homeViewModel: HomeViewModel = viewModel()
    val addBillViewModel: AddBillViewModel = viewModel()
    // billsViewModel / meViewModel 不在这里创建：「账单」与「我的」都不是默认页，
    // 前者 init 会跑数据库查询 + 一次网络镜像刷新，后者构造期做多次系统 IPC——
    // 切到对应页签时才懒创建（viewModel() 由 Activity 的 ViewModelStore 持有，
    // 切走不会销毁重建；首次打开账单页会短暂显示骨架屏，属该页首屏的正常语义）

    // 认证页的 ViewModel：登录 / 注册 / 重置密码各一个，随根节点创建（跨页签复用）
    val sessionManager = app.sessionManager
    val loginViewModel: LoginViewModel = viewModel(factory = LoginViewModel.factory(sessionManager))
    val signUpViewModel: SignUpViewModel = viewModel(factory = SignUpViewModel.factory(sessionManager))
    val forgotPasswordViewModel: ForgotPasswordViewModel =
        viewModel(factory = ForgotPasswordViewModel.factory(sessionManager))

    val sessionState by sessionManager.state.collectAsStateWithLifecycle()

    // 登录成功（含注册 / 重置成功）自动收起认证页；被动失效不跳页，只提示
    LaunchedEffect(sessionState) {
        if (sessionState is SessionState.LoggedIn) authScreen = null
    }
    LaunchedEffect(Unit) {
        sessionManager.expired.collect { message ->
            // 会话失效不是错误，只是"云同步暂停了"：本地账单完好，重新登录即可续传
            snackbarHostState.showSnackbar(message)
        }
    }

    // 预算达标提醒（App 内弹窗）：与系统通知同一份文案；App 不在前台时只有系统通知
    var budgetAlert by remember { mutableStateOf<BudgetAlert?>(null) }
    LaunchedEffect(Unit) {
        app.budgetNotifier.alerts.collect { budgetAlert = it }
    }

    // 首次启动的权限引导：开屏揭示完成后弹出，只弹一次。
    // initialValue = true：DataStore 首次读取是异步的，先按「已展示」渲染，
    // 避免老用户每次冷启动都闪一下弹窗。
    val permissionGuideShown by app.onboardingPreferences.permissionGuideShown
        .collectAsStateWithLifecycle(initialValue = true)
    // 本次进程内的即时关闭标记：写盘是异步的，先让弹窗立刻消失
    var permissionGuideDismissed by rememberSaveable { mutableStateOf(false) }
    // 权限已经开好（例如重装前授权仍在）就不必再引导
    val permissionAlreadyGranted = remember(context) { NotificationAccess.isGranted(context) }
    val showPermissionGuide = entranceStarted &&
        !permissionGuideShown &&
        !permissionGuideDismissed &&
        !permissionAlreadyGranted

    val dismissPermissionGuide: () -> Unit = {
        permissionGuideDismissed = true
        scope.launch { app.onboardingPreferences.markPermissionGuideShown() }
    }

    val saving by addBillViewModel.saving.collectAsStateWithLifecycle()

    // 认证页整屏显示：主界面在认证期间不渲染（状态由 ViewModel / rememberSaveable 保留），
    // 这样表单的滚动与软键盘行为和一个独立页面完全一致，不需要额外的层级与遮罩。
    val currentAuth = authScreen
    if (currentAuth != null) {
        // 返回键：注册 / 重置密码退回登录页，登录页返回主界面——绝不因为多了一层
        // 覆盖层就让返回键直接退出应用（每个 ViewModel 自己保留状态，回来时还在）
        BackHandler {
            authScreen = when (currentAuth) {
                AuthScreen.SIGN_UP, AuthScreen.FORGOT_PASSWORD -> AuthScreen.LOGIN
                AuthScreen.LOGIN, AuthScreen.CHANGE_PASSWORD -> null
            }
        }
        AuthOverlay(
            screen = currentAuth,
            sessionManager = sessionManager,
            loginViewModel = loginViewModel,
            signUpViewModel = signUpViewModel,
            forgotPasswordViewModel = forgotPasswordViewModel,
            initialEmail = (sessionState as? SessionState.LoggedIn)?.session?.email.orEmpty(),
            onClose = { authScreen = null },
            onNavigate = { authScreen = it },
        )
        return
    }

    val openNotificationSettings: () -> Unit = {
        // 系统设置页在部分精简系统上可能不存在，失败时给出明确提示而不是静默。
        // Android 11+ 会尽量直达本应用的授权详情页，用户不需要自己在设置里找「简记」
        val started = runCatching { NotificationAccess.openSettings(context) }
        if (started.isFailure) {
            scope.launch {
                snackbarHostState.showSnackbar("无法打开系统设置，请手动进入「设置 → 通知 → 通知使用权」")
            }
        }
    }

    /** 跳到「简记」自己的通知设置页（系统标准入口，用户不用自己在设置里找应用）。 */
    val openAppNotificationSettings: () -> Unit = {
        val started = runCatching {
            context.startActivity(NotificationPermission.settingsIntent(context))
        }
        if (started.isFailure) {
            scope.launch {
                snackbarHostState.showSnackbar("无法打开系统设置，请手动进入「设置 → 通知 → 简记」")
            }
        }
    }

    /** 切到某个页签（底部导航与首页「账单 ›」快捷入口共用）。 */
    val switchTab: (Tab) -> Unit = { target ->
        if (target.ordinal == currentTab) {
            // 重复点击当前页签：滚回顶部，不切换
            reselectTick++
        } else {
            slideDirection = if (target.ordinal > currentTab) 1 else -1
            currentTab = target.ordinal
        }
    }

    // 最外层：液态玻璃背景（底层色晕）+ 透明 Scaffold。
    // Scaffold 自身不铺底色（containerColor = Transparent），否则会把玻璃后面的色晕盖掉，
    // 上面所有玻璃体就失去「透出背景」的效果——这是液态玻璃观感成立的前提。
    Box(modifier = modifier.fillMaxSize()) {
        LiquidGlassBackground(modifier = Modifier.matchParentSize())

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            snackbarHost = { SnackbarHost(snackbarHostState) { data -> JianjiSnackbar(data) } },
            containerColor = Color.Transparent,
            bottomBar = {
                // 胶囊导航：悬浮在底部、左右留边、整体圆角（不是贴底通栏）。
                // 自绘而不是用 M3 NavigationBar——后者会强制铺满宽度并自带系统栏内边距，
                // 拿不到「悬浮胶囊」的形状。
                GlassNavPill(
                    currentTab = currentTab,
                    onSelect = { switchTab(it) },
                    modifier = Modifier.entranceRise(entranceStarted, index = 4),
                )
            },
            floatingActionButton = {
                // 「我的」页没有记账语境，FAB 隐藏（设计稿同款行为）
                if (currentTab != Tab.ME.ordinal) {
                    AddBillFab(
                        // 比底部导航再晚一拍（index 5），浮动的"记一笔"最后落下
                        modifier = Modifier.entranceRise(entranceStarted, index = 5),
                        onClick = { showAddSheet = true },
                    )
                }
            },
        ) { innerPadding ->
            Box(modifier = Modifier.padding(innerPadding)) {
                PageTransition(tab = Tab.entries[currentTab], direction = slideDirection) { tab ->
                    when (tab) {
                        Tab.HOME -> HomeScreen(
                            viewModel = homeViewModel,
                            onOpenBills = { switchTab(Tab.BILLS) },
                            onDeleteFailed = { message ->
                                // 删除失败必须说清楚（原因来自数据层）：这一行会滑回原位，数据还在
                                scope.launch { snackbarHostState.showSnackbar(message) }
                            },
                            scrollToTopTick = reselectTick,
                            entranceStarted = entranceStarted,
                        )

                        Tab.BILLS -> {
                            // 懒创建：BillsViewModel 的 init 会立刻 reload（4 条本地查询 +
                            // 一次镜像刷新网络请求），而用户可能整场都不打开这个页——
                            // 首次打开才付这份成本（VM 存于 Activity，切走不销毁重建）
                            val billsViewModel: BillsViewModel = viewModel()
                            BillsScreen(
                                viewModel = billsViewModel,
                                onDeleteFailed = { message ->
                                    // 删除失败必须说清楚（原因来自数据层）：这一行会滑回原位，数据还在
                                    scope.launch { snackbarHostState.showSnackbar(message) }
                                },
                                scrollToTopTick = reselectTick,
                            )
                        }

                        Tab.ME -> {
                            // 懒创建：MeViewModel 构造期会做多次系统 IPC（通知使用权 /
                            // 通知显示权限 / 电池优化白名单 / PackageManager），
                            // 同上——首次打开才付这份成本
                            val meViewModel: MeViewModel = viewModel()
                            val notificationPermissionGranted by
                                meViewModel.notificationPermissionGranted.collectAsStateWithLifecycle()

                            // 通知显示权限（POST_NOTIFICATIONS）：仅「我的」页引导，不在启动时自动弹窗。
                            // 拒绝只影响常驻通知可见性，绝不影响自动记账，提示必须如实说清这一点。
                            val notificationPermissionLauncher = rememberLauncherForActivityResult(
                                contract = ActivityResultContracts.RequestPermission(),
                            ) { granted ->
                                // 权限对话框不保证触发「我的」页的 ON_RESUME，结果端必须自己刷新一次
                                meViewModel.refreshNotificationPermission()
                                if (granted) {
                                    // 常驻通知如果是在权限没开时提交的，会被系统丢弃且不会自动补发；
                                    // 重新拉起一次保活服务，让同一条通知立即重新提交出来（幂等刷新）
                                    KeepAliveService.start(context)
                                }
                                scope.launch {
                                    val result = snackbarHostState.showSnackbar(
                                        message = if (granted) {
                                            "已允许显示常驻通知"
                                        } else {
                                            "通知权限未开启，常驻通知不会显示；自动记账不受影响"
                                        },
                                        actionLabel = if (granted) null else "去设置",
                                    )
                                    // 用户选择「不再询问」后系统不会再弹窗，去设置页是唯一出路
                                    if (result == SnackbarResult.ActionPerformed) {
                                        openAppNotificationSettings()
                                    }
                                }
                            }

                            val openNotificationPermission: () -> Unit = {
                                when (
                                    NotificationPermission.actionFor(
                                        runtimeRequired = NotificationPermission.isRuntimePermissionRequired,
                                        granted = notificationPermissionGranted,
                                    )
                                ) {
                                    NotificationPermissionAction.REQUEST_PERMISSION ->
                                        notificationPermissionLauncher.launch(POST_NOTIFICATIONS_PERMISSION)

                                    NotificationPermissionAction.OPEN_NOTIFICATION_SETTINGS ->
                                        openAppNotificationSettings()
                                }
                            }

                            MeScreen(
                                viewModel = meViewModel,
                                onOpenNotificationSettings = openNotificationSettings,
                                onNotificationPermissionClick = openNotificationPermission,
                                onOpenAuth = { authScreen = AuthScreen.LOGIN },
                                onChangePassword = { authScreen = AuthScreen.CHANGE_PASSWORD },
                                onImportFinished = { message ->
                                    scope.launch { snackbarHostState.showSnackbar(message) }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddSheet) {
        AddBillSheet(
            saving = saving,
            onDismiss = { showAddSheet = false },
            onSave = { input ->
                addBillViewModel.saveManualBill(input) { result ->
                    when (result) {
                        is ManualSaveResult.Success -> {
                            // 先关闭弹层，再给出轻量反馈；表单状态随弹层一起销毁，不会重复提交
                            showAddSheet = false
                            val kind = if (input.isIncome) "收入" else "支出"
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    "已记一笔 · $kind ¥" + MoneyFormat.formatMinor(input.amountCents),
                                )
                            }
                        }

                        is ManualSaveResult.InvalidAmount -> {
                            // 金额校验在面板内已有禁用态，这里兜底提示一次
                            scope.launch { snackbarHostState.showSnackbar("先填写一个有效金额") }
                        }

                        is ManualSaveResult.Failed -> {
                            scope.launch { snackbarHostState.showSnackbar("保存失败，请稍后重试") }
                        }
                    }
                }
            },
        )
    }

    budgetAlert?.let { alert ->
        BudgetAlertDialog(alert = alert, onDismiss = { budgetAlert = null })
    }

    if (showPermissionGuide) {
        PermissionGuideDialog(
            onOpenMe = {
                // 先收起弹窗并落盘，再切到「我的」页——用户回来时引导不会再出现
                dismissPermissionGuide()
                switchTab(Tab.ME)
            },
            onDismiss = dismissPermissionGuide,
        )
    }
}

/**
 * 页面切换过渡。
 *
 * 复刻原型 `.view.vin-r / .vin-l` 的方向滑入：新页面在 320ms 内淡入，
 * 同时从切换方向的一侧 30dp 处滑到位，缓动为 cubic-bezier(.25,.7,.3,1)；
 * 旧页面立即移除（原型里等价于 `display:none`），没有退场动画。
 *
 * @param direction +1 = 从右滑入（切到更右边的页签），-1 = 从左滑入。
 */
@Composable
private fun PageTransition(
    tab: Tab,
    direction: Int,
    content: @Composable (Tab) -> Unit,
) {
    // 以页签为 key：切换时重新创建动画值，使入场动画从头播放
    val progress = remember(tab) { Animatable(0f) }
    LaunchedEffect(tab) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = PAGE_SLIDE_DURATION_MILLIS,
                easing = PageSlideEasing,
            ),
        )
    }

    Box(
        modifier = Modifier.graphicsLayer {
            // 在 layer 内读取动画值：只更新绘制层，不触发重组与重新布局
            alpha = progress.value
            translationX = (1f - progress.value) * direction * PageSlideOffset.toPx()
        },
    ) {
        content(tab)
    }
}

/** 页面入场动画时长（毫秒），取自原型 `.view.vin-r` 的 `.32s` */
private const val PAGE_SLIDE_DURATION_MILLIS = 320

/** 原型 `vinR/vinL` 的缓动曲线 cubic-bezier(.25,.7,.3,1) */
private val PageSlideEasing = CubicBezierEasing(0.25f, 0.7f, 0.3f, 1f)

/** 原型 `vinR/vinL` 的起始位移 `translateX(±30px)` */
private val PageSlideOffset = 30.dp

/**
 * 认证覆盖层的内容分派。
 *
 * 三个页面共用一个 `authScreen` 状态：登录 → 注册 / 重置密码可以互跳，
 * 「我的 → 修改密码」复用重置密码页（改密即登录，预填当前邮箱）。
 * 从注册 / 重置页退回登录时，把刚填的邮箱带进登录表单（设计稿的"少输一次"）。
 */
@Composable
private fun AuthOverlay(
    screen: AuthScreen,
    sessionManager: com.jianji.app.data.SessionManager,
    loginViewModel: LoginViewModel,
    signUpViewModel: SignUpViewModel,
    forgotPasswordViewModel: ForgotPasswordViewModel,
    initialEmail: String,
    onClose: () -> Unit,
    onNavigate: (AuthScreen) -> Unit,
) {
    // 退回登录页时把刚填的邮箱带过去（设计稿："少输一次"）；
    // 登录框已有内容就不覆盖——用户可能已经在两处输入过不同邮箱
    val backToLogin: (String) -> Unit = { typedEmail ->
        if (loginViewModel.state.value.email.isBlank() && typedEmail.isNotBlank()) {
            loginViewModel.onEmailChange(typedEmail)
        }
        onNavigate(AuthScreen.LOGIN)
    }

    when (screen) {
        AuthScreen.LOGIN -> LoginScreen(
            viewModel = loginViewModel,
            sessionManager = sessionManager,
            onNavigateToSignUp = { onNavigate(AuthScreen.SIGN_UP) },
            onNavigateToForgot = { onNavigate(AuthScreen.FORGOT_PASSWORD) },
            onClose = onClose,
        )

        AuthScreen.SIGN_UP -> SignUpScreen(
            viewModel = signUpViewModel,
            sessionManager = sessionManager,
            onNavigateToLogin = { backToLogin(signUpViewModel.state.value.email) },
            onClose = onClose,
        )

        AuthScreen.FORGOT_PASSWORD -> ForgotPasswordScreen(
            viewModel = forgotPasswordViewModel,
            sessionManager = sessionManager,
            initialEmail = "",
            backDescription = "返回登录页",
            onClose = { backToLogin(forgotPasswordViewModel.state.value.email) },
            // 底部「想起密码了？返回登录」与返回键同一动作（设计稿两处入口都在）
            backToLogin = { backToLogin(forgotPasswordViewModel.state.value.email) },
        )

        AuthScreen.CHANGE_PASSWORD -> ForgotPasswordScreen(
            viewModel = forgotPasswordViewModel,
            sessionManager = sessionManager,
            initialEmail = initialEmail,
            backDescription = "返回",
            onClose = onClose,
            // 已登录态，"返回登录"没有意义
            backToLogin = null,
        )
    }
}

/** 胶囊导航的高度（不含外部留白）。 */
private val NavPillHeight = 64.dp

/** 胶囊导航内的左右内边距（指示器与胶囊边缘的间隙）。 */
private val NavPillInnerPadding = 6.dp

/** 胶囊导航距屏幕左右边缘的留白：越小越宽。 */
private val NavPillSideMargin = 28.dp

/** 胶囊导航距屏幕底部的留白（悬浮感）。 */
private val NavPillBottomMargin = 14.dp

/**
 * 液态玻璃胶囊导航（首页 / 账单 / 我的）。
 *
 * 形状：悬浮在底部的一条玻璃胶囊——左右留边、整圈圆角（不是贴底通栏），
 * 靠 [GlassLevel.THICK] 的投影浮在内容之上。
 *
 * 选中指示器是一块在三项之间**滑动**的主色玻璃片：
 * 位置由 [animateDpAsState] 驱动（每项等宽，位移 = 序号 × 项宽），
 * 切换页签时能看到它从旧项滑到新项。
 *
 * 为什么自绘而不用 M3 `NavigationBar`：后者会强制铺满宽度并自带系统栏内边距，
 * 拿不到「悬浮胶囊」的形状。
 *
 * @param currentTab 当前页签序号。
 * @param onSelect 选中某个页签（由调用方决定是否真的切换）。
 */
@Composable
private fun GlassNavPill(
    currentTab: Int,
    onSelect: (Tab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = glassTokens

    Box(
        modifier = modifier
            .fillMaxWidth()
            // 系统导航栏（手势条）之上再留一点距离；没有手势条时这段留白就是纯视觉悬浮
            .navigationBarsPadding()
            .padding(start = NavPillSideMargin, end = NavPillSideMargin, bottom = NavPillBottomMargin),
        contentAlignment = Alignment.Center,
    ) {
        // 指示器滑动：位移 = 序号 × 页签宽度。
        // 宽度取自 BoxWithConstraints 的 maxWidth —— 它是**应用 padding 之后**的
        // 内容区宽度（Modifier 链上 padding 在前，约束在 padding 后才传给子节点），
        // 与 Row(weight(1f)) 平分的结果完全一致，所以落点精确对齐。
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(NavPillHeight)
                .glassSurface(
                    shape = RoundedCornerShape(99.dp),
                    level = GlassLevel.THICK,
                )
                .padding(NavPillInnerPadding),
        ) {
            val itemWidth = maxWidth / Tab.entries.size.toFloat()
            val indicatorOffset by animateDpAsState(
                targetValue = itemWidth * currentTab.toFloat(),
                animationSpec = spring(dampingRatio = 0.8f, stiffness = 420f),
                label = "navIndicator",
            )

            // 选中指示器：主色玻璃片，在三项之间滑动（落点与页签同宽同源）
            Box(
                modifier = Modifier
                    .offset(x = indicatorOffset)
                    .width(itemWidth)
                    .fillMaxHeight()
                    .glassSurface(
                        shape = RoundedCornerShape(99.dp),
                        level = GlassLevel.THIN,
                        shadow = false,
                    )
                    .background(tokens.accent, RoundedCornerShape(99.dp)),
            )

            // 三个页签：等宽平分（指示器在下层，页签叠在上层）
            Row(modifier = Modifier.fillMaxSize()) {
                Tab.entries.forEach { tab ->
                    NavPillItem(
                        tab = tab,
                        selected = currentTab == tab.ordinal,
                        onClick = { onSelect(tab) },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        }
    }
}

/**
 * 胶囊导航里的单个页签：图标在上、文字在下。
 *
 * 图标与文字颜色随选中态过渡（[animateColorAsState]）：
 * 选中 = 主色底上的反白字，未选 = 次要文字色。
 */
@Composable
private fun NavPillItem(
    tab: Tab,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = glassTokens
    val contentColor by animateColorAsState(
        targetValue = if (selected) tokens.onAccent else tokens.inkMuted,
        animationSpec = tween(durationMillis = 200),
        label = "navItemContent",
    )
    Column(
        modifier = modifier
            .fillMaxHeight()
            // 读屏：选中态单独播报（Role.Tab 在 Compose 里不存在，用 Button 语义）
            .semantics { this.selected = selected }
            .clickable(
                role = Role.Button,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            painter = painterResource(tab.iconRes),
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(21.dp),
        )
        Text(
            text = tab.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = contentColor,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/**
 * POST_NOTIFICATIONS 权限名。
 *
 * 它是编译期字符串常量，会被内联进调用处，在 Android 13 以下的设备上引用没有任何
 * 运行时风险；lint 的 InlinedApi 检查看不到这一点，这里显式豁免。
 * 只有 [NotificationPermission.isRuntimePermissionRequired] 为 true（13+）时才会真正请求它。
 */
@SuppressLint("InlinedApi")
private const val POST_NOTIFICATIONS_PERMISSION = Manifest.permission.POST_NOTIFICATIONS

/**
 * 统一的浮层提示（替换 M3 默认的深色 Snackbar）。
 *
 * 浅色纸感卡片、语调轻声：白底 + 圆角 16 + 柔和阴影与描边；
 * 左侧主色圆点代替图标（提示语气中性，不制造"错误"的紧张感）；
 * 动作（如「去设置」）为主色文字按钮。深色模式下随主题自动翻转。
 */
@Composable
private fun JianjiSnackbar(data: SnackbarData, modifier: Modifier = Modifier) {
    // 玻璃浮层：厚玻璃（提示要绝对可读）+ 圆角 16
    Box(
        modifier = modifier
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .fillMaxWidth()
            .glassSurface(shape = RoundedCornerShape(16.dp), level = GlassLevel.THICK),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
            )
            Text(
                text = data.visuals.message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 10.dp),
            )
            data.visuals.actionLabel?.let { label ->
                TextButton(onClick = { data.performAction() }) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}