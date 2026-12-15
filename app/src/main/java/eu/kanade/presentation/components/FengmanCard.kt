package eu.kanade.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import eu.kanade.presentation.theme.FengmanTokens

/**
 * 枫漫设计系统 v2：奶油实色卡片。
 *
 * 规范 §1：卡片 = surfaceContainerLow 实色 + 16dp 圆角 + 0.5dp 淡描边，
 * 不做玻璃、不叠 M3 灰影。可点击时使用全局雾玫瑰轻按压反馈。
 */
@Composable
fun FengmanCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    shape: Shape = FengmanTokens.Radius.CardShape,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant
        .copy(alpha = FengmanTokens.Border.OutlineAlpha),
    borderWidth: Dp = FengmanTokens.Border.Hairline,
    content: @Composable BoxScope.() -> Unit,
) {
    val base = modifier
        .clip(shape)
        .background(color = containerColor, shape = shape)
        .border(width = borderWidth, color = borderColor, shape = shape)
    val clickableModifier = if (onClick != null) {
        base.clickable(onClick = onClick)
    } else {
        base
    }
    Box(modifier = clickableModifier, content = content)
}
