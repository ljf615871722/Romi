package tachiyomi.presentation.core.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import tachiyomi.presentation.core.theme.RomiCoreTokens

/**
 * 岚漫统一线性进度条（1.2.2）：雾玫瑰 primary + 淡玫瑰轨道 + 胶囊圆角。
 * 全 App 替代 M3 默认 LinearProgressIndicator，保证进度反馈视觉一致。
 */
@Composable
fun RomiLinearProgressIndicator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
    height: Dp = 4.dp,
) {
    LinearProgressIndicator(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RomiCoreTokens.Radius.PillShape),
        color = color,
        trackColor = trackColor,
    )
}

/** 定量进度版本（下载、搜索、翻译等）。 */
@Composable
fun RomiLinearProgressIndicator(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
    height: Dp = 4.dp,
) {
    LinearProgressIndicator(
        progress = progress,
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RomiCoreTokens.Radius.PillShape),
        color = color,
        trackColor = trackColor,
    )
}
