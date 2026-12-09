package com.jianji.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jianji.app.R
import com.jianji.app.ui.theme.GlassLevel
import com.jianji.app.ui.theme.glassSurface

/**
 * 简记弹窗骨架（重绘稿）：圆角 28 的卡片 + 标题 + 右上角关闭圆钮。
 *
 * 用 [Dialog] 自绘而不是 AlertDialog：重绘稿的布局（标题在左、✕ 在右上、
 * 主按钮通栏）与 M3 AlertDialog 的默认排布不同，定制它反而更绕。
 *
 * 宽度贴近重绘稿：占满可用宽度、左右各留 24dp；垂直居中。
 * 卡片整体由全屏容器承载：键盘弹出时经 [imePadding] 顶到键盘上方，
 * 内容超高时可垂直滚动（小屏 / 大字体兜底）。
 */
@Composable
fun JianjiDialog(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dismissOnClickOutside: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    // pointerInput 只挂一次、手势也不随每次重组重启；回调的最新值在这些状态里读
    // （如「记一笔」保存中会把 dismissOnClickOutside 切成 false）
    val currentDismiss = rememberUpdatedState(onDismiss)
    val currentDismissOutside = rememberUpdatedState(dismissOnClickOutside)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            // 系统层的「点外部关闭」在这里不生效：内容容器铺满全屏，任何点击都落在
            // 内容视图内，Window 不会把它判成"外部"。下面的遮罩自己处理。
            dismissOnClickOutside = false,
            // 不消费系统栏 inset：下面的 imePadding 要靠原始 IME inset
            // 把卡片顶到键盘上方（预算 / 记一笔弹窗的金额输入用得到）
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                // 点在卡片外的遮罩上 = 关掉弹窗。
                // 用 pointerInput 而不是 clickable：遮罩不该在读屏里多出一个
                // "可点击"节点（关闭动作由卡片的 ✕ 和系统返回键提供）
                .pointerInput(Unit) {
                    detectTapGestures {
                        if (currentDismissOutside.value) currentDismiss.value()
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            // 玻璃弹窗：厚玻璃（背景再花也不影响文字可读性）+ 圆角 28
            Box(
                modifier = modifier
                    .padding(horizontal = 24.dp)
                    .fillMaxWidth()
                    // 吞掉落在卡片空白处的点击，别让它冒到遮罩层把弹窗关掉；
                    // 卡片里的按钮 / 输入框先消费自己的事件，不受影响
                    .pointerInput(Unit) { detectTapGestures { } }
                    .glassSurface(
                        shape = RoundedCornerShape(28.dp),
                        level = GlassLevel.THICK,
                    ),
            ) {
                Column(modifier = Modifier.padding(22.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = title,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        val closeInteraction = remember { MutableInteractionSource() }
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .pressScale(closeInteraction, pressedScale = 0.9f)
                                .glassSurface(
                                    shape = CircleShape,
                                    level = GlassLevel.THIN,
                                    shadow = false,
                                )
                                .clickable(
                                    interactionSource = closeInteraction,
                                    indication = null,
                                    role = Role.Button,
                                    onClick = onDismiss,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_close),
                                contentDescription = "关闭",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        content()
                    }
                }
            }
        }
    }
}

/**
 * 弹窗主按钮（重绘稿）：通栏、高 48、圆角 16、主色实底；禁用时同色降透明度。
 *
 * [containerColor] / [contentColor] 默认用主题主色，危险操作（如退出登录）
 * 可传 `error` 色，仍保持与主按钮一致的尺寸和按压反馈。
 */
@Composable
fun JianjiDialogPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // 按下时底色略微压暗，配合缩放给出明确的「按到了」反馈
    val background by animateColorAsState(
        targetValue = when {
            !enabled -> containerColor.copy(alpha = 0.38f)
            pressed -> containerColor.copy(alpha = 0.88f)
            else -> containerColor
        },
        animationSpec = tween(durationMillis = 110),
        label = "primaryButtonBackground",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .pressScale(interaction, pressedScale = 0.975f)
            .background(
                color = background,
                shape = RoundedCornerShape(16.dp),
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = contentColor,
        )
    }
}