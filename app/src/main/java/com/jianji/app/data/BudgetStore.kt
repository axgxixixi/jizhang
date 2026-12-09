package com.jianji.app.data

import com.jianji.app.data.budget.BudgetKind
import com.jianji.app.data.budget.BudgetSetting
import com.jianji.app.data.db.BudgetDao
import com.jianji.app.data.db.toBudgetSettings
import com.jianji.app.data.db.toEntity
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

    /**
     * 用服务端下发的设置**补齐本地没有的项**（换设备 / 重装后的恢复路径）。
     *
     * 保守合并：本地已有的项一律不覆盖——那可能是本机刚改过、还没同步上去的
     * 值，覆盖它等于把用户刚做的事丢掉。服务端在这里只当备份。
     *
     * 写入一律清空 `lastNotifiedKey`：它是按**设备本地时区**算出的提醒去重状态，
     * 不参与同步；清空也允许按新条件重新评估一次当前周期（与 [save] 的语义一致）。
     *
     * @return 实际写入的项数（0 = 本地已齐 / 下发为空）
     */
    suspend fun mergeFromServer(settings: Collection<BudgetSetting>): Int {
        val known = snapshot().keys.toMutableSet()
        var merged = 0
        settings.distinctBy { it.kind }.forEach { setting ->
            // add 返回 false = 本地已有（或下发里重复），跳过
            if (!known.add(setting.kind)) return@forEach
            save(setting.copy(lastNotifiedKey = ""))
            merged++
        }
        return merged
    }

    /** 标记某项"本周期已提醒过"（提醒成功后由检查器调用）。 */
    suspend fun markNotified(kind: BudgetKind, periodKey: String) {
        dao.markNotified(kind.wire, periodKey)
    }
}