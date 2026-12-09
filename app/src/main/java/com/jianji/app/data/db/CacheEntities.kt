package com.jianji.app.data.db

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

/**
 * 列表缓存行（替代原 LedgerCache 单 key JSON 里的 items）。
 *
 * [seq] 自增主键 = 插入序，保持列表顺序稳定；[serverId] 是服务端 id
 * （**不加唯一索引**——缓存整体替换，加约束只会在服务端返回重复 id 时报错，
 * 它本来也不是本表的键）。
 *
 * [category] 是本地分类（服务端还没有这个字段）。索引服务于账单页的
 * keyset 分页（occurred_at）、合并写入前的回填查询与按 key 删除（client_key）。
 */
@Entity(
    tableName = "cached_transactions",
    indices = [
        Index(value = ["occurred_at"]),
        Index(value = ["client_key"]),
        Index(value = ["category"]),
    ],
)
data class CachedTransactionEntity(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    @ColumnInfo(name = "server_id") val serverId: Long,
    @ColumnInfo(name = "client_key") val clientKey: String,
    @ColumnInfo(name = "amount_cents") val amountCents: Long,
    val direction: String,
    val title: String,
    val source: String,
    @ColumnInfo(name = "source_app") val sourceApp: String,
    val note: String,
    @ColumnInfo(name = "occurred_at") val occurredAt: Long,
    val origin: String,
    @ColumnInfo(name = "raw_text") val rawText: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /**
     * 分类 wire 值（BillCategory.wire）。
     * DEFAULT 与 MIGRATION_2_3 的 ADD COLUMN 逐字一致（Room 打开库时逐列校验）。
     */
    @ColumnInfo(defaultValue = "'pending'") val category: String,
)

/**
 * 缓存元数据（单行 id=0）。
 *
 * [userId]/[rangeStartMs]/[rangeEndMs] 是 `buildView` 的归属 + 范围校验依据
 * （范围对不上的缓存不能被当作当前筛选的数据展示）。
 * summary 四列**同写同空**：全 null = 没有汇总（对应 `SummaryDto?`）。
 */
@Entity(tableName = "cache_meta")
data class CacheMetaEntity(
    @PrimaryKey val id: Long = 0,
    @ColumnInfo(name = "user_id") val userId: Long,
    @ColumnInfo(name = "range_start_ms") val rangeStartMs: Long,
    @ColumnInfo(name = "range_end_ms") val rangeEndMs: Long,
    @ColumnInfo(name = "fetched_at") val fetchedAt: Long,
    @ColumnInfo(name = "summary_income_cents") val summaryIncomeCents: Long?,
    @ColumnInfo(name = "summary_expense_cents") val summaryExpenseCents: Long?,
    @ColumnInfo(name = "summary_balance_cents") val summaryBalanceCents: Long?,
    @ColumnInfo(name = "summary_count") val summaryCount: Int?,
)

/**
 * 分类覆盖表：client_key → 确定的分类（wire 值）。
 *
 * 为什么独立成表：分类目前只存本地，而条目会在「待上传队列 → 服务端缓存」
 * 之间迁移（上传成功即出队、刷新时缓存按 key 合并）。分类固化在这里，
 * 记录怎么迁移都不丢：
 * - 手动记账选定的分类在上传成功后写入本表，刷新按 key 回填；
 * - 将来「待确认 → 具体分类」的确认入口也写本表（本表是显式分类的权威来源）。
 *
 * 只存**非「待确认」**的分类——「待确认」是缺省语义，不需要落表。
 */
@Entity(tableName = "category_overrides")
data class CategoryOverrideEntity(
    @PrimaryKey @ColumnInfo(name = "client_key") val clientKey: String,
    val category: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)