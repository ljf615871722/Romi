package eu.kanade.presentation.library.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.manga.components.MangaCover
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Person
import tachiyomi.domain.manga.model.MangaCover as MangaCoverData
import tachiyomi.presentation.core.util.plus

/**
 * P1: 相册式作者网格。书架的另一种视图：全部作者平铺成 3–4 列，
 * 每格是该作者组第一本书的封面（正方形圆角，MangaCover.Square 中心裁剪），
 * 下方写备注名或原名（+ 罗马音副标题）与本数；点一格进该分组
 * （多分组作者进作者页，无分组作者也进作者页）。
 * 由 LibraryTab 按 libraryPreferences.authorGridView 切换显示，切换选择持久化。
 */
data class AuthorGridEntry(
    val name: String,
    val displayName: String,
    val romaji: String?,
    val count: Int,
    val cover: MangaCoverData?,
    val categoryIds: List<Long>,
)

@Composable
fun AuthorGridContent(
    entries: List<AuthorGridEntry>,
    contentPadding: PaddingValues,
    onAuthorClick: (AuthorGridEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (entries.isEmpty()) {
        Box(
            modifier = modifier.fillMaxSize().padding(contentPadding),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "书架里还没有作者",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 100.dp),
        contentPadding = contentPadding + PaddingValues(16.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        items(entries, key = { it.name }) { entry ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onAuthorClick(entry) }
                    .padding(4.dp),
            ) {
                if (entry.cover != null) {
                    MangaCover.Square(
                        data = entry.cover,
                        modifier = Modifier.fillMaxWidth(),
                        shape = eu.kanade.presentation.theme.RomiTokens.Radius.CoverShape,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                            .clip(eu.kanade.presentation.theme.RomiTokens.Radius.CoverShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Person,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = entry.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (entry.romaji != null) {
                    Text(
                        text = entry.romaji,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "${entry.count} 本",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
