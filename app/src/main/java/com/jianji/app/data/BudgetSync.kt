package com.jianji.app.data

import android.util.Log
import com.jianji.app.data.budget.BudgetKind
import com.jianji.app.data.budget.BudgetPeriod
import com.jianji.app.data.budget.BudgetSetting
import com.jianji.app.network.ApiError
import com.jianji.app.network.BudgetApi
import com.jianji.app.network.BudgetDto
import com.jianji.app.network.BudgetItemDto
import com.jianji.app.network.requiresReauth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val TAG = "BudgetSync"

/**
 * 预算设置的云同步。
 *
 * 预算不是强一致数据：`PUT /budgets` 是全量替换，服务端只当**备份**，
 * 本地永远是权威。因此两条路径都是"尽力而为"，任何失败都只记日志、不动本地：
 * - [push]：保存 / 关闭预算后，把**本地全量**发上去（空 = 关闭全部）；
 * - [pull]：登录成功 / 冷启动后拉一次，只补齐本地**没有的**项
 *   （[BudgetStore.mergeFromServer]）——绝不覆盖本机可能还没上传的修改。
 *
 * **同一个账号整个进程只拉一次**：令牌静默刷新会重发 LoggedIn（每次 persist
 * 都是新值），不去重的话每次刷新都白跑一个 GET；拉取失败不记去重标记，下次再试。
 * 服务端的 `updated_at` 不参与合并决策——服务端不做冲突解决，本端也不假装有。
 *
 * token 与 [TransactionsRepository] 同一条规矩：必须走
 * [SessionManager.freshAccessToken]，绕过它可能触发后端重放检测把人登出。
 */
class BudgetSync(
    private val sessionManager: SessionManager,
    private val api: BudgetApi,
    private val store: BudgetStore,
    private val scope: CoroutineScope,
    /** 云同步开关：关闭时不联网（本地预算设置照常可用）。 */
    private val syncGate: SyncGate,
    /** 合并确实写入了新项时回调一次（装配方接提醒检查：恢复的预算本周期若已达标要立即评估）。 */
    private val onMerged: () -> Unit = {},
) {

    /** 已成功拉取过的账号；失败不记（下次登录态变化会再试）。 */
    @Volatile
    private var pulledForUserId: Long? = null

    private val pullMutex = Mutex()
    private val pushMutex = Mutex()

    /** 登录成功 / 冷启动时调用（不阻塞调用方）。 */
    fun kick() {
        scope.launch { runCatching { pull() }.onFailure { Log.w(TAG, "预算拉取异常", it) } }
    }

    /** 本地保存 / 关闭预算后调用（不阻塞调用方）。 */
    fun push() {
        scope.launch {
            runCatching { pushMutex.withLock { pushNow() } }
                .onFailure { Log.w(TAG, "预算上传异常", it) }
        }
    }

    /** 拉取并保守合并；返回是否写入了新项（正常路径用 [kick]）。 */
    suspend fun pull(): Boolean {
        if (!syncGate.isEnabled()) return false
        val userId = currentUserId() ?: return false
        val merged = pullMutex.withLock {
            if (pulledForUserId == userId) return false
            val remote = runCatching { authed { token -> api.getBudgets(token) } }
                .onFailure { Log.i(TAG, "预算拉取失败（保留本地，下次再试）：${it.message}") }
                .getOrNull() ?: return false
            val count = store.mergeFromServer(remote.mapNotNull { it.toSetting() })
            // 拉取与合并都成功才记去重标记（任一失败都不记 → 下次登录态变化会重试）
            pulledForUserId = userId
            count
        }
        if (merged > 0) {
            Log.i(TAG, "从服务端恢复 $merged 项预算设置")
            onMerged()
        }
        return merged > 0
    }

    /** 本地全量上传；失败静默（下次保存 / 登录会再传）。 */
    private suspend fun pushNow() {
        if (!syncGate.isEnabled()) return
        if (currentUserId() == null) return
        // 在锁内取快照：两次保存排队时，后一次发的是最新值，旧快照不会覆盖新值
        val items = store.snapshot().values.map { it.toItemDto() }
        runCatching { authed { token -> api.putBudgets(token, items) } }
            .onFailure { Log.i(TAG, "预算上传失败（下次保存 / 登录会再传）：${it.message}") }
    }

    private fun currentUserId(): Long? =
        (sessionManager.state.value as? SessionState.LoggedIn)?.session?.userId

    /** 与 [TransactionsRepository] 内那段同款：2005/2007 交由 SessionManager 补失效处理。 */
    private suspend fun <T> authed(block: suspend (String) -> T): T {
        val token = sessionManager.freshAccessToken()
        try {
            return block(token)
        } catch (e: ApiError) {
            if (e.requiresReauth) sessionManager.notifyAuthFailure(e.display)
            throw e
        }
    }

    private fun BudgetSetting.toItemDto() = BudgetItemDto(
        kind = kind.wire,
        amountCents = amountCents,
        period = period.wire,
        threshold = threshold,
    )

    /**
     * 服务端条目 → 本地设置。不认识的 kind / period 丢弃（遇到契约之外的值宁当
     * 没有也不崩）；非正金额也丢弃——0 元预算没有意义（与 BudgetRules.progress 同口径）。
     */
    private fun BudgetDto.toSetting(): BudgetSetting? {
        val kind = BudgetKind.fromWire(kind) ?: return null
        val period = BudgetPeriod.fromWire(period) ?: return null
        if (amountCents <= 0L) return null
        return BudgetSetting(
            kind = kind,
            amountCents = amountCents,
            period = period,
            threshold = threshold,
        )
    }
}