package com.jianji.app.data

import android.util.Log
import com.jianji.app.data.ledger.BillCategory
import com.jianji.app.data.ledger.BillCursor
import com.jianji.app.data.ledger.BillPage
import com.jianji.app.data.ledger.BillPaging
import com.jianji.app.data.ledger.BillQuery
import com.jianji.app.data.ledger.Bounds
import com.jianji.app.data.ledger.LedgerEntry
import com.jianji.app.data.ledger.LedgerMerge
import com.jianji.app.data.ledger.LedgerView
import com.jianji.app.network.ApiError
import com.jianji.app.network.BatchItemDto
import com.jianji.app.network.ErrorCodes
import com.jianji.app.network.LedgerApi
import com.jianji.app.network.SummaryDto
import com.jianji.app.network.TransactionStatsDto
import com.jianji.app.network.requiresReauth
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val TAG = "TxRepository"

/** 列表一次拉一页的条数（个人账本一屏"最近记录"足够）。 */
private const val PAGE_SIZE = 200

/** 账单页每页条数（设计稿：每页 20 条）。 */
const val BILL_PAGE_SIZE = 20

/** 单次上传的批大小，与服务端 MAX_ITEMS_PER_BATCH 一致。 */
private const val MAX_BATCH = 50

/** 一次 flush 的结果。 */
sealed interface FlushResult {
    /** 队列为空或没有当前账号的条目。 */
    data object Nothing : FlushResult

    /** 未登录：条目保留，登录后再传。 */
    data object NotLoggedIn : FlushResult

    /** 云同步已关闭：不联网，条目保留（重新开启后自动补传）。 */
    data object SyncDisabled : FlushResult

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
    /** 云同步开关：关闭时所有网络出口直接短路（本地数据不受影响）。 */
    private val syncGate: SyncGate,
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
     * 缓存的筛选范围与当前 [bounds] 一致时才采用服务端数据；否则只显示待上传
     * 条目（刷新完成后自然补齐）。范围不一致时不展示旧汇总，免得"切到本月
     * 却显示上月数字"。
     *
     * 归属校验只约束**已登录**：缓存必须属于当前账号（换账号后、刷新覆盖前，
     * 旧账号的缓存不能当新账号的数据展示——防串账）。未登录（登出 / 会话失效）
     * 时照常采用本地缓存——「最近记录」与账单页（[billPage] 的本地镜像）从不
     * 校验归属，两处必须显示同一份数据，否则会出现"列表有记录、汇总却为 0"。
     */
    fun buildView(
        cacheState: LedgerCacheState,
        queueState: PendingQueueState,
        bounds: Bounds,
        zone: TimeZone,
    ): LedgerView {
        val userId = currentUserId()
        // 未登录（userId == null）不校验归属：本地数据就是本机用户的数据
        // （与账单页 /「最近记录」同一条规则）；已登录才要求缓存属于当前账号
        val ownerMatches = userId == null || cacheState.userId == userId
        val rangeMatches = ownerMatches &&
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
        // 云同步关闭：不联网（本地缓存与队列继续可用）
        if (!syncGate.isEnabled()) return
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

    // ---------------- 账单页（游标分页） ----------------

    /**
     * 账单页一页。
     *
     * 数据源 = 本地镜像（SQL keyset 分页）+ 待上传队列（内存谓词，与 SQL 同语义），
     * 二路归并取前 [limit] 条。队列里已被镜像覆盖的 key 会被剔除
     * （服务端版本胜，与 [buildView] 同一条规则）。
     *
     * 整个编排切到 [Dispatchers.Default]：调用方多是 `viewModelScope`
     * （Main.immediate），队列谓词与二路归并是纯内存计算，不该占主线程。
     *
     * @param withTotal 是否计算 total（footer 的「x / y 笔」）。首页「最近记录」
     *   只用前 [limit] 条，传 false 可省一次 COUNT 与队列全量谓词扫描。
     */
    suspend fun billPage(
        query: BillQuery,
        cursor: BillCursor?,
        limit: Int = BILL_PAGE_SIZE,
        withTotal: Boolean = true,
    ): BillPage = withContext(Dispatchers.Default) {
        val userId = currentUserId()
        val queueItems = queue.snapshot().items
        // 队列空（全新安装 / 上传干净）时一条镜像查询都不用发
        val mirroredKeys = if (queueItems.isEmpty()) {
            emptySet()
        } else {
            cache.clientKeysAmong(queueItems.map { it.clientKey }, query.bounds)
        }

        val pending = BillPaging.pendingPage(queueItems, userId, query, mirroredKeys, cursor, limit)
        val mirror = cache.page(query, cursor, limit)
        val entries = BillPaging.merge(mirror, pending, limit)

        val total = if (withTotal) {
            cache.count(query) + BillPaging.pendingCount(queueItems, userId, query, mirroredKeys)
        } else {
            0
        }

        BillPage(
            entries = entries,
            // 本页不满 = 本地已没有更多（游标只用于继续加载）
            nextCursor = if (entries.size < limit) null else entries.lastOrNull()?.let { BillCursor.of(it) },
            total = total,
        )
    }

    /**
     * 账单页的镜像刷新：把 [bounds] 区间的服务端第一页合并进本地镜像。
     *
     * 不碰首页/我的页的区间视图（meta 不动）；失败静默——本地数据继续可用，
     * 会话失效类错误已由 [authed] 上报，这里不再打扰界面。
     *
     * @return 是否成功拉到了数据（账单页据此决定"保持骨架屏等镜像"还是"显示空状态"）。
     */
    suspend fun refreshMirror(bounds: Bounds): Boolean {
        // 云同步关闭：视为"没拉到"（本地数据照常展示）
        if (!syncGate.isEnabled()) return false
        if (sessionManager.state.value !is SessionState.LoggedIn) return false
        return try {
            val page = authed { token -> api.list(token, bounds.startMs, bounds.endMs, PAGE_SIZE, 0) }
            cache.mergeIntoMirror(page.items)
            page.items.isNotEmpty()
        } catch (e: ApiError) {
            Log.i(TAG, "镜像刷新失败（保留本地数据）：${e.display}")
            false
        }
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
            // 这条记录可能刚被改过分类（覆盖表里有行），随记录一起清掉
            cache.forgetCategoryOverrides(setOf(entry.clientKey))
            return
        }
        // 已同步记录的删除要动云端备份——云同步关闭时拒绝，
        // 避免"本地删了、云端还在，下次开启同步又被拉回来"
        if (!syncGate.isEnabled()) {
            throw ApiError.Business(
                ErrorCodes.LOCAL_SYNC_DISABLED,
                "云同步已关闭，开启后才能删除已备份的记录",
            )
        }
        authed { token -> api.delete(token, serverId) }
        // 缓存是合并写入（不会整体替换），服务端已删的行必须在这里显式清掉，
        // 否则它会一直留在镜像里
        cache.deleteByClientKeys(setOf(entry.clientKey))
    }

    // ---------------- 分类确认 ----------------

    /**
     * 把一条记录的分类改成 [category]（列表上点击该行时触发）。
     *
     * 先本地、后云端，保证离线可用：
     * - **队列**：条目还在等上传时改队列行，下一次 flush 自然带上新分类；
     * - **镜像 + 覆盖表**：立即更新本机显示，覆盖表保证刷新按 key 合并时
     *   本地显式选择不被下发值改回去（见 [CategoryResolution]）；
     * - **云端**：已上传（[LedgerEntry.serverId] 非空）、已登录且云同步开启时，
     *   调服务端接口把备份里的分类一并改掉。
     *
     * 不按 `entry.pendingUpload` 分支是有意的：列表快照与"上传刚成功、镜像刚写入"
     * 之间存在窗口，两处都写才能让任何时序下用户的这次选择都不丢。
     * 两张表的 UPDATE 对不存在的 key 都是空操作，重复调用幂等。
     *
     * 云端同步失败时**不回滚本地修改**（它已经生效），而是抛出提示文案告诉
     * 用户"本机已改、云端未同步"。
     */
    suspend fun updateCategory(entry: LedgerEntry, category: BillCategory) {
        // 「待确认」是缺省语义，不落覆盖表也不该被"设置"出来
        if (category.isPending) return
        queue.updateCategory(entry.clientKey, category)
        cache.updateCategory(entry.clientKey, category)

        // 还没落到服务端的条目会随上传带上新分类，不需要单独调接口
        val serverId = entry.serverId ?: return
        // 未登录 / 云同步关闭：只改本机——分类修改本身是本地功能，不该被拦
        if (sessionManager.state.value !is SessionState.LoggedIn) return
        if (!syncGate.isEnabled()) return

        try {
            authed { token -> api.updateCategory(token, serverId, category.wire) }
        } catch (e: ApiError) {
            // 本地已经生效；如实告知云端那份没跟上，但不回滚、不吞掉
            Log.w(TAG, "分类云端同步失败（本地已生效）：${e.display}")
            throw ApiError.Unexpected("分类已在本机修改，云端同步失败，请稍后重试")
        }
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
        // 云同步关闭：不联网（条目留在队列，重新开启后自动补传）
        if (!syncGate.isEnabled()) return@withLock FlushResult.SyncDisabled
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

        // 成功或判重 → 出队。出队前先把显式分类固化到覆盖表：
        // 队列马上就没有这条了，而本地显式选择在决议里压过服务端下发值
        // （见 CategoryResolution）——不固化的话，本机改过的分类会被下一次刷新改回去
        cache.rememberCategories(batch.associate { it.clientKey to it.category })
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
    suspend fun stats(tzOffsetMinutes: Int): TransactionStatsDto {
        requireSyncEnabled()
        return authed { token -> api.stats(token, tzOffsetMinutes) }
    }

    /**
     * 任意区间的汇总（「我的」页的本月笔数用）。
     * 不进 [cache]，避免污染记录页的列表缓存。
     */
    suspend fun summary(bounds: Bounds): SummaryDto {
        requireSyncEnabled()
        return authed { token -> api.summary(token, bounds.startMs, bounds.endMs) }
    }

    /**
     * 新条目的归属 id：已登录 = 账号 id；未登录 = [ORPHAN_USER_ID]。
     * 入队方（手动记账 / 通知）统一用它填 `PendingItem.userId`。
     */
    fun currentOwnerId(): Long = currentUserId() ?: ORPHAN_USER_ID

    /** 待上传队列当前快照（通知去重的"内容窗口"要读队列尾部）。 */
    suspend fun pendingItems(): List<PendingItem> = queue.snapshot().items

    /**
     * 指定时间范围内已有记录的摘要：待上传队列 ∪ 本地镜像。
     *
     * 账单导入用它做两级去重：精确的 client_key，以及「通知已记过」的内容匹配
     * （来源 + 金额 + 方向 + 时间窗口 + 名称）。
     */
    suspend fun existingRecords(fromMs: Long, toMs: Long): List<ContentRecord> {
        val queueRecords = queue.snapshot().items
            .filter { it.occurredAt in fromMs..toMs }
            .map {
                ContentRecord(
                    clientKey = it.clientKey,
                    source = it.source,
                    amountCents = it.amountCents,
                    direction = it.direction,
                    title = it.title,
                    occurredAt = it.occurredAt,
                )
            }
        // 已登录时，镜像必须属于当前账号才参与内容去重（镜像表不存每行的 userId，
        // 切换账号后旧行可能残留）。未登录时沿用「本地数据就是本机用户数据」的口径。
        val currentUser = currentUserId()
        val cacheOwner = cache.ownerId()
        val cacheRecords = if (currentUser == null || cacheOwner == null || cacheOwner == currentUser) {
            cache.contentCandidates(fromMs, toMs)
        } else {
            emptyList()
        }
        return queueRecords + cacheRecords
    }

    /** 云同步关闭时拒绝网络出口（[com.jianji.app.notification.BudgetNotifier] 等调用方按失败回退本地口径）。 */
    private suspend fun requireSyncEnabled() {
        if (!syncGate.isEnabled()) {
            throw ApiError.Business(ErrorCodes.LOCAL_SYNC_DISABLED, "云同步已关闭")
        }
    }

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
        // 分类随上传进服务端（wire 值）；换设备 / 重装后靠它恢复分类
        category = category.wire,
    )
}