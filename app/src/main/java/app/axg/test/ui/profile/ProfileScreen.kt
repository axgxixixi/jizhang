package app.axg.test.ui.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import app.axg.test.data.budget.BudgetRules
import app.axg.test.notify.NotificationAccess
import app.axg.test.notify.PowerControl
import app.axg.test.ui.components.BannerBar
import app.axg.test.ui.components.PanelButton
import app.axg.test.ui.components.ToastBar
import app.axg.test.ui.components.findActivity
import app.axg.test.ui.theme.Accent
import app.axg.test.ui.theme.Expense
import app.axg.test.ui.theme.Ink
import app.axg.test.ui.theme.InkDim
import app.axg.test.ui.theme.PaperBg
import app.axg.test.ui.theme.PaperBorder
import app.axg.test.ui.theme.PaperSurface
import kotlinx.coroutines.delay

/** 箭头与版本号的浅灰（设计稿 #c4c2bc / #a9a7a1）。 */
private val ArrowColor = Color(0xFFC4C2BC)
private val ArrowDangerColor = Color(0xFFD9B3AE)
private val VersionColor = Color(0xFFA9A7A1)

/**
 * 「我的」页（样式按根目录 我的.html）。
 *
 * 结构：头像卡 → 三格统计 → 账本 / 权限 / 通用 三组菜单 → 版本号。
 *
 * 功能取舍（已与用户确认）：设计稿的菜单项全部保留；本 app 暂未实现的
 * （分类管理、数据导出、提醒）点击给「暂未开放」提示；
 * 「预算设置」打开设置弹窗（周期 + 金额 + 阈值，达标通过系统通知提醒）；
 * 数据导入打开底部弹层，导入能力后续再接；
 * 「权限」组是本 app 的真实功能（通知使用权、通知权限、耗电行为控制、
 * 立即上传），融进同样的菜单样式——它们决定支付通知能不能稳定收到。
 *
 * 登录态点账号卡，卡片下沿直接弹出账号面板（绑定手机号占位 /
 * 修改密码 / 退出登录）；未登录点卡片直接去登录。
 *
 * 未登录不是错误态：头像卡显示登录入口，记录照常存在本地，
 * 登录后本地攒下的记录会自动认领并同步。
 */
@Composable
fun ProfileScreen(
    viewModel: ProfileViewModel,
    onOpenAuth: () -> Unit,
    onOpenChangePassword: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    var nlsGranted by remember { mutableStateOf(NotificationAccess.isGranted(context)) }
    var notifEnabled by remember { mutableStateOf(NotificationAccess.areNotificationsEnabled(context)) }
    var powerRestricted by remember {
        mutableStateOf(!PowerControl.isIgnoringBatteryOptimizations(context))
    }
    var confirmLogout by remember { mutableStateOf(false) }
    // 耗电设置建议弹窗：点「耗电行为控制」先弹它，同意才去系统设置
    var powerTipOpen by remember { mutableStateOf(false) }
    var importSheetOpen by remember { mutableStateOf(false) }
    var budgetDialogOpen by remember { mutableStateOf(false) }
    // 账号面板（登录态点账号卡展开）
    var accountMenuOpen by remember { mutableStateOf(false) }

    // 会话退出/失效时收起账号面板：面板内容只对登录态有意义
    LaunchedEffect(state.loggedIn) {
        if (!state.loggedIn) accountMenuOpen = false
    }

    DisposableEffect(activity) {
        val host = activity as? LifecycleOwner ?: return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // 权限类状态都是系统态：每次回到前台重新查（从系统设置切回来即更新）
                nlsGranted = NotificationAccess.isGranted(context)
                notifEnabled = NotificationAccess.areNotificationsEnabled(context)
                powerRestricted = !PowerControl.isIgnoringBatteryOptimizations(context)
                viewModel.refreshOnResume()
            }
        }
        host.lifecycle.addObserver(observer)
        onDispose { host.lifecycle.removeObserver(observer) }
    }

    val toast = state.toast
    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2000)
            viewModel.consumeToast()
        }
    }

    val versionName = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"
        } catch (_: Exception) {
            "1.0"
        }
    }

    // 「耗电行为控制」跳转应用详情页：打不开时明确提示；一加用户再补一条
    // 落地提醒（应用详情页里进「电池」即可调整后台行为）
    val openPowerSettings = {
        val opened = runCatching {
            context.startActivity(PowerControl.settingsIntent(context))
        }.isSuccess
        if (!opened) {
            viewModel.showToast("未能打开系统设置，请手动前往设置调整")
        } else if (PowerControl.isOnePlusFamily) {
            viewModel.showToast("请把「记账」设为允许完全后台行为")
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PaperBg),
    ) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            Text(
                text = "我的",
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = Ink,
                letterSpacing = (-0.2).sp,
                modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 10.dp),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                if (state.banner != null) {
                    BannerBar(
                        text = state.banner!!,
                        onDismiss = viewModel::dismissBanner,
                        modifier = Modifier.padding(bottom = 14.dp),
                    )
                }

                ProfileCard(
                    state = state,
                    menuOpen = accountMenuOpen,
                    onClick = {
                        // 登录态：点卡片展开/收起账号面板；未登录：去登录
                        if (state.loggedIn) accountMenuOpen = !accountMenuOpen else onOpenAuth()
                    },
                    onDismissMenu = { accountMenuOpen = false },
                    onOpenChangePassword = {
                        // 先收面板再进全屏重置流程，避免回来时面板还挂着
                        accountMenuOpen = false
                        onOpenChangePassword()
                    },
                    onLogout = {
                        accountMenuOpen = false
                        confirmLogout = true
                    },
                    onUnavailable = { viewModel.showToast("暂未开放") },
                    modifier = Modifier.padding(bottom = 20.dp),
                )

                StatsCard(state, modifier = Modifier.padding(bottom = 24.dp))

                MenuGroup("账本") {
                    MenuRow("分类管理", topDivider = false) { viewModel.showToast("暂未开放") }
                    MenuRow(
                        title = "预算设置",
                        value = BudgetRules.summaryText(state.budgets.values),
                        valueColor = if (state.budgets.isEmpty()) InkDim else Accent,
                    ) { budgetDialogOpen = true }
                    MenuRow("数据导入", value = "未导入", titleBold = true) { importSheetOpen = true }
                    MenuRow("数据导出") { viewModel.showToast("暂未开放") }
                }

                MenuGroup("权限") {
                    MenuRow(
                        title = "通知使用权",
                        value = if (nlsGranted) "已开启" else "未开启",
                        valueColor = if (nlsGranted) InkDim else Expense,
                        topDivider = false,
                    ) {
                        runCatching { context.startActivity(NotificationAccess.settingsIntent(context)) }
                    }
                    MenuRow(
                        title = "通知权限",
                        value = if (notifEnabled) "已开启" else "未开启",
                        valueColor = if (notifEnabled) InkDim else Expense,
                    ) {
                        runCatching {
                            context.startActivity(NotificationAccess.notificationSettingsIntent(context))
                        }
                    }
                    MenuRow(
                        title = "耗电行为控制",
                        value = if (powerRestricted) "受限制" else "已放开",
                        valueColor = if (powerRestricted) Expense else InkDim,
                    ) {
                        if (powerRestricted) {
                            // 受限制：先弹建议窗说明设置路径，点「明白了」再跳
                            powerTipOpen = true
                        } else {
                            // 已放开：不用再引导，直接去应用详情页
                            openPowerSettings()
                        }
                    }
                    MenuRow(
                        title = "立即上传",
                        value = when {
                            state.uploading -> "上传中…"
                            state.pendingCount > 0 -> "${state.pendingCount} 条待上传"
                            else -> "已同步"
                        },
                    ) {
                        viewModel.uploadNow()
                    }
                }

                MenuGroup("通用") {
                    MenuRow("提醒", value = "未设置", topDivider = false) { viewModel.showToast("暂未开放") }
                    MenuRow("货币单位", value = "人民币 ¥") { viewModel.showToast("暂未开放") }
                    MenuRow("关于", value = "v$versionName") { viewModel.showToast("暂未开放") }
                }

                Text(
                    text = "记账 · v$versionName",
                    fontSize = 12.sp,
                    color = VersionColor,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                )
                Spacer(Modifier.height(24.dp))
            }
        }

        if (toast != null) {
            ToastBar(
                text = toast!!,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 24.dp),
            )
        }

        if (importSheetOpen) {
            ImportSheet(
                onDismiss = { importSheetOpen = false },
                onOptionClick = {
                    importSheetOpen = false
                    viewModel.showToast("暂未开放")
                },
            )
        }

        if (budgetDialogOpen) {
            BudgetDialog(
                initial = state.budgets,
                onDismiss = { budgetDialogOpen = false },
                onSave = { kind, amountCents, period, threshold ->
                    viewModel.saveBudget(kind, amountCents, period, threshold)
                },
                onRemove = { kind -> viewModel.removeBudget(kind) },
            )
        }

        if (confirmLogout) {
            ConfirmDialog(
                title = "退出登录？",
                message = "本机未同步的记录会保留，下次登录后继续上传。",
                confirmText = "退出",
                onCancel = { confirmLogout = false },
                onConfirm = {
                    confirmLogout = false
                    viewModel.logout()
                },
            )
        }

        if (powerTipOpen) {
            ConfirmDialog(
                title = "修改耗电设置",
                message = "建议修改应用耗电行为，获得更佳记账体验。\n耗电管理 → 完全允许后台行为。",
                confirmText = "明白了",
                cancelText = "稍后",
                confirmColor = Accent,
                onCancel = { powerTipOpen = false },
                onConfirm = {
                    powerTipOpen = false
                    openPowerSettings()
                },
            )
        }
    }
}

// ---------------- 头像卡 ----------------

/**
 * 账号卡：显示邮箱与记账天数。登录态点击直接弹出 [AccountPanel]，
 * 未登录点击直接去登录页。
 *
 * 面板用 [Popup] 锚定卡片（而不是 Dialog 居中）：紧贴卡片下沿弹出的
 * 空间关系让面板和账号卡在视觉上是一体的。
 */
@Composable
private fun ProfileCard(
    state: ProfileUiState,
    menuOpen: Boolean,
    onClick: () -> Unit,
    onDismissMenu: () -> Unit,
    onOpenChangePassword: () -> Unit,
    onLogout: () -> Unit,
    onUnavailable: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    // 面板要与卡片等宽，得先知道卡片实际画出来多宽
    var cardWidthPx by remember { mutableIntStateOf(0) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onGloballyPositioned { cardWidthPx = it.size.width },
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = PaperSurface,
            border = BorderStroke(1.dp, PaperBorder),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                    .padding(20.dp),
            ) {
                Text(
                    // 显示完整邮箱（过长时允许折成两行，保证信息完整可读）
                    text = if (state.loggedIn) state.email else "未登录",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = when {
                        !state.loggedIn -> "点这里登录，数据将同步到云端"
                        // 与下方「记账天数」共用同一参数（有记录的自然日数）；
                        // 旧实现按"第一条记录到今天"的日历跨度另算，同一天会出现两个数字
                        state.activeDays > 0 -> "认真记账的第 ${state.activeDays} 天"
                        else -> "从今天开始记账"
                    },
                    fontSize = 13.sp,
                    color = InkDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // 登录态才可能出现面板；cardWidthPx 是首帧布局的产物，正常点击时必然已就绪
        if (menuOpen && state.loggedIn && cardWidthPx > 0) {
            AccountPanel(
                widthPx = cardWidthPx,
                onDismiss = onDismissMenu,
                onOpenChangePassword = onOpenChangePassword,
                onLogout = onLogout,
                onUnavailable = onUnavailable,
            )
        }
    }
}

/**
 * 账号面板：直接显示在账号卡下沿的浮层（无动画，点开的当下就出现在最上层）。
 *
 * 从上到下：绑定手机号（占位，暂未开放）→ 修改密码 → 退出登录。
 * 危险操作沿用红字行样式，点击后先收面板、再弹确认框——两层弹窗不叠在一起。
 */
@Composable
private fun AccountPanel(
    widthPx: Int,
    onDismiss: () -> Unit,
    onOpenChangePassword: () -> Unit,
    onLogout: () -> Unit,
    onUnavailable: () -> Unit,
) {
    val density = LocalDensity.current
    val widthDp = with(density) { widthPx.toDp() }
    val gapPx = with(density) { 8.dp.roundToPx() }

    // 锚在卡片左沿、下沿再加 8dp：横向对齐、纵向贴着卡片往下长
    val positionProvider = remember(gapPx) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset = IntOffset(anchorBounds.left, anchorBounds.bottom + gapPx)
        }
    }

    // focusable：点外部与系统返回键都能关闭面板
    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Surface(
            modifier = Modifier.width(widthDp),
            shape = RoundedCornerShape(12.dp),
            color = PaperSurface,
            border = BorderStroke(1.dp, PaperBorder),
            shadowElevation = 6.dp,
        ) {
            Column {
                MenuRow("绑定手机号", value = "未绑定", topDivider = false, onClick = onUnavailable)
                MenuRow("修改密码", onClick = onOpenChangePassword)
                MenuRow("退出登录", danger = true, onClick = onLogout)
            }
        }
    }
}

// ---------------- 三格统计 ----------------

@Composable
private fun StatsCard(state: ProfileUiState, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = PaperBorder,
        border = BorderStroke(1.dp, PaperBorder),
    ) {
        Row(
            modifier = Modifier.height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            StatCell("记账天数", state.activeDays, Modifier.weight(1f))
            StatCell("总记录", state.totalCount, Modifier.weight(1f))
            StatCell("本月笔数", state.monthCount, Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatCell(label: String, value: Int, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(PaperSurface)
            .padding(horizontal = 12.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = formatCount(value),
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
        )
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = 12.sp, color = InkDim)
    }
}

/** 整数千分位："1,024"。 */
private fun formatCount(n: Int): String {
    val s = n.toString()
    val sb = StringBuilder(s.length + s.length / 3)
    for ((i, c) in s.withIndex()) {
        if (i > 0 && (s.length - i) % 3 == 0) sb.append(',')
        sb.append(c)
    }
    return sb.toString()
}

// ---------------- 菜单 ----------------

@Composable
private fun MenuGroup(
    title: String?,
    modifier: Modifier = Modifier.padding(bottom = 24.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier) {
        if (title != null) {
            Text(
                text = title,
                fontSize = 12.sp,
                color = InkDim,
                letterSpacing = 0.7.sp,
                modifier = Modifier.padding(start = 2.dp, bottom = 8.dp),
            )
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = PaperSurface,
            border = BorderStroke(1.dp, PaperBorder),
        ) {
            Column(content = content)
        }
    }
}

/**
 * 菜单行：左标题、可选右值、右箭头（设计稿 .item）。
 * [topDivider] 控制行顶部 1px 分隔（每组第一行传 false）。
 */
@Composable
private fun MenuRow(
    title: String,
    value: String? = null,
    danger: Boolean = false,
    titleBold: Boolean = false,
    valueColor: Color = InkDim,
    topDivider: Boolean = true,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Column {
        if (topDivider) {
            HorizontalDivider(thickness = 1.dp, color = PaperBorder)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = if (titleBold) FontWeight.Medium else FontWeight.Normal,
                color = if (danger) Expense else Ink,
            )
            Spacer(Modifier.weight(1f))
            if (value != null) {
                Text(
                    text = value,
                    fontSize = 13.sp,
                    color = valueColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
            Text(
                text = "›",
                fontSize = 16.sp,
                color = if (danger) ArrowDangerColor else ArrowColor,
            )
        }
    }
}

// ---------------- 弹层 ----------------

/**
 * 「数据导入」底部弹层（设计稿 .overlay + .sheet）。
 *
 * 用 Dialog 而不是页面内浮层：自带返回键关闭与遮罩，dim 调成设计稿的 0.28。
 */
@Composable
private fun ImportSheet(onDismiss: () -> Unit, onOptionClick: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val view = LocalView.current
        LaunchedEffect(Unit) {
            (view.parent as? DialogWindowProvider)?.window?.setDimAmount(0.28f)
        }

        val scrimInteraction = remember { MutableInteractionSource() }
        val sheetInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(interactionSource = scrimInteraction, indication = null, onClick = onDismiss),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    // 拦截点击，避免点到弹层本体时被 scrim 关掉
                    .clickable(interactionSource = sheetInteraction, indication = null) {}
                    .navigationBarsPadding(),
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                color = PaperSurface,
            ) {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 28.dp)) {
                    Text("导入数据", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                    Spacer(Modifier.height(4.dp))
                    Text("支持 CSV / 其他记账 App 导出文件", fontSize = 12.sp, color = InkDim)
                    Spacer(Modifier.height(16.dp))

                    SheetOption("从文件导入", "选择 CSV、Excel 文件", onOptionClick)
                    Spacer(Modifier.height(10.dp))
                    SheetOption("从其他记账 App 导入", "支持随手记、鲨鱼记账等", onOptionClick)

                    Spacer(Modifier.height(14.dp))
                    Surface(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(10.dp),
                        color = PaperSurface,
                        border = BorderStroke(1.dp, PaperBorder),
                        contentColor = InkDim,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("取消", fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetOption(title: String, subtitle: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = PaperSurface,
        border = BorderStroke(1.dp, PaperBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 14.sp, color = Ink)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, fontSize = 12.sp, color = InkDim)
            }
            Text("›", fontSize = 16.sp, color = ArrowColor)
        }
    }
}

/** 二次确认弹窗（退出登录 / 耗电设置建议共用）。 */
@Composable
private fun ConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    cancelText: String = "取消",
    confirmColor: Color = Expense,
) {
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.width(320.dp),
            shape = RoundedCornerShape(10.dp),
            color = PaperSurface,
            border = BorderStroke(1.dp, PaperBorder),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(title, fontSize = 16.sp, color = Ink)
                Spacer(Modifier.height(8.dp))
                Text(message, fontSize = 14.sp, lineHeight = 20.sp, color = InkDim)
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth()) {
                    PanelButton(text = cancelText, primary = false, enabled = true, onClick = onCancel)
                    Spacer(Modifier.weight(1f))
                    PanelButton(
                        text = confirmText,
                        primary = true,
                        enabled = true,
                        primaryColor = confirmColor,
                        onClick = onConfirm,
                    )
                }
            }
        }
    }
}