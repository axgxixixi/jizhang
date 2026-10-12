package app.axg.test.data.budget

import app.axg.test.data.ledger.Bounds
import app.axg.test.data.ledger.DateRanges
import app.axg.test.data.ledger.LedgerFilter
import app.axg.test.data.ledger.Money
import app.axg.test.data.ledger.QuickRange
import java.util.TimeZone

/**
 * 预算提醒的纯领域逻辑（可 JVM 单测）。
 *
 * 语义：对一个「周期 + 金额 + 阈值」的组合，当周期内累计支出（或收入）
 * 达到金额的阈值百分比时，通过系统通知提醒一次；同一周期不重复提醒。
 */

/** 提醒类型。wire 值与记录的 `direction` 一致（expense / income）。 */
enum class BudgetKind(val wire: String, val label: String) {
    EXPENSE("expense", "支出"),
    INCOME("income", "收入"),
    ;

    companion object {
        fun fromWire(wire: String): BudgetKind? = entries.firstOrNull { it.wire == wire }
    }
}

/** 提醒周期。 */
enum class BudgetPeriod(val wire: String, val label: String, val per: String) {
    DAILY("daily", "每天", "/ 每天"),
    WEEKLY("weekly", "每周", "/ 每周"),
    MONTHLY("monthly", "每月", "/ 每月"),
    YEARLY("yearly", "每年", "/ 每年"),
    ;

    companion object {
        fun fromWire(wire: String): BudgetPeriod? = entries.firstOrNull { it.wire == wire }
    }
}

/**
 * 一条提醒配置。
 *
 * [lastNotifiedKey] = 最近提醒过的周期标识（[BudgetRules.periodKey]）。
 * 空串 = 从未提醒（或刚保存，允许按新条件重新评估）。
 */
data class BudgetSetting(
    val kind: BudgetKind,
    val amountCents: Long,
    val period: BudgetPeriod,
    /** 达到预算的百分比（整数，如 90）时提醒 */
    val threshold: Int,
    val lastNotifiedKey: String = "",
)

object BudgetRules {

    /** 可选阈值（与弹窗的 chips 一致）。默认 90。 */
    val THRESHOLDS = listOf(70, 80, 90, 100)
    const val DEFAULT_THRESHOLD = 90

    /**
     * 周期 → 查询边界。直接复用记录页快捷筛选的口径（周一起始、月初、年初），
     * 保证"本月支出"在提醒与记录页显示的是同一个区间。
     */
    fun bounds(period: BudgetPeriod, nowMs: Long, zone: TimeZone): Bounds =
        DateRanges.bounds(LedgerFilter.Quick(period.toQuickRange()), nowMs, zone)

    /** 周期边界 → 查询边界（检查时可对已算好的 bounds 再取 key）。 */
    fun periodKey(bounds: Bounds): String = (bounds.startMs ?: 0L).toString()

    /** 周期标识：那个周期的起点毫秒串——同一周期内唯一、跨周期必不同，无需再算周号。 */
    fun periodKey(period: BudgetPeriod, nowMs: Long, zone: TimeZone): String =
        periodKey(bounds(period, nowMs, zone))

    /** 周期内累计是否已达阈值（actual * 100 ≥ target * threshold）。 */
    fun reached(actualCents: Long, targetCents: Long, threshold: Int): Boolean =
        targetCents > 0 && actualCents * 100 >= targetCents * threshold

    /** 检查器用：达标且本周期还没提醒过。 */
    fun shouldAlert(setting: BudgetSetting, actualCents: Long, periodKey: String): Boolean =
        setting.lastNotifiedKey != periodKey &&
            reached(actualCents, setting.amountCents, setting.threshold)

    // ---------------- 文案 ----------------

    /** 系统通知标题。 */
    fun alertTitle(kind: BudgetKind): String =
        if (kind == BudgetKind.EXPENSE) "支出提醒" else "收入提醒"

    /**
     * 系统通知正文：
     * - 未超预算：「每月支出已达 ¥2,700（预算 ¥3,000 的 90%）」
     * - 已超预算：「每月支出 ¥3,200，已超出预算 ¥3,000」（收入不适用：只有"已达"）
     */
    fun alertBody(
        kind: BudgetKind,
        period: BudgetPeriod,
        actualCents: Long,
        targetCents: Long,
        threshold: Int,
    ): String {
        return if (kind == BudgetKind.EXPENSE && actualCents > targetCents) {
            "${period.label}支出 ${amountText(actualCents)}，已超出预算 ${amountText(targetCents)}"
        } else {
            val what = if (kind == BudgetKind.EXPENSE) "预算" else "目标"
            "${period.label}${kind.label}已达 ${amountText(actualCents)}（$what ${amountText(targetCents)} 的 $threshold%）"
        }
    }

    /** 弹窗预览条：「每月支出达到 ¥2,700（预算的 90%）时，通过通知提醒你」。 */
    fun previewText(
        kind: BudgetKind,
        period: BudgetPeriod,
        amountCents: Long,
        threshold: Int,
    ): String {
        val target = amountCents * threshold / 100
        return "${period.label}${kind.label}达到 ${amountText(target)}（预算的 $threshold%）时，通过通知提醒你"
    }

    /** 「我的」页菜单行右侧摘要：「未设置」/「每月支出 ¥3,000」/「2 项提醒」。 */
    fun summaryText(settings: Collection<BudgetSetting>): String {
        if (settings.isEmpty()) return "未设置"
        if (settings.size >= 2) return "2 项提醒"
        val s = settings.first()
        return "${s.period.label}${s.kind.label} ${amountText(s.amountCents)}"
    }

    /** 金额文案：「¥3,000」（整元去掉 .00，有零头保留两位）。 */
    fun amountText(cents: Long): String {
        val formatted = Money.format(cents)
        return "¥" + formatted.removeSuffix(".00")
    }

    private fun BudgetPeriod.toQuickRange(): QuickRange = when (this) {
        BudgetPeriod.DAILY -> QuickRange.TODAY
        BudgetPeriod.WEEKLY -> QuickRange.THIS_WEEK
        BudgetPeriod.MONTHLY -> QuickRange.THIS_MONTH
        BudgetPeriod.YEARLY -> QuickRange.THIS_YEAR
    }
}