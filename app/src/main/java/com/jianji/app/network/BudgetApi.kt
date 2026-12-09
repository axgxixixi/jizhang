package com.jianji.app.network

import okhttp3.OkHttpClient

/**
 * 预算 API。
 *
 * 与 [LedgerApi] 同一套约定：无状态，token 由调用方
 * （[com.jianji.app.data.BudgetSync]）经 `SessionManager.freshAccessToken()`
 * 提供——那是全 App 唯一的合法取 token 途径。
 *
 * [putBudgets] 是**全量替换**语义：请求里的 `items` 就是"该账号的全部预算"，
 * 空列表 = 关闭全部；调用方要传本地全量快照，不要传增量。
 */
interface BudgetApi {
    /** 当前账号的全部预算设置（0~2 条）。 */
    suspend fun getBudgets(token: String): List<BudgetDto>

    /** 全量替换并返回服务端落库后的回显。 */
    suspend fun putBudgets(token: String, items: List<BudgetItemDto>): List<BudgetDto>
}

class HttpBudgetApi(client: OkHttpClient) : BudgetApi {

    private val caller = ApiCaller(client)

    override suspend fun getBudgets(token: String): List<BudgetDto> =
        caller.get(
            ApiConfig.url("/budgets"),
            BudgetsDto.serializer(),
            token = token,
        ).items

    override suspend fun putBudgets(token: String, items: List<BudgetItemDto>): List<BudgetDto> =
        caller.put(
            ApiConfig.url("/budgets"),
            BudgetsReplaceRequestDto.serializer(),
            BudgetsReplaceRequestDto(items),
            BudgetsDto.serializer(),
            token = token,
        ).items
}