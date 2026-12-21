package eu.kanade.presentation.more.settings.widget

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import eu.kanade.domain.ui.model.ThemeMode
import eu.kanade.presentation.theme.RomiTokens
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

private val options = mapOf(
    ThemeMode.SYSTEM to MR.strings.theme_system,
    ThemeMode.LIGHT to MR.strings.theme_light,
    ThemeMode.DARK to MR.strings.theme_dark,
)

@Composable
internal fun AppThemeModePreferenceWidget(
    value: ThemeMode,
    onItemClick: (ThemeMode) -> Unit,
) {
    BasePreferenceWidget(
        subcomponent = {
            // 岚漫设计系统 v2：三段式选择器 16dp 圆角 + 发丝描边，48dp 触控高。
            val scheme = MaterialTheme.colorScheme
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PrefsHorizontalPadding)
                    .height(48.dp)
                    .border(
                        width = RomiTokens.Border.Hairline,
                        color = scheme.outlineVariant.copy(alpha = RomiTokens.Border.OutlineAlpha),
                        shape = RomiTokens.Radius.CardShape,
                    )
                    .clip(RomiTokens.Radius.CardShape),
            ) {
                options.onEachIndexed { index, (mode, labelRes) ->
                    val selected = mode == value
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clickable { onItemClick(mode) }
                            .background(
                                if (selected) scheme.primary else scheme.surface,
                            )
                            // 选项间发丝线分隔，选中格顶部加雾玫瑰主色实线
                            .drawBehind {
                                if (index > 0) {
                                    drawLine(
                                        color = scheme.outlineVariant,
                                        start = Offset(0f, 0f),
                                        end = Offset(0f, size.height),
                                        strokeWidth = 1.dp.toPx(),
                                    )
                                }
                                if (selected) {
                                    drawLine(
                                        color = scheme.primary,
                                        start = Offset(0f, 0f),
                                        end = Offset(size.width, 0f),
                                        strokeWidth = 3.dp.toPx(),
                                    )
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) scheme.onPrimary else scheme.onSurface,
                        )
                    }
                }
            }
        },
    )
}
