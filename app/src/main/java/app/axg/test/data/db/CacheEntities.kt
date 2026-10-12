package app.axg.test.data.db

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey

/**
 * 列表缓存行（替代原 LedgerCache 单 key JSON 里的 items）。
 *
 * [seq] 自增主键 = 插入序，保持列表顺序稳定；[serverId] 是服务端 id
 * （**不加唯一索引**——缓存整体替换，加约束只会在服务端返回重复 id 时报错，
 * 它本来也不是本表的键）。
 */
@Entity(tableName = "cached_transactions")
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