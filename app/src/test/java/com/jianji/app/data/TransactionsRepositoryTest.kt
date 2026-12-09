package com.jianji.app.data

import com.jianji.app.data.db.CacheMetaEntity
import com.jianji.app.data.db.CacheRow
import com.jianji.app.data.db.CachedTransactionEntity
import com.jianji.app.data.db.CategoryOverrideEntity
import com.jianji.app.data.db.CategoryRow
import com.jianji.app.data.db.ContentCandidateRow
import com.jianji.app.data.db.LedgerCacheDao
import com.jianji.app.data.db.PendingItemEntity
import com.jianji.app.data.db.PendingQueueDao
import com.jianji.app.data.db.QueueMetaEntity
import com.jianji.app.data.db.QueueRow
import com.jianji.app.data.ledger.Bounds
import com.jianji.app.data.ledger.LedgerEntry
import com.jianji.app.data.ledger.LedgerSource
import com.jianji.app.network.ApiError
import com.jianji.app.network.AuthApi
import com.jianji.app.network.BatchItemDto
import com.jianji.app.network.BatchUploadResultDto
import com.jianji.app.network.CaptchaDto
import com.jianji.app.network.CaptchaPoint
import com.jianji.app.network.CaptchaTokenDto
import com.jianji.app.network.ErrorCodes
import com.jianji.app.network.LedgerApi
import com.jianji.app.network.SessionDto
import com.jianji.app.network.SummaryDto
import com.jianji.app.network.TransactionDto
import com.jianji.app.network.TransactionPageDto
import com.jianji.app.network.TransactionStatsDto
import java.util.TimeZone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TransactionsRepository.buildView] 的缓存采用规则测试。
 *
 * 核心语义（本文件锁定的回归）：**未登录时本地缓存照常采用**。
 *
 * 列表（「最近记录」/账单页）走 [TransactionsRepository.billPage] → 本地镜像，
 * 从不校验归属；汇总如果只在已登录时采用缓存，登出 / 会话失效后就会出现
 * "列表有记录、汇总却为 0"的割裂。
 *
 * 归属校验只为**已登录**保留：换账号后、刷新覆盖前，旧账号的缓存不能当
 * 新账号的数据展示（防串账）。
 */
class TransactionsRepositoryTest {

    // ---------------- 测试替身 ----------------
    // buildView 是纯读的组装逻辑：它不触网、也不碰缓存/队列的持久化。
    // 除构造期必须返回 Flow 的两个方法外，其余全部以 error 标记——
    // 测试若意外走到那里会立刻暴露。

    private class FakeStorage(private val stored: StoredSession?) : SessionStorage {
        override suspend fun read(): StoredSession? = stored
        override suspend fun write(session: StoredSession) = error("测试替身不应被调用")
        override suspend fun clear() = error("测试替身不应被调用")
    }

    private class UnusedAuthApi : AuthApi {
        override suspend fun sendRegisterCode(email: String, captchaToken: String?) =
            error("测试替身不应被调用")

        override suspend fun register(email: String, password: String, code: String): SessionDto =
            error("测试替身不应被调用")

        override suspend fun login(email: String, password: String, captchaToken: String?): SessionDto =
            error("测试替身不应被调用")

        override suspend fun sendResetCode(email: String, captchaToken: String?) =
            error("测试替身不应被调用")

        override suspend fun resetPassword(email: String, code: String, newPassword: String): SessionDto =
            error("测试替身不应被调用")

        override suspend fun refresh(refreshToken: String): SessionDto = error("测试替身不应被调用")

        override suspend fun logout(refreshToken: String) = error("测试替身不应被调用")

        override suspend fun fetchCaptcha(): CaptchaDto = error("测试替身不应被调用")

        override suspend fun verifyCaptcha(captchaId: String, points: List<CaptchaPoint>): CaptchaTokenDto =
            error("测试替身不应被调用")
    }

    private class UnusedLedgerApi : LedgerApi {
        override suspend fun list(
            token: String,
            startMs: Long?,
            endMs: Long?,
            limit: Int,
            offset: Int,
        ): TransactionPageDto = error("测试替身不应被调用")

        override suspend fun summary(token: String, startMs: Long?, endMs: Long?): SummaryDto =
            error("测试替身不应被调用")

        override suspend fun stats(token: String, tzOffsetMinutes: Int): TransactionStatsDto =
            error("测试替身不应被调用")

        override suspend fun uploadBatch(token: String, items: List<BatchItemDto>): BatchUploadResultDto =
            error("测试替身不应被调用")

        override suspend fun updateCategory(token: String, id: Long, category: String): TransactionDto =
            error("测试替身不应被调用")

        override suspend fun delete(token: String, id: Long) = error("测试替身不应被调用")
    }

    private class UnusedCacheDao : LedgerCacheDao {
        // 构造 Repository 时会立即调用（Flow 的组合是惰性的，但 cacheFlow() 本身会被调）
        override fun cacheFlow(): Flow<List<CacheRow>> = flowOf(emptyList())

        override suspend fun snapshotRows(): List<CacheRow> = error("测试替身不应被调用")

        override suspend fun insertAll(items: List<CachedTransactionEntity>) =
            error("测试替身不应被调用")

        override suspend fun upsertMeta(meta: CacheMetaEntity) = error("测试替身不应被调用")

        override suspend fun categoriesByKeys(keys: Collection<String>): List<CategoryRow> =
            error("测试替身不应被调用")

        override suspend fun deleteByClientKeys(keys: Collection<String>) =
            error("测试替身不应被调用")

        override suspend fun updateCategory(clientKey: String, category: String) =
            error("测试替身不应被调用")

        override suspend fun pageRows(
            startMs: Long?,
            endMs: Long?,
            direction: String?,
            allCategories: Boolean,
            categories: Collection<String>,
            cursorMs: Long?,
            cursorKey: String?,
            limit: Int,
        ): List<CachedTransactionEntity> = error("测试替身不应被调用")

        override suspend fun countRows(
            startMs: Long?,
            endMs: Long?,
            direction: String?,
            allCategories: Boolean,
            categories: Collection<String>,
        ): Int = error("测试替身不应被调用")

        override suspend fun clientKeysAmong(
            keys: Collection<String>,
            startMs: Long?,
            endMs: Long?,
        ): List<String> = error("测试替身不应被调用")

        override suspend fun contentCandidates(
            fromMs: Long,
            toMs: Long,
        ): List<ContentCandidateRow> = error("测试替身不应被调用")

        override suspend fun metaUserId(): Long? = error("测试替身不应被调用")

        override suspend fun upsertOverrides(items: List<CategoryOverrideEntity>) =
            error("测试替身不应被调用")

        override suspend fun overridesByKeys(keys: Collection<String>): List<CategoryRow> =
            error("测试替身不应被调用")

        override suspend fun deleteOverridesByKeys(keys: Collection<String>) =
            error("测试替身不应被调用")

        override suspend fun countAll(): Int = error("测试替身不应被调用")

        override suspend fun deleteOldest(limit: Int) = error("测试替身不应被调用")
    }

    private class UnusedQueueDao : PendingQueueDao {
        // 同 UnusedCacheDao.cacheFlow：构造期会被调用一次
        override fun queueFlow(): Flow<List<QueueRow>> = flowOf(emptyList())

        override suspend fun snapshotRows(): List<QueueRow> = error("测试替身不应被调用")

        override suspend fun ensureMetaRow(row: QueueMetaEntity) = error("测试替身不应被调用")

        override suspend fun insertIgnore(item: PendingItemEntity): Long =
            error("测试替身不应被调用")

        override suspend fun count(): Int = error("测试替身不应被调用")

        override suspend fun deleteOldest(limit: Int) = error("测试替身不应被调用")

        override suspend fun addDropped(delta: Int) = error("测试替身不应被调用")

        override suspend fun deleteByKeys(keys: Collection<String>) = error("测试替身不应被调用")

        override suspend fun updateCategory(clientKey: String, category: String) =
            error("测试替身不应被调用")

        override suspend fun claimOrphans(userId: Long) = error("测试替身不应被调用")
    }

    // ---------------- 夹具 ----------------

    private val bounds = Bounds(startMs = 1_000L, endMs = 2_000L)
    private val zone: TimeZone = TimeZone.getDefault()

    /** 构造仓库：[syncEnabled] 控制云同步闸门（默认开启）。 */
    private suspend fun repository(
        session: StoredSession?,
        syncEnabled: Boolean = true,
    ): TransactionsRepository {
        val manager = SessionManager(
            storage = FakeStorage(session),
            api = UnusedAuthApi(),
            scope = CoroutineScope(Dispatchers.Unconfined),
        )
        manager.awaitRestored()
        return TransactionsRepository(
            sessionManager = manager,
            api = UnusedLedgerApi(),
            cache = LedgerCache(UnusedCacheDao()),
            queue = PendingQueue(UnusedQueueDao()),
            syncGate = { syncEnabled },
        )
    }

    private fun sessionOf(userId: Long) = StoredSession(
        userId = userId,
        email = "a@b.com",
        accessToken = "access",
        refreshToken = "refresh",
        expiresAt = System.currentTimeMillis() + 60 * 60_000,
    )

    private fun dto(key: String, amountCents: Long, occurredAt: Long = 1_500L) = TransactionDto(
        id = 1L,
        clientKey = key,
        amountCents = amountCents,
        direction = "expense",
        title = "t",
        source = "manual",
        occurredAt = occurredAt,
    )

    private fun pendingItem(key: String, userId: Long, amountCents: Long) = PendingItem(
        clientKey = key,
        userId = userId,
        amountCents = amountCents,
        direction = "expense",
        title = "t",
        source = "manual",
        occurredAt = 1_500L,
    )

    private fun cacheOf(
        userId: Long,
        items: List<TransactionDto> = emptyList(),
        summary: SummaryDto? = null,
        startMs: Long = 1_000L,
        endMs: Long = 2_000L,
    ) = LedgerCacheState(
        userId = userId,
        items = items,
        summary = summary,
        rangeStartMs = startMs,
        rangeEndMs = endMs,
    )

    private val oneExpense = SummaryDto(
        incomeCents = 0,
        expenseCents = 1_234,
        balanceCents = -1_234,
        count = 1,
    )

    // ---------------- 未登录：本地数据照常展示 ----------------

    /**
     * 登出 / 会话失效后，历史记录仍在账单页与「最近记录」里（本地镜像），
     * 汇总也必须跟着显示——修复前这里会得到 0。
     */
    @Test
    fun `未登录时照常采用本地缓存——列表有记录，汇总不为 0`() = runBlocking {
        val repo = repository(session = null)
        // 缓存属于旧账号（登出前刷的）——未登录仍要展示
        val cache = cacheOf(userId = 7, items = listOf(dto("k1", 1_234)), summary = oneExpense)

        val view = repo.buildView(cache, PendingQueueState(), bounds, zone)

        assertEquals(1_234L, view.expenseCents)
        assertEquals(1, view.count)
    }

    /** 未登录期间记的账（未归属队列）在缓存不可用时仍计入汇总。 */
    @Test
    fun `未登录时未归属的队列条目计入汇总`() = runBlocking {
        val repo = repository(session = null)
        val cache = cacheOf(userId = 0, startMs = 0, endMs = 0)
        val queue = PendingQueueState(items = listOf(pendingItem("k1", ORPHAN_USER_ID, 500)))

        val view = repo.buildView(cache, queue, bounds, zone)

        assertEquals(500L, view.expenseCents)
        assertEquals(1, view.count)
    }

    /** 采用缓存后，队列里同 clientKey 的副本（服务端版本胜）不能重复计入。 */
    @Test
    fun `未登录采用缓存时同 key 的队列副本不重复计入`() = runBlocking {
        val repo = repository(session = null)
        val cache = cacheOf(userId = 7, items = listOf(dto("k1", 1_234)), summary = oneExpense)
        val queue = PendingQueueState(items = listOf(pendingItem("k1", ORPHAN_USER_ID, 1_234)))

        val view = repo.buildView(cache, queue, bounds, zone)

        assertEquals(1_234L, view.expenseCents)
        assertEquals(1, view.count)
    }

    // ---------------- 已登录：归属校验（防串账） ----------------

    /** 已登录且缓存属于本人：照常采用。 */
    @Test
    fun `已登录且缓存属于当前账号时照常采用`() = runBlocking {
        val repo = repository(session = sessionOf(7))
        val cache = cacheOf(userId = 7, items = listOf(dto("k1", 1_234)), summary = oneExpense)

        val view = repo.buildView(cache, PendingQueueState(), bounds, zone)

        assertEquals(1_234L, view.expenseCents)
        assertEquals(1, view.count)
    }

    /** 换账号后、刷新覆盖前：旧账号的缓存不能当新账号的数据展示（防串账）。 */
    @Test
    fun `已登录但缓存属于别的账号时不采用`() = runBlocking {
        val repo = repository(session = sessionOf(8))
        val cache = cacheOf(userId = 7, items = listOf(dto("k1", 1_234)), summary = oneExpense)

        val view = repo.buildView(cache, PendingQueueState(), bounds, zone)

        assertEquals(0L, view.expenseCents)
        assertEquals(0, view.count)
    }

    // ---------------- 范围校验（未登录也不豁免） ----------------

    /**
     * 缓存区间与当前筛选不一致时不展示（免得"切到本月却显示上月数字"）。
     * 未登录时同样成立——「最近记录」/账单页此时也没有本月镜像行，两处一致。
     */
    @Test
    fun `范围不一致时不采用缓存`() = runBlocking {
        val repo = repository(session = null)
        val cache = cacheOf(
            userId = 7,
            items = listOf(dto("k1", 1_234)),
            summary = oneExpense,
            startMs = 5_000L,
            endMs = 6_000L,
        )

        val view = repo.buildView(cache, PendingQueueState(), bounds, zone)

        assertEquals(0L, view.expenseCents)
        assertEquals(0, view.count)
    }

    // ---------------- 云同步闸门 ----------------

    /** 云同步关闭：flush 不联网、队列保留（重新开启后由 kick 自动补传）。 */
    @Test
    fun `云同步关闭时 flushPending 返回 SyncDisabled`() = runBlocking {
        val repo = repository(session = sessionOf(7), syncEnabled = false)

        assertEquals(FlushResult.SyncDisabled, repo.flushPending())
    }

    /** 云同步关闭：删除已同步的记录被拒绝——避免"本地删了、云端还在，下次同步又被拉回来"。 */
    @Test
    fun `云同步关闭时删除已同步记录被拒绝`() = runBlocking {
        val repo = repository(session = sessionOf(7), syncEnabled = false)
        val synced = LedgerEntry(
            clientKey = "k1",
            serverId = 1L,
            amountCents = 100,
            isIncome = false,
            title = "t",
            source = LedgerSource.MANUAL,
            sourceApp = "",
            note = "",
            occurredAt = 1_500L,
            pendingUpload = false,
            origin = "manual",
            rawText = "",
        )

        val error = runCatching { repo.delete(synced) }.exceptionOrNull()

        assertTrue("应抛出本地拒绝错误", error is ApiError.Business)
        assertEquals(ErrorCodes.LOCAL_SYNC_DISABLED, (error as ApiError.Business).code)
    }
}