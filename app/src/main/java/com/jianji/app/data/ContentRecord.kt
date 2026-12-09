package com.jianji.app.data

/**
 * 内容级去重用的已有记录摘要。
 *
 * [clientKey] 用于精确去重；其余字段用于识别「通知已记过、导入又出现」的同一笔：
 * 通知记账拿不到交易单号时用的是内容哈希，和账单文件里的交易单号对不上，
 * 只能靠来源 + 金额 + 方向 + 时间 + 名称来判断。
 */
data class ContentRecord(
    val clientKey: String,
    val source: String,
    val amountCents: Long,
    val direction: String,
    val title: String,
    val occurredAt: Long,
)
