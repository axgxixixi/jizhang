package com.jianji.app.data.db

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * 预算提醒设置 DAO。表小（最多两行），无需 JOIN 与事务编排：
 * 读一整个列表，写按键 upsert / delete。
 */
@Dao
interface BudgetDao {

    @Query("SELECT * FROM budget_settings")
    fun budgetFlow(): Flow<List<BudgetSettingEntity>>

    @Query("SELECT * FROM budget_settings")
    suspend fun snapshot(): List<BudgetSettingEntity>

    /** 保存（或覆盖）某类型的提醒配置。 */
    @Upsert
    suspend fun upsert(setting: BudgetSettingEntity)

    /** 关闭某类型的提醒（回到「未设置」）。 */
    @Query("DELETE FROM budget_settings WHERE kind = :kind")
    suspend fun delete(kind: String)

    /** 标记"本周期已提醒过"。[kind] 同时保证只在行仍存在时生效（被关闭后不会被复活）。 */
    @Query("UPDATE budget_settings SET last_notified_key = :key WHERE kind = :kind")
    suspend fun markNotified(kind: String, key: String)
}