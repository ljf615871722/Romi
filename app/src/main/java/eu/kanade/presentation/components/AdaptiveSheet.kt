package eu.kanade.presentation.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import eu.kanade.presentation.theme.GlassTokens
import eu.kanade.tachiyomi.ui.home.DialogBlurBehind
import mihon.presentation.core.util.isTabletUi
import tachiyomi.presentation.core.components.AdaptiveSheet as AdaptiveSheetImpl

/**
 * Sheet with adaptive position aligned to bottom on small screen, otherwise aligned to center
 * and will not be able to dismissed with swipe gesture.
 *
 * Max width of the content is set to 460 dp.
 *
 * p63 玻璃弹窗（整站改版第三块）：短弹窗走规范玻璃面
 * （GlassTokens Dialog 档 tint + rim 高光 + 雾玫瑰发丝线）；
 * 调用方传 [containerColor] 的长文本/阅读设置保持实色
 * 不透明（Boss 2026-12-14 定），不画玻璃装饰。
 * Dialog 是独立窗口，不在此采 Kyant backdrop（跨窗坐标
 * 抛错风险，见 glassDialogSurface 注释）；窗内降级面，
 * 真采样等弹窗 overlay 化。
 */
@Composable
fun AdaptiveSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    enableImplicitDismiss: Boolean = true,
    containerColor: Color? = null,
    content: @Composable () -> Unit,
) {
    val isTabletUi = isTabletUi()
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
    val hairlineColor = (if (isLightTheme) {
        GlassTokens.RosePrimary
    } else {
        GlassTokens.RosePrimaryDark
    }).copy(alpha = GlassTokens.DialogRoseHairlineAlpha)

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = dialogProperties,
    ) {
        // p63 短弹窗玻璃面才模糊窗后画面；长文本实色不模糊。
        DialogBlurBehind(enabled = isGlassSurface)
        AdaptiveSheetImpl(
            isTabletUi = isTabletUi,
            enableImplicitDismiss = enableImplicitDismiss,
            onDismissRequest = onDismissRequest,
            modifier = modifier,
            containerColor = effectiveContainerColor,
            isGlassSurface = isGlassSurface,
            rimColor = rimColor,
            hairlineColor = hairlineColor,
        ) {
            content()
        }
    }
}

private val dialogProperties = DialogProperties(
    usePlatformDefaultWidth = false,
    decorFitsSystemWindows = true,
)
