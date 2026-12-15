package eu.kanade.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.FengmanTokens

/**
 * 枫漫设计系统 v2：雾玫瑰实色胶囊按钮（如来源页「最新」）。
 * 全圆角 + primaryContainer 底 + onPrimaryContainer 字，按压走全局轻反馈。
 */
@Composable
fun FengmanPillButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(
        horizontal = FengmanTokens.Spacing.Medium,
        vertical = 6.dp,
    ),
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .clip(FengmanTokens.Radius.PillShape)
            .background(
                color = if (enabled) colors.primaryContainer else colors.surfaceContainerHigh,
                shape = FengmanTokens.Radius.PillShape,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(contentPadding),
        contentAlignment = contentAlignment,
        content = content,
    )
}

/**
 * 枫漫设计系统 v2：雾玫瑰实色圆钮（如书架分组折叠箭头）。
 * 外圈保证 ≥44dp 触控区（可调），内圈是 visualSize 的视觉圆钮；
 * 内容层内不使用仿玻璃面——玻璃只走记录层外真采样。
 */
@Composable
fun FengmanRoseIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    visualSize: Dp = 30.dp,
    minTouchWidth: Dp = FengmanTokens.Sizing.TouchTargetMin,
    minTouchHeight: Dp = FengmanTokens.Sizing.TouchTargetMin,
    shape: Shape = FengmanTokens.Radius.CircleShape,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .defaultMinSize(minWidth = minTouchWidth, minHeight = minTouchHeight)
            .clip(FengmanTokens.Radius.PillShape)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription?.let { this.contentDescription = it }
                role = Role.Button
            },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(visualSize)
                .clip(shape)
                .background(colors.primaryContainer, shape),
        ) {
            content()
        }
    }
}
