package com.jianji.app.data.import

/**
 * 可导入的账单来源。
 *
 * [wire] 与云端 `source` 字段一致（列表行据此显示「微信 / 支付宝」）；
 * [keyPrefix] 与通知链路的 `client_key` 前缀一致（`tx:WECHAT:<单号>`），
 * 这样同一笔交易无论是通知自动记账还是事后导入，都能落到同一个幂等键上。
 */
enum class BillImportSource(
    val label: String,
    val fileHint: String,
    val wire: String,
    val keyPrefix: String,
    /** 系统文件选择器使用的 MIME 类型（含 octet-stream，兼容部分文件管理器）。 */
    val mimeTypes: Array<String>,
) {
    WECHAT(
        label = "微信账单",
        fileHint = ".xlsx",
        wire = "wechat",
        keyPrefix = "WECHAT",
        mimeTypes = arrayOf(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/octet-stream",
        ),
    ),
    ALIPAY(
        label = "支付宝账单",
        fileHint = ".csv",
        wire = "alipay",
        keyPrefix = "ALIPAY",
        mimeTypes = arrayOf(
            "text/csv",
            "text/comma-separated-values",
            "application/csv",
            "text/plain",
            "application/octet-stream",
        ),
    ),
}
