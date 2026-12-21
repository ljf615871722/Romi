package eu.kanade.tachiyomi.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zacsweers.metrox.viewmodel.assistedMetroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.manga.components.MangaCover
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.MangaRoute
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.presentation.core.util.plus

/**
 * P1: 作者页。入口：详情页作者行、分组选择器行操作、
 * 全局搜索的作者结果。点封面进详情页；返回回到上一屏。
 */
@Composable
fun AuthorScreen(author: String) {
    val navigator = LocalNavigator.current
    val viewModel = assistedMetroViewModel<AuthorViewModel, AuthorViewModel.Factory> {
        create(author = author)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            AppBar(
                title = state.displayName,
                navigateUp = navigator::pop,
            )
        },
    ) { contentPadding ->
        if (state.isLoading) {
            LoadingScreen(Modifier.padding(contentPadding), skeleton = true)
            return@Scaffold
        }
        if (state.works.isEmpty()) {
            Text(
                text = "这个作者在书架里还没有书",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding)
                    .padding(20.dp),
            )
            return@Scaffold
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(128.dp),
            contentPadding = contentPadding + PaddingValues(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                AuthorHeader(state = state)
            }
            if (state.recent.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    SectionTitle(text = "最近阅读")
                }
                items(state.recent, key = { "recent:${it.id}" }) { item ->
                    WorkGridItem(
                        item = item,
                        onClick = { navigator.push(MangaRoute(item.manga.id)) },
                    )
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                SectionTitle(text = "全部作品（${state.works.size}）")
            }
            items(state.works, key = { "work:${it.id}" }) { item ->
                WorkGridItem(
                    item = item,
                    onClick = { navigator.push(MangaRoute(item.manga.id)) },
                )
            }
            if (state.sameTag.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    SectionTitle(text = "同标签作品")
                }
                items(state.sameTag, key = { "sameTag:${it.id}" }) { item ->
                    WorkGridItem(
                        item = item,
                        onClick = { navigator.push(MangaRoute(item.manga.id)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AuthorHeader(state: AuthorViewModel.State) {
    Column(modifier = Modifier.padding(bottom = 8.dp)) {
        Text(
            text = state.displayName,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val subtitle = buildList {
            if (state.displayName != state.author) add(state.author)
            state.romaji?.let { add(it) }
        }.joinToString(" · ")
        if (subtitle.isNotEmpty()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val groups = state.categories.joinToString("、") { it.name }
        Text(
            text = if (groups.isNotEmpty()) "共 ${state.works.size} 本 · 分组：$groups" else "共 ${state.works.size} 本",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(4.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp, bottom = 8.dp),
    )
}

@Composable
private fun WorkGridItem(
    item: LibraryManga,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(4.dp),
    ) {
        MangaCover.Book(
            data = item.manga.asMangaCover(),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = item.manga.title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
