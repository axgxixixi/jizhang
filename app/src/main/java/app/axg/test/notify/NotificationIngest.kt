package app.axg.test.notify

import android.util.Log
import app.axg.test.data.PendingItem
import app.axg.test.data.TransactionsRepository
import app.axg.test.data.ledger.Money
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

private const val TAG = "NotificationIngest"

/** 同来源 + 同金额 + 同方向、时间挨得这么近的两条通知，视为同一笔。 */
private const val CONTENT_WINDOW_MS = 60_000L

/** 内容窗口只扫队列尾部这么多条。 */
private const val CONTENT_WINDOW_SCAN = 64

/**
 * 支付通知 → 待上传队列的编排。
 *
 * NLS 回调跑在 binder 线程上，绝不能做 IO：[offer] 只做进程内快速去重，
 * 然后把结果丢进 Channel 立即返回；入库与触发上传在后台协程里进行。
 *
 * 去重共三层（这里负责前两层，第三层是服务端 `(user_id, dedup_key)` 唯一约束）：
 * 1. [offer] 里的 updateKey——同一条通知的多次更新（key + postTime 不变）
 * 2. [handle] 里的内容窗口——一次支付可能先后发两条不同通知
 *    （"付款成功" + "余额变动"），postTime 差几百毫秒、key 不同，
 *    只能按"内容 + 时间窗口"判重
 */
class NotificationIngest(
    private val repository: TransactionsRepository,
    private val uploader: PendingUploader,
    private val scope: CoroutineScope,
) {
    private val channel = Channel<ParsedPayment>(Channel.UNLIMITED)

    /** 第 1 层：LRU 集合（容量 128），只活在进程里，下面两层兜底。 */
    private val seenUpdates = object : LinkedHashMap<String, Boolean>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>) =
            size > 128
    }

    init {
        scope.launch {
            for (parsed in channel) {
                try {
                    handle(parsed)
                } catch (e: Exception) {
                    // 单条处理失败不能拖垮消费者循环
                    Log.w(TAG, "处理支付通知失败", e)
                }
            }
        }
    }

    /** 从 NLS 回调调用：纯计算 + 非阻塞投递。 */
    fun offer(parsed: ParsedPayment) {
        synchronized(seenUpdates) {
            if (seenUpdates.containsKey(parsed.updateKey)) return
            seenUpdates[parsed.updateKey] = true
        }
        channel.trySend(parsed)
    }

    private suspend fun handle(parsed: ParsedPayment) {
        if (isContentDuplicate(parsed)) {
            Log.i(TAG, "内容窗口判重：忽略伴随通知（${parsed.amountCents} 分）")
            return
        }

        // 未登录也照记（userId = ORPHAN_USER_ID，先存本地），
        // 登录后由上传器认领给账号再同步
        repository.enqueue(
            PendingItem(
                clientKey = parsed.dedupKey,
                userId = repository.currentOwnerId(),
                amountCents = parsed.amountCents,
                direction = parsed.direction,
                title = parsed.title,
                source = parsed.source.wire,
                occurredAt = parsed.occurredAt,
                origin = "notification",
                rawText = parsed.rawText,
                createdAt = System.currentTimeMillis(),
            )
        )
        Log.i(
            TAG,
            "已入队：${parsed.source.label} ${parsed.directionLabel} " +
                "¥${Money.format(parsed.amountCents)} title=[${parsed.title}]",
        )
        uploader.kick()
    }

    private suspend fun isContentDuplicate(parsed: ParsedPayment): Boolean {
        val tail = repository.pendingItems().takeLast(CONTENT_WINDOW_SCAN)
        return tail.any {
            it.source == parsed.source.wire &&
                it.amountCents == parsed.amountCents &&
                it.direction == parsed.direction &&
                abs(it.occurredAt - parsed.occurredAt) < CONTENT_WINDOW_MS
        }
    }
}