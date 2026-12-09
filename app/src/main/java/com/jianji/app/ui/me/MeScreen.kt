package com.jianji.app.ui.me

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jianji.app.R
import com.jianji.app.data.AvatarSnapshot
import com.jianji.app.data.SessionState
import com.jianji.app.data.budget.BudgetKind
import com.jianji.app.data.budget.BudgetPeriod
import com.jianji.app.data.budget.BudgetRules
import com.jianji.app.data.import.BillImportSource
import com.jianji.app.notification.NotificationPermission
import com.jianji.app.notification.PowerControl
import com.jianji.app.settings.ThemeMode
import com.jianji.app.ui.components.BillImportDialog
import com.jianji.app.ui.components.JianjiDialog
import com.jianji.app.ui.components.JianjiDialogPrimaryButton
import com.jianji.app.ui.components.pressScale
import com.jianji.app.ui.theme.AccentGreen
import com.jianji.app.ui.theme.DarkFaint
import com.jianji.app.ui.theme.DarkFieldBorder
import com.jianji.app.ui.theme.DarkFieldErrorInk
import com.jianji.app.ui.theme.DarkFieldSurface
import com.jianji.app.ui.theme.Faint
import com.jianji.app.ui.theme.FieldBorder
import com.jianji.app.ui.theme.FieldErrorInk
import com.jianji.app.ui.theme.FieldSurface
import com.jianji.app.ui.theme.GlassLevel
import com.jianji.app.ui.theme.LocalDarkTheme
import com.jianji.app.ui.theme.WarningOrange
import com.jianji.app.ui.theme.glassSurface
import com.jianji.app.util.MoneyFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 「我的」页。
 *
 * 说明：
 * - 预算进度全部来自真实账单数据与用户设置的预算；
 * - 通知权限状态来自系统真实状态；
 * - 深色模式是真的可以切换并记住的偏好，不是展示用开关；
 * - 导出数据尚未实现，入口只如实说明进度，不假装已导出；
 * - 版本号取自 PackageManager；
 * - 页面内**没有**「支付账户管理」入口（按产品要求已移除），也没有会员/充值等未实现功能。
 */
@Composable
fun MeScreen(
    viewModel: MeViewModel,
    onOpenNotificationSettings: () -> Unit,
    onNotificationPermissionClick: () -> Unit,
    onOpenAuth: () -> Unit,
    onChangePassword: () -> Unit,
    onImportFinished: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val budgetMinor by viewModel.monthlyBudgetMinor.collectAsStateWithLifecycle()
    val budgetAlertThreshold by viewModel.budgetAlertThreshold.collectAsStateWithLifecycle()
    val budgetAlertEnabled by viewModel.budgetAlertEnabled.collectAsStateWithLifecycle()
    val expenseMinor by viewModel.monthExpenseMinor.collectAsStateWithLifecycle()
    val accessGranted by viewModel.notificationAccessGranted.collectAsStateWithLifecycle()
    val listenerConnected by viewModel.listenerConnected.collectAsStateWithLifecycle()
    val listenerLastConnectedAt by viewModel.listenerLastConnectedAt.collectAsStateWithLifecycle()
    val notificationPermissionGranted by viewModel.notificationPermissionGranted.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val sessionState by viewModel.sessionState.collectAsStateWithLifecycle()
    val accountEmail by viewModel.accountEmail.collectAsStateWithLifecycle()
    val avatar by viewModel.avatar.collectAsStateWithLifecycle()
    val pendingSyncCount by viewModel.pendingSyncCount.collectAsStateWithLifecycle()
    val syncEnabled by viewModel.syncEnabled.collectAsStateWithLifecycle()
    val batteryIgnored by viewModel.batteryOptimizationsIgnored.collectAsStateWithLifecycle()

    val loggedIn = sessionState is SessionState.LoggedIn

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshNotificationAccess()
                viewModel.refreshNotificationPermission()
                viewModel.refreshListenerHealth()
                viewModel.refreshBatteryState()
                // 补一次服务端刷新（60s 节流），预算卡与同步进度用得到最新数据
                viewModel.refreshOnResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showBudgetDialog by rememberSaveable { mutableStateOf(false) }
    var showPrivacyDialog by rememberSaveable { mutableStateOf(false) }
    var showAboutDialog by rememberSaveable { mutableStateOf(false) }
    var showExportDialog by rememberSaveable { mutableStateOf(false) }
    var showAccountDialog by rememberSaveable { mutableStateOf(false) }
    var showImportDialog by rememberSaveable { mutableStateOf(false) }
    // 记录用户刚才选的是哪种账单：文件选择器是异步回调，回来时要靠它决定用哪个解析器
    var importSource by rememberSaveable { mutableStateOf<BillImportSource?>(null) }
    var importing by remember { mutableStateOf(false) }
    var batteryOpenFailed by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    // 相册选图走系统 Photo Picker：不需要存储权限，Android 13+ 是原生选择器，
    // 低版本由系统文件选择器 / Play 服务兼容实现
    val avatarPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.updateAvatar(uri) { ok ->
                if (!ok) {
                    Toast.makeText(context, "头像保存失败，请换一张图片重试", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // 账单导入走 SAF（OpenDocument）：不需要存储权限，各厂商文件管理器都能选。
    // 选完文件后按之前记录的来源决定解析器；导入结果通过根界面的 Snackbar 反馈。
    val currentOnImportFinished by rememberUpdatedState(onImportFinished)
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val source = importSource
        if (uri != null && source != null) {
            importing = true
            viewModel.importBills(source, uri) { message ->
                importing = false
                showImportDialog = false
                currentOnImportFinished(message)
            }
        } else {
            // 用户取消了文件选择：保持弹窗打开，方便重新选
            importing = false
        }
        importSource = null
    }

    // 同步开关：关闭直接落存储（暂停网络同步）；打开时未登录先引导登录
    // （登录后开关自动生效——不必先落一个"想开"的标记）
    val onSyncToggle: (Boolean) -> Unit = { want ->        when {
            !want -> viewModel.setSyncEnabled(false)
            !loggedIn -> onOpenAuth()
            else -> viewModel.setSyncEnabled(true)
        }
    }

    // 深色模式开关：取值 = 当前实际是否深色（跟随系统时看系统）；
    // 拨动即固定为浅色 / 深色——写入失败时开关随偏好数据流自动回弹，不假装成功
    val darkEnabled = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val onThemeToggle: (Boolean) -> Unit = { want ->
        viewModel.setThemeMode(if (want) ThemeMode.DARK else ThemeMode.LIGHT) { }
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 32.dp),
    ) {
        item(key = "hero") {
            ProfileHero(
                loggedIn = loggedIn,
                accountEmail = accountEmail,
                avatar = avatar,
                onAccountClick = { showAccountDialog = true },
                onOpenAuth = onOpenAuth,
            )
        }

        item(key = "budget") {
            BudgetCard(
                expenseMinor = expenseMinor,
                budgetMinor = budgetMinor,
                onClick = { showBudgetDialog = true },
            )
        }

        item(key = "sync-title") {
            SectionTitle("账号与同步")
        }
        item(key = "sync") {
            MenuCard {
                MenuRow(
                    iconRes = R.drawable.ic_cloud_sync,
                    label = "同步到云端",
                    // 拨动开关控制网络同步；这里如实展示当前状态与进度
                    detail = null,
                    subDetail = syncDetailText(
                        loggedIn = loggedIn,
                        enabled = syncEnabled,
                        pending = pendingSyncCount,
                    ),
                    onClick = { onSyncToggle(!syncEnabled) },
                    trailing = {
                        Switch(
                            checked = syncEnabled,
                            onCheckedChange = onSyncToggle,
                        )
                    },
                )
            }
        }

        item(key = "prefs-title") {
            SectionTitle("记账偏好")
        }
        item(key = "prefs") {
            MenuCard {
                MenuRow(
                    iconRes = R.drawable.ic_report,
                    label = "每月预算",
                    detail = budgetMinor?.let { MoneyFormat.formatMinorWithSymbol(it) } ?: "未设置",
                    onClick = { showBudgetDialog = true },
                )
            }
        }

        item(key = "data-title") {
            SectionTitle("应用与数据")
        }
        item(key = "data") {
            MenuCard {
                MenuRow(
                    iconRes = R.drawable.ic_notification,
                    label = "通知读取权限",
                    // 授权与服务连接是两个真实状态，分开如实展示：
                    // 授权后服务可能尚未被系统拉起，此时显示「未运行」而不是笼统的「已开启」；
                    // 「上次连接」来自服务的连接快照（SharedPreferences），排查漏记时能
                    // 区分"服务没跑"和"解析漏记"。
                    // 主状态保持单行（异常时橙色醒目），「上次连接」拆到次行小字
                    detail = when {
                        !accessGranted -> "未开启"
                        listenerConnected -> "已开启 · 运行中"
                        else -> "已开启 · 未运行"
                    },
                    detailColor = if (!accessGranted || !listenerConnected) WarningOrange else null,
                    subDetail = if (accessGranted && !listenerConnected && listenerLastConnectedAt > 0) {
                        "上次连接 ${formatAgo(listenerLastConnectedAt)}"
                    } else {
                        null
                    },
                    onClick = onOpenNotificationSettings,
                )
                MenuRow(
                    iconRes = R.drawable.ic_battery,
                    label = "后台运行限制",
                    // 只给"已放开 / 受限制"的参考，不写"已优化/未优化"的绝对判断：
                    // 标准电池优化白名单与厂商自己的耗电管控并不完全一致
                    detail = if (batteryIgnored) "已放开" else "受限制",
                    onClick = { openBatterySettings(context) { batteryOpenFailed = true } },
                )
                if (NotificationPermission.isRuntimePermissionRequired) {
                    // Android 13 以下没有可请求的通知权限，不显示这一行，避免无意义入口
                    MenuRow(
                        iconRes = R.drawable.ic_notification,
                        label = "通知权限",
                        detail = if (notificationPermissionGranted) "已开启" else "未开启",
                        onClick = onNotificationPermissionClick,
                    )
                }
                MenuRow(
                    iconRes = R.drawable.ic_privacy,
                    label = "隐私与数据安全",
                    detail = null,
                    onClick = { showPrivacyDialog = true },
                )
                MenuRow(
                    iconRes = R.drawable.ic_export,
                    label = "导入账单",
                    detail = "微信 / 支付宝",
                    onClick = { showImportDialog = true },
                )
                MenuRow(
                    iconRes = R.drawable.ic_export,
                    label = "导出数据",
                    detail = "后续版本",
                    onClick = { showExportDialog = true },
                )
                MenuRow(
                    iconRes = R.drawable.ic_darkmode,
                    label = "深色模式",
                    detail = null,
                    onClick = { onThemeToggle(!darkEnabled) },
                    trailing = {
                        Switch(
                            checked = darkEnabled,
                            onCheckedChange = onThemeToggle,
                        )
                    },
                )
                MenuRow(
                    iconRes = R.drawable.ic_about,
                    label = "关于简记",
                    detail = "v${viewModel.versionName}",
                    onClick = { showAboutDialog = true },
                )
            }
        }

        item(key = "privacy-note") {
            PrivacyNote()
        }
    }

    if (showBudgetDialog) {
        BudgetDialog(
            currentBudgetMinor = budgetMinor,
            currentThreshold = budgetAlertThreshold,
            currentAlertEnabled = budgetAlertEnabled,
            monthExpenseMinor = expenseMinor,
            onDismiss = { showBudgetDialog = false },
            onSave = { input, threshold, alertEnabled, onResult ->
                viewModel.saveMonthlyBudget(input, threshold, alertEnabled, onResult)
            },
        )
    }
    if (showPrivacyDialog) {
        PrivacyDialog(onDismiss = { showPrivacyDialog = false })
    }
    if (showAboutDialog) {
        AboutDialog(versionName = viewModel.versionName, onDismiss = { showAboutDialog = false })
    }
    if (showExportDialog) {
        ExportDialog(onDismiss = { showExportDialog = false })
    }
    if (showImportDialog) {
        BillImportDialog(
            importing = importing,
            onSelect = { source ->
                importSource = source
                importLauncher.launch(source.mimeTypes)
            },
            onDismiss = { showImportDialog = false },
        )
    }
    // 账号面板只在已登录时打开——未登录点账号入口直接进登录页
    if (showAccountDialog && loggedIn) {
        AccountDialog(
            email = accountEmail,
            avatar = avatar,
            onPickAvatar = {
                avatarPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
            onResetAvatar = { viewModel.resetAvatar() },
            onChangePassword = {
                showAccountDialog = false
                onChangePassword()
            },
            onLogout = {
                viewModel.logout { }
                showAccountDialog = false
            },
            onDismiss = { showAccountDialog = false },
        )
    }
    if (batteryOpenFailed) {
        JianjiDialog(
            title = "无法打开系统设置",
            onDismiss = { batteryOpenFailed = false },
        ) {
            Text(
                text = "请手动进入「设置 → 应用 → 简记 → 电池」，把后台行为设为不受限制。",
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 10.dp),
            )
            JianjiDialogPrimaryButton(
                text = "知道了",
                onClick = { batteryOpenFailed = false },
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}

/**
 * 头像：有自定义图片时显示图片，否则显示默认的嫩芽头像。
 *
 * 解码放在 IO 线程；[AvatarSnapshot.version] 作为 key，换头像后重新读取
 * （同一路径的文件被覆盖时，仅凭 File 对象无法让 Compose 感知变化）。
 */
@Composable
private fun AvatarImage(
    avatar: AvatarSnapshot,
    size: Dp,
    corner: Dp,
    modifier: Modifier = Modifier,
) {
    // 账号切换时立即清空，避免把上一个账号的头像显示给下一个账号；
    // 同一账号换头像时保留旧图，等新图解码完成再替换，不会闪回默认头像
    var bitmap by remember(avatar.userId) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(avatar.userId, avatar.version, avatar.file) {
        bitmap = withContext(Dispatchers.IO) {
            avatar.file?.let { file ->
                runCatching { BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }
                    .getOrNull()
            }
        }
    }

    Box(
        modifier = modifier
            .size(size)
            // 玻璃边缘光：头像像一块玻璃片嵌在页面上
            .glassSurface(shape = RoundedCornerShape(corner), level = GlassLevel.THIN, shadow = false)
            .clip(RoundedCornerShape(corner)),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = "头像",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Image(
                painter = painterResource(R.drawable.ic_default_avatar),
                contentDescription = "默认头像",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun ProfileHero(
    loggedIn: Boolean,
    accountEmail: String,
    avatar: AvatarSnapshot,
    onAccountClick: () -> Unit,
    onOpenAuth: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AvatarImage(
            avatar = avatar,
            size = 60.dp,
            corner = 22.dp,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    // 完整邮箱属于隐私，列表页只显示脱敏形式（3063•••@qq.com）
                    text = if (loggedIn) maskEmail(accountEmail) else "简记每一笔",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (loggedIn) {
                    Text(
                        text = "已登录",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = AccentGreen,
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .glassSurface(
                                shape = RoundedCornerShape(99.dp),
                                level = GlassLevel.THIN,
                                shadow = false,
                            )
                            .padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
            }
            Text(
                // 「已登录」由名字旁的 tag 表达，副标题不再重复，只说行为
                text = if (loggedIn) {
                    "账单会自动同步到你的账号"
                } else {
                    "登录把账单同步到云端"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        // 登录 / 注册按钮固定在整个账号栏的最右侧，与头像、文字块垂直居中对齐
        Spacer(Modifier.width(12.dp))
        OutlinedButton(
            onClick = if (loggedIn) onAccountClick else onOpenAuth,
            shape = RoundedCornerShape(999.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Text(
                text = if (loggedIn) "账号" else "登录 / 注册",
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

/**
 * 本月预算进度卡片。
 *
 * 预算由用户自己填；没设置过时只展示本月真实支出，不编造进度、剩余或超出金额。
 * 有预算时进度 = 本月支出合计 / 月预算，百分比用整数运算，避免浮点误差。
 */
@Composable
private fun BudgetCard(
    expenseMinor: Long,
    budgetMinor: Long?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 0 等同于没设置：一个 0 元的预算没有意义，不该拿它算出「已超出」
    val budget = budgetMinor?.takeIf { it > 0L }
    // 进度算法与首页 hero 卡的进度行共用（BudgetRules.progress），两处不会分叉
    val budgetProgress = BudgetRules.progress(expenseMinor, budgetMinor)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .glassSurface(shape = RoundedCornerShape(22.dp), level = GlassLevel.REGULAR)
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Column(modifier = Modifier.padding(17.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (budget != null) "本月预算使用" else "本月支出",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (budget != null) "点击修改预算与提醒" else "点击设置预算",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Text(
                text = MoneyFormat.formatMinorWithSymbol(expenseMinor),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 8.dp, bottom = 12.dp),
            )

            LinearProgressIndicator(
                progress = { budgetProgress.ratio },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
                color = if (budgetProgress.exceeded) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                },
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 9.dp),
            ) {
                Text(
                    text = if (budget != null) "已使用预算的 ${budgetProgress.percent}%" else "还没有设置每月预算",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (budget != null) {
                    Text(
                        text = if (budgetProgress.exceeded) {
                            "已超出 " + MoneyFormat.formatMinorWithSymbol(-budgetProgress.remainingCents)
                        } else {
                            "剩余 " + MoneyFormat.formatMinorWithSymbol(budgetProgress.remainingCents)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        color = if (budgetProgress.exceeded) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = modifier.padding(top = 22.dp, bottom = 10.dp),
    )
}

@Composable
private fun MenuCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .glassSurface(shape = RoundedCornerShape(19.dp), level = GlassLevel.REGULAR),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)) {
            content()
        }
    }
}

@Composable
private fun MenuRow(
    @DrawableRes iconRes: Int,
    label: String,
    detail: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** detail 的颜色；null = 次要文字色（异常状态传 [WarningOrange] 等醒目的色）。 */
    detailColor: Color? = null,
    /** detail 下方的次行小字（如「上次连接 3 小时前」）——状态文案保持单行截断，多余信息往下放。 */
    subDetail: String? = null,
    /** 右侧自定义槽位（如开关）；不传时显示右箭头。 */
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .glassSurface(
                    shape = RoundedCornerShape(11.dp),
                    level = GlassLevel.THIN,
                    shadow = false,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                // 图标只作装饰，语义由这一行的文字承担
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
        )
        if (detail != null || subDetail != null) {
            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier.widthIn(max = 170.dp),
            ) {
                if (detail != null) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = detailColor ?: MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (subDetail != null) {
                    Text(
                        text = subDetail,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            trailing()
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(start = 6.dp)
                    .size(16.dp),
            )
        }
    }
}

/** 跳应用详情页（用户在那里自行调整电池 / 后台限制）；打不开时回调失败，由界面如实提示。 */
private fun openBatterySettings(context: android.content.Context, onFailure: () -> Unit) {
    val started = runCatching { context.startActivity(PowerControl.settingsIntent(context)) }
    if (started.isFailure) onFailure()
}

@Composable
private fun PrivacyNote(modifier: Modifier = Modifier) {
    Text(
        text = "简记只在获得授权后读取微信 / 支付宝的支付通知用于生成账目；" +
            "未登录时账单只保存在本机，登录后会同步到你的账号（含识别时用到的通知原文）。" +
            "你可以随时在系统设置中关闭通知访问权限。",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(top = 18.dp, start = 3.dp, end = 3.dp),
    )
}

/**
 * 预算设置对话框（重绘稿）。
 *
 * 大金额输入 + 进度预览（以**输入中的金额**实时计算，所见即所得）+
 * 达标提醒（开关 + 阈值 + 提醒线预览）；金额未填或非法时保存置灰。
 *
 * 关闭提醒开关 = 保存时删除这项预算设置（存储层没有独立的开关位）。
 */
@Composable
private fun BudgetDialog(
    currentBudgetMinor: Long?,
    currentThreshold: Int,
    currentAlertEnabled: Boolean,
    monthExpenseMinor: Long,
    onDismiss: () -> Unit,
    onSave: (String, Int, Boolean, (BudgetSaveResult) -> Unit) -> Unit,
) {
    var input by rememberSaveable {
        mutableStateOf(currentBudgetMinor?.let { MoneyFormat.formatMinor(it).replace(",", "") } ?: "")
    }
    var threshold by rememberSaveable { mutableIntStateOf(currentThreshold) }
    var alertEnabled by rememberSaveable { mutableStateOf(currentAlertEnabled) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    val parsedCents = MoneyFormat.parseUserInputToMinor(input)
    // 进度预览：以输入中的金额实时计算（复用首页 /「我的」页同一份进度算法）
    val preview = parsedCents?.let { BudgetRules.progress(monthExpenseMinor, it) }

    JianjiDialog(
        title = "每月预算",
        onDismiss = { if (!saving) onDismiss() },
        dismissOnClickOutside = !saving,
    ) {
        Text(
            text = "月预算金额",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
        )
        BudgetAmountField(
            value = input,
            onValueChange = {
                input = it
                error = null
            },
            enabled = !saving,
            isError = error != null,
        )

        if (preview != null && preview.configured) {
            BudgetProgressBlock(preview = preview, expenseMinor = monthExpenseMinor)
        } else {
            Text(
                text = "预算只用于展示进度和达标提醒，不会限制你记账。",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        // 达标提醒：开关 + 阈值 + 提醒线预览
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "达标提醒",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = alertEnabled,
                onCheckedChange = { alertEnabled = it },
                enabled = !saving && parsedCents != null,
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BudgetRules.THRESHOLDS.forEach { option ->
                ThresholdChip(
                    label = "$option%",
                    selected = threshold == option,
                    enabled = !saving && alertEnabled && parsedCents != null,
                    onClick = { threshold = option },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (alertEnabled && parsedCents != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .glassSurface(
                        shape = RoundedCornerShape(12.dp),
                        level = GlassLevel.THIN,
                        shadow = false,
                    )
                    .background(
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                        RoundedCornerShape(12.dp),
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .size(6.dp)
                        .background(
                            MaterialTheme.colorScheme.onSecondaryContainer,
                            CircleShape,
                        ),
                )
                Text(
                    text = BudgetRules.previewText(
                        kind = BudgetKind.EXPENSE,
                        period = BudgetPeriod.MONTHLY,
                        amountCents = parsedCents,
                        threshold = threshold,
                    ),
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }

        error?.let {
            Text(
                text = it,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        JianjiDialogPrimaryButton(
            text = if (saving) "保存中…" else "保存",
            enabled = !saving && parsedCents != null,
            modifier = Modifier.padding(top = 10.dp),
            onClick = {
                saving = true
                onSave(input, threshold, alertEnabled) { result ->
                    saving = false
                    when (result) {
                        is BudgetSaveResult.Success -> onDismiss()
                        is BudgetSaveResult.InvalidAmount ->
                            error = "请输入 0 到 1000000 之间、最多两位小数的金额"
                        is BudgetSaveResult.Failed ->
                            error = "保存失败，请稍后重试"
                    }
                }
            },
        )
    }
}

/**
 * 预算金额输入框（重绘稿）：暖白底 + 描边（聚焦主色、错误砖橙），
 * ¥ 前缀 + 大号数字 + 「每月」后缀胶囊。
 */
@Composable
private fun BudgetAmountField(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    isError: Boolean,
    modifier: Modifier = Modifier,
) {
    val dark = LocalDarkTheme.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val borderColor = when {
        isError -> if (dark) DarkFieldErrorInk else FieldErrorInk
        focused -> MaterialTheme.colorScheme.primary
        else -> if (dark) DarkFieldBorder else FieldBorder
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .glassSurface(shape = RoundedCornerShape(16.dp), level = GlassLevel.THIN, shadow = false)
            .border(1.5.dp, borderColor, RoundedCornerShape(16.dp))
            .padding(start = 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "¥",
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = TextStyle(
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Done,
            ),
            interactionSource = interaction,
            modifier = Modifier
                .weight(1f)
                .padding(start = 8.dp),
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            text = "4000",
                            fontSize = 24.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (dark) DarkFaint else Faint,
                        )
                    }
                    innerTextField()
                }
            },
        )
        Text(
            text = "每月",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(99.dp))
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/** 预算进度预览块（重绘稿）：本月支出 / 预算 + 百分比 + 进度条（超支转红）。 */
@Composable
private fun BudgetProgressBlock(
    preview: BudgetRules.BudgetProgress,
    expenseMinor: Long,
) {
    val accent = if (preview.exceeded) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .glassSurface(shape = RoundedCornerShape(16.dp), level = GlassLevel.THIN, shadow = false)
            .padding(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "本月支出 ${BudgetRules.amountText(expenseMinor)} / " +
                    "预算 ${BudgetRules.amountText(preview.targetCents)}",
                fontSize = 12.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${preview.percent}%",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
            )
        }
        LinearProgressIndicator(
            progress = { preview.ratio },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .height(6.dp),
            color = accent,
            trackColor = MaterialTheme.colorScheme.outlineVariant,
        )
    }
}

/** 阈值药丸（重绘稿）：选中主色实底白字，未选白底描边；禁用时整体降透明度。 */
@Composable
private fun ThresholdChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    // 未选中 = 透明（露出玻璃药丸本体）；选中 = 主色实底
    val background by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = 180),
        label = "thresholdBackground",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outline
        },
        animationSpec = tween(durationMillis = 180),
        label = "thresholdBorder",
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
            selected -> MaterialTheme.colorScheme.onPrimary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = 180),
        label = "thresholdContent",
    )
    Box(
        modifier = modifier
            .height(32.dp)
            .pressScale(interaction, pressedScale = 0.94f)
            // 玻璃药丸：未选 = 玻璃薄层；选中 = 叠主色实底
            .glassSurface(shape = RoundedCornerShape(12.dp), level = GlassLevel.THIN, shadow = false)
            .background(background, RoundedCornerShape(12.dp))
            .border(
                width = 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = contentColor,
        )
    }
}

/**
 * 隐私与数据安全：与「关于简记」「每月预算」共用 [JianjiDialog] 骨架。
 *
 * 条目合并为 5 条（存储 / 上传内容 / 通知范围 / 云备份 / 撤销），
 * 去掉与条目重复的顶部导语，文案控制在两行以内。
 */
@Composable
private fun PrivacyDialog(onDismiss: () -> Unit) {
    JianjiDialog(title = "隐私与数据安全", onDismiss = onDismiss) {
        Column(
            modifier = Modifier.padding(top = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PrivacyPoint("未登录时账单只保存在本机；登录后自动同步到你的账号作备份。")
            PrivacyPoint("上传内容包括金额、方向、时间、名称、来源，以及识别用的通知原文（截 512 字）。")
            PrivacyPoint("只有授权后才读取通知，且只识别微信支付与支付宝的支付类通知；验证码和聊天内容直接丢弃。")
            PrivacyPoint("账单不参与系统的云备份，换机时随设备本地迁移。")
            PrivacyPoint("撤销授权后，自动记账立即停止。")
        }
        JianjiDialogPrimaryButton(
            text = "知道了",
            onClick = onDismiss,
            modifier = Modifier.padding(top = 14.dp),
        )
    }
}

/** 隐私弹窗的条目：小圆点 + 说明文字。 */
@Composable
private fun PrivacyPoint(text: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .padding(top = 6.dp)
                .size(4.dp)
                .background(MaterialTheme.colorScheme.primary, CircleShape),
        )
        Text(
            text = text,
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

/**
 * 关于简记（重绘稿）：版本号 + 一句话介绍 + 免责提示条 + 「知道了」。
 */
@Composable
private fun AboutDialog(versionName: String, onDismiss: () -> Unit) {
    JianjiDialog(title = "关于简记", onDismiss = onDismiss) {
        Text(
            text = "简记 · v$versionName",
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(top = 12.dp),
        )
        Text(
            text = "一个安静的本地记账应用：授权后自动识别微信支付与支付宝的支付通知，" +
                "也可以随时手动补录。不登录也能完整记账，登录后账单会自动同步备份，" +
                "不做消费分析。",
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        // 免责提示条（玻璃薄层 + 主色浅底，与预算提醒预览同一语言）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp)
                .glassSurface(
                    shape = RoundedCornerShape(12.dp),
                    level = GlassLevel.THIN,
                    shadow = false,
                )
                .background(
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                    RoundedCornerShape(12.dp),
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .size(6.dp)
                    .background(
                        MaterialTheme.colorScheme.onSecondaryContainer,
                        CircleShape,
                    ),
            )
            Text(
                text = "自动记账依赖系统投递的通知，无法保证 100% 捕获每一笔交易。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        JianjiDialogPrimaryButton(
            text = "知道了",
            onClick = onDismiss,
            modifier = Modifier.padding(top = 18.dp),
        )
    }
}

/**
 * 导出数据：功能尚未实现，这里只如实说明，不生成文件、不给「已导出」的假反馈。
 */
@Composable
private fun ExportDialog(onDismiss: () -> Unit) {
    JianjiDialog(title = "导出数据", onDismiss = onDismiss) {
        Text(
            text = "导出还没做，当前版本不会生成任何文件。" +
                "账单默认保存在本机数据库，后续版本会提供导出。",
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp),
        )
        JianjiDialogPrimaryButton(
            text = "知道了",
            onClick = onDismiss,
            modifier = Modifier.padding(top = 16.dp),
        )
    }
}

/**
 * 账号面板（仅在已登录时打开——未登录点账号入口直接进登录页，不设中间弹窗）。
 *
 * 重绘稿布局：身份卡（头像 + 邮箱 + 已登录徽标）→ 信息两行（邮箱 / 同步）→
 * 操作列表（修改密码、退出登录为红色危险项，保留二次确认）→ 底部说明。
 */
@Composable
private fun AccountDialog(
    email: String,
    avatar: AvatarSnapshot,
    onPickAvatar: () -> Unit,
    onResetAvatar: () -> Unit,
    onChangePassword: () -> Unit,
    onLogout: () -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmLogout by remember { mutableStateOf(false) }
    var showAvatarMenu by remember { mutableStateOf(false) }

    JianjiDialog(title = "账号", onDismiss = onDismiss) {
        // 身份区：头像（可点击更换）+ 邮箱 + 已登录徽标
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 整个头像都是点击目标（56dp），右下角相机角标只做视觉提示
            Box(
                modifier = Modifier.clickable(
                    role = Role.Button,
                    onClick = { showAvatarMenu = true },
                ),
            ) {
                AvatarImage(
                    avatar = avatar,
                    size = 56.dp,
                    corner = 20.dp,
                )
                // 右下角相机角标：明确的「可更换」入口
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 3.dp, y = 3.dp)
                        .size(22.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                        .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_camera),
                        contentDescription = "更换头像",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(11.dp),
                    )
                }
            }
            Column(modifier = Modifier.padding(start = 14.dp)) {
                Text(
                    text = email,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .glassSurface(
                            shape = RoundedCornerShape(99.dp),
                            level = GlassLevel.THIN,
                            shadow = false,
                        )
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(
                                MaterialTheme.colorScheme.onSecondaryContainer,
                                CircleShape,
                            ),
                    )
                    Text(
                        text = "已登录",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(start = 5.dp),
                    )
                }
            }
        }

        // 信息两行
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassSurface(shape = RoundedCornerShape(16.dp), level = GlassLevel.THIN, shadow = false)
                .padding(horizontal = 14.dp),
        ) {
            AccountInfoRow(iconRes = R.drawable.ic_mail, label = "邮箱", value = email)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            AccountInfoRow(iconRes = R.drawable.ic_cloud_sync, label = "同步", value = "自动上传")
        }

        // 操作列表
        Column(modifier = Modifier.padding(top = 12.dp)) {
            AccountOpRow(
                iconRes = R.drawable.ic_lock,
                label = "修改密码",
                onClick = onChangePassword,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            AccountOpRow(
                iconRes = R.drawable.ic_logout,
                label = "退出登录",
                danger = true,
                onClick = { confirmLogout = true },
            )
        }

        Text(
            text = "账单保存在本机并自动同步到你的账号；退出登录后暂停上传，已记录的内容仍留在此设备。",
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 14.dp),
        )
    }

    if (showAvatarMenu) {
        JianjiDialog(title = "头像", onDismiss = { showAvatarMenu = false }) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AvatarImage(
                    avatar = avatar,
                    size = 72.dp,
                    corner = 26.dp,
                    modifier = Modifier.padding(top = 14.dp),
                )
                Text(
                    text = if (avatar.file != null) {
                        "当前使用的是自定义头像，可以换一张，或恢复默认的嫩芽头像。"
                    } else {
                        "当前是默认的嫩芽头像，可以从相册选一张图片替换。"
                    },
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 12.dp),
                )
                Text(
                    // 头像没有服务端字段，这一点要在选择前说清楚
                    text = "头像只保存在本机，不会同步到账号。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            JianjiDialogPrimaryButton(
                text = "从相册选择",
                onClick = {
                    showAvatarMenu = false
                    onPickAvatar()
                },
                modifier = Modifier.padding(top = 18.dp),
            )

            if (avatar.file != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(role = Role.Button) {
                            showAvatarMenu = false
                            onResetAvatar()
                        }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "恢复默认头像",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }

    if (confirmLogout) {
        JianjiDialog(
            title = "退出登录？",
            onDismiss = { confirmLogout = false },
        ) {
            Text(
                text = "退出后账单不再上传，本机账本与设置都保留；重新登录后可继续同步。",
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 10.dp),
            )
            // 危险操作：沿用主按钮的尺寸与按压反馈，只把底色换成 error
            JianjiDialogPrimaryButton(
                text = "退出登录",
                onClick = {
                    confirmLogout = false
                    onLogout()
                },
                modifier = Modifier.padding(top = 16.dp),
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(role = Role.Button) { confirmLogout = false }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "取消",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 账号弹窗的信息行：图标 + 标签 + 右侧值。 */
@Composable
private fun AccountInfoRow(
    @DrawableRes iconRes: Int,
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(17.dp),
        )
        Text(
            text = label,
            fontSize = 13.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 10.dp),
        )
        Text(
            text = value,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
        )
    }
}

/** 账号弹窗的操作行：图标 + 文字（危险项红色、无右箭头）。 */
@Composable
private fun AccountOpRow(
    @DrawableRes iconRes: Int,
    label: String,
    onClick: () -> Unit,
    danger: Boolean = false,
) {
    val tint = if (danger) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(19.dp),
        )
        Text(
            text = label,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 12.dp),
        )
        if (!danger) {
            Spacer(Modifier.weight(1f))
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
