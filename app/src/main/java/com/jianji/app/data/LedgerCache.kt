package com.jianji.app.data

import com.jianji.app.data.db.CacheMetaEntity
import com.jianji.app.data.db.CachedTransactionEntity
import com.jianji.app.data.db.CategoryOverrideEntity
import com.jianji.app.data.db.LedgerCacheDao
import com.jianji.app.data.db.toCacheState
import com.jianji.app.data.db.toEntity
import com.jianji.app.data.ledger.BillCategory
import com.jianji.app.data.ledger.BillCursor
import com.jianji.app.data.ledger.BillQuery
import com.jianji.app.data.ledger.Bounds
import com.jianji.app.data.ledger.CategoryResolution
import com.jianji.app.data.ledger.LedgerEntry
import com.jianji.app.data.ledger.toEntry
import com.jianji.app.network.SummaryDto
import com.jianji.app.network.TransactionDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/**
 * 镜像容量：条目表跨筛选范围累积，只留最近这么多条，超出按时间裁旧。
 * 比旧版「单区间 500 条」宽松——镜像要同时覆盖首页区间与账单页翻过的历史范围。
 */
private const val MAX_MIRROR = 3000

/** SQLite 的绑定变量上限在 API 24~30 上是 999，分批查询留安全余量。 */
private const val MAX_SQL_VARIABLES = 500

/**
 * 记录页列表 + 汇总的本地缓存（Room 存储，替代原 DataStore 单 key JSON）。
 *
 * 冷启动先渲染缓存再静默刷新；网络失败时也能看到最近一次的数据。
 *
 * [rangeStartMs]/[rangeEndMs] 记录**最近一次刷新**的筛选范围——切换筛选后、
 * 刷新完成前，范围对不上的缓存不会被误当成当前区间的数据展示
 * （读路径把范围过滤放在 JOIN ON 里，见 LedgerCacheDao）。
 *
 * 写入是**按 clientKey 合并**（不是清空重插）：分类等本地信息不会被刷新抹掉，
 * 账单页翻过的历史范围也会留在镜像里。代价是服务端在别处删除的行会残留
 * （本地优先，离线可见），由本机显式删除路径负责清除。
 *
 * 与 [PendingQueue] 共用同一个 Room 数据库的不同表：WAL 下读不阻塞写、
 * 表级失效通知互不干扰——不会出现"通知后台写队列拖慢 UI 读缓存"。
 */
data class LedgerCacheState(
    val userId: Long = 0,
    val items: List<TransactionDto> = emptyList(),
    val summary: SummaryDto? = null,
    val rangeStartMs: Long = 0,
    val rangeEndMs: Long = 0,
    val fetchedAt: Long = 0,
)

class LedgerCache(private val dao: LedgerCacheDao) {

    val flow: Flow<LedgerCacheState> = dao.cacheFlow()
        .map { it.toCacheState() }
        // 实体行 → DTO 的映射是纯 CPU 工作（镜像上限 3000 行），而收集方
        // （stateIn(viewModelScope)）在 Main.immediate——不加这行映射就跑在主线程；
        // SQL 本身已在 Room 的 IO 执行器上（见 LedgerCacheDao）
        .flowOn(Dispatchers.Default)

    suspend fun snapshot(): LedgerCacheState = dao.snapshotRows().toCacheState()

    /**
     * 刷新成功后写入（按 clientKey 合并 + 覆盖 meta）。只有成功的结果才落盘——
     * 失败时保留旧值，界面继续显示上次数据。
     */
    suspend fun save(
        userId: Long,
        items: List<TransactionDto>,
        summary: SummaryDto,
        rangeStartMs: Long,
        rangeEndMs: Long,
    ) {
        dao.merge(
            items = resolveEntities(items),
            meta = CacheMetaEntity(
                userId = userId,
                rangeStartMs = rangeStartMs,
                rangeEndMs = rangeEndMs,
                fetchedAt = System.currentTimeMillis(),
                summaryIncomeCents = summary.incomeCents,
                summaryExpenseCents = summary.expenseCents,
                summaryBalanceCents = summary.balanceCents,
                summaryCount = summary.count,
            ),
            maxRows = MAX_MIRROR,
        )
    }

    /**
     * 账单页的镜像刷新：只补条目、**不动 meta**——首页/我的页的区间视图
     * （依赖 meta 的范围过滤）不受影响。
     */
    suspend fun mergeIntoMirror(items: List<TransactionDto>) {
        if (items.isEmpty()) return
        dao.merge(items = resolveEntities(items), meta = null, maxRows = MAX_MIRROR)
    }

    /** 按 key 删除（本机显式删除一条已同步的记录后调用——合并语义不会自动清它）。 */
    suspend fun deleteByClientKeys(keys: Set<String>) {
        if (keys.isEmpty()) return
        dao.deleteByClientKeys(keys)
        dao.deleteOverridesByKeys(keys)
    }

    /**
     * 只清覆盖表（删除一条**还没上传**的记录后调用：它没进过镜像，
     * 队列副本删掉就够了；覆盖行不清理会变成永远不会被用到的孤儿）。
     */
    suspend fun forgetCategoryOverrides(keys: Set<String>) {
        if (keys.isEmpty()) return
        dao.deleteOverridesByKeys(keys)
    }

    /**
     * 把一条已同步记录的分类改成 [category]（「待确认 → 具体分类」的确认入口）。
     *
     * 两处一起写，缺一不可：
     * - 镜像行：列表立即显示新分类；
     * - 覆盖表：下一次刷新按 key 合并服务端数据时，[CategoryResolution] 用本地
     *   明确分类压过服务端下发值（云端那份由 TransactionsRepository 调接口
     *   同步；覆盖表保证刷新时即使下发还是旧值也不会把本机选择改回去）。
     *
     * key 不在镜像里时仍然写覆盖表：记录可能只是被镜像容量裁掉了，
     * 刷新拉回来时覆盖表能把它修正回来。
     */
    suspend fun updateCategory(clientKey: String, category: BillCategory) {
        if (category.isPending) return
        // 先写覆盖表（权威来源）、再写镜像行：若第二步失败，下一次刷新仍会按
        // 覆盖表把分类修正回来；反过来则会留下"显示已改、刷新被冲掉"的状态
        dao.upsertOverrides(
            listOf(
                CategoryOverrideEntity(
                    clientKey = clientKey,
                    category = category.wire,
                    updatedAt = System.currentTimeMillis(),
                ),
            ),
        )
        dao.updateCategory(clientKey, category.wire)
    }

    /**
     * 固化一批显式分类（上传成功、队列即将删除时调用）。
     *
     * 记录在「队列 → 服务端缓存」之间迁移，分类必须独立留存，
     * 否则手动记账选的分类会在上传出队后、刷新拉回时丢失（回落成默认值）。
     * 只存非「待确认」的值——它本身就是缺省语义。
     */
    suspend fun rememberCategories(categories: Map<String, BillCategory>) {
        val explicit = categories.filterValues { !it.isPending }
        if (explicit.isEmpty()) return
        val now = System.currentTimeMillis()
        dao.upsertOverrides(
            explicit.map { (key, category) ->
                CategoryOverrideEntity(clientKey = key, category = category.wire, updatedAt = now)
            },
        )
    }

    /**
     * 实体映射前先把分类决议好：读覆盖表（显式选择，权威）∪ 缓存旧行
     * → [CategoryResolution] 决议 → 逐行落 wire。
     */
    private suspend fun resolveEntities(items: List<TransactionDto>): List<CachedTransactionEntity> {
        val capped = items.take(MAX_MIRROR)
        if (capped.isEmpty()) return emptyList()
        val keys = capped.map { it.clientKey }
        val local = LinkedHashMap<String, BillCategory>()
        dao.overridesByKeys(keys).forEach {
            local[it.clientKey] = BillCategory.fromWireOrPending(it.category)
        }
        dao.categoriesByKeys(keys).forEach {
            local.putIfAbsent(it.clientKey, BillCategory.fromWireOrPending(it.category))
        }
        return capped.map { dto -> dto.toEntity(category = CategoryResolution.resolve(local, dto)) }
    }

    // ---------------- 账单页分页 ----------------

    /** 账单页一页（SQL keyset 分页）。 */
    suspend fun page(query: BillQuery, cursor: BillCursor?, limit: Int): List<LedgerEntry> =
        dao.pageRows(
            startMs = query.bounds.startMs,
            endMs = query.bounds.endMs,
            direction = query.direction?.wire,
            allCategories = query.categories.isEmpty(),
            // 空集合会生成 `IN ()` 语法错误：不给筛选时传占位值（allCategories 已短路）
            categories = query.categories.ifEmpty { setOf(BillCategory.PENDING) }.map { it.wire },
            cursorMs = cursor?.occurredAt,
            cursorKey = cursor?.clientKey,
            limit = limit,
        ).map { it.toEntry() }

    /** 与 [page] 同条件的镜像总数。 */
    suspend fun count(query: BillQuery): Int = dao.countRows(
        startMs = query.bounds.startMs,
        endMs = query.bounds.endMs,
        direction = query.direction?.wire,
        allCategories = query.categories.isEmpty(),
        categories = query.categories.ifEmpty { setOf(BillCategory.PENDING) }.map { it.wire },
    )

    /**
     * [keys] 中镜像已存在（且落在 [bounds] 区间内）的集合（队列侧去重）。
     *
     * 按 [MAX_SQL_VARIABLES] 分批：队列上限 1000，SQLite 绑定变量上限 999。
     */
    suspend fun clientKeysAmong(keys: Collection<String>, bounds: Bounds): Set<String> {
        if (keys.isEmpty()) return emptySet()
        return keys.chunked(MAX_SQL_VARIABLES)
            .flatMapTo(HashSet()) { batch -> dao.clientKeysAmong(batch, bounds.startMs, bounds.endMs) }
    }

    /** 指定时间范围内的镜像摘要（账单导入的内容级去重）。 */
    suspend fun contentCandidates(fromMs: Long, toMs: Long): List<ContentRecord> =
        dao.contentCandidates(fromMs, toMs).map {
            ContentRecord(
                clientKey = it.clientKey,
                source = it.source,
                amountCents = it.amountCents,
                direction = it.direction,
                title = it.title,
                occurredAt = it.occurredAt,
            )
        }

    /** 镜像当前归属的账号；没有 meta 时返回 null。 */
    suspend fun ownerId(): Long? = dao.metaUserId()
}