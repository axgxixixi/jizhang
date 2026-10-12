package app.axg.test.data

import android.util.Log
import app.axg.test.data.ledger.Bounds
import app.axg.test.data.ledger.LedgerEntry
import app.axg.test.data.ledger.LedgerMerge
import app.axg.test.data.ledger.LedgerView
import app.axg.test.network.ApiError
import app.axg.test.network.BatchItemDto
import app.axg.test.network.ErrorCodes
import app.axg.test.network.LedgerApi
import app.axg.test.network.SummaryDto
import app.axg.test.network.TransactionStatsDto
import app.axg.test.network.requiresReauth
import java.util.TimeZone
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val TAG = "TxRepository"

/** 列表一次拉一页的条数（个人账本一屏"最近记录"足够）。 */
private const val PAGE_SIZE = 200

/** 单次上传的批大小，与服务端 MAX_ITEMS_PER_BATCH 一致。 */
private const val MAX_BATCH = 50

/** 一次 flush 的结果。 */
sealed interface FlushResult {
    /** 队列为空或没有当前账号的条目。 */
    data object Nothing : FlushResult

    /** 未登录：条目保留，登录后再传。 */
    data object NotLoggedIn : FlushResult

    /** 成功处理了 [count] 条（含服务端判重的）；[hasMore] 表示队列还有剩余。 */
    data class Uploaded(val count: Int, val hasMore: Boolean) : FlushResult

    /** 整批被服务端拒绝（结构性问题），已丢弃 [count] 条并记入 dropped。 */
    data class Discarded(val count: Int) : FlushResult
}

/**
 * 账本数据层的唯一入口。
 *
 * **硬约束**：一切网络出口取 token 必须走 [SessionManager.freshAccessToken]——
 * 后端刷新立即轮换、无宽限期，绕过它会触发重放检测把用户登出。
 *
 * 错误分级（无感登录的关键）：
 * - [ApiError.Network] / Malformed / Unexpected → **绝不触碰会话**，只提示、只保留数据
 * - `requiresReauth`（2005/2007）→ 交给 SessionManager（它内部 expire + 通知 UI 回登录页）
 */
class TransactionsRepository(
    private val sessionManager: SessionManager,
    private val api: LedgerApi,
    private val cache: LedgerCache,
    private val queue: PendingQueue,
) {
    /**
     * flush 互斥锁。它只阻塞并发的 flush，不阻塞入队——[PendingQueue.append]
     * 是 Room 里的一个独立小事务，不经过这把锁。所以"锁包住网络调用"是安全的：
     * 后台通知该入队入队，不必等上一轮上传结束。
     */
    private val flushMutex = Mutex()

    /** 缓存的原始流（ViewModel 与队列流 combine 出页面数据）。 */
    val cacheFlow: Flow<LedgerCacheState> = cache.flow

    /** 待上传队列的原始流。 */
    val queueFlow: Flow<PendingQueueState> = queue.flow

    private val _uploaded = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    /** 有数据真正落到服务端时发出一次，UI 收到后刷新列表。 */
    val uploaded: SharedFlow<Unit> = _uploaded.asSharedFlow()

    // ---------------- 组装页面数据 ----------------

    /**
     * 缓存 ∪ 待上传 → 页面数据。
     *
     * 缓存的筛选范围与当前 [bounds] 一致且属于当前账号时才采用服务端数据；
     * 否则只显示待上传条目（刷新完成后自然补齐）。范围不一致时不展示旧汇总，
     * 免得"切到本月却显示上月数字"。
     */
    fun buildView(
        cacheState: LedgerCacheState,
        queueState: PendingQueueState,
        bounds: Bounds,
        zone: TimeZone,
    ): LedgerView {
        val userId = currentUserId()
        val rangeMatches = userId != null &&
            cacheState.userId == userId &&
            cacheState.rangeStartMs == (bounds.startMs ?: 0L) &&
            cacheState.rangeEndMs == (bounds.endMs ?: 0L)

        val serverItems = if (rangeMatches) cacheState.items else emptyList()
        val serverSummary = if (rangeMatches) cacheState.summary else null
        // 展示当前账号的 + 未归属（未登录期间记的）条目；
        // 换账号后旧账号的条目保留在队列里但不展示（不串账）
        val pendingItems = queueState.items.filter {
            it.userId == ORPHAN_USER_ID || (userId != null && it.userId == userId)
        }

        return LedgerMerge.view(serverItems, serverSummary, pendingItems, bounds, zone)
    }

    // ---------------- 拉取 ----------------

    /**
     * 拉列表 + 汇总并写入缓存。失败抛 [ApiError]，由 ViewModel 决定提示方式；
     * 缓存**只在成功时**覆盖（失败保留旧值，界面继续显示上次数据）。
     */
    suspend fun refresh(bounds: Bounds) {
        val session = sessionManager.state.value as? SessionState.LoggedIn ?: return
        val (page, summary) = authed { token ->
            val page = api.list(token, bounds.startMs, bounds.endMs, PAGE_SIZE, 0)
            val summary = api.summary(token, bounds.startMs, bounds.endMs)
            page to summary
        }
        cache.save(
            userId = session.session.userId,
            items = page.items,
            summary = summary,
            rangeStartMs = bounds.startMs ?: 0L,
            rangeEndMs = bounds.endMs ?: 0L,
        )
    }

    // ---------------- 写入 ----------------

    /**
     * 入队一条（手动记账与通知走同一条路径）。
     *
     * 未登录也接收（调用方用 [currentOwnerId] 填 userId = [ORPHAN_USER_ID]，
     * 登录后自动认领上传）；已登录时拒绝"他人 id"的条目（防串账）。
     */
    suspend fun enqueue(item: PendingItem) {
        val userId = currentUserId()
        if (item.userId != ORPHAN_USER_ID && item.userId != userId) {
            Log.w(TAG, "忽略不属于当前会话的入队请求（item.userId=${item.userId}）")
            return
        }
        queue.append(item)
    }

    /**
     * 删除一条记录：还没同步的直接出队；已同步的走服务端（成功后才从界面消失）。
     */
    suspend fun delete(entry: LedgerEntry) {
        val serverId = entry.serverId
        if (entry.pendingUpload || serverId == null) {
            queue.removeAll(setOf(entry.clientKey))
            return
        }
        authed { token -> api.delete(token, serverId) }
    }

    // ---------------- 上传 ----------------

    /**
     * 把当前账号的待上传条目推给服务端（一批最多 [MAX_BATCH] 条）并出队。
     *
     * - 成功入库与判重的条目都会出队；被服务端拒绝（rejected）的条目
     *   同样出队并记日志——它们永远不会成功，留着只会堵住队列
     * - 网络/限流类失败保留队列并抛出，由调用方退避重试
     * - 返回 [FlushResult.Uploaded] 且 `hasMore = true` 时调用方应继续调用
     */
    suspend fun flushPending(): FlushResult = flushMutex.withLock {
        val userId = currentUserId() ?: return@withLock FlushResult.NotLoggedIn

        // 未登录期间攒下的条目在第一次上传时认领给当前账号（此后固定归属）
        queue.claimOrphans(userId)

        val mine = queue.snapshot().items.filter { it.userId == userId }
        if (mine.isEmpty()) return@withLock FlushResult.Nothing

        val batch = mine.take(MAX_BATCH)
        val result = try {
            authed { token -> api.uploadBatch(token, batch.map { it.toDto() }) }
        } catch (e: ApiError.Business) {
            if (e.code == ErrorCodes.INVALID_PARAMS) {
                // 结构性问题（正常客户端不该产出）：整批丢弃，否则队列会永远卡死——
                // 重试多少次都会被同样的 1001 挡住，后面的条目全部无法上传
                Log.e(TAG, "批次被服务端拒绝（结构不符），丢弃 ${batch.size} 条：${e.display}")
                queue.removeAll(batch.mapTo(HashSet()) { it.clientKey })
                return@withLock FlushResult.Discarded(batch.size)
            }
            throw e
        }

        // 成功或判重 → 出队
        queue.removeAll(batch.mapTo(HashSet()) { it.clientKey })

        if (result.rejected.isNotEmpty()) {
            Log.w(
                TAG,
                "服务端拒绝 ${result.rejected.size} 条：" +
                    result.rejected.joinToString { "${it.clientKey}=${it.reason}" },
            )
        }

        // 有新数据落到服务端 → 通知 UI 刷新（把"待上传"行换成本地缓存的服务端版本）
        if (result.inserted + result.duplicated > 0) _uploaded.tryEmit(Unit)

        return@withLock FlushResult.Uploaded(
            count = result.inserted + result.duplicated + result.rejected.size,
            hasMore = mine.size > batch.size,
        )
    }

    /** 当前会话的用户 id；未登录返回 null。 */
    fun currentUserId(): Long? =
        (sessionManager.state.value as? SessionState.LoggedIn)?.session?.userId

    // ---------------- 「我的」页 ----------------

    /** 全局统计（总记录 / 记账天数 / 最早一条），不落缓存、只取一次。 */
    suspend fun stats(tzOffsetMinutes: Int): TransactionStatsDto =
        authed { token -> api.stats(token, tzOffsetMinutes) }

    /**
     * 任意区间的汇总（「我的」页的本月笔数用）。
     * 不进 [cache]，避免污染记录页的列表缓存。
     */
    suspend fun summary(bounds: Bounds): SummaryDto =
        authed { token -> api.summary(token, bounds.startMs, bounds.endMs) }

    /**
     * 新条目的归属 id：已登录 = 账号 id；未登录 = [ORPHAN_USER_ID]。
     * 入队方（手动记账 / 通知）统一用它填 `PendingItem.userId`。
     */
    fun currentOwnerId(): Long = currentUserId() ?: ORPHAN_USER_ID

    /** 待上传队列当前快照（通知去重的"内容窗口"要读队列尾部）。 */
    suspend fun pendingItems(): List<PendingItem> = queue.snapshot().items

    /**
     * 取 token 并执行网络调用；若拿到 2005/2007（access token 未到期但
     * 服务端已撤销会话），上报给 [SessionManager] 补一次失效处理。
     */
    private suspend fun <T> authed(block: suspend (token: String) -> T): T {
        val token = sessionManager.freshAccessToken()
        try {
            return block(token)
        } catch (e: ApiError) {
            if (e.requiresReauth) sessionManager.notifyAuthFailure(e.display)
            throw e
        }
    }

    private fun PendingItem.toDto() = BatchItemDto(
        clientKey = clientKey,
        amountCents = amountCents,
        direction = direction,
        title = title,
        source = source,
        sourceApp = sourceApp,
        note = note,
        occurredAt = occurredAt,
        origin = origin,
        rawText = rawText,
    )
}