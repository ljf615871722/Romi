package eu.kanade.presentation.library.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.RomiBottomSheet
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.theme.RomiTokens
import eu.kanade.tachiyomi.ui.library.LibraryGlobalSearchViewModel
import kotlinx.coroutines.delay
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.Folder
import mihon.icons.materialsymbols.rounded.Person
import mihon.icons.materialsymbols.rounded.Search
import tachiyomi.domain.manga.model.asMangaCover

/**
 * P1: 全局搜索弹层（命令面板式，1.1 岚漫化改版）。
 *
 * 顶部把手 + 标题 + 雾玫瑰胶囊搜索框；空查询显示流式最近搜索胶囊，
 * 有查询时结果按「分组 / 作者 / 漫画」分组，漫画结果带封面小图。
 * 玻璃面板与展开动效由 RomiBottomSheet / GlassDialogOverlay 统一提供。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    val isLight = colors.surface.luminance() > 0.5f
    val rowFill = if (isLight) {
        colors.onSurface.copy(alpha = 0.045f)
    } else {
        colors.onSurface.copy(alpha = 0.07f)
    }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        // 等展开动画把输入框挂上后再聚焦，避免弹层入场时抢焦点失败。
        delay(180)
        runCatching { focusRequester.requestFocus() }
    }

    RomiBottomSheet(
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 600.dp)
                .padding(bottom = 12.dp),
        ) {
            // 顶部拖拽把手
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 10.dp, bottom = 12.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .background(colors.onSurfaceVariant.copy(alpha = 0.28f), RomiTokens.Radius.PillShape),
            )

            // 标题行：搜索图标胶囊 + 标题/副标题
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .background(colors.primary.copy(alpha = 0.12f), RomiTokens.Radius.CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.Search,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "全局搜索",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.onSurface,
                    )
                    Text(
                        text = "分组 · 书名 · 作者 · 备注名",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 无描边胶囊搜索框
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .heightIn(min = 48.dp)
                    .background(
                        colors.surfaceContainerHighest.copy(alpha = if (isLight) 0.78f else 0.62f),
                        RomiTokens.Radius.PillShape,
                    )
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = MaterialSymbols.Rounded.Search,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            text = "搜分组、书名、作者、备注名",
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.onSurfaceVariant.copy(alpha = 0.7f),
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                        cursorBrush = SolidColor(colors.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                    )
                }
                if (query.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RomiTokens.Radius.CircleShape)
                            .clickable { onQueryChange("") },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Close,
                            contentDescription = "清空搜索",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                if (query.isBlank()) {
                    if (recentSearches.isNotEmpty()) {
                        item { SearchSectionLabel(text = "最近搜索") }
                        item {
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                recentSearches.forEach { recent ->
                                    RecentSearchChip(
                                        text = recent,
                                        fill = colors.onSurface.copy(alpha = if (isLight) 0.06f else 0.09f),
                                        onClick = { onSelectRecent(recent) },
                                    )
                                }
                            }
                        }
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RomiTokens.Radius.PillShape)
                                        .background(colors.primary.copy(alpha = 0.12f))
                                        .clickable(onClick = onClearRecent)
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                ) {
                                    Text(
                                        text = "清除最近搜索",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.primary,
                                    )
                                }
                            }
                        }
                    } else {
                        item { SearchEmptyHint(fill = rowFill) }
                    }
                } else if (results.isEmpty) {
                    item {
                        Text(
                            text = "没有找到相关结果",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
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
                                fill = rowFill,
                                icon = {
                                    Icon(
                                        imageVector = MaterialSymbols.Rounded.Folder,
                                        contentDescription = null,
                                        tint = colors.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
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
                                fill = rowFill,
                                icon = {
                                    Icon(
                                        imageVector = MaterialSymbols.Rounded.Person,
                                        contentDescription = null,
                                        tint = colors.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                onClick = { onSelectAuthor(hit.name) },
                            )
                        }
                    }
                    if (results.manga.isNotEmpty()) {
                        item { SearchSectionLabel(text = "漫画") }
                        items(results.manga, key = { "manga:${it.manga.manga.id}" }) { hit ->
                            SearchRow(
                                title = hit.manga.manga.title,
                                subtitle = hit.manga.manga.author?.takeIf { it.isNotBlank() },
                                fill = rowFill,
                                cover = {
                                    MangaCover.Book(
                                        data = hit.manga.manga.asMangaCover(),
                                        modifier = Modifier.width(34.dp),
                                    )
                                },
                                onClick = { onSelectManga(hit.manga.manga.id) },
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
        modifier = Modifier.padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
    )
}

@Composable
private fun RecentSearchChip(
    text: String,
    fill: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(RomiTokens.Radius.PillShape)
            .background(fill)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SearchEmptyHint(fill: androidx.compose.ui.graphics.Color) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .clip(RomiTokens.Radius.CardShape)
            .background(fill)
            .padding(horizontal = 16.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = MaterialSymbols.Rounded.Search,
            contentDescription = null,
            tint = colors.onSurfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.size(28.dp),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "输入关键词，搜分组、书名、作者或备注名",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun SearchRow(
    title: String,
    subtitle: String? = null,
    countText: String? = null,
    fill: androidx.compose.ui.graphics.Color,
    icon: (@Composable () -> Unit)? = null,
    cover: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(RomiTokens.Radius.CardShape)
            .background(fill)
            .clickable(onClick = onClick)
            .defaultMinSize(minHeight = RomiTokens.Sizing.TouchTargetMin)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            cover != null -> cover()
            icon != null -> {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .background(colors.primary.copy(alpha = 0.12f), RomiTokens.Radius.CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    icon()
                }
            }
        }
        if (cover != null || icon != null) {
            Spacer(modifier = Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.onSurface,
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
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RomiTokens.Radius.PillShape)
                    .background(colors.primary.copy(alpha = 0.10f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = countText,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.primary,
                )
            }
        }
    }
}
