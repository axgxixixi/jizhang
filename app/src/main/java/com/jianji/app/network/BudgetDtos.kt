package com.jianji.app.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 预算 DTO，与后端 budgets 接口逐字段对齐（snake_case 用 [SerialName]）。
 *
 * 契约：
 * - `GET /budgets` → `data: { "items": [BudgetDto] }`（0~2 条，kind 各最多一条）
 * - `PUT /budgets` → body `{ "items": [BudgetItemDto] }`，**全量替换**
 *   （空列表 = 关闭全部），回显落库结果（同样包在 `items` 里）
 *
 * 金额一律「分」；[BudgetDto.updatedAt] 是毫秒时间戳。
 *
 * 刻意**没有** `last_notified_key`：那是按设备本地时区算出的提醒去重状态，
 * 多设备同步会互相压制提醒，服务端不存、客户端也不传（存本地即可）。
 */

/** 上传用的预算条目（PUT 请求体里的单条）。 */
@Serializable
data class BudgetItemDto(
    /** "expense" | "income" */
    val kind: String,
    @SerialName("amount_cents") val amountCents: Long,
    /** 目前后端只接受 "monthly" */
    val period: String,
    /** 达到预算的百分比（服务端只接受 70 / 80 / 90 / 100） */
    val threshold: Int,
)

/** 服务端下发的预算条目（比上传多一个 `updated_at`）。 */
@Serializable
data class BudgetDto(
    val kind: String,
    @SerialName("amount_cents") val amountCents: Long,
    val period: String,
    val threshold: Int,
    @SerialName("updated_at") val updatedAt: Long,
)

/** GET / PUT 响应里 `data` 的信封（`{"items": [...]}`）。 */
@Serializable
data class BudgetsDto(val items: List<BudgetDto> = emptyList())

@Serializable
data class BudgetsReplaceRequestDto(val items: List<BudgetItemDto>)