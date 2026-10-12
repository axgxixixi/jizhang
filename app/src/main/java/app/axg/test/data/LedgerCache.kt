package app.axg.test.data

import app.axg.test.data.db.CacheMetaEntity
import app.axg.test.data.db.LedgerCacheDao
import app.axg.test.data.db.toCacheState
import app.axg.test.data.db.toEntity
import app.axg.test.network.SummaryDto
import app.axg.test.network.TransactionDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 缓存窗口：只留最近这么多条（个人账本一屏"最近记录"远用不到）。 */
private const val MAX_CACHED = 500

/**
 * 记录页列表 + 汇总的本地缓存（Room 存储，替代原 DataStore 单 key JSON）。
 *
 * 冷启动先渲染缓存再静默刷新；网络失败时也能看到最近一次的数据。
 *
 * [rangeStartMs]/[rangeEndMs] 记录这份数据对应的筛选范围——切换筛选后、
 * 刷新完成前，范围对不上的缓存不会被误当成当前区间的数据展示。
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

    val flow: Flow<LedgerCacheState> = dao.cacheFlow().map { it.toCacheState() }

    suspend fun snapshot(): LedgerCacheState = dao.snapshotRows().toCacheState()

    /** 刷新成功后写入（整体替换）。只有成功的结果才落盘——失败时保留旧值。 */
    suspend fun save(
        userId: Long,
        items: List<TransactionDto>,
        summary: SummaryDto,
        rangeStartMs: Long,
        rangeEndMs: Long,
    ) {
        dao.replace(
            items = items.take(MAX_CACHED).map { it.toEntity() },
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
        )
    }
}