package com.jianji.app.data

import com.jianji.app.data.db.PendingQueueDao
import com.jianji.app.data.db.toEntity
import com.jianji.app.data.db.toQueueState
import com.jianji.app.data.ledger.BillCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** 队列容量上限：超出丢最旧并累计 dropped（「我的」页可见），防止无限增长。 */
private const val MAX_ITEMS = 1000

/**
 * 「未归属」条目的 owner：未登录期间记的账都挂在这个 id 下，
 * 登录后由 [PendingQueue.claimOrphans] 认领给真实账号再上传。
 */
const val ORPHAN_USER_ID: Long = 0L

/**
 * 一条待上传的记录。字段与上传接口的 batch item 一一对应。
 *
 * [userId] 在**入队时**固化：未登录记为 [ORPHAN_USER_ID]，登录后会自动
 * 认领给登录账号；已登录的条目在退出后不会被别的账号带走（防串账）。
 */
data class PendingItem(
    /** 幂等去重键，上传时作为 client_key */
    val clientKey: String,
    val userId: Long,
    val amountCents: Long,
    /** "income" | "expense" */
    val direction: String,
    val title: String,
    /** "wechat" | "alipay" | "manual" | "other" */
    val source: String,
    val sourceApp: String = "",
    val note: String = "",
    val occurredAt: Long,
    /** "notification" | "manual" */
    val origin: String = "notification",
    val rawText: String = "",
    val createdAt: Long = 0,
    /**
     * 分类。通知自动记账默认「待确认」；手动记账由用户在宫格中选择。
     * 上传时随 batch item 一起发给服务端（wire 值）；服务端对未知 / 缺失值
     * 按 origin 回落，与本地口径一致。
     */
    val category: BillCategory = BillCategory.PENDING,
)

/** UI 用的队列状态（items 恒为插入序）。[dropped] 只增不减。 */
data class PendingQueueState(
    val items: List<PendingItem> = emptyList(),
    val dropped: Int = 0,
)

/**
 * 待上传队列（Room 存储，替代原 DataStore 单 key JSON）。
 *
 * 并发语义与旧实现保持等价：
 * 1. 入队 = 一个独立小事务（幂等 + 超限丢最旧原子完成），**不经过**
 *    Repository 的 flushMutex——后台通知入队不必等上一轮上传结束；
 * 2. 上传成功后**按 key 删除**，绝不回写旧快照（防抹掉删除与写入之间
 *    新入队的条目）；
 * 3. 跨事务的「读一批 → 网络 → 按结果删」由 Repository 的 Mutex 保护。
 */
class PendingQueue(private val dao: PendingQueueDao) {

    val flow: Flow<PendingQueueState> = dao.queueFlow()
        .map { it.toQueueState() }
        // 同 LedgerCache.flow：行 → DTO 的映射（队列上限 1000 行）不该占用主线程
        .flowOn(Dispatchers.Default)

    suspend fun snapshot(): PendingQueueState = dao.snapshotRows().toQueueState()

    /** 追加一条。同 clientKey 已存在时是空操作（幂等）。 */
    suspend fun append(item: PendingItem) {
        dao.appendAndTrim(item.toEntity(), MAX_ITEMS)
    }

    /** 上传成功后按 key 删除。 */
    suspend fun removeAll(keys: Set<String>) {
        if (keys.isEmpty()) return
        dao.deleteByKeys(keys)
    }

    /**
     * 未登录期间攒下的条目认领给 [userId]（登录后、上传前调用，只生效一次）。
     * 一旦认领，这些条目就固定属于该账号——换账号后不会被别人带走。
     */
    suspend fun claimOrphans(userId: Long) {
        dao.claimOrphans(userId)
    }

    /**
     * 修改队列里一条记录的分类（「待确认 → 具体分类」的本地确认入口）。
     *
     * 条目仍在队列里等上传，改完就带上新分类（见 [TransactionsRepository.flushPending]）；
     * key 不存在时 DAO 的 UPDATE 是空操作（条目已上传/已删除），由调用方另行固化。
     */
    suspend fun updateCategory(clientKey: String, category: BillCategory) {
        if (category.isPending) return
        dao.updateCategory(clientKey, category.wire)
    }
}