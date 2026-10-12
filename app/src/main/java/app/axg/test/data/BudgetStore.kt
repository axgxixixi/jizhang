package app.axg.test.data

import app.axg.test.data.budget.BudgetKind
import app.axg.test.data.budget.BudgetSetting
import app.axg.test.data.db.BudgetDao
import app.axg.test.data.db.toBudgetSettings
import app.axg.test.data.db.toEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 预算提醒设置的读写封装（Room 存储，表最多两行：支出 / 收入各一条）。
 *
 * **行的存在性即"已启用"**：保存 = upsert；关闭提醒 = 删除该行。
 * 每一项各自独立（周期 / 金额 / 阈值互不影响）。
 */
class BudgetStore(private val dao: BudgetDao) {

    /** 当前全部配置（kind 为键，缺失 = 该项未设置）。 */
    val flow: Flow<Map<BudgetKind, BudgetSetting>> =
        dao.budgetFlow().map { it.toBudgetSettings() }

    suspend fun snapshot(): Map<BudgetKind, BudgetSetting> =
        dao.snapshot().toBudgetSettings()

    /**
     * 保存一项配置。刻意**不保留旧的 lastNotifiedKey**（toEntity 里天然清空）：
     * 触发条件变了，应允许按新条件重新评估一次当前周期。
     */
    suspend fun save(setting: BudgetSetting) {
        dao.upsert(setting.toEntity())
    }

    /** 关闭某项提醒（回到「未设置」）。 */
    suspend fun remove(kind: BudgetKind) {
        dao.delete(kind.wire)
    }

    /** 标记某项"本周期已提醒过"（提醒成功后由检查器调用）。 */
    suspend fun markNotified(kind: BudgetKind, periodKey: String) {
        dao.markNotified(kind.wire, periodKey)
    }
}