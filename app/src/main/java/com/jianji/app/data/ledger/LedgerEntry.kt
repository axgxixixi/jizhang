package com.jianji.app.data.ledger

/**
 * 记录的来源。方形标签里的字（[tag]）对应设计稿的「餐 / 行 / 入 / 购」位置。
 */
enum class LedgerSource(val wire: String, val label: String, val tag: String) {
    WECHAT("wechat", "微信", "微"),
    ALIPAY("alipay", "支付宝", "支"),
    MANUAL("manual", "手动记录", "手"),
    CASH("cash", "现金", "现"),
    CARD("card", "银行卡", "卡"),
    OTHER("other", "其他", "其"),
    ;

    /** 带上软件名（"其他"来源自定义填了软件名时优先显示它）。 */
    fun displayLabel(sourceApp: String): String =
        if (this == OTHER && sourceApp.isNotBlank()) sourceApp else label

    companion object {
        fun fromWire(wire: String): LedgerSource =
            entries.firstOrNull { it.wire == wire } ?: MANUAL
    }
}

/**
 * 列表行的展示模型（服务端缓存 ∪ 本地待上传合并后的结果）。
 */
data class LedgerEntry(
    /** 稳定唯一键：服务端数据是 client_key，本地未同步的也是 client_key。 */
    val clientKey: String,
    /** 服务端 id；待上传的行还没有 */
    val serverId: Long?,
    val amountCents: Long,
    val isIncome: Boolean,
    val title: String,
    val source: LedgerSource,
    val sourceApp: String,
    val note: String,
    val occurredAt: Long,
    /** true = 还没同步到服务端（列表上显示"待上传"） */
    val pendingUpload: Boolean,
    val origin: String,
    val rawText: String,
    /**
     * 分类。通知自动记账默认「待确认」，手动记账由用户选择；
     * 随上传进服务端，换设备 / 重装后可随下发值恢复（合并优先级见 CategoryResolution）。
     */
    val category: BillCategory = BillCategory.PENDING,
) {
    /** 列表第二行：分类 · 来源（+ 待上传标记）。 */
    fun subtitle(): String {
        val base = "${category.label} · ${source.displayLabel(sourceApp)}"
        return if (pendingUpload) "$base · 待上传" else base
    }

    /** 第一行：名称，空了回退到来源名，保证行不出现纯空白。 */
    fun displayTitle(): String = title.ifBlank { source.displayLabel(sourceApp) }
}

/** 按日期分组的区块（页面上的一段）。 */
data class DaySection(
    /** 当日 0 点 */
    val dayMs: Long,
    val rows: List<LedgerEntry>,
    /** 当日支出合计（分）——分组头右侧的「支出 ¥86.20」小计。 */
    val expenseCents: Long = 0,
)