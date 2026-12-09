package com.jianji.app.data.db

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
    val category: String?,
)

/** 分类回填查询的行（合并写入前查旧分类）。 */
data class CategoryRow(
    val clientKey: String,
    val category: String,
)

/** 内容级去重的候选行（账单导入时与已有缓存比对）。 */
data class ContentCandidateRow(
    val clientKey: String,
    val source: String,
    val amountCents: Long,
    val direction: String,
    val title: String,
    val occurredAt: Long,
)

/**
 * 列表缓存 DAO。
 *
 * 读路径与队列侧同理用**单条 JOIN**（meta 为脊）：`buildView` 靠
 * meta 里的 userId/range 判定"这份缓存能不能当当前筛选的数据用"，
 * 若拆成两条流，重跑间隙的"旧 items + 新 meta"会骗过校验、显示错数据。
 *
 * **镜像语义**：条目表会跨筛选范围累积（首页刷新与账单页镜像刷新都往里合并），
 * 因此读路径的范围过滤写在 **JOIN ON** 里——只返回 meta 区间内的行，
 * 「meta 存在但该区间无条目」的 seq=null 语义由 LEFT JOIN 保留。
 *
 * 不变量（由 [merge] 事务保证）：**写入条目必同时写入 meta**（或 meta 已在）。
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
               t.raw_text AS rawText, t.created_at AS createdAt,
               t.category AS category
        FROM cache_meta m
        LEFT JOIN cached_transactions t
          ON (m.range_start_ms = 0 OR t.occurred_at >= m.range_start_ms)
         AND (m.range_end_ms = 0 OR t.occurred_at < m.range_end_ms)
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
               t.raw_text AS rawText, t.created_at AS createdAt,
               t.category AS category
        FROM cache_meta m
        LEFT JOIN cached_transactions t
          ON (m.range_start_ms = 0 OR t.occurred_at >= m.range_start_ms)
         AND (m.range_end_ms = 0 OR t.occurred_at < m.range_end_ms)
        WHERE m.id = 0
        ORDER BY t.seq ASC
        """
    )
    suspend fun snapshotRows(): List<CacheRow>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<CachedTransactionEntity>)

    /** 单行 meta 覆盖。@Upsert 生成 insert-ignore + update，不依赖
     *  SQLite 的 UPSERT 语法（那需要 3.24+，minSdk 24 不保证）。 */
    @Upsert
    suspend fun upsertMeta(meta: CacheMetaEntity)

    /** 按 clientKey 查现有分类（合并写入时的回填依据）。 */
    @Query(
        "SELECT client_key AS clientKey, category AS category " +
            "FROM cached_transactions WHERE client_key IN (:keys)"
    )
    suspend fun categoriesByKeys(keys: Collection<String>): List<CategoryRow>

    /** 按 key 删除。**调用方必须保证 keys 非空**（空集合会生成 `IN ()` 语法错误）。 */
    @Query("DELETE FROM cached_transactions WHERE client_key IN (:keys)")
    suspend fun deleteByClientKeys(keys: Collection<String>)

    /**
     * 修改镜像里一条记录的分类（已同步记录的「待确认 → 具体分类」入口）。
     *
     * 服务端没有更新分类的接口，这类修改只在本机生效；覆盖表另行固化（见
     * [upsertOverrides]），否则下一次刷新会被服务端下发值改回去。
     * key 不在镜像里时是空操作。
     */
    @Query("UPDATE cached_transactions SET category = :category WHERE client_key = :clientKey")
    suspend fun updateCategory(clientKey: String, category: String)

    // ---------------- 账单页分页 ----------------

    /**
     * 账单页一页（keyset 游标）。
     *
     * 排序全序 `occurred_at DESC, client_key DESC` 必须与 `BillPaging.NewestFirst`
     * 逐字一致；游标为 null 时从最新开始。
     * [allCategories] = true 时忽略类别筛选——**此时 [categories] 要传一个占位值**
     * （空集合会生成 `IN ()` 语法错误，SQLite 不支持空 IN 列表）。
     */
    @Query(
        """
        SELECT * FROM cached_transactions
        WHERE (:startMs IS NULL OR occurred_at >= :startMs)
          AND (:endMs IS NULL OR occurred_at < :endMs)
          AND (:direction IS NULL OR direction = :direction)
          AND (:allCategories = 1 OR category IN (:categories))
          AND (:cursorMs IS NULL
               OR occurred_at < :cursorMs
               OR (occurred_at = :cursorMs AND client_key < :cursorKey))
        ORDER BY occurred_at DESC, client_key DESC
        LIMIT :limit
        """
    )
    suspend fun pageRows(
        startMs: Long?,
        endMs: Long?,
        direction: String?,
        allCategories: Boolean,
        categories: Collection<String>,
        cursorMs: Long?,
        cursorKey: String?,
        limit: Int,
    ): List<CachedTransactionEntity>

    /** 与 [pageRows] 同条件（不含游标）的总数——账单页 footer 的「x / y 笔」。 */
    @Query(
        """
        SELECT COUNT(*) FROM cached_transactions
        WHERE (:startMs IS NULL OR occurred_at >= :startMs)
          AND (:endMs IS NULL OR occurred_at < :endMs)
          AND (:direction IS NULL OR direction = :direction)
          AND (:allCategories = 1 OR category IN (:categories))
        """
    )
    suspend fun countRows(
        startMs: Long?,
        endMs: Long?,
        direction: String?,
        allCategories: Boolean,
        categories: Collection<String>,
    ): Int

    /**
     * 传入的 key 中、镜像里已经存在的那些（队列侧去重用）。
     *
     * 区间过滤语义与旧版「区间内全部 key」的实现逐字相同（左闭右开），
     * 只是把扫描面从**区间内全部行**缩小到**队列自己的 key**——命中
     * client_key 索引，返回量从最多 3000 降到队列长度。
     * 刻意**不**按类别/方向过滤：同一 clientKey 只要在镜像里，队列副本就该剔除。
     * **调用方必须保证 keys 非空**（空集合会生成 `IN ()` 语法错误，SQLite 不支持）。
     */
    @Query(
        "SELECT client_key FROM cached_transactions WHERE client_key IN (:keys) " +
            "AND (:startMs IS NULL OR occurred_at >= :startMs) " +
            "AND (:endMs IS NULL OR occurred_at < :endMs)"
    )
    suspend fun clientKeysAmong(
        keys: Collection<String>,
        startMs: Long?,
        endMs: Long?,
    ): List<String>

    /**
     * 指定时间范围内的缓存记录（内容级去重用）。
     *
     * 不在这里按金额/来源过滤：一次导入通常覆盖多天甚至整月，逐条查询会产生
     * 大量 SQL；把整段范围的摘要一次取回，在内存里按金额/方向/标题匹配更划算。
     */
    @Query(
        "SELECT client_key AS clientKey, source AS source, amount_cents AS amountCents, " +
            "direction AS direction, title AS title, occurred_at AS occurredAt " +
            "FROM cached_transactions WHERE occurred_at BETWEEN :fromMs AND :toMs"
    )
    suspend fun contentCandidates(fromMs: Long, toMs: Long): List<ContentCandidateRow>

    /** 镜像当前归属的账号（内容去重前校验，避免拿上一个账号的记录误判）。 */
    @Query("SELECT user_id FROM cache_meta WHERE id = 0")
    suspend fun metaUserId(): Long?

    // ---------------- 分类覆盖表 ----------------

    /** 固化一批显式分类（上传成功、队列即将删除时调用）。 */
    @Upsert
    suspend fun upsertOverrides(items: List<CategoryOverrideEntity>)

    /** 查覆盖分类（合并写入时的回填依据，优先于缓存旧行）。 */
    @Query(
        "SELECT client_key AS clientKey, category AS category " +
            "FROM category_overrides WHERE client_key IN (:keys)"
    )
    suspend fun overridesByKeys(keys: Collection<String>): List<CategoryRow>

    /** 删除记录的覆盖行（随记录一起清理，避免无限增长）。调用方保证 keys 非空。 */
    @Query("DELETE FROM category_overrides WHERE client_key IN (:keys)")
    suspend fun deleteOverridesByKeys(keys: Collection<String>)

    @Query("SELECT COUNT(*) FROM cached_transactions")
    suspend fun countAll(): Int

    /** 按时间裁最旧 [limit] 条（镜像上限保护）。 */
    @Query(
        "DELETE FROM cached_transactions WHERE seq IN " +
            "(SELECT seq FROM cached_transactions ORDER BY occurred_at ASC LIMIT :limit)"
    )
    suspend fun deleteOldest(limit: Int)

    /**
     * 按 clientKey 合并写入（原「整体替换」的替代）。
     *
     * 一个事务内：同 key 旧行删除 → 批量插入 → 超 [maxRows] 按时间裁旧 → 覆盖 meta。
     * 合并语义让本地信息（category）与跨筛选范围的镜像都能留存；
     * meta 为 null 时只补条目（账单页镜像刷新，不影响首页的区间视图）。
     *
     * 注：合并 = 只增不删——服务端在别处删除的行会留在镜像里（本地优先，离线可见），
     * 由本机显式删除路径负责清除。
     */
    @Transaction
    suspend fun merge(items: List<CachedTransactionEntity>, meta: CacheMetaEntity?, maxRows: Int) {
        if (items.isNotEmpty()) {
            deleteByClientKeys(items.map { it.clientKey })
            insertAll(items)
        }
        val total = countAll()
        if (total > maxRows) deleteOldest(total - maxRows)
        meta?.let { upsertMeta(it) }
    }
}