package com.jianji.app.data.db

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey

/**
 * 预算提醒设置表。每种类型（支出 / 收入）最多一行，**行的存在性即"已启用"**：
 * 保存 = upsert，关闭提醒 = 删除该行（回到「未设置」）。
 *
 * [kind] 直接做主键（"expense" / "income"，与记录的 direction 同一套 wire 值）；
 * [lastNotifiedKey] 记录最近提醒过的周期起点毫秒串，用于"同一周期只提醒一次"。
 */
@Entity(tableName = "budget_settings")
data class BudgetSettingEntity(
    @PrimaryKey val kind: String,
    @ColumnInfo(name = "amount_cents") val amountCents: Long,
    val period: String,
    val threshold: Int,
    @ColumnInfo(name = "last_notified_key") val lastNotifiedKey: String = "",
)