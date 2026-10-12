package app.axg.test.notify

import android.util.Log
import app.axg.test.data.FlushResult
import app.axg.test.data.TransactionsRepository
import app.axg.test.network.ApiError
import app.axg.test.network.requiresReauth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAG = "PendingUploader"

/** 退避序列（毫秒）：2s → 10s → 30s → 2min → 10min。 */
private val BACKOFF_MS = longArrayOf(2_000, 10_000, 30_000, 120_000, 600_000)

/** 单轮最多连续重试几次，之后停下等下一次 kick。 */
private const val MAX_ATTEMPTS = 6

/**
 * 待上传队列的后台上传器（指数退避）。
 *
 * 触发点：通知入队 / 冷启动 / 记录页 ON_RESUME / 手动记账 / 设置页「立即上传」。
 *
 * 刻意不用 WorkManager（零新依赖的取舍）：代价是 App 进程被杀后补传要等
 * 下一次触发，对个人账本可接受——设置页对用户明说了这一点。
 */
class PendingUploader(
    private val repository: TransactionsRepository,
    private val scope: CoroutineScope,
) {
    /** CONFLATED：连点多次合并成一次请求。 */
    private val kicks = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var started = false

    /** 幂等启动后台循环。 */
    fun start() {
        if (started) return
        started = true
        scope.launch { loop() }
    }

    /** 请求尽快上传一次；正在进行的上传不受影响。 */
    fun kick() {
        kicks.trySend(Unit)
    }

    private suspend fun loop() {
        for (unused in kicks) {
            runRound()
        }
    }

    private suspend fun runRound() {
        var attempt = 0
        while (true) {
            val result = try {
                repository.flushPending()
            } catch (e: ApiError) {
                if (e.requiresReauth) {
                    // 会话已被 SessionManager 清除（转为未登录，队列保留）；
                    // 重新登录后的 kick 会重新开始
                    Log.i(TAG, "会话失效，暂停上传：${e.display}")
                    return
                }
                if (attempt >= MAX_ATTEMPTS) {
                    Log.i(TAG, "上传连续失败 $attempt 次，等下一次触发：${e.display}")
                    return
                }
                val wait = BACKOFF_MS[minOf(attempt, BACKOFF_MS.lastIndex)]
                attempt++
                Log.i(TAG, "上传失败，${wait}ms 后重试：${e.display}")
                delay(wait)
                continue
            } catch (e: Exception) {
                // 非 ApiError 的意外异常：记录后停下，不制造重试风暴
                Log.w(TAG, "上传出现意外异常", e)
                return
            }

            attempt = 0
            when (result) {
                is FlushResult.Uploaded -> if (!result.hasMore) return
                is FlushResult.Discarded -> if (result.count <= 0) return
                FlushResult.Nothing, FlushResult.NotLoggedIn -> return
            }
        }
    }
}