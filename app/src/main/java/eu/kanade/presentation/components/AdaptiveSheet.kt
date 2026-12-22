package eu.kanade.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import eu.kanade.presentation.theme.GlassTokens
import eu.kanade.presentation.theme.rememberRomiTwoPane
import eu.kanade.tachiyomi.ui.home.GlassDialogMode
import eu.kanade.tachiyomi.ui.home.LocalGlassDialogHost
import tachiyomi.presentation.core.components.AdaptiveSheet as AdaptiveSheetImpl

/**
 * Sheet with adaptive position aligned to bottom on small screen, otherwise aligned to center
 * and will not be able to dismissed with swipe gesture.
 *
 * Max width of the content is set to 460 dp.
 *
 * 4.7.75：全 App 弹窗/底弹同窗 overlay 化。页面有 [LocalGlassDialogHost]
 * 时注册到页面根层 overlay，走 Kyant backdrop 真玻璃（不再开独立
 * Dialog 窗口）；dialog 里有宿主内容统一由 [eu.kanade.tachiyomi.ui.home.GlassDialogOverlay]
 * 负责遮罩/定位/圆角。无宿主（如阅读器独立 Activity/预览）回落原
 * Dialog + 静态雾面实现。
 */
@Composable
fun AdaptiveSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    enableImplicitDismiss: Boolean = true,
    containerColor: Color? = null,
    content: @Composable () -> Unit,
) {
    val glassDialogHost = LocalGlassDialogHost.current
    if (glassDialogHost != null) {
        val token = remember { Any() }
        val isSolid = containerColor != null
        val body: @Composable () -> Unit = {
            Column(modifier = Modifier.fillMaxWidth()) {
                // 1.2.2：与 RomiBottomSheet 统一，所有底弹自带同款拖拽把手
                RomiSheetDragHandle(Modifier.align(Alignment.CenterHorizontally))
                content()
            }
        }
        SideEffect {
            glassDialogHost.show(
                token = token,
                mode = GlassDialogMode.Sheet,
                solid = isSolid,
                dismissOnBackPress = enableImplicitDismiss,
                dismissOnClickOutside = enableImplicitDismiss,
                dismissOnDrag = enableImplicitDismiss,
                onDismiss = onDismissRequest,
                content = body,
            )
        }
        DisposableEffect(token) {
            onDispose { glassDialogHost.hide(token) }
        }
        return
    }

    val isTabletUi = rememberRomiTwoPane()
    val isLightTheme = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val isGlassSurface = containerColor == null
    val effectiveContainerColor = containerColor
        ?: MaterialTheme.colorScheme.surfaceContainerHigh.copy(
            alpha = if (isLightTheme) {
                GlassTokens.DialogTintAlphaLight
            } else {
                GlassTokens.DialogTintAlphaDark
            },
        )
    val rimColor = Color.White.copy(
        alpha = if (isLightTheme) {
            GlassTokens.DialogRimAlphaLight
        } else {
            GlassTokens.DialogRimAlphaDark
        },
    )

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = true,
            dismissOnBackPress = enableImplicitDismiss,
            dismissOnClickOutside = enableImplicitDismiss,
        ),
    ) {
        // p63 短弹窗玻璃面才模糊窗后画面；长文本实色不模糊。
        AdaptiveSheetImpl(
            isTabletUi = isTabletUi,
            enableImplicitDismiss = enableImplicitDismiss,
            onDismissRequest = onDismissRequest,
            modifier = modifier,
            containerColor = effectiveContainerColor,
            isGlassSurface = isGlassSurface,
            rimColor = rimColor,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                RomiSheetDragHandle(Modifier.align(Alignment.CenterHorizontally))
                content()
            }
        }
    }
}
