package com.jianji.app.data.ledger

import androidx.annotation.DrawableRes
import com.jianji.app.R

/**
 * 记账方向（支出 / 收入）。
 *
 * 数据层沿用字符串 wire（"expense" / "income"，与上传接口一致），
 * 这个枚举只服务于 UI 与筛选查询，避免各处手写魔法字符串。
 */
enum class BillDirection(val wire: String, val label: String, val sign: String) {
    EXPENSE("expense", "支出", "−"),
    INCOME("income", "收入", "＋"),
    ;

    companion object {
        /** 不认识的 wire 返回 null（调用方决定回落策略）。 */
        fun fromWire(wire: String?): BillDirection? = entries.firstOrNull { it.wire == wire }
    }
}

/**
 * 账单分类。
 *
 * wire 值与设计稿的分类 key 逐字一致（food / shop / trans / home / fun / med / edu /
 * work / red / other），并与后端 `schemas.CATEGORIES` 同一套值——上传与改分类
 * 接口都直接用它，不需要再做映射。
 *
 * [PENDING]（待确认）是通知自动记账的默认分类：通知里只有商户名，
 * 不去猜它属于哪类，标成「待确认」如实呈现；手动记账时用户在宫格里选具体分类。
 */
enum class BillCategory(
    /** 与后端 `schemas.CATEGORIES` 及上传 / 改分类接口逐字一致。 */
    val wire: String,
    val label: String,
    @param:DrawableRes val iconRes: Int,
    /** 该分类适用的方向（手动记账宫格按方向过滤；待确认与「其他」两个方向都适用）。 */
    val directions: Set<BillDirection>,
) {
    FOOD("food", "餐饮", R.drawable.ic_cat_food, setOf(BillDirection.EXPENSE)),
    SHOP("shop", "购物", R.drawable.ic_cat_shop, setOf(BillDirection.EXPENSE)),
    TRANS("trans", "交通", R.drawable.ic_cat_trans, setOf(BillDirection.EXPENSE)),
    HOME("home", "居家", R.drawable.ic_cat_home, setOf(BillDirection.EXPENSE)),
    FUN("fun", "娱乐", R.drawable.ic_cat_fun, setOf(BillDirection.EXPENSE)),
    MED("med", "医疗", R.drawable.ic_cat_med, setOf(BillDirection.EXPENSE)),
    EDU("edu", "学习", R.drawable.ic_cat_edu, setOf(BillDirection.EXPENSE)),
    WORK("work", "工资", R.drawable.ic_cat_work, setOf(BillDirection.INCOME)),
    RED("red", "红包", R.drawable.ic_cat_red, setOf(BillDirection.INCOME)),
    OTHER("other", "其他", R.drawable.ic_cat_other, setOf(BillDirection.EXPENSE, BillDirection.INCOME)),
    PENDING("pending", "待确认", R.drawable.ic_cat_pending, setOf(BillDirection.EXPENSE, BillDirection.INCOME)),
    ;

    /** 是否「待确认」（通知自动记账的默认分类）。 */
    val isPending: Boolean get() = this == PENDING

    companion object {
        /** 不认识的 wire 返回 null（调用方决定回落策略）。 */
        fun fromWire(wire: String?): BillCategory? = entries.firstOrNull { it.wire == wire }

        /**
         * 读库 / 读网络时的兜底：不认识的 wire 一律按「待确认」处理。
         *
         * 选待确认而不是「其他」：未知来源的记录同样缺少可信分类，
         * 如实呈现给用户比归到某个具体分类更诚实。
         */
        fun fromWireOrPending(wire: String?): BillCategory = fromWire(wire) ?: PENDING

        /** 手动记账「支出」可选的分类（不含待确认——它只属于自动记账）。 */
        val expenseChoices: List<BillCategory> =
            entries.filter { !it.isPending && BillDirection.EXPENSE in it.directions }

        /** 手动记账「收入」可选的分类（不含待确认）。 */
        val incomeChoices: List<BillCategory> =
            entries.filter { !it.isPending && BillDirection.INCOME in it.directions }

        /** 某个方向下的手动可选分类。 */
        fun choicesFor(direction: BillDirection): List<BillCategory> =
            if (direction == BillDirection.EXPENSE) expenseChoices else incomeChoices
    }
}