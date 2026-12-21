package eu.kanade.presentation.reader.appbars

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.theme.RomiTokens
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Bookmark
import mihon.icons.materialsymbols.roundedfilled.Bookmark
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun ReaderTopBar(
    mangaTitle: String?,
    chapterTitle: String?,
    navigateUp: () -> Unit,
    bookmarked: Boolean,
    onToggleBookmarked: () -> Unit,
    onOpenInWebView: (() -> Unit)?,
    onOpenInBrowser: (() -> Unit)?,
    onShare: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    // 岚漫规范修正（Boss 2026-12-15 21:09）：撤掉静态仿玻璃，阅读器栏回半透明
    // surface 实色底 + 淡描边平铺卡（玻璃只留给记录层外真采样）。
    val readerBarColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
    val activeColor = MaterialTheme.colorScheme.primary
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RomiTokens.Radius.DialogShape,
        color = readerBarColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(
            width = RomiTokens.Border.Hairline,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = RomiTokens.Border.OutlineAlpha),
        ),
    ) {
        AppBar(
            modifier = Modifier.padding(horizontal = 4.dp),
            backgroundColor = readerBarColor,
            title = mangaTitle,
            subtitle = chapterTitle,
            navigateUp = navigateUp,
            actions = {
                AppBarActions(
                    actions = buildList {
                        add(
                            AppBar.Action(
                                title = stringResource(
                                    if (bookmarked) {
                                        MR.strings.action_remove_bookmark
                                    } else {
                                        MR.strings.action_bookmark
                                    },
                                ),
                                icon = if (bookmarked) {
                                    MaterialSymbols.RoundedFilled.Bookmark
                                } else {
                                    MaterialSymbols.Rounded.Bookmark
                                },
                                iconTint = activeColor.takeIf { bookmarked },
                                onClick = onToggleBookmarked,
                            ),
                        )
                        onOpenInWebView?.let {
                            add(
                                AppBar.OverflowAction(
                                    title = stringResource(MR.strings.action_open_in_web_view),
                                    onClick = it,
                                ),
                            )
                        }
                        onOpenInBrowser?.let {
                            add(
                                AppBar.OverflowAction(
                                    title = stringResource(MR.strings.action_open_in_browser),
                                    onClick = it,
                                ),
                            )
                        }
                        onShare?.let {
                            add(
                                AppBar.OverflowAction(
                                    title = stringResource(MR.strings.action_share),
                                    onClick = it,
                                ),
                            )
                        }
                    },
                )
            },
        )
    }
}
