package com.jianji.app.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 账本 DTO，与后端 `app/schemas.py` 逐字段对齐（snake_case 用 [SerialName]）。
 *
 * 时间一律毫秒；金额一律「分」。
 *
 * 覆盖同步链路用到的全部接口：按区间拉列表（填充缓存 / 回填服务端 id）、
 * 汇总、统计、批量上传、删除。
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
    /**
     * 分类 wire 值（food / shop / … / pending）。
     *
     * 服务端下发时带这个字段（缺省 null 只为兼容老数据）；网络解析缺省时，
     * 读本地缓存的行会由库里的 category 列填充（缓存行 → DTO → 合并视图的通路）。
     * 缺省值如何与本地已选分类合并，见 `CategoryResolution`。
     */
    val category: String? = null,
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
 *
 * [category] 是本地分类的 wire 值；服务端对未知 / 缺失值**不拒绝**，
 * 按 origin 回落（manual → other，其余 → pending），与本地口径一致。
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
    val category: String? = null,
)

@Serializable
data class BatchUploadRequestDto(val items: List<BatchItemDto>)

/** 修改一条已上传记录的分类（PUT /transactions/{id}/category）。 */
@Serializable
data class CategoryUpdateRequestDto(val category: String)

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