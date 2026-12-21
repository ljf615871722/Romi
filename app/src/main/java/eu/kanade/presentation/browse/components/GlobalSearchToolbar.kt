package eu.kanade.presentation.browse.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import eu.kanade.presentation.components.RomiChip
import eu.kanade.presentation.theme.RomiTokens
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.chrisbanes.haze.HazeState
import eu.kanade.presentation.components.SearchToolbar
import eu.kanade.tachiyomi.ui.home.glassTopBar
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SourceFilter
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.DoneAll
import mihon.icons.materialsymbols.rounded.FilterList
import mihon.icons.materialsymbols.rounded.Keep
import mihon.icons.materialsymbols.rounded.SortByAlpha
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun GlobalSearchToolbar(
    searchQuery: String?,
    progress: Int,
    total: Int,
    navigateUp: () -> Unit,
    onChangeSearchQuery: (String?) -> Unit,
    onSearch: (String) -> Unit,
    hideSourceFilter: Boolean,
    sourceFilter: SourceFilter,
    onChangeSearchFilter: (SourceFilter) -> Unit,
    onlyShowHasResults: Boolean,
    onToggleResults: () -> Unit,
    scrollBehavior: TopAppBarScrollBehavior,
    // V4.5 全局搜索优化新增参数，全部带默认值保证迁移页等旧调用点兼容
    history: List<String> = emptyList(),
    sortMode: Int = 0,
    onCycleSortMode: () -> Unit = {},
    groupByTitle: Boolean = false,
    onToggleGroupByTitle: () -> Unit = {},
    onSelectHistory: (String) -> Unit = {},
    onClearHistory: () -> Unit = {},
    // 4.7.71：搜索顶栏改为与二级页一致的 Haze 玻璃面（整块搜索栏 + 筛选条一起玻璃化）。
    hazeState: HazeState? = null,
) {
    Column(
        modifier = if (hazeState != null) {
            Modifier.glassTopBar(hazeState, tint = MaterialTheme.colorScheme.surfaceContainerLow)
        } else {
            Modifier.background(MaterialTheme.colorScheme.surface)
        },
    ) {
        Box {
            SearchToolbar(
                searchQuery = searchQuery,
                onChangeSearchQuery = onChangeSearchQuery,
                onSearch = onSearch,
                onClickCloseSearch = navigateUp,
                navigateUp = navigateUp,
                scrollBehavior = scrollBehavior,
                backgroundColor = if (hazeState != null) Color.Transparent else null,
            )
            if (progress in 1..<total) {
                LinearProgressIndicator(
                    progress = { progress / total.toFloat() },
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(),
                )
            }
        }

        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = MaterialTheme.padding.small),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!hideSourceFilter) {
                // V4.5：点击只切换显示范围，立即过滤已有结果，不再重搜
                RomiChip(
                    selected = sourceFilter == SourceFilter.PinnedOnly,
                    onClick = { onChangeSearchFilter(SourceFilter.PinnedOnly) },
                    leadingIcon = {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Keep,
                            contentDescription = null,
                            modifier = Modifier.size(RomiTokens.Sizing.ChipIcon),
                        )
                    },
                    label = {
                        Text(text = stringResource(MR.strings.pinned_sources))
                    },
                )
                RomiChip(
                    selected = sourceFilter == SourceFilter.All,
                    onClick = { onChangeSearchFilter(SourceFilter.All) },
                    leadingIcon = {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.DoneAll,
                            contentDescription = null,
                            modifier = Modifier.size(RomiTokens.Sizing.ChipIcon),
                        )
                    },
                    label = {
                        Text(text = stringResource(MR.strings.all))
                    },
                )

                VerticalDivider(modifier = Modifier.height(RomiTokens.Sizing.ChipHeight))

                // V4.5：排序循环切换（默认 → 结果数 → 源名）
                RomiChip(
                    selected = sortMode != 0,
                    onClick = onCycleSortMode,
                    leadingIcon = {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.SortByAlpha,
                            contentDescription = null,
                            modifier = Modifier.size(RomiTokens.Sizing.ChipIcon),
                        )
                    },
                    label = {
                        Text(
                            text = when (sortMode) {
                                1 -> "结果数"
                                2 -> "源名"
                                else -> "排序"
                            },
                        )
                    },
                )

                // V4.5：跨源合并去重开关
                RomiChip(
                    selected = groupByTitle,
                    onClick = onToggleGroupByTitle,
                    leadingIcon = {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.FilterList,
                            contentDescription = null,
                            modifier = Modifier.size(RomiTokens.Sizing.ChipIcon),
                        )
                    },
                    label = { Text(text = "合并同书") },
                )

                VerticalDivider(modifier = Modifier.height(RomiTokens.Sizing.ChipHeight))
            }

            RomiChip(
                selected = onlyShowHasResults,
                onClick = { onToggleResults() },
                leadingIcon = {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.FilterList,
                        contentDescription = null,
                        modifier = Modifier.size(RomiTokens.Sizing.ChipIcon),
                    )
                },
                label = {
                    Text(text = stringResource(MR.strings.has_results))
                },
            )
        }

        // V4.5：搜索历史（空搜索框且无来源过滤时显示，一键重搜）
        if (!hideSourceFilter && searchQuery.isNullOrBlank() && history.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = MaterialTheme.padding.small, vertical = MaterialTheme.padding.extraSmall),
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "最近搜索",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                history.forEach { query ->
                    RomiChip(
                        selected = false,
                        onClick = { onSelectHistory(query) },
                        label = { Text(query, maxLines = 1) },
                    )
                }
                RomiChip(
                    selected = false,
                    onClick = onClearHistory,
                    label = { Text("清除") },
                )
            }
        }

        if (hazeState == null) {
            HorizontalDivider()
        }
    }
}
