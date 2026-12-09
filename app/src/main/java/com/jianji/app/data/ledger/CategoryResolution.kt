package com.jianji.app.data.ledger

import com.jianji.app.network.TransactionDto

/**
 * 服务端条目写入缓存时的分类决议（纯函数，可 JVM 单测）。
 *
 * 服务端会把上传时的分类原样下发，但下发值不能直接覆盖本地：用户在本机的
 * 显式选择（手动记的、上传后改过的，都记在覆盖表里）必须优先，否则刷新一次
 * 就会把本地分类改回去。「待确认」不算显式选择——它本就是"还没有分类"的语义。
 *
 * 优先级：
 * 1. **本地旧行已有的明确分类**——那是用户在本机的显式选择，不能被一次刷新改掉；
 * 2. 服务端下发的 wire；
 * 3. 新行默认：`origin == "manual"` → 其他（历史手动数据当时没得选分类），
 *    否则「待确认」（通知记的，本就缺分类信息，如实呈现）。
 */
object CategoryResolution {

    fun resolve(local: Map<String, BillCategory>, dto: TransactionDto): BillCategory {
        // 1. 本地旧值优先（明确分类；PENDING 不算"明确"，允许被服务端值覆盖）
        local[dto.clientKey]?.takeIf { !it.isPending }?.let { return it }
        // 2. 服务端下发值
        BillCategory.fromWire(dto.category)?.let { return it }
        // 3. 本地只存着「待确认」时也沿用（比回落到新行默认更贴近事实）
        local[dto.clientKey]?.let { return it }
        // 4. 新行默认
        return if (dto.origin == "manual") BillCategory.OTHER else BillCategory.PENDING
    }
}