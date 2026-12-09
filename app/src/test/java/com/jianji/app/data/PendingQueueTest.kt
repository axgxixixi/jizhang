package com.jianji.app.data

import com.jianji.app.data.db.PendingItemEntity
import com.jianji.app.data.db.PendingQueueDao
import com.jianji.app.data.db.QueueMetaEntity
import com.jianji.app.data.db.QueueRow
import com.jianji.app.data.db.toEntity
import com.jianji.app.data.ledger.BillCategory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PendingQueue] 的编排层测试（手写 Fake DAO 替身，与 SessionManagerTest 的替身风格一致）。
 *
 * 幂等短路、超限丢最旧、空集合短路这些分支都在 Kotlin 一侧的
 * `PendingQueueDao.appendAndTrim` / [PendingQueue.removeAll] 里，用 Fake 可以
 * 在 JVM 里直接跑并检查调用序列；**不覆盖** DAO 中 SQL 语句自身的真实语义
 * （INSERT OR IGNORE 冲突时是否返回 -1、DELETE ... LIMIT 是否真删最旧）——
 * 那部分依赖 SQLite，以真机验证为准。
 */
class PendingQueueTest {

    private class FakeQueueDao : PendingQueueDao {
        /** 插入序敏感的队列内容（真实实现里是自增 seq 的排序）。 */
        val items = LinkedHashMap<String, PendingItemEntity>()
        var metaCreated = false
        var dropped = 0
        var deleteByKeysCalls = 0
        var lastDeleteOldestLimit = 0

        override fun queueFlow(): Flow<List<QueueRow>> = flowOf(emptyList())

        override suspend fun snapshotRows(): List<QueueRow> = emptyList()

        override suspend fun ensureMetaRow(row: QueueMetaEntity) {
            metaCreated = true
        }

        override suspend fun insertIgnore(item: PendingItemEntity): Long =
            if (items.containsKey(item.clientKey)) {
                -1L // 真实语义：唯一索引冲突时不入库
            } else {
                items[item.clientKey] = item
                items.size.toLong()
            }

        override suspend fun count(): Int = items.size

        override suspend fun deleteOldest(limit: Int) {
            lastDeleteOldestLimit = limit
            repeat(limit) { items.remove(items.keys.first()) }
        }

        override suspend fun addDropped(delta: Int) {
            dropped += delta
        }

        override suspend fun deleteByKeys(keys: Collection<String>) {
            deleteByKeysCalls++
            keys.forEach(items::remove)
        }

        /** 记录改分类调用，供「待确认 → 具体分类」的编排测试断言。 */
        val categoryUpdates = mutableListOf<Pair<String, String>>()

        override suspend fun updateCategory(clientKey: String, category: String) {
            categoryUpdates += clientKey to category
            items[clientKey]?.let { items[clientKey] = it.copy(category = category) }
        }

        override suspend fun claimOrphans(userId: Long) = Unit
    }

    private fun item(key: String) = PendingItem(
        clientKey = key,
        userId = 3,
        amountCents = 100,
        direction = "expense",
        title = "t",
        source = "wechat",
        occurredAt = 0L,
    )

    @Test
    fun `append 幂等：同 key 二次入队不丢最旧也不累计 dropped`() = runBlocking {
        val dao = FakeQueueDao()
        val queue = PendingQueue(dao)

        queue.append(item("k1"))
        queue.append(item("k1"))

        assertEquals(1, dao.items.size)
        assertEquals(0, dao.dropped)
        assertEquals(0, dao.lastDeleteOldestLimit) // 重复入队绝不能顺带触发删除
        assertTrue("append 过就必须有 meta 行（读路径 JOIN 的不变量）", dao.metaCreated)
    }

    @Test
    fun `append 超限丢最旧并累计 dropped`() = runBlocking {
        val dao = FakeQueueDao()
        // 与 PendingQueue.kt 的 MAX_ITEMS（1000）一致
        repeat(1000) { dao.items["old$it"] = item("old$it").toEntity() }
        val queue = PendingQueue(dao)

        queue.append(item("new"))

        assertEquals("new", dao.items.keys.last())
        assertEquals(1000, dao.items.size)
        assertEquals(1, dao.lastDeleteOldestLimit)
        assertEquals(1, dao.dropped)
        assertFalse("丢的必须是最旧的一条", dao.items.containsKey("old0"))
    }

    @Test
    fun `removeAll 空集合是空操作`() = runBlocking {
        val dao = FakeQueueDao()
        val queue = PendingQueue(dao)
        queue.append(item("k1"))

        queue.removeAll(emptySet())

        // 空集合绝不能进 SQL——`IN ()` 是语法错误，真机上会直接抛
        assertEquals(0, dao.deleteByKeysCalls)
        assertEquals(1, dao.items.size)
    }

    @Test
    fun `removeAll 只删指定 key`() = runBlocking {
        val dao = FakeQueueDao()
        val queue = PendingQueue(dao)
        queue.append(item("k1"))
        queue.append(item("k2"))

        queue.removeAll(setOf("k1"))

        assertEquals(1, dao.deleteByKeysCalls)
        assertEquals(setOf("k2"), dao.items.keys)
    }

    @Test
    fun `updateCategory 写入新分类`() = runBlocking {
        val dao = FakeQueueDao()
        val queue = PendingQueue(dao)
        queue.append(item("k1"))

        queue.updateCategory("k1", BillCategory.FOOD)

        assertEquals(listOf("k1" to "food"), dao.categoryUpdates)
        assertEquals("food", dao.items["k1"]?.category)
    }

    @Test
    fun `updateCategory 忽略待确认`() = runBlocking {
        val dao = FakeQueueDao()
        val queue = PendingQueue(dao)
        queue.append(item("k1"))

        queue.updateCategory("k1", BillCategory.PENDING)

        // 「待确认」是缺省语义，不是一次"设置"——不能写库
        assertEquals(emptyList<Pair<String, String>>(), dao.categoryUpdates)
    }
}