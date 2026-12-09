package com.jianji.app.data

import com.jianji.app.data.db.CacheMetaEntity
import com.jianji.app.data.db.CacheRow
import com.jianji.app.data.db.CachedTransactionEntity
import com.jianji.app.data.db.CategoryOverrideEntity
import com.jianji.app.data.db.CategoryRow
import com.jianji.app.data.db.ContentCandidateRow
import com.jianji.app.data.db.LedgerCacheDao
import com.jianji.app.data.ledger.BillCategory
import com.jianji.app.data.ledger.Bounds
import com.jianji.app.network.SummaryDto
import com.jianji.app.network.TransactionDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [LedgerCache] 的写入编排测试（手写 Fake DAO 替身）。
 *
 * 覆盖：按 clientKey 合并写入、分类回填（覆盖表 ∪ 缓存旧行，刷新不抹本地分类）、
 * 显式分类固化、新行按 origin 回落、meta 落位、镜像刷新不动 meta。
 * `merge` 事务的真实 SQL 行为（同 key 删旧插新、超限裁旧的原子性）依赖 SQLite，
 * 以真机验证为准。
 */
class LedgerCacheTest {

    private class FakeCacheDao : LedgerCacheDao {
        /** 模拟条目表：clientKey → 实体 */
        val rows = LinkedHashMap<String, CachedTransactionEntity>()

        /** 模拟覆盖表：clientKey → wire */
        val overrides = LinkedHashMap<String, String>()

        var meta: CacheMetaEntity? = null

        override fun cacheFlow(): Flow<List<CacheRow>> = flowOf(emptyList())

        override suspend fun snapshotRows(): List<CacheRow> = emptyList()

        override suspend fun insertAll(items: List<CachedTransactionEntity>) {
            items.forEach { rows[it.clientKey] = it }
        }

        override suspend fun upsertMeta(meta: CacheMetaEntity) {
            this.meta = meta
        }

        override suspend fun categoriesByKeys(keys: Collection<String>): List<CategoryRow> =
            keys.mapNotNull { key -> rows[key]?.let { CategoryRow(key, it.category) } }

        override suspend fun deleteByClientKeys(keys: Collection<String>) {
            keys.forEach { rows.remove(it) }
        }

        /** 记录镜像行改分类调用，供「待确认 → 具体分类」的编排测试断言。 */
        val categoryUpdates = mutableListOf<Pair<String, String>>()

        override suspend fun updateCategory(clientKey: String, category: String) {
            categoryUpdates += clientKey to category
            rows[clientKey]?.let { rows[clientKey] = it.copy(category = category) }
        }

        override suspend fun upsertOverrides(items: List<CategoryOverrideEntity>) {
            items.forEach { overrides[it.clientKey] = it.category }
        }

        override suspend fun overridesByKeys(keys: Collection<String>): List<CategoryRow> =
            keys.mapNotNull { key -> overrides[key]?.let { CategoryRow(key, it) } }

        override suspend fun deleteOverridesByKeys(keys: Collection<String>) {
            keys.forEach { overrides.remove(it) }
        }

        override suspend fun countAll(): Int = rows.size

        override suspend fun deleteOldest(limit: Int) = Unit

        override suspend fun pageRows(
            startMs: Long?,
            endMs: Long?,
            direction: String?,
            allCategories: Boolean,
            categories: Collection<String>,
            cursorMs: Long?,
            cursorKey: String?,
            limit: Int,
        ): List<CachedTransactionEntity> = emptyList()

        override suspend fun countRows(
            startMs: Long?,
            endMs: Long?,
            direction: String?,
            allCategories: Boolean,
            categories: Collection<String>,
        ): Int = 0

        /** clientKeysAmong 的调用次数（验证调用方「队列为空不查镜像」的短路）。 */
        var clientKeysAmongCalls = 0

        override suspend fun clientKeysAmong(
            keys: Collection<String>,
            startMs: Long?,
            endMs: Long?,
        ): List<String> {
            clientKeysAmongCalls++
            return keys.filter { key ->
                val row = rows[key]
                row != null &&
                    (startMs == null || row.occurredAt >= startMs) &&
                    (endMs == null || row.occurredAt < endMs)
            }
        }

        override suspend fun contentCandidates(
            fromMs: Long,
            toMs: Long,
        ): List<ContentCandidateRow> =
            rows.values
                .filter { it.occurredAt in fromMs..toMs }
                .map {
                    ContentCandidateRow(
                        clientKey = it.clientKey,
                        source = it.source,
                        amountCents = it.amountCents,
                        direction = it.direction,
                        title = it.title,
                        occurredAt = it.occurredAt,
                    )
                }

        override suspend fun metaUserId(): Long? = meta?.userId

        /** 覆盖默认实现：Fake 里直接做「按 key 覆盖」，SQL 的排序裁剪以真机为准。 */
        override suspend fun merge(
            items: List<CachedTransactionEntity>,
            meta: CacheMetaEntity?,
            maxRows: Int,
        ) {
            items.forEach { rows[it.clientKey] = it }
            meta?.let { upsertMeta(it) }
        }
    }

    private fun dto(
        id: Long,
        origin: String = "notification",
        category: String? = null,
    ) = TransactionDto(
        id = id,
        clientKey = "k$id",
        amountCents = 100,
        direction = "expense",
        title = "t",
        source = "manual",
        occurredAt = id,
        origin = origin,
        category = category,
    )

    private val summary = SummaryDto(incomeCents = 500, expenseCents = 300, balanceCents = 200, count = 2)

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

    @Test
    fun `刷新时保留本地已有分类`() = runBlocking {
        val dao = FakeCacheDao()
        val cache = LedgerCache(dao)
        // 首次写入带着显式分类（服务端将来下发 / 本地已有值时同路径）
        cache.save(3, listOf(dto(1, category = "food")), summary, 0, 0)
        assertEquals("food", dao.rows["k1"]?.category)

        // 服务端刷新回来（当前没有 category 字段）——本地分类不能被抹掉
        cache.save(3, listOf(dto(1)), summary, 0, 0)
        assertEquals("food", dao.rows["k1"]?.category)
    }

    @Test
    fun `固化后的分类在上传出队后仍能回填`() = runBlocking {
        val dao = FakeCacheDao()
        val cache = LedgerCache(dao)
        // 手动记账：分类随队列上传成功时固化，随后队列删除
        cache.rememberCategories(mapOf("k1" to BillCategory.FOOD))
        assertEquals("food", dao.overrides["k1"])

        // 刷新拉回（队列已无此条、缓存也没有旧行）→ 从覆盖表回填
        cache.save(3, listOf(dto(1, origin = "manual")), summary, 0, 0)
        assertEquals("food", dao.rows["k1"]?.category)
    }

    @Test
    fun `覆盖表优先于缓存旧行`() = runBlocking {
        val dao = FakeCacheDao()
        val cache = LedgerCache(dao)
        cache.save(3, listOf(dto(1, category = "shop")), summary, 0, 0)
        cache.rememberCategories(mapOf("k1" to BillCategory.FOOD))

        cache.save(3, listOf(dto(1)), summary, 0, 0)
        assertEquals("food", dao.rows["k1"]?.category)
    }

    @Test
    fun `新行分类按 origin 回落`() = runBlocking {
        val dao = FakeCacheDao()
        LedgerCache(dao).save(
            3,
            listOf(dto(1, origin = "manual"), dto(2, origin = "notification")),
            summary,
            0,
            0,
        )

        assertEquals("other", dao.rows["k1"]?.category)
        assertEquals("pending", dao.rows["k2"]?.category)
    }

    @Test
    fun `待确认不写入覆盖表`() = runBlocking {
        val dao = FakeCacheDao()
        LedgerCache(dao).rememberCategories(
            mapOf("k1" to BillCategory.PENDING, "k2" to BillCategory.RED),
        )
        assertEquals(setOf("k2"), dao.overrides.keys)
    }

    @Test
    fun `镜像刷新只补条目不动 meta`() = runBlocking {
        val dao = FakeCacheDao()
        val cache = LedgerCache(dao)
        cache.save(3, listOf(dto(1)), summary, 1_000, 2_000)
        val before = dao.meta

        cache.mergeIntoMirror(listOf(dto(2)))
        assertEquals(before, dao.meta)
        assertEquals(setOf("k1", "k2"), dao.rows.keys)
    }

    @Test
    fun `按 key 删除同时清掉覆盖行`() = runBlocking {
        val dao = FakeCacheDao()
        val cache = LedgerCache(dao)
        cache.save(3, listOf(dto(1), dto(2)), summary, 0, 0)
        cache.rememberCategories(mapOf("k1" to BillCategory.SHOP, "k2" to BillCategory.FUN))

        cache.deleteByClientKeys(setOf("k1"))
        assertEquals(setOf("k2"), dao.rows.keys)
        assertEquals(setOf("k2"), dao.overrides.keys)
    }

    @Test
    fun `改分类同时更新镜像行与覆盖表`() = runBlocking {
        val dao = FakeCacheDao()
        val cache = LedgerCache(dao)
        cache.save(3, listOf(dto(1)), summary, 0, 0)

        cache.updateCategory("k1", BillCategory.FOOD)

        assertEquals("food", dao.rows["k1"]?.category)
        // 覆盖表必须一起写：否则下一次刷新会被服务端下发值改回去
        assertEquals("food", dao.overrides["k1"])
    }

    @Test
    fun `改分类对不在镜像里的记录仍写覆盖表`() = runBlocking {
        val dao = FakeCacheDao()
        val cache = LedgerCache(dao)

        // 记录可能只是被镜像容量裁掉了；覆盖表让刷新回填时仍用用户选的分类
        cache.updateCategory("gone", BillCategory.SHOP)

        assertEquals(listOf("gone" to "shop"), dao.categoryUpdates)
        assertEquals("shop", dao.overrides["gone"])
    }

    @Test
    fun `改分类忽略待确认`() = runBlocking {
        val dao = FakeCacheDao()
        val cache = LedgerCache(dao)
        cache.save(3, listOf(dto(1)), summary, 0, 0)

        cache.updateCategory("k1", BillCategory.PENDING)

        assertEquals(emptyList<Pair<String, String>>(), dao.categoryUpdates)
        assertEquals(emptyMap<String, String>(), dao.overrides)
    }

    @Test
    fun `clientKeysAmong 只返回镜像里存在且在区间内的 key`() = runBlocking {
        val dao = FakeCacheDao()
        val cache = LedgerCache(dao)
        // dto(n) 的 occurredAt = n
        cache.save(3, listOf(dto(1), dto(2)), summary, 0, 0)

        // k1 在区间内；k2 在区间外（occurredAt=2 >= endMs=2）；missing 不在镜像
        assertEquals(
            setOf("k1"),
            cache.clientKeysAmong(listOf("k1", "k2", "missing"), Bounds(startMs = 0, endMs = 2)),
        )
    }

    @Test
    fun `clientKeysAmong 空集合不查库`() = runBlocking {
        val dao = FakeCacheDao()
        val cache = LedgerCache(dao)
        cache.save(3, listOf(dto(1)), summary, 0, 0)

        assertEquals(emptySet<String>(), cache.clientKeysAmong(emptyList(), Bounds(null, null)))
        assertEquals(0, dao.clientKeysAmongCalls)
    }

    @Test
    fun `clientKeysAmong 超过 500 个 key 时按批查询并取并集`() = runBlocking {
        val dao = FakeCacheDao()
        val cache = LedgerCache(dao)
        val ids = 1L..1001L
        val keys = ids.map { "k$it" }
        cache.save(3, ids.map { dto(it) }, summary, 0, 0)

        val found = cache.clientKeysAmong(keys, Bounds(null, null))

        assertEquals(keys.toSet(), found)
        // 1001 个 key 按 500 一批 → 3 次查询（SQLite 绑定变量上限 999，必须分批）
        assertEquals(3, dao.clientKeysAmongCalls)
    }
}