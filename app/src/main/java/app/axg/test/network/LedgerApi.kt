package app.axg.test.network

import okhttp3.OkHttpClient

/**
 * 账本 API。
 *
 * 无状态：token 由调用方（`TransactionsRepository`）通过
 * `SessionManager.freshAccessToken()` 提供——那是全 App 唯一的合法取 token
 * 途径（后端刷新立即轮换、无宽限期，绕过它会触发重放检测把人登出）。
 */
interface LedgerApi {
    suspend fun list(
        token: String,
        startMs: Long?,
        endMs: Long?,
        limit: Int,
        offset: Int,
    ): TransactionPageDto

    suspend fun summary(token: String, startMs: Long?, endMs: Long?): SummaryDto

    /** 全局统计（不受筛选影响）；tzOffsetMinutes 用于按当地自然日算记账天数。 */
    suspend fun stats(token: String, tzOffsetMinutes: Int): TransactionStatsDto

    suspend fun uploadBatch(token: String, items: List<BatchItemDto>): BatchUploadResultDto

    suspend fun delete(token: String, id: Long)
}

class HttpLedgerApi(client: OkHttpClient) : LedgerApi {

    private val caller = ApiCaller(client)

    override suspend fun list(
        token: String,
        startMs: Long?,
        endMs: Long?,
        limit: Int,
        offset: Int,
    ): TransactionPageDto = caller.get(
        // end_ms 是**排他**上界：客户端算好"次日 0 点"再传，避免 23:59:59.999 类边界
        ApiConfig.url(
            "/transactions",
            mapOf(
                "start_ms" to startMs,
                "end_ms" to endMs,
                "limit" to limit,
                "offset" to offset,
            ),
        ),
        TransactionPageDto.serializer(),
        token = token,
    )

    override suspend fun summary(token: String, startMs: Long?, endMs: Long?): SummaryDto = caller.get(
        ApiConfig.url("/transactions/summary", mapOf("start_ms" to startMs, "end_ms" to endMs)),
        SummaryDto.serializer(),
        token = token,
    )

    override suspend fun stats(token: String, tzOffsetMinutes: Int): TransactionStatsDto = caller.get(
        ApiConfig.url("/transactions/stats", mapOf("tz_offset_minutes" to tzOffsetMinutes)),
        TransactionStatsDto.serializer(),
        token = token,
    )

    override suspend fun uploadBatch(token: String, items: List<BatchItemDto>): BatchUploadResultDto =
        caller.post(
            ApiConfig.url("/transactions/batch"),
            BatchUploadRequestDto.serializer(),
            BatchUploadRequestDto(items),
            BatchUploadResultDto.serializer(),
            token = token,
        )

    override suspend fun delete(token: String, id: Long) {
        caller.delete(ApiConfig.url("/transactions/$id"), token = token)
    }
}