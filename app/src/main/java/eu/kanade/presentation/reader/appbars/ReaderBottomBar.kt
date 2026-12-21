package eu.kanade.presentation.reader.appbars

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.ui.reader.setting.ReaderOrientation
import eu.kanade.presentation.theme.RomiTokens
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import mihon.icons.custommaterialsymbols.CustomMaterialSymbols
import mihon.icons.custommaterialsymbols.rounded.CropOff
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Crop
import mihon.icons.materialsymbols.rounded.Settings
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun ReaderBottomBar(
    readingMode: ReadingMode,
    onClickReadingMode: () -> Unit,
    orientation: ReaderOrientation,
    onClickOrientation: () -> Unit,
    cropEnabled: Boolean,
    onClickCropBorder: () -> Unit,
    onClickSettings: () -> Unit,
    // 日漫本地翻译 P0：底栏"翻译"入口，显示译图时高亮。
    translateActive: Boolean = false,
    onClickTranslate: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    // 岚漫规范修正（Boss 2026-12-15 21:09）：撤掉静态仿玻璃，底栏回半透明
    // surface 实色底 + 淡描边平铺卡；图标统一 onSurfaceVariant 保证可读。
    val readerBarColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
    val iconColor = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(Unit) {},
        shape = RomiTokens.Radius.DialogShape,
        color = readerBarColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(
            width = RomiTokens.Border.Hairline,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = RomiTokens.Border.OutlineAlpha),
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onClickReadingMode,
                colors = IconButtonDefaults.iconButtonColors(contentColor = iconColor),
            ) {
                Icon(
                    imageVector = readingMode.icon,
                    contentDescription = stringResource(MR.strings.viewer),
                )
            }

            IconButton(
                onClick = onClickOrientation,
                colors = IconButtonDefaults.iconButtonColors(contentColor = iconColor),
            ) {
                Icon(
                    imageVector = orientation.icon,
                    contentDescription = stringResource(MR.strings.rotation_type),
                )
            }

            IconButton(
                onClick = onClickCropBorder,
                colors = IconButtonDefaults.iconButtonColors(contentColor = iconColor),
            ) {
                Icon(
                    imageVector = if (cropEnabled) MaterialSymbols.Rounded.Crop else CustomMaterialSymbols.Rounded.CropOff,
                    contentDescription = stringResource(MR.strings.pref_crop_borders),
                )
            }

            // p36：与其它底栏图标同尺寸同色阶，图标包无
            // translate 图形，用「译」字作图标，一眼可认；
            // 译图显示中主色高亮（同顶栏书签 active 色）。
            IconButton(
                onClick = onClickTranslate,
                colors = IconButtonDefaults.iconButtonColors(
                    contentColor = if (translateActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        iconColor
                    },
                ),
            ) {
                Text(
                    text = "译",
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            IconButton(
                onClick = onClickSettings,
                colors = IconButtonDefaults.iconButtonColors(contentColor = iconColor),
            ) {
                Icon(
                    imageVector = MaterialSymbols.Rounded.Settings,
                    contentDescription = stringResource(MR.strings.action_settings),
                )
            }
        }
    }
}
