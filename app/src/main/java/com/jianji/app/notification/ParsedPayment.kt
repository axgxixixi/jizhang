package com.jianji.app.notification

/**
 * 解析成功的一条支付通知。
 *
 * 字段说明：
 * - [direction]：收入 / 支出，与云端同步接口同一套线格式（见 [PaymentDirection]）；
 * - [amountCents]：金额（分），**禁止用 Float/Double 存金额**；
 * - [title]：展示名称（商户优先，取不到时落到来源名），见 [PaymentNotificationParser]；
 * - [occurredAt]：交易发生时间（取通知投递时间 postTime，同一通知重复投递时该值稳定）；
 * - [rawText]：归一化后的通知正文（截 512 字符）——随账单入库并上传云端，
 *   供核对"这笔账来自哪条通知"；诊断日志仍不输出它；
 * - [clientKey]：本地去重 + 云端幂等的统一键（有交易单号时用单号，否则用内容哈希）；
 * - [updateKey]：进程内快速去重键，挡同一条通知的多次更新（key + postTime 不变）。
 */
data class ParsedPayment(
    val source: PaymentSource,
    val direction: PaymentDirection,
    val amountCents: Long,
    val title: String,
    val occurredAt: Long,
    /** 归一化后的通知正文（入队 / 入库 / 上传全链路携带，与 test 内核一致） */
    val rawText: String,
    /** 服务端幂等去重键（client_key），同时也是本地 clientKey */
    val clientKey: String,
    /** 进程内快速去重键：同一条通知的多次更新 */
    val updateKey: String,
) {
    /** 中文方向（诊断日志用）。 */
    val directionLabel: String get() = direction.label
}