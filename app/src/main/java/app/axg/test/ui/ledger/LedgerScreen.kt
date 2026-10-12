package app.axg.test.ui.ledger

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import app.axg.test.data.ledger.DateRanges
import app.axg.test.notify.NotificationAccess
import app.axg.test.ui.components.BannerBar
import app.axg.test.ui.components.ToastBar
import app.axg.test.ui.components.findActivity
import app.axg.test.ui.theme.Accent
import app.axg.test.ui.theme.Ink
import app.axg.test.ui.theme.InkDim
import app.axg.test.ui.theme.PaperBg
import app.axg.test.ui.theme.PaperBorder
import app.axg.test.ui.theme.PaperSurface
import app.axg.test.ui.theme.SectionTitleStyle
import java.util.TimeZone
import kotlinx.coroutines.delay

/**
 * 记录页：顶栏 + 汇总 + 按天分组的记录列表 + 右下角「+」。
 *
 * 挂起事项：
 * - ON_RESUME 时复检通知授权并刷新数据（从系统设置切回来、或通知补传成功后
 *   回到前台，页面自动对齐）
 * - toast 是"一次性提示"，展示 2 秒后自行清掉（状态在 VM 里，避免重组丢失）
 */
@Composable
fun LedgerScreen(viewModel: LedgerViewModel) {
    val state by viewModel.state.collectAsState()
    val zone = remember { TimeZone.getDefault() }
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    var nlsGranted by remember { mutableStateOf(NotificationAccess.isGranted(context)) }

    DisposableEffect(activity) {
        val host = activity as? LifecycleOwner ?: return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                nlsGranted = NotificationAccess.isGranted(context)
                viewModel.refresh()
            }
        }
        host.lifecycle.addObserver(observer)
        onDispose { host.lifecycle.removeObserver(observer) }
    }

    // toast 两秒后自消
    val toast = state.toast
    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2000)
            viewModel.consumeToast()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PaperBg),
    ) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            LedgerTopBar(
                rangeText = state.rangeText,
                filterActive = state.filterActive,
                filter = state.filter,
                onApplyFilter = viewModel::applyFilter,
            )

            if (!nlsGranted) {
                NlsHintBar(
                    onOpen = { openNotificationSettings(context) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            if (state.banner != null) {
                BannerBar(
                    text = state.banner!!,
                    onDismiss = viewModel::dismissBanner,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "summary") {
                    SummaryCard(state.view, DateRanges.summaryPrefix(state.filter))
                }
                item(key = "title") {
                    Text(
                        text = "最近记录",
                        style = SectionTitleStyle,
                        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                    )
                }

                if (state.initialLoading) {
                    item(key = "loading") { LoadingBlock() }
                } else if (state.view.sections.isEmpty()) {
                    item(key = "empty") { EmptyLedger() }
                } else {
                    state.view.sections.forEach { section ->
                        item(key = "day:${section.dayMs}") {
                            DaySectionCard(
                                section = section,
                                zone = zone,
                                onOpen = viewModel::openDetail,
                            )
                        }
                    }
                }
            }
        }

        // 右下角「+」：白底细边框圆形，与整体一样不带阴影
        Surface(
            onClick = viewModel::openManual,
            shape = CircleShape,
            color = PaperSurface,
            border = BorderStroke(1.dp, PaperBorder),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
                .size(52.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = "记一笔",
                    tint = Ink,
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        if (toast != null) {
            ToastBar(
                text = toast!!,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 88.dp),
            )
        }

        if (state.manualOpen) {
            ManualEntryDialog(
                onDismiss = viewModel::closeManual,
                onSave = viewModel::saveManual,
            )
        }

        val detail = state.detail
        if (detail != null) {
            TransactionDetailDialog(
                entry = detail,
                onDismiss = viewModel::closeDetail,
                onDelete = viewModel::deleteEntry,
            )
        }
    }
}

@Composable
private fun LoadingBlock() {
    Box(
        modifier = Modifier.fillMaxWidth().height(200.dp),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(22.dp),
            strokeWidth = 2.dp,
            color = Accent,
        )
    }
}

/** 未授权提示条：细边框白底，右侧「去开启」。 */
@Composable
private fun NlsHintBar(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = PaperSurface,
        border = BorderStroke(1.dp, PaperBorder),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("通知使用权未开启", fontSize = 13.sp, color = Ink)
                Spacer(Modifier.height(2.dp))
                Text("开启后，微信与支付宝的支付通知将自动记账", fontSize = 11.sp, color = InkDim)
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                onClick = onOpen,
                shape = RoundedCornerShape(7.dp),
                color = PaperSurface,
                border = BorderStroke(1.dp, Accent),
                contentColor = Accent,
            ) {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text("去开启", fontSize = 12.sp)
                }
            }
        }
    }
}

private fun openNotificationSettings(context: Context) {
    val intent = NotificationAccess.settingsIntent(context)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // 个别 ROM 裁剪了通知使用权页面：退到应用详情设置，至少让用户看到本应用
        try {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(android.net.Uri.fromParts("package", context.packageName, null)),
            )
        } catch (_: ActivityNotFoundException) {
            // 系统设置都打不开就只能放弃（抖音级定制 ROM 才可能发生）
        }
    }
}