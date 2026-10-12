package app.axg.test.data.db

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * 缓存 JOIN 查询的行：`cache_meta` 做脊，条目侧 LEFT JOIN 可空。
 * [seq] == null 表示"meta 行存在、缓存为空"（归属/范围信息仍有效）。
 */
data class CacheRow(
    val userId: Long,
    val rangeStartMs: Long,
    val rangeEndMs: Long,
    val fetchedAt: Long,
    val summaryIncomeCents: Long?,
    val summaryExpenseCents: Long?,
    val summaryBalanceCents: Long?,
    val summaryCount: Int?,
    val seq: Long?,
    val serverId: Long?,
    val clientKey: String?,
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
)

/**
 * 列表缓存 DAO。
 *
 * 读路径与队列侧同理用**单条 JOIN**（meta 为脊）：`buildView` 靠
 * meta 里的 userId/range 判定"这份缓存能不能当当前筛选的数据用"，
 * 若拆成两条流，重跑间隙的"旧 items + 新 meta"会骗过校验、显示错数据。
 *
 * 不变量（由 [replace] 事务保证）：**缓存有条目 ⇒ meta 行存在**。
 */
@Dao
interface LedgerCacheDao {

    @Query(
        """
        SELECT m.user_id AS userId, m.range_start_ms AS rangeStartMs,
               m.range_end_ms AS rangeEndMs, m.fetched_at AS fetchedAt,
               m.summary_income_cents AS summaryIncomeCents,
               m.summary_expense_cents AS summaryExpenseCents,
               m.summary_balance_cents AS summaryBalanceCents,
               m.summary_count AS summaryCount,
               t.seq AS seq, t.server_id AS serverId, t.client_key AS clientKey,
               t.amount_cents AS amountCents, t.direction AS direction,
               t.title AS title, t.source AS source, t.source_app AS sourceApp,
               t.note AS note, t.occurred_at AS occurredAt, t.origin AS origin,
               t.raw_text AS rawText, t.created_at AS createdAt
        FROM cache_meta m
        LEFT JOIN cached_transactions t ON 1 = 1
        WHERE m.id = 0
        ORDER BY t.seq ASC
        """
    )
    fun cacheFlow(): Flow<List<CacheRow>>

    @Query(
        """
        SELECT m.user_id AS userId, m.range_start_ms AS rangeStartMs,
               m.range_end_ms AS rangeEndMs, m.fetched_at AS fetchedAt,
               m.summary_income_cents AS summaryIncomeCents,
               m.summary_expense_cents AS summaryExpenseCents,
               m.summary_balance_cents AS summaryBalanceCents,
               m.summary_count AS summaryCount,
               t.seq AS seq, t.server_id AS serverId, t.client_key AS clientKey,
               t.amount_cents AS amountCents, t.direction AS direction,
               t.title AS title, t.source AS source, t.source_app AS sourceApp,
               t.note AS note, t.occurred_at AS occurredAt, t.origin AS origin,
               t.raw_text AS rawText, t.created_at AS createdAt
        FROM cache_meta m
        LEFT JOIN cached_transactions t ON 1 = 1
        WHERE m.id = 0
        ORDER BY t.seq ASC
        """
    )
    suspend fun snapshotRows(): List<CacheRow>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<CachedTransactionEntity>)

    @Query("DELETE FROM cached_transactions")
    suspend fun deleteAllItems()

    /** 单行 meta 覆盖。@Upsert 生成 insert-ignore + update，不依赖
     *  SQLite 的 UPSERT 语法（那需要 3.24+，minSdk 24 不保证）。 */
    @Upsert
    suspend fun upsertMeta(meta: CacheMetaEntity)

    /**
     * 整体替换缓存（对应原 `LedgerCache.save` 的"成功才覆盖"语义）：
     * 清旧条目 → 批量插入 → 覆盖 meta，一个事务原子完成。
     */
    @Transaction
    suspend fun replace(items: List<CachedTransactionEntity>, meta: CacheMetaEntity) {
        deleteAllItems()
        insertAll(items)
        upsertMeta(meta)
    }
}