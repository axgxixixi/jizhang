package com.jianji.app.data.ledger

import com.jianji.app.data.ORPHAN_USER_ID
import com.jianji.app.data.PendingItem

/** 账单页的筛选条件（三维组合：时间 / 类别 / 类型）。 */
data class BillQuery(
    /** 时间区间（null 侧 = 不限；两侧都 null =「全部」）。 */
    val bounds: Bounds,
    /** 类别集合（空 = 全部类别）。 */
    val categories: Set<BillCategory>,
    /** 方向（null = 全部类型）。 */
    val direction: BillDirection?,
)

/**
 * keyset 游标：排序全序 `(occurredAt DESC, clientKey DESC)` 上的一个位置。
 * 「下一页」= 严格排在该位置之后的记录（更旧；同刻则 clientKey 更小）。
 */
data class BillCursor(val occurredAt: Long, val clientKey: String) {
    companion object {
        fun of(entry: LedgerEntry) = BillCursor(entry.occurredAt, entry.clientKey)
    }
}

/** 账单页一页数据。 */
data class BillPage(
    /** 本页条目（已按全序排好、已按 clientKey 去重）。 */
    val entries: List<LedgerEntry>,
    /** 继续加载的游标；null = 没有更多。 */
    val nextCursor: BillCursor?,
    /** 本地（镜像 + 队列）符合筛选的总条数——footer 的「x / y 笔」。 */
    val total: Int,
)

/**
 * 账单页的游标分页（纯函数，可 JVM 单测）。
 *
 * **为什么用游标而不是 offset**：数据来自两张表（本地镜像 + 待上传队列），
 * 两段按时间交错，合并序列的第 k 条 ≠ 两段各自第 k 条——offset 拼接在语义上
 * 不成立。游标（keyset）只依赖"排序位置"，两侧各自查询后在内存二路归并，
 * 数学上等价于对并集按同一全序取前 limit 条。
 *
 * 全序 [NewestFirst] 必须与 SQL 的 `ORDER BY occurred_at DESC, client_key DESC`
 * 逐字一致；[matches] 必须与 `pageRows` 的 WHERE 一一对应（由单测锁定）。
 */
object BillPaging {

    /** 全序：时间倒序，同刻按 clientKey 倒序。 */
    val NewestFirst: Comparator<LedgerEntry> =
        compareByDescending<LedgerEntry> { it.occurredAt }.thenByDescending { it.clientKey }

    /**
     * 筛选谓词（队列侧内存过滤用），与 `LedgerCacheDao.pageRows` 的 WHERE 同语义：
     * 区间左闭右开、类别空集 = 全部、方向 null = 全部。
     */
    fun matches(entry: LedgerEntry, query: BillQuery): Boolean {
        val start = query.bounds.startMs
        val end = query.bounds.endMs
        if (start != null && entry.occurredAt < start) return false
        if (end != null && entry.occurredAt >= end) return false
        if (query.categories.isNotEmpty() && entry.category !in query.categories) return false
        val direction = query.direction ?: return true
        return (direction == BillDirection.INCOME) == entry.isIncome
    }

    /** 记录是否严格排在游标之后（更旧方向）。 */
    fun isAfter(occurredAt: Long, clientKey: String, cursor: BillCursor): Boolean =
        occurredAt < cursor.occurredAt ||
            (occurredAt == cursor.occurredAt && clientKey < cursor.clientKey)

    /**
     * 队列侧的「下一页」：归属过滤 → 剔除已被镜像覆盖的 key（服务端版本胜）
     * → 筛选 → 游标之后 → 按全序取前 [limit] 条。
     */
    fun pendingPage(
        queue: List<PendingItem>,
        currentUserId: Long?,
        query: BillQuery,
        mirroredKeys: Set<String>,
        cursor: BillCursor?,
        limit: Int,
    ): List<LedgerEntry> = queue.asSequence()
        // 展示当前账号的 + 未归属（未登录期间记的）条目；换账号后旧账号的条目不展示（不串账）
        .filter { it.userId == ORPHAN_USER_ID || (currentUserId != null && it.userId == currentUserId) }
        .filter { it.clientKey !in mirroredKeys }
        .map { it.toEntry() }
        .filter { matches(it, query) }
        .filter { cursor == null || isAfter(it.occurredAt, it.clientKey, cursor) }
        .sortedWith(NewestFirst)
        .take(limit)
        .toList()

    /** 队列侧符合筛选的总条数（不含 limit 截断）。 */
    fun pendingCount(
        queue: List<PendingItem>,
        currentUserId: Long?,
        query: BillQuery,
        mirroredKeys: Set<String>,
    ): Int = queue.asSequence()
        .filter { it.userId == ORPHAN_USER_ID || (currentUserId != null && it.userId == currentUserId) }
        .filter { it.clientKey !in mirroredKeys }
        .map { it.toEntry() }
        .count { matches(it, query) }

    /**
     * 二路归并取前 [limit] 条。
     *
     * 正确性：两侧输入都是「游标之后、各自按 [NewestFirst] 排好、各自截到 limit」的序列，
     * 并集中的前 limit 条只可能来自这两段——归并前 limit 条即正确答案。
     */
    fun merge(mirror: List<LedgerEntry>, pending: List<LedgerEntry>, limit: Int): List<LedgerEntry> {
        val out = ArrayList<LedgerEntry>(minOf(limit, mirror.size + pending.size))
        var i = 0
        var j = 0
        while (out.size < limit && (i < mirror.size || j < pending.size)) {
            val takeMirror = when {
                i >= mirror.size -> false
                j >= pending.size -> true
                else -> NewestFirst.compare(mirror[i], pending[j]) <= 0
            }
            out += if (takeMirror) mirror[i++] else pending[j++]
        }
        return out
    }
}