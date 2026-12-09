package com.jianji.app.notification

/**
 * 资金方向。
 *
 * [wire] 是与云端同步接口一致的线格式（`"income"` / `"expense"`），
 * 通知入队时直接以该字符串落库（`pending_items.direction`），解析层与存储层同一个值。
 */
enum class PaymentDirection(val wire: String) {
    INCOME("income"),
    EXPENSE("expense"),
    ;

    /** 中文方向（日志与界面文案用）。 */
    val label: String get() = if (this == INCOME) "收入" else "支出"

    companion object {
        /** 线格式反查；未知值返回 null（调用方应丢弃，不要猜方向）。 */
        fun fromWire(wire: String?): PaymentDirection? =
            entries.firstOrNull { it.wire == wire }
    }
}