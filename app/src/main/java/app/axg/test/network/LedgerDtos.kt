package app.axg.test.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 账本 DTO，与后端 `app/schemas.py` 逐字段对齐（snake_case 用 [SerialName]）。
 *
 * 时间一律毫秒；金额一律「分」。
 */

@Serializable
data class TransactionDto(
    val id: Long,
    @SerialName("client_key") val clientKey: String,
    @SerialName("amount_cents") val amountCents: Long,
    /** "income" | "expense" */
    val direction: String,
    val title: String,
    /** "wechat" | "alipay" | "manual" | "other" */
    val source: String,
    @SerialName("source_app") val sourceApp: String = "",
    val note: String = "",
    /** 毫秒时间戳 */
    @SerialName("occurred_at") val occurredAt: Long,
    val origin: String = "manual",
    @SerialName("raw_text") val rawText: String = "",
    @SerialName("created_at") val createdAt: Long = 0,
)

@Serializable
data class TransactionPageDto(
    val items: List<TransactionDto>,
    val total: Int,
    val limit: Int,
    val offset: Int,
    @SerialName("has_more") val hasMore: Boolean,
)

@Serializable
data class SummaryDto(
    @SerialName("income_cents") val incomeCents: Long,
    @SerialName("expense_cents") val expenseCents: Long,
    @SerialName("balance_cents") val balanceCents: Long,
    val count: Int,
)

@Serializable
data class TransactionStatsDto(
    @SerialName("total_count") val totalCount: Int,
    /** 记账天数：有记录的当地自然日数 */
    @SerialName("active_days") val activeDays: Int,
)

// ---------------- 请求体 ----------------

/**
 * 批量上传的单条。
 *
 * [clientKey] 就是服务端的幂等去重键；`(user_id, client_key)` 唯一约束保证
 * 重发同一批不会重复入库——这是离线补传能"无脑重试"的全部根据。
 */
@Serializable
data class BatchItemDto(
    @SerialName("client_key") val clientKey: String,
    @SerialName("amount_cents") val amountCents: Long,
    val direction: String,
    val title: String = "",
    val source: String,
    @SerialName("source_app") val sourceApp: String = "",
    val note: String = "",
    @SerialName("occurred_at") val occurredAt: Long,
    val origin: String = "notification",
    @SerialName("raw_text") val rawText: String = "",
)

@Serializable
data class BatchUploadRequestDto(val items: List<BatchItemDto>)

@Serializable
data class RejectedItemDto(
    @SerialName("client_key") val clientKey: String,
    val reason: String,
)

@Serializable
data class BatchUploadResultDto(
    val received: Int,
    val inserted: Int,
    val duplicated: Int,
    val rejected: List<RejectedItemDto> = emptyList(),
)