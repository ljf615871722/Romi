package eu.kanade.presentation.library.components

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import eu.kanade.presentation.components.FengmanDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Refresh
import tachiyomi.domain.library.model.LibrarySort
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.BaseSortItem
import tachiyomi.presentation.core.components.SortItem
import tachiyomi.presentation.core.i18n.stringResource

/**
 * 单组排序对话框（动态分组专用）。
 *
 * 与设置页 SortPage 使用同一套排序选项与方向切换逻辑，区别是：
 * 本对话框只改当前分组的内存排序覆盖，不写数据库、不影响其它分组。
 */
@Composable
fun GroupSortDialog(
    label: String,
    currentSort: LibrarySort,
    onSelect: (LibrarySort.Type, LibrarySort.Direction) -> Unit,
    onDismiss: () -> Unit,
) {
    val sortingMode = currentSort.type
    val sortDescending = !currentSort.isAscending

    // 排序选项与 LibrarySettingsDialog.SortPage 保持一致（复用现有 i18n key）。
    val options = listOf(
        MR.strings.action_sort_alpha to LibrarySort.Type.Alphabetical,
        MR.strings.action_sort_total to LibrarySort.Type.TotalChapters,
        MR.strings.action_sort_last_read to LibrarySort.Type.LastRead,
        MR.strings.action_sort_last_manga_update to LibrarySort.Type.LastUpdate,
        MR.strings.action_sort_unread_count to LibrarySort.Type.UnreadCount,
        MR.strings.action_sort_latest_chapter to LibrarySort.Type.LatestChapter,
        MR.strings.action_sort_chapter_fetch_date to LibrarySort.Type.ChapterFetchDate,
        MR.strings.action_sort_date_added to LibrarySort.Type.DateAdded,
        MR.strings.action_sort_tracker_score to LibrarySort.Type.TrackerMean,
        MR.strings.action_sort_random to LibrarySort.Type.Random,
    )

    FengmanDialog(
        // Fork V4.7 (4.6.34): frosted dialog — container 0.85 over the dim scrim.
        onDismissRequest = onDismiss,
        title = {
            Text(text = "${stringResource(MR.strings.action_sort)}：$label")
        },
        text = {
            LazyColumn {
                items(options) { (titleRes, mode) ->
                    if (mode == LibrarySort.Type.Random) {
                        BaseSortItem(
                            label = stringResource(titleRes),
                            icon = MaterialSymbols.Rounded.Refresh
                                .takeIf { sortingMode == LibrarySort.Type.Random },
                            onClick = { onSelect(mode, LibrarySort.Direction.Ascending) },
                        )
                    } else {
                        SortItem(
                            label = stringResource(titleRes),
                            sortDescending = sortDescending.takeIf { sortingMode == mode },
                            onClick = {
                                val isTogglingDirection = sortingMode == mode
                                val direction = when {
                                    isTogglingDirection -> if (sortDescending) {
                                        LibrarySort.Direction.Ascending
                                    } else {
                                        LibrarySort.Direction.Descending
                                    }
                                    else -> if (sortDescending) {
                                        LibrarySort.Direction.Descending
                                    } else {
                                        LibrarySort.Direction.Ascending
                                    }
                                }
                                onSelect(mode, direction)
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(MR.strings.action_close))
            }
        },
    )
}
