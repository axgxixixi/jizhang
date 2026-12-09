package com.jianji.app.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.jianji.app.MainActivity
import com.jianji.app.R
import com.jianji.app.data.BudgetStore
import com.jianji.app.data.ORPHAN_USER_ID
import com.jianji.app.data.TransactionsRepository
import com.jianji.app.data.budget.BudgetKind
import com.jianji.app.data.budget.BudgetRules
import com.jianji.app.data.budget.BudgetSetting
import com.jianji.app.data.ledger.Bounds
import java.util.TimeZone
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val TAG = "BudgetNotifier"

/** 队列连续变化时合并到一阵再查（通知记账常一次来好几笔）。 */
private const val CHECK_DEBOUNCE_MS = 3_000L

/**
 * 一次预算达标提醒（标题 / 正文已渲染好，见 [BudgetRules]）。
 *
 * 系统通知与 App 内弹窗共用这一份文案——改提醒文本只需改 [BudgetRules]。
 */
data class BudgetAlert(val title: String, val body: String)

/**
 * 预算提醒的检查与发送。
 *
 * 触发：待上传队列每次变化（入队 / 上传出队 / 认领）debounce 后查一次——
 * 覆盖"刚记了一笔"的所有路径；「保存预算设置」后由 UI 主动调 [kick] 立即反馈。
 *
 * 数据口径（够得着真实数据就用真数据）：
 * - 已登录：服务端区间汇总（`summary`），网络失败回退本地未上传数据；
 * - 未登录：本地队列里"当前归属"的求和（记录只存本地）。
 *
 * 提醒渠道（文案相同）：
 * - 系统通知：App 不在前台也能提醒；
 * - [alerts]：App 内弹窗（根界面 JianjiRoot 收集显示）——App 活着时与通知同时发出。
 *
 * 去重：每个周期每项只提醒一次，**任一渠道成功触达**后就地记
 * [BudgetStore.markNotified]。通知被禁用但弹窗已送达也算提醒过；
 * 两个渠道都没触达（App 没起来、通知也被禁）不记，等下次检查补上。
 */
class BudgetNotifier(
    private val context: Context,
    private val repository: TransactionsRepository,
    private val store: BudgetStore,
    private val scope: CoroutineScope,
) {
    private val _alerts = MutableSharedFlow<BudgetAlert>(extraBufferCapacity = 2)

    /** App 内弹窗提醒流（根界面收集显示；无收集者时不产生提醒）。 */
    val alerts: SharedFlow<BudgetAlert> = _alerts.asSharedFlow()

    /** 幂等启动后台检查循环。 */
    @OptIn(FlowPreview::class)
    fun start() {
        scope.launch {
            repository.queueFlow
                .map { }
                .debounce(CHECK_DEBOUNCE_MS)
                .collect { check() }
        }
    }

    /**
     * 请求尽快检查一次（保存设置后由 UI 调用，立即反馈）。
     * 跑在组件自己的作用域里，不受调用方（ViewModel 生命周期）影响。
     */
    fun kick() {
        scope.launch { check() }
    }

    /** 查询全部启用项，达阈值且本周期未提醒过 → 发通知。 */
    suspend fun check() {
        val settings = try {
            store.snapshot()
        } catch (e: Exception) {
            Log.w(TAG, "读取预算设置失败", e)
            return
        }
        if (settings.isEmpty()) return

        val zone = TimeZone.getDefault()
        val now = System.currentTimeMillis()
        for ((kind, setting) in settings) {
            try {
                checkOne(setting, now, zone)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 单项失败不拖累另一项
                Log.w(TAG, "检查 ${kind.wire} 提醒失败", e)
            }
        }
    }

    private suspend fun checkOne(setting: BudgetSetting, nowMs: Long, zone: TimeZone) {
        val bounds = BudgetRules.bounds(setting.period, nowMs, zone)
        val key = BudgetRules.periodKey(bounds)
        if (setting.lastNotifiedKey == key) return // 本周期已提醒过

        val actualCents = measure(setting.kind, bounds)
        if (!BudgetRules.reached(actualCents, setting.amountCents, setting.threshold)) return

        // 文案在生成处统一渲染（BudgetRules），通知与弹窗用同一份
        val title = BudgetRules.alertTitle(setting.kind)
        val body = BudgetRules.alertBody(
            kind = setting.kind,
            period = setting.period,
            actualCents = actualCents,
            targetCents = setting.amountCents,
            threshold = setting.threshold,
        )
        val notified = notifyUser(setting.kind, title, body)
        // UI 活着（有弹窗收集者）时同时弹窗；App 没起来就只靠系统通知
        val popupShown = _alerts.subscriptionCount.value > 0 &&
            _alerts.tryEmit(BudgetAlert(title, body))

        if (notified || popupShown) store.markNotified(setting.kind, key)
    }

    /**
     * 周期内累计金额：已登录优先问服务端，失败（网络 / 会话）回退本地；
     * 未登录直接用本地队列（未上传数据就是全部数据）。
     */
    private suspend fun measure(kind: BudgetKind, bounds: Bounds): Long {
        if (repository.currentUserId() != null) {
            try {
                val summary = repository.summary(bounds)
                return if (kind == BudgetKind.EXPENSE) summary.expenseCents else summary.incomeCents
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 回退本地：拿到多少算多少，少提醒好过误报
            }
        }
        return localSum(kind, bounds)
    }

    /** 本地未上传数据的周期求和。 */
    private suspend fun localSum(kind: BudgetKind, bounds: Bounds): Long {
        val userId = repository.currentUserId()
        return repository.pendingItems()
            .filter { item ->
                val ours = item.userId == ORPHAN_USER_ID || (userId != null && item.userId == userId)
                ours && item.direction == kind.wire && inBounds(item.occurredAt, bounds)
            }
            .sumOf { it.amountCents }
    }

    private fun inBounds(occurredAt: Long, bounds: Bounds): Boolean =
        occurredAt >= (bounds.startMs ?: Long.MIN_VALUE) &&
            occurredAt < (bounds.endMs ?: Long.MAX_VALUE)

    /** 发系统通知；通知被系统禁用时返回 false（由弹窗渠道或下次检查兜底）。 */
    private fun notifyUser(kind: BudgetKind, title: String, body: String): Boolean {
        if (!NotificationPermission.isGranted(context)) return false
        ensureChannel()

        val open = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID_BASE + kind.ordinal,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setWhen(System.currentTimeMillis())
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()

        return try {
            NotificationManagerCompat.from(context)
                .notify(NOTIFICATION_ID_BASE + kind.ordinal, notification)
            true
        } catch (_: SecurityException) {
            // Android 13+ 极端情况下通知权限被撤走：吞掉，下次再试
            false
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "预算提醒",
            // DEFAULT：状态栏 + 提示音，让"接近 / 超出预算"被真正看见
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "周期内支出 / 收入达到设定阈值时提醒"
        }
        context.getSystemService(NotificationManager::class.java)
            ?.createNotificationChannel(channel)
    }

    private companion object {
        const val CHANNEL_ID = "budget"

        /** 按类型区分通知 id：支出 / 收入的提醒互不覆盖。 */
        const val NOTIFICATION_ID_BASE = 5001
    }
}