package com.jianji.app.data.db

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

/**
 * 待上传条目表（替代原 DataStore 单 key JSON）。
 *
 * [seq] 是自增主键，忠实还原原 JSON 数组的**插入序**：
 * 排序、`takeLast(64)` 内容窗口、超限丢最旧都靠它。
 * [clientKey] 不能当主键（否则没地方放插入序），用唯一索引充当幂等键；
 * occurred_at 索引服务于账单页筛选区间内的快照查询。
 */
@Entity(
    tableName = "pending_items",
    indices = [
        Index(value = ["client_key"], unique = true),
        Index(value = ["occurred_at"]),
    ],
)
data class PendingItemEntity(
    /** 插入序（自增；仅在 INSERT OR IGNORE 冲突时留空隙，无害） */
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    @ColumnInfo(name = "client_key") val clientKey: String,
    @ColumnInfo(name = "user_id") val userId: Long,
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
 * 队列元数据（单行 id=0）。[dropped] = 因超限丢弃的累计条数。
 *
 * 行的存在性由写路径自愈（append 事务里先 ensure），读查询以它为"脊"
 * 做 LEFT JOIN——既有条目时必有 meta 行，不会出现读不到条目的情况。
 */
@Entity(tableName = "queue_meta")
data class QueueMetaEntity(
    @PrimaryKey val id: Long = 0,
    val dropped: Int = 0,
)