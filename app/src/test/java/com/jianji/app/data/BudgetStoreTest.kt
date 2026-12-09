package com.jianji.app.data

import com.jianji.app.data.budget.BudgetKind
import com.jianji.app.data.budget.BudgetPeriod
import com.jianji.app.data.budget.BudgetSetting
import com.jianji.app.data.db.BudgetDao
import com.jianji.app.data.db.BudgetSettingEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [BudgetStore] 的编排测试（手写 Fake DAO，与 PendingQueueTest 同风格）。
 *
 * 重点锁住 [BudgetStore.mergeFromServer] 的保守合并语义：只补本地没有的项、
 * 绝不覆盖本地已有值——这是"服务端只当备份"的全部实现。
 */
class BudgetStoreTest {

    private class FakeBudgetDao : BudgetDao {
        val rows = LinkedHashMap<String, BudgetSettingEntity>()

        override fun budgetFlow(): Flow<List<BudgetSettingEntity>> = flowOf(rows.values.toList())

        override suspend fun snapshot(): List<BudgetSettingEntity> = rows.values.toList()

        override suspend fun upsert(setting: BudgetSettingEntity) {
            rows[setting.kind] = setting
        }

        override suspend fun delete(kind: String) {
            rows.remove(kind)
        }

        override suspend fun markNotified(kind: String, key: String) {
            rows[kind]?.let { rows[kind] = it.copy(lastNotifiedKey = key) }
        }
    }

    private fun setting(
        kind: BudgetKind,
        amountCents: Long,
        period: BudgetPeriod = BudgetPeriod.MONTHLY,
        threshold: Int = 90,
        lastNotifiedKey: String = "",
    ) = BudgetSetting(
        kind = kind,
        amountCents = amountCents,
        period = period,
        threshold = threshold,
        lastNotifiedKey = lastNotifiedKey,
    )

    @Test
    fun `mergeFromServer 本地为空时全量恢复`() = runBlocking {
        val store = BudgetStore(FakeBudgetDao())

        val merged = store.mergeFromServer(
            listOf(
                setting(BudgetKind.EXPENSE, 300_000),
                setting(BudgetKind.INCOME, 500_000, threshold = 80),
            )
        )

        assertEquals(2, merged)
        val local = store.snapshot()
        assertEquals(300_000L, local.getValue(BudgetKind.EXPENSE).amountCents)
        assertEquals(80, local.getValue(BudgetKind.INCOME).threshold)
    }

    @Test
    fun `mergeFromServer 不覆盖本地已有的项`() = runBlocking {
        val store = BudgetStore(FakeBudgetDao())
        store.save(setting(BudgetKind.EXPENSE, 100_000, threshold = 70))

        val merged = store.mergeFromServer(
            listOf(
                setting(BudgetKind.EXPENSE, 300_000),
                setting(BudgetKind.INCOME, 500_000),
            )
        )

        assertEquals(1, merged)
        val local = store.snapshot()
        assertEquals(
            "本机未上传的修改必须原样保留",
            100_000L,
            local.getValue(BudgetKind.EXPENSE).amountCents,
        )
        assertEquals(70, local.getValue(BudgetKind.EXPENSE).threshold)
        assertEquals(500_000L, local.getValue(BudgetKind.INCOME).amountCents)
    }

    @Test
    fun `mergeFromServer 下发重复 kind 只写一次`() = runBlocking {
        val store = BudgetStore(FakeBudgetDao())

        val merged = store.mergeFromServer(
            listOf(
                setting(BudgetKind.EXPENSE, 100_000),
                setting(BudgetKind.EXPENSE, 200_000),
            )
        )

        assertEquals(1, merged)
        assertEquals(100_000L, store.snapshot().getValue(BudgetKind.EXPENSE).amountCents)
    }

    @Test
    fun `mergeFromServer 写入清空提醒去重状态`() = runBlocking {
        val store = BudgetStore(FakeBudgetDao())

        store.mergeFromServer(
            listOf(setting(BudgetKind.EXPENSE, 100_000, lastNotifiedKey = "其他设备的 key"))
        )

        // 去重状态按设备本地时区算，绝不能随服务端进来——否则提醒会被别的设备压制
        assertEquals("", store.snapshot().getValue(BudgetKind.EXPENSE).lastNotifiedKey)
    }
}