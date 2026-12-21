package eu.kanade.presentation.browse

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.browse.components.GlobalSearchCardRow
import eu.kanade.presentation.browse.components.GlobalSearchErrorResultItem
import eu.kanade.presentation.browse.components.GlobalSearchLoadingResultItem
import eu.kanade.presentation.browse.components.GlobalSearchResultItem
import eu.kanade.presentation.browse.components.GlobalSearchToolbar
import eu.kanade.presentation.browse.components.InLibraryBadge
import eu.kanade.presentation.components.RomiCard
import eu.kanade.presentation.components.RomiChip
import com.kyant.backdrop.backdrops.layerBackdrop
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.ui.home.LocalGlassBackdrop
import eu.kanade.tachiyomi.ui.home.RomiGlassDialogHost
import eu.kanade.tachiyomi.ui.home.rememberGlassPageBackdrop
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.MergedResult
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SearchItemResult
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SearchViewModel
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SourceFilter
import eu.kanade.tachiyomi.util.system.LocaleHelper
import tachiyomi.domain.manga.model.Manga
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun GlobalSearchScreen(
    state: SearchViewModel.State,
    navigateUp: () -> Unit,
    onChangeSearchQuery: (String?) -> Unit,
    onSearch: (String) -> Unit,
    onChangeSearchFilter: (SourceFilter) -> Unit,
    onToggleResults: () -> Unit,
    getManga: @Composable (Manga) -> State<Manga>,
    onClickSource: (Source) -> Unit,
    onClickItem: (Manga) -> Unit,
    onLongClickItem: (Manga) -> Unit,
    // V4.3: 来源快捷筛选（横向 chips），默认值保证旧调用点二进制兼容
    selectedSourceId: Long? = null,
    onChangeSourceChip: (Source?) -> Unit = {},
    // V4.5 全局搜索优化：全部带默认值
    onCycleSortMode: () -> Unit = {},
    onToggleGroupByTitle: () -> Unit = {},
    onSelectHistory: (String) -> Unit = {},
    onClearHistory: () -> Unit = {},
    onLoadMore: (Source) -> Unit = {},
    // V4.6.21：取源范围开关（真·只搜置顶源），切换后立即重搜
    onToggleOnlySearchPinned: () -> Unit = {},
) {
    val contentBackdrop = rememberGlassPageBackdrop()
    RomiGlassDialogHost(
        backdrop = contentBackdrop,
        modifier = Modifier.fillMaxSize(),
    ) {
    Scaffold(
        topBar = { scrollBehavior ->
            CompositionLocalProvider(LocalGlassBackdrop provides contentBackdrop) {
                GlobalSearchToolbar(
                    searchQuery = state.searchQuery,
                    progress = state.progress,
                    total = state.total,
                    navigateUp = navigateUp,
                    onChangeSearchQuery = onChangeSearchQuery,
                    onSearch = onSearch,
                    hideSourceFilter = false,
                    sourceFilter = state.sourceFilter,
                    onChangeSearchFilter = onChangeSearchFilter,
                    onlyShowHasResults = state.onlyShowHasResults,
                    onToggleResults = onToggleResults,
                    scrollBehavior = scrollBehavior,
                    history = state.history,
                    sortMode = state.sortMode,
                    onCycleSortMode = onCycleSortMode,
                    groupByTitle = state.groupByTitle,
                    onToggleGroupByTitle = onToggleGroupByTitle,
                    onSelectHistory = onSelectHistory,
                    onClearHistory = onClearHistory,
                )
            }
        },
    ) { paddingValues ->
        GlobalSearchContent(
            items = state.filteredItems,
            contentPadding = paddingValues,
            modifier = Modifier.layerBackdrop(contentBackdrop),
            getManga = getManga,
            onClickSource = onClickSource,
            onClickItem = onClickItem,
            onLongClickItem = onLongClickItem,
            selectedSourceId = selectedSourceId,
            onChangeSourceChip = onChangeSourceChip,
            // V4.5
            groupByTitle = state.groupByTitle,
            mergedResults = state.mergedResults,
            onLoadMore = onLoadMore,
            // V4.6.21：取源范围开关
            onlySearchPinned = state.onlySearchPinned,
            onToggleOnlySearchPinned = onToggleOnlySearchPinned,
            keywordBlockedCount = state.keywordBlockedCount,
            keywordBlockActive = state.keywordBlock.enabled &&
                state.keywordBlock.rules.isNotEmpty(),
        )
    }
    }
}

/**
 * V4.3: 来源快捷筛选条。搜索结果来源多时，点 chip 直接定位到某一来源，
 * 免去在长列表里来回滚动找来源。颜色全部走 Material3 组件默认色，无硬编码。
 */
@Composable
private fun SourceQuickChips(
    sources: List<Source>,
    selectedSourceId: Long?,
    onSelect: (Source?) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all_sources") {
            RomiChip(
                selected = selectedSourceId == null,
                onClick = { onSelect(null) },
                label = { Text(stringResource(MR.strings.all)) },
            )
        }
        items(items = sources, key = { it.id }) { source ->
            RomiChip(
                selected = selectedSourceId == source.id,
                onClick = { onSelect(source) },
                label = { Text(source.name) },
            )
        }
    }
}

@Composable
internal fun GlobalSearchContent(
    items: Map<Source, SearchItemResult>,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    getManga: @Composable (Manga) -> State<Manga>,
    onClickSource: (Source) -> Unit,
    onClickItem: (Manga) -> Unit,
    onLongClickItem: (Manga) -> Unit,
    fromSourceId: Long? = null,
    selectedSourceId: Long? = null,
    onChangeSourceChip: (Source?) -> Unit = {},
    // V4.5 全局搜索优化
    groupByTitle: Boolean = false,
    mergedResults: List<MergedResult> = emptyList(),
    onLoadMore: (Source) -> Unit = {},
    // V4.6.21：取源范围开关
    onlySearchPinned: Boolean = false,
    onToggleOnlySearchPinned: () -> Unit = {},
    // p50 屏蔽状态可见：开启中且过滤掉条目时顶部提示，
    // 免得搜不到以为搜索坏了。
    keywordBlockedCount: Int = 0,
    keywordBlockActive: Boolean = false,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = contentPadding,
    ) {
        // V4.6.21：取源范围开关（真·只搜置顶源）。常驻在快捷筛选条上方，合并视图里也可见；
        // 它决定搜哪些源，和下面按源筛选的 SourceQuickChips（只过滤显示）不是一回事。
        if (keywordBlockActive && keywordBlockedCount > 0) {
            item(key = "keyword_block_notice") {
                Text(
                    text = "关键词屏蔽开启中，已过滤 $keywordBlockedCount 条结果",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
        item(key = "only_pinned_scope") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RomiChip(
                    selected = onlySearchPinned,
                    onClick = onToggleOnlySearchPinned,
                    label = { Text(stringResource(MR.strings.label_global_search_pinned_only)) },
                )
            }
        }

        // V4.5：合并视图（同书跨源聚合），不展示来源快捷条
        if (groupByTitle) {
            if (mergedResults.isEmpty()) {
                item(key = "merged_empty") {
                    Text(
                        text = stringResource(MR.strings.library_search_no_results),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(MaterialTheme.padding.medium),
                    )
                }
            }
            items(items = mergedResults, key = { it.manga.id }) { merged ->
                MergedResultItem(
                    merged = merged,
                    onClickItem = onClickItem,
                    onClickSource = onClickSource,
                )
            }
            return@LazyColumn
        }

        // V4.3: 顶部来源快捷筛选条（仅多来源时显示）
        if (items.size > 1) {
            item(key = "source_chips") {
                SourceQuickChips(
                    sources = items.keys.toList(),
                    selectedSourceId = selectedSourceId,
                    onSelect = onChangeSourceChip,
                )
            }
        }
        items.forEach { (source, result) ->
            if (selectedSourceId != null && source.id != selectedSourceId) return@forEach
            item(key = source.id) {
                GlobalSearchResultItem(
                    title = fromSourceId?.let {
                        "▶ ${source.name}".takeIf { source.id == fromSourceId }
                    } ?: source.name,
                    subtitle = buildString {
                        append(LocaleHelper.getLocalizedDisplayName(source.lang))
                        (result as? SearchItemResult.Success)?.result?.size?.let { append(" · $it") }
                        if (result is SearchItemResult.Success && result.hasNextPage) append(" · 可加载更多")
                        if (result is SearchItemResult.Error) append(" · 失败")
                    },
                    onClick = { onClickSource(source) },
                    modifier = Modifier.animateItem(),
                ) {
                    when (result) {
                        SearchItemResult.Loading -> {
                            GlobalSearchLoadingResultItem()
                        }
                        is SearchItemResult.Error -> {
                            GlobalSearchErrorResultItem(message = result.throwable.message)
                            Button(
                                onClick = { onLoadMore(source) },
                                modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
                            ) {
                                Text("重试")
                            }
                        }
                        is SearchItemResult.Success -> {
                            GlobalSearchCardRow(
                                titles = result.result,
                                getManga = getManga,
                                onClick = onClickItem,
                                onLongClick = onLongClickItem,
                            )
                            if (result.hasNextPage) {
                                Button(
                                    onClick = { onLoadMore(source) },
                                    modifier = Modifier.padding(
                                        horizontal = MaterialTheme.padding.medium,
                                        vertical = MaterialTheme.padding.small,
                                    ),
                                ) {
                                    Text("加载更多")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * V4.5：跨源合并视图的单本书卡片：标题 + "N 个源有" + 可点击的源列表。
 */
@Composable
private fun MergedResultItem(
    merged: MergedResult,
    onClickItem: (Manga) -> Unit,
    onClickSource: (Source) -> Unit,
) {
    RomiCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        onClick = { onClickItem(merged.manga) },
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = merged.manga.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    modifier = Modifier.weight(1f, fill = false),
                )
                // V4.6.21：合并视图的在书架标记（组内任一源的条目在书架即显示，复用单源行的 InLibraryBadge；
                // 文案复用已有的 in_library“在书架中”，不用新加文案）
                if (merged.inLibrary) {
                    InLibraryBadge(enabled = true)
                    Text(
                        text = stringResource(MR.strings.in_library),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = "${merged.totalCount} 个源有",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScrollForMerged(),
            ) {
                merged.sources.forEach { source ->
                    RomiChip(
                        selected = false,
                        onClick = { onClickSource(source) },
                        label = { Text(source.name, maxLines = 1) },
                    )
                }
            }
        }
    }
}

/** 合并视图里源列表的横向滚动修饰（局部函数，避免和顶部 chip 复用逻辑）。 */
@Composable
private fun Modifier.horizontalScrollForMerged(): Modifier =
    this.then(horizontalScroll(rememberScrollState()))
