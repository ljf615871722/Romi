package eu.kanade.presentation.library.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import eu.kanade.presentation.components.RomiBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.RomiTokens
import eu.kanade.tachiyomi.ui.home.frostedTopHighlight
import eu.kanade.tachiyomi.ui.library.LibraryGlobalSearchViewModel
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Book
import mihon.icons.materialsymbols.rounded.Folder
import mihon.icons.materialsymbols.rounded.Person

/**
 * P1: 全局搜索弹层（命令面板式）。顶部输入框自动聚焦，边输边过滤；
 * 空查询显示最近搜索；有查询时结果按“分组 / 作者 / 漫画”分组显示，
 * 点一行由调用方直达（并由调用方记一次最近搜索）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryGlobalSearchSheet(
    query: String,
    onQueryChange: (String) -> Unit,
    results: LibraryGlobalSearchViewModel.Results,
    recentSearches: List<String>,
    onSelectCategory: (Long) -> Unit,
    onSelectAuthor: (String) -> Unit,
    onSelectManga: (Long) -> Unit,
    onSelectRecent: (String) -> Unit,
    onClearRecent: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    RomiBottomSheet(
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true,
    ) {
        Column(modifier = Modifier.padding(bottom = 16.dp)) {
            Text(
                text = "全局搜索",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                label = { Text(text = "搜分组、书名、作者、备注名") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .focusRequester(focusRequester),
            )
            Spacer(modifier = Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                if (query.isBlank()) {
                    if (recentSearches.isNotEmpty()) {
                        item { SearchSectionLabel(text = "最近搜索") }
                        items(recentSearches, key = { it }) { recent ->
                            SearchRow(
                                title = recent,
                                onClick = { onSelectRecent(recent) },
                            )
                        }
                        item {
                            TextButton(
                                onClick = onClearRecent,
                                modifier = Modifier.padding(horizontal = 12.dp),
                            ) {
                                Text(text = "清除最近搜索")
                            }
                        }
                    } else {
                        item {
                            Text(
                                text = "输入关键词，搜分组、书名、作者或备注名",
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            )
                        }
                    }
                } else if (results.isEmpty) {
                    item {
                        Text(
                            text = "没有找到相关结果",
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                } else {
                    if (results.categories.isNotEmpty()) {
                        item { SearchSectionLabel(text = "分组") }
                        items(results.categories, key = { "cat:${it.category.id}" }) { hit ->
                            SearchRow(
                                title = hit.displayName,
                                subtitle = hit.romaji,
                                countText = "${hit.count} 本",
                                icon = { Icon(imageVector = MaterialSymbols.Rounded.Folder, contentDescription = null) },
                                onClick = { onSelectCategory(hit.category.id) },
                            )
                        }
                    }
                    if (results.authors.isNotEmpty()) {
                        item { SearchSectionLabel(text = "作者") }
                        items(results.authors, key = { "author:${it.name}" }) { hit ->
                            val subtitle = when {
                                hit.displayName != hit.name && hit.romaji != null -> "${hit.name} · ${hit.romaji}"
                                hit.displayName != hit.name -> hit.name
                                else -> hit.romaji
                            }
                            SearchRow(
                                title = hit.displayName,
                                subtitle = subtitle,
                                countText = "${hit.count} 本",
                                icon = { Icon(imageVector = MaterialSymbols.Rounded.Person, contentDescription = null) },
                                onClick = { onSelectAuthor(hit.name) },
                            )
                        }
                    }
                    if (results.manga.isNotEmpty()) {
                        item { SearchSectionLabel(text = "漫画") }
                        items(results.manga, key = { "manga:${it.manga.id}" }) { hit ->
                            SearchRow(
                                title = hit.manga.manga.title,
                                subtitle = hit.manga.manga.author?.takeIf { it.isNotBlank() },
                                icon = { Icon(imageVector = MaterialSymbols.Rounded.Book, contentDescription = null) },
                                onClick = { onSelectManga(hit.manga.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun SearchRow(
    title: String,
    subtitle: String? = null,
    countText: String? = null,
    icon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = RomiTokens.Sizing.TouchTargetMin)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(modifier = Modifier.size(24.dp)) {
                icon()
            }
            Spacer(modifier = Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (countText != null) {
            Text(
                text = countText,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}
