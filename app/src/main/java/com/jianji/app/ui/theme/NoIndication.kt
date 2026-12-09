package com.jianji.app.ui.theme

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.DelegatableNode

/**
 * 「无点击反馈」的 Indication：按下不画任何涟漪/高亮。
 *
 * 自绘组件（弹窗主按钮、chips、✕ 圆钮、列表操作行等）的 `clickable` 不带
 * indication 时，默认走 foundation 的 DefaultDebugIndication——那是一个**不跟随
 * 形状**的灰色矩形框（原本只是调试占位效果），在圆角/圆形按钮上四角溢出，
 * 看起来像"暴露了可点击范围的白色方框"。
 *
 * 简记的所有点击本就有实质反馈（选中态切换、弹窗关闭、删除滑出、行为本身），
 * 不需要额外的涟漪，全局以本实例替换（见 `MainActivity` 根部的
 * `CompositionLocalProvider(LocalIndication provides NoIndication)`）。
 * M3 组件（AlertDialog / Snackbar 的按钮）自带 ripple，不受影响。
 *
 * 实现是 `IndicationNodeFactory`（新 API：旧 IndicationInstance 已废弃为 error 级）：
 * 返回一个什么都不做的空 [Modifier.Node]——不声明任何绘制，只持有交互订阅。
 * 单例本身天然满足工厂的 equals 契约（所有交互源共享同一行为，无状态）。
 */
object NoIndication : IndicationNodeFactory {

    override fun create(interactionSource: InteractionSource): DelegatableNode =
        object : Modifier.Node() {}

    // IndicationNodeFactory 把这两个列为必须实现（按"值"比较、跨交互源共享节点）。
    // 单例按恒等比较即可：唯一实例，行为无状态。
    override fun equals(other: Any?): Boolean = other === this

    override fun hashCode(): Int = System.identityHashCode(this)
}