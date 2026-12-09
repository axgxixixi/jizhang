package com.jianji.app.data.db

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * 队列 JOIN 查询的行：`queue_meta` 做脊，条目侧 LEFT JOIN 可空。
 * [seq] == null 表示"meta 行存在、队列为空"（[dropped] 仍有效）。
 */
data class QueueRow(
    val dropped: Int,
    val seq: Long?,
    val clientKey: String?,
    val userId: Long?,
    val amountCents: Long?,
    val direction: String?,
    val title: String?,
    val source: String?,
    val sourceApp: String?,
    val note: String?,
    val occurredAt: Long?,
    val origin: String?,
    val rawText: String?,
    val createdAt: Long?,
    val category: String?,
)

/**
 * 待上传队列 DAO。
 *
 * 读路径刻意用**单条 JOIN**（meta 为脊）而不是"两条流 combine"：两条查询
 * 各自重跑的间隙会给出不一致快照；单条 SELECT 是隐式的读事务，天然一致。
 *
 * 正确性依赖一个不变量（由 [appendAndTrim] 事务保证）：**表里有条目 ⇒
 * meta 行存在**。没有 meta 行 ⇔ 从未 append 过 ⇔ 队列空且 dropped=0，
 * 此时查询返回 0 行，映射层回落默认空态——语义正确。
 */
@Dao
interface PendingQueueDao {

    @Query(
        """
        SELECT m.dropped AS dropped,
               p.seq AS seq, p.client_key AS clientKey, p.user_id AS userId,
               p.amount_cents AS amountCents, p.direction AS direction,
               p.title AS title, p.source AS source, p.source_app AS sourceApp,
               p.note AS note, p.occurred_at AS occurredAt, p.origin AS origin,
               p.raw_text AS rawText, p.created_at AS createdAt,
               p.category AS category
        FROM queue_meta m
        LEFT JOIN pending_items p ON 1 = 1
        WHERE m.id = 0
        ORDER BY p.seq ASC
        """
    )
    fun queueFlow(): Flow<List<QueueRow>>

    @Query(
        """
        SELECT m.dropped AS dropped,
               p.seq AS seq, p.client_key AS clientKey, p.user_id AS userId,
               p.amount_cents AS amountCents, p.direction AS direction,
               p.title AS title, p.source AS source, p.source_app AS sourceApp,
               p.note AS note, p.occurred_at AS occurredAt, p.origin AS origin,
               p.raw_text AS rawText, p.created_at AS createdAt,
               p.category AS category
        FROM queue_meta m
        LEFT JOIN pending_items p ON 1 = 1
        WHERE m.id = 0
        ORDER BY p.seq ASC
        """
    )
    suspend fun snapshotRows(): List<QueueRow>

    /** 确保单行 meta 存在（已存在时 INSERT OR IGNORE 静默跳过）。 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun ensureMetaRow(row: QueueMetaEntity)

    /** 幂等入队；同一 clientKey 已存在时返回 -1（不入库）。 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(item: PendingItemEntity): Long

    @Query("SELECT COUNT(*) FROM pending_items")
    suspend fun count(): Int

    /** 丢最旧 [limit] 条。用子查询——`DELETE ... ORDER BY ... LIMIT` 需要
     *  SQLite 的 UPDATE_DELETE_LIMIT 编译选项，Android 未开。 */
    @Query(
        "DELETE FROM pending_items WHERE seq IN " +
            "(SELECT seq FROM pending_items ORDER BY seq ASC LIMIT :limit)"
    )
    suspend fun deleteOldest(limit: Int)

    @Query("UPDATE queue_meta SET dropped = dropped + :delta WHERE id = 0")
    suspend fun addDropped(delta: Int)

    /**
     * 追加一条（幂等 + 超限丢最旧），返回被丢弃条数。
     *
     * 与旧版纯函数 `appended` 的语义一一对应：
     * - 同 clientKey 已在队列 → 原样返回（insert 返回 -1，短路）
     * - 超出 [maxItems] → 丢最旧 overflow 条、dropped 累加
     */
    @Transaction
    suspend fun appendAndTrim(item: PendingItemEntity, maxItems: Int): Int {
        ensureMetaRow(QueueMetaEntity())
        val rowId = insertIgnore(item)
        if (rowId == -1L) return 0
        val overflow = count() - maxItems
        if (overflow <= 0) return 0
        deleteOldest(overflow)
        addDropped(overflow)
        return overflow
    }

    /** 按 key 删除。**调用方必须保证 keys 非空**（空集合会生成 `IN ()` 语法错误）。 */
    @Query("DELETE FROM pending_items WHERE client_key IN (:keys)")
    suspend fun deleteByKeys(keys: Collection<String>)

    /**
     * 修改队列里一条记录的分类（「待确认 → 具体分类」的本地确认入口）。
     *
     * 只动分类列：条目仍在队列里等上传，上传时自然带上新分类（见 `toDto()`）。
     * key 不存在时 SQL 是空操作，不需要额外判断。
     */
    @Query("UPDATE pending_items SET category = :category WHERE client_key = :clientKey")
    suspend fun updateCategory(clientKey: String, category: String)

    /** 未登录期间攒的条目认领给 [userId]（只对 userId=0 生效）。 */
    @Query("UPDATE pending_items SET user_id = :userId WHERE user_id = 0")
    suspend fun claimOrphans(userId: Long)
}