package com.jianji.app.data.budget

import com.jianji.app.data.ledger.Bounds
import com.jianji.app.data.ledger.DateRanges
import com.jianji.app.data.ledger.LedgerFilter
import com.jianji.app.data.ledger.QuickRange
import com.jianji.app.util.MoneyFormat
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
enum class BudgetPeriod(
    val wire: String,
    val label: String,
    val per: String,
    /** 提醒文案里的时段词（「今日 / 本周 / 本月 / 今年」）。 */
    val alertLabel: String,
) {
    DAILY("daily", "每天", "/ 每天", "今日"),
    WEEKLY("weekly", "每周", "/ 每周", "本周"),
    MONTHLY("monthly", "每月", "/ 每月", "本月"),
    YEARLY("yearly", "每年", "/ 每年", "今年"),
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

    // ---------------- 预算进度（首页 hero 卡与「我的」页预算卡共用） ----------------

    /**
     * 预算进度。
     *
     * [remainingCents] 超支时为负（`-remaining` 就是超出额）；
     * [ratio] 已封顶到 1（进度条用），[percent] 不封顶到 100（如实展示超支程度）。
     */
    data class BudgetProgress(
        /** 预算目标（分）；0 = 未设置。 */
        val targetCents: Long,
        /** 已用百分比（整数，0..999）。 */
        val percent: Int,
        /** 剩余额度（分）；超支时为负。 */
        val remainingCents: Long,
        /** 进度条比例（0f..1f）。 */
        val ratio: Float,
    ) {
        /** 是否超支。 */
        val exceeded: Boolean get() = remainingCents < 0

        /** 是否设置过预算（未设置时 hero 卡不显示进度行）。 */
        val configured: Boolean get() = targetCents > 0

        companion object {
            /** 未设置预算（`budgetCents` 为 null 或 <= 0）。 */
            val None = BudgetProgress(targetCents = 0, percent = 0, remainingCents = 0, ratio = 0f)
        }
    }

    /**
     * 计算预算进度。
     *
     * [budgetCents] 为 null 或 <= 0 视同未设置：一个 0 元的预算没有意义，
     * 不该拿它算出「已超出」。
     */
    fun progress(expenseCents: Long, budgetCents: Long?): BudgetProgress {
        val budget = budgetCents?.takeIf { it > 0L } ?: return BudgetProgress.None
        return BudgetProgress(
            targetCents = budget,
            percent = (expenseCents * 100 / budget).coerceIn(0L, 999L).toInt(),
            remainingCents = budget - expenseCents,
            ratio = (expenseCents.toDouble() / budget.toDouble()).coerceIn(0.0, 1.0).toFloat(),
        )
    }

    // ---------------- 文案 ----------------

    /** 系统通知标题。 */
    fun alertTitle(kind: BudgetKind): String =
        if (kind == BudgetKind.EXPENSE) "支出提醒" else "收入提醒"

    /** 提醒线金额：预算 × 阈值%（「预算设置」里算出的那个数，如 100 的 90% = 90）。 */
    fun alertLineCents(targetCents: Long, threshold: Int): Long =
        targetCents * threshold / 100

    /**
     * 提醒正文（系统通知与 App 内弹窗共用同一份文案）：
     * - 未超预算：「今日支出已达 ¥90」——显示**提醒线金额**（预算 × 阈值%），
     *   不带"预算的百分之多少"的附加说明
     * - 已超预算：「本月支出 ¥3,200，已超出预算 ¥3,000」（收入不适用：只有"已达"）
     */
    fun alertBody(
        kind: BudgetKind,
        period: BudgetPeriod,
        actualCents: Long,
        targetCents: Long,
        threshold: Int,
    ): String {
        return if (kind == BudgetKind.EXPENSE && actualCents > targetCents) {
            "${period.alertLabel}支出 ${amountText(actualCents)}，已超出预算 ${amountText(targetCents)}"
        } else {
            "${period.alertLabel}${kind.label}已达 ${amountText(alertLineCents(targetCents, threshold))}"
        }
    }

    /** 弹窗预览条：「今日支出达到 ¥90 时，通过通知提醒你」（与提醒正文同一口径）。 */
    fun previewText(
        kind: BudgetKind,
        period: BudgetPeriod,
        amountCents: Long,
        threshold: Int,
    ): String {
        val target = alertLineCents(amountCents, threshold)
        return "${period.alertLabel}${kind.label}达到 ${amountText(target)} 时，通过通知提醒你"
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
        val formatted = MoneyFormat.formatMinor(cents)
        return "¥" + formatted.removeSuffix(".00")
    }

    private fun BudgetPeriod.toQuickRange(): QuickRange = when (this) {
        BudgetPeriod.DAILY -> QuickRange.TODAY
        BudgetPeriod.WEEKLY -> QuickRange.THIS_WEEK
        BudgetPeriod.MONTHLY -> QuickRange.THIS_MONTH
        BudgetPeriod.YEARLY -> QuickRange.THIS_YEAR
    }
}