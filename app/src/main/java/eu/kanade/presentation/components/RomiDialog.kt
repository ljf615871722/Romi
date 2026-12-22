package eu.kanade.presentation.components

import androidx.compose.foundation.background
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import eu.kanade.presentation.theme.GlassTokens
import eu.kanade.tachiyomi.ui.home.GlassDialogMode
import eu.kanade.tachiyomi.ui.home.LocalGlassDialogHost

/**
 * 岚漫设计系统 Step A（4.7.20）：统一弹窗/底弹入口。
 *
 * 口径（Boss 2026-12-16 定）：
 * - 圆角统一 28dp（GlassTokens.DialogCornerRadius）；
 * - 短弹窗/确认框 = 玻璃：surfaceContainerHigh tint；4.7.75 起页面有
 *   同窗 overlay 宿主时走 Kyant backdrop 真模糊/折射，不再开独立
 *   Dialog 窗口；无宿主（阅读器独立 Activity/预览）回落静态雾面。
 * - 长文本/密集列表/输入表单 = 实色（[solid] = true）：surfaceContainerHigh
 *   不透明，不加高光/发丝线，保小字对比度；仍关 tonal/shadow elevation，
 *   防 M3 紫色 surfaceTint 漂色。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RomiDialog(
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
    val glassDialogHost = LocalGlassDialogHost.current
    if (glassDialogHost != null) {
        val token = remember { Any() }
        val body: @Composable () -> Unit = {
            RomiDialogContent(
                icon = icon,
                title = title,
                text = text,
                dismissButton = dismissButton,
                confirmButton = confirmButton,
                decorate = false,
                isLightTheme = false,
            )
        }
        SideEffect {
            glassDialogHost.show(
                token = token,
                mode = GlassDialogMode.Dialog,
                solid = solid,
                dismissOnBackPress = properties.dismissOnBackPress,
                dismissOnClickOutside = properties.dismissOnClickOutside,
                dismissOnDrag = false,
                onDismiss = onDismissRequest,
                content = body,
            )
        }
        DisposableEffect(token) {
            onDispose { glassDialogHost.hide(token) }
        }
        return
    }

    val isLightTheme = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val colors = MaterialTheme.colorScheme
    val containerColor = if (solid) {
        colors.surfaceContainerHigh
    } else {
        colors.surfaceContainerHigh.copy(alpha = romiDialogFogAlpha(isLightTheme))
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
            RomiDialogContent(
                icon = icon,
                title = title,
                text = text,
                dismissButton = dismissButton,
                confirmButton = confirmButton,
                decorate = !solid,
                isLightTheme = isLightTheme,
            )
        }
    }
}

@Composable
private fun RomiDialogContent(
    icon: (@Composable () -> Unit)?,
    title: (@Composable () -> Unit)?,
    text: (@Composable () -> Unit)?,
    dismissButton: (@Composable () -> Unit)?,
    confirmButton: @Composable () -> Unit,
    decorate: Boolean,
    isLightTheme: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .then(if (decorate) Modifier.romiDialogFogDecor(isLightTheme) else Modifier)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RomiBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    skipPartiallyExpanded: Boolean = true,
    solid: Boolean = false,
    // 1.2：底弹统一自带拖拽把手（同窗 overlay 与独立窗口降级一致），调用方无需各自重复绘制。
    showDragHandle: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val glassDialogHost = LocalGlassDialogHost.current
    if (glassDialogHost != null) {
        val token = remember { Any() }
        val body: @Composable () -> Unit = {
            Column(
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (showDragHandle) {
                    RomiSheetDragHandle(Modifier.align(Alignment.CenterHorizontally))
                }
                content()
            }
        }
        SideEffect {
            glassDialogHost.show(
                token = token,
                mode = GlassDialogMode.Sheet,
                solid = solid,
                dismissOnBackPress = true,
                dismissOnClickOutside = true,
                dismissOnDrag = true,
                onDismiss = onDismissRequest,
                content = body,
            )
        }
        DisposableEffect(token) {
            onDispose { glassDialogHost.hide(token) }
        }
        return
    }

    val isLightTheme = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val colors = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = skipPartiallyExpanded,
    )
    val containerColor = if (solid) {
        colors.surfaceContainerHigh
    } else {
        colors.surfaceContainerHigh.copy(alpha = romiDialogFogAlpha(isLightTheme))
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
                .then(if (solid) Modifier else Modifier.romiDialogFogDecor(isLightTheme)),
        ) {
            if (showDragHandle) {
                RomiSheetDragHandle(Modifier.align(Alignment.CenterHorizontally))
            }
            content()
        }
    }
}

@Composable
internal fun RomiSheetDragHandle(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .padding(top = 10.dp, bottom = 6.dp)
            .size(width = 36.dp, height = 4.dp)
            .background(
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f),
                RoundedCornerShape(percent = 50),
            ),
    )
}

internal fun romiDialogFogAlpha(isLightTheme: Boolean): Float =
    if (isLightTheme) {
        GlassTokens.DialogTintAlphaLight
    } else {
        GlassTokens.DialogTintAlphaDark
    }

/** 弹窗雾面装饰：顶部白高光渐隐 + 1dp 白 rim。 */
fun Modifier.romiDialogFogDecor(isLightTheme: Boolean): Modifier = drawBehind {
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
}
