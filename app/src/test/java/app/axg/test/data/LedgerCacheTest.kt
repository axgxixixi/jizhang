package app.axg.test.data

import app.axg.test.data.db.CacheMetaEntity
import app.axg.test.data.db.CacheRow
import app.axg.test.data.db.CachedTransactionEntity
import app.axg.test.data.db.LedgerCacheDao
import app.axg.test.network.SummaryDto
import app.axg.test.network.TransactionDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [LedgerCache] 的写入编排测试（手写 Fake DAO 替身）。
 *
 * 覆盖：保存窗口（只留最近 500 条）、meta 行从参数落位。
 * `replace` 事务的真实行为（清旧 → 插入 → 覆盖 meta 的原子性）依赖 SQLite，
 * 以真机验证为准。
 */
class LedgerCacheTest {

    private class FakeCacheDao : LedgerCacheDao {
        var items: List<CachedTransactionEntity> = emptyList()
        var meta: CacheMetaEntity? = null

        override fun cacheFlow(): Flow<List<CacheRow>> = flowOf(emptyList())

        override suspend fun snapshotRows(): List<CacheRow> = emptyList()

        override suspend fun insertAll(items: List<CachedTransactionEntity>) {
            this.items = items
        }

        override suspend fun deleteAllItems() {
            items = emptyList()
        }

        override suspend fun upsertMeta(meta: CacheMetaEntity) {
            this.meta = meta
        }
    }

    private fun dto(id: Long) = TransactionDto(
        id = id,
        clientKey = "k$id",
        amountCents = 100,
        direction = "expense",
        title = "t",
        source = "manual",
        occurredAt = id,
    )

    private val summary = SummaryDto(incomeCents = 500, expenseCents = 300, balanceCents = 200, count = 2)

    @Test
    fun `save 只保留最近 500 条`() = runBlocking {
        val dao = FakeCacheDao()
        LedgerCache(dao).save(3, (1L..600L).map(::dto), summary, 1_000, 2_000)

        assertEquals(500, dao.items.size)
        assertEquals("k1", dao.items.first().clientKey)
        assertEquals("k500", dao.items.last().clientKey)
    }

    @Test
    fun `save 把范围与汇总写入 meta`() = runBlocking {
        val dao = FakeCacheDao()
        LedgerCache(dao).save(3, listOf(dto(1)), summary, rangeStartMs = 1_000, rangeEndMs = 2_000)

        val meta = requireNotNull(dao.meta)
        assertEquals(3L, meta.userId)
        assertEquals(1_000L, meta.rangeStartMs)
        assertEquals(2_000L, meta.rangeEndMs)
        assertEquals(500L, meta.summaryIncomeCents)
        assertEquals(300L, meta.summaryExpenseCents)
        assertEquals(200L, meta.summaryBalanceCents)
        assertEquals(2, meta.summaryCount)
        assertTrue("fetchedAt 应为落盘时刻", meta.fetchedAt > 0)
    }
}