package eu.kanade.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import eu.kanade.presentation.theme.GlassTokens

/**
 * 枫漫设计系统 Step A（4.7.20）：统一弹窗/底弹入口。
 *
 * 口径（Boss 2026-12-16 定）：
 * - 圆角统一 28dp（GlassTokens.DialogCornerRadius）；
 * - 短弹窗/确认框 = 雾面：surfaceContainerHigh @ 0.85/0.88 + 顶部白高光
 *   + 1dp 白 rim + 1dp 淡雾玫瑰发丝线；不模糊、不采样（Dialog 独立窗口）；
 * - 长文本/密集列表/输入表单 = 实色（[solid] = true）：surfaceContainerHigh
 *   不透明，不加高光/发丝线，保小字对比度；仍关 tonal/shadow elevation，
 *   防 M3 紫色 surfaceTint 漂色。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FengmanDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    solid: Boolean = false,
    properties: DialogProperties = DialogProperties(),
) {
    val isLightTheme = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val colors = MaterialTheme.colorScheme
    val containerColor = if (solid) {
        colors.surfaceContainerHigh
    } else {
        colors.surfaceContainerHigh.copy(alpha = fengmanDialogFogAlpha(isLightTheme))
    }

    BasicAlertDialog(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        properties = properties,
    ) {
        Surface(
            modifier = Modifier.sizeIn(minWidth = 280.dp, maxWidth = 560.dp),
            shape = RoundedCornerShape(GlassTokens.DialogCornerRadius),
            color = containerColor,
            contentColor = colors.onSurface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .then(if (solid) Modifier else Modifier.fengmanDialogFogDecor(isLightTheme))
                    .padding(24.dp),
            ) {
                icon?.let { iconContent ->
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .size(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CompositionLocalProvider(
                            LocalContentColor provides colors.onSurfaceVariant,
                        ) {
                            iconContent()
                        }
                    }
                }
                title?.let { titleContent ->
                    CompositionLocalProvider(
                        LocalContentColor provides colors.onSurface,
                        LocalTextStyle provides MaterialTheme.typography.headlineSmall,
                    ) {
                        Box(
                            modifier = Modifier.padding(top = if (icon == null) 0.dp else 16.dp),
                        ) {
                            titleContent()
                        }
                    }
                }
                text?.let { textContent ->
                    CompositionLocalProvider(
                        LocalContentColor provides colors.onSurfaceVariant,
                        LocalTextStyle provides MaterialTheme.typography.bodyMedium,
                    ) {
                        Box(
                            modifier = Modifier.padding(top = if (title == null) 0.dp else 16.dp),
                        ) {
                            textContent()
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.End)
                        .padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    dismissButton?.invoke()
                    confirmButton()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FengmanBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    skipPartiallyExpanded: Boolean = true,
    solid: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val isLightTheme = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val colors = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = skipPartiallyExpanded,
    )
    val containerColor = if (solid) {
        colors.surfaceContainerHigh
    } else {
        colors.surfaceContainerHigh.copy(alpha = fengmanDialogFogAlpha(isLightTheme))
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        shape = RoundedCornerShape(
            topStart = GlassTokens.DialogCornerRadius,
            topEnd = GlassTokens.DialogCornerRadius,
        ),
        containerColor = containerColor,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (solid) Modifier else Modifier.fengmanDialogFogDecor(isLightTheme)),
            content = content,
        )
    }
}

internal fun fengmanDialogFogAlpha(isLightTheme: Boolean): Float =
    if (isLightTheme) {
        GlassTokens.DialogTintAlphaLight
    } else {
        GlassTokens.DialogTintAlphaDark
    }

/** 弹窗雾面装饰：顶部白高光渐隐 + 1dp 白 rim + 1dp 淡雾玫瑰发丝线。 */
fun Modifier.fengmanDialogFogDecor(isLightTheme: Boolean): Modifier = drawBehind {
    drawRect(
        brush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.10f),
            0.35f to Color.Transparent,
        ),
    )
    drawRect(
        color = Color.White.copy(
            alpha = if (isLightTheme) {
                GlassTokens.DialogRimAlphaLight
            } else {
                GlassTokens.DialogRimAlphaDark
            },
        ),
        size = Size(size.width, 1.dp.toPx()),
    )
    val rose = if (isLightTheme) GlassTokens.RosePrimary else GlassTokens.RosePrimaryDark
    drawRect(
        color = rose.copy(alpha = GlassTokens.DialogRoseHairlineAlpha),
        topLeft = Offset(0f, 1.dp.toPx()),
        size = Size(size.width, 1.dp.toPx()),
    )
}
