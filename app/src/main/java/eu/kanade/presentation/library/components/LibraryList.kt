package eu.kanade.presentation.library.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.ui.library.LibraryItem
import kotlinx.coroutines.launch
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.presentation.core.components.FastScrollLazyColumn
import tachiyomi.presentation.core.util.plus

@Composable
internal fun LibraryList(
    items: List<LibraryItem>,
    contentPadding: PaddingValues,
    selection: Set<Long>,
    onClick: (LibraryManga) -> Unit,
    onLongClick: (LibraryManga) -> Unit,
    onClickContinueReading: ((LibraryManga) -> Unit)?,
    searchQuery: String?,
    onGlobalSearchClicked: () -> Unit,
    // P2: 当前分组是不是按标题排序（LibraryPager 从分类的 sort 算；
    // 字母轨只在按标题排序时显示，按最近等排序不显示）。
    isNameSorted: Boolean = false,
) {
    // P2: A–Z 字母轨——本页列表视图 + 按标题排序 + 本数 > 25，
    // 且不在搜索/选择模式时显示；点字母滚到该首字母的第一本书。
    // 列表里第 0 格永远是搜索项占位（没搜时是空的），书的绝对索引 = 序号 + 1。
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val azEntries = remember(items) {
        buildAzRailEntries(items.map { it.libraryManga.manga.title to 1 })
    }
    val showAzRail = isNameSorted && items.size > AZ_RAIL_MIN_ITEMS &&
        searchQuery.isNullOrEmpty() && selection.isEmpty()
    val currentAzLetter = remember(listState.firstVisibleItemIndex, items, azEntries) {
        val itemIndex = (listState.firstVisibleItemIndex - 1)
            .coerceIn(0, items.lastIndex.coerceAtLeast(0))
        items.getOrNull(itemIndex)?.libraryManga?.manga?.title?.azInitial()
            ?.takeIf { letter -> azEntries.any { it.letter == letter && it.count > 0 } }
    }
    fun jumpToAzLetter(letter: Char) {
        val itemIndex = items.indexOfFirst { it.libraryManga.manga.title.azInitial() == letter }
        if (itemIndex < 0) return
        scope.launch {
            listState.scrollToItem(itemIndex + 1)
        }
    }
    Row(modifier = Modifier.fillMaxSize()) {
        FastScrollLazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxHeight(),
            contentPadding = contentPadding + PaddingValues(vertical = 8.dp),
        ) {
            item {
                if (!searchQuery.isNullOrEmpty()) {
                    GlobalSearchItem(
                        modifier = Modifier.fillMaxWidth(),
                        searchQuery = searchQuery,
                        onClick = onGlobalSearchClicked,
                    )
                }
            }

            items(
                items = items,
                key = { it.libraryManga.manga.id },
                contentType = { "library_list_item" },
            ) { libraryItem ->
                val manga = libraryItem.libraryManga.manga
                Box(modifier = Modifier.animateItem()) {
                MangaListItem(
                    isSelected = manga.id in selection,
                    title = manga.title,
                    coverData = MangaCover(
                        mangaId = manga.id,
                        sourceId = manga.source,
                        isMangaFavorite = manga.favorite,
                        url = manga.thumbnailUrl,
                        lastModified = manga.coverLastModified,
                    ),
                    badge = {
                        DownloadsBadge(count = libraryItem.badges.downloadCount)
                        UnreadBadge(count = libraryItem.badges.unreadCount)
                        LanguageBadge(
                            isLocal = libraryItem.badges.isLocal,
                            sourceLanguage = libraryItem.badges.sourceLanguage,
                        )
                        // 新增：更新时间角标
                        LastUpdatedBadge(epochMillis = libraryItem.badges.lastUpdated)
                    },
                    onLongClick = { onLongClick(libraryItem.libraryManga) },
                    onClick = { onClick(libraryItem.libraryManga) },
                    onClickContinueReading = if (onClickContinueReading != null && libraryItem.unreadCount > 0) {
                        { onClickContinueReading(libraryItem.libraryManga) }
                    } else {
                        null
                    },
                )
                }
            }
        }
        // P2: A–Z 字母轨（列表右侧；与列表并排，不盖住内容）。
        if (showAzRail) {
            AzIndexRail(
                entries = azEntries,
                currentLetter = currentAzLetter,
                onLetterSelected = ::jumpToAzLetter,
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(
                        top = contentPadding.calculateTopPadding() + 8.dp,
                        bottom = contentPadding.calculateBottomPadding() + 8.dp,
                        end = 4.dp,
                    ),
            )
        }
    }
}
