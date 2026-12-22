package eu.kanade.presentation.library.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import eu.kanade.presentation.components.RomiBottomSheet
import eu.kanade.presentation.components.RomiDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.Search
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.theme.RomiTokens
import eu.kanade.tachiyomi.ui.home.frostedTopHighlight
import eu.kanade.tachiyomi.ui.library.AliasLookupState
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.manga.model.MangaCover as MangaCoverData

/**
 * P0: 分组选择器弹层。
 * 点书架顶栏分组名打开；列出全部分组（与分页器一致，只含藏书的分组），
 * 每行带本数徽标 + 代表封面拼图 + 备注名/罗马音副标题；顶部搜索框边输边过滤；
 * 点一行跳到该分组（同一屏内直接设 activeCategoryIndex，不走跨屏事件）。
 * 长按一行弹出行操作（设置中文备注 / 置顶|取消置顶）。
 * 顶部两区：置顶分组、最近打开分组；都不改原有分组顺序和数据。
 */

// LibraryTab 组装好的一行数据（displayName/subtitle/romaji 都是纯字符串，
// 这样搜索过滤不用调 @Composable 的 visualName）。
data class CategoryPickerEntry(
    val category: Category,
    val displayName: String,
    val subtitle: String?,
    val romaji: String?,
    val count: Int?,
    val covers: List<MangaCoverData>,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryPickerSheet(
    entries: List<CategoryPickerEntry>,
    currentCategoryId: Long?,
    pinnedCategoryIds: List<Long>,
    recentCategoryIds: List<Long>,
    onJumpToCategory: (Long) -> Unit,
    onSetAlias: (Category, String?) -> Unit,
    onTogglePin: (Long) -> Unit,
    onDismiss: () -> Unit,
    // P1: 打开作者页（为 null 时行操作里不显示）。
    onOpenAuthorPage: ((String) -> Unit)? = null,
    // P1: 公共库查中文名（为 null 时备注弹层里不显示查询入口）。
    onLookupAlias: ((String) -> Unit)? = null,
    aliasLookupState: AliasLookupState = AliasLookupState.Idle,
    onResetAliasLookup: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val isLight = colors.surface.luminance() > 0.5f
    var query by remember { mutableStateOf("") }
    var rowActionsCategory by remember { mutableStateOf<Category?>(null) }
    var aliasEditCategory by remember { mutableStateOf<Category?>(null) }

    val byId = remember(entries) { entries.associateBy { it.category.id } }
    val pinnedEntries = remember(pinnedCategoryIds, byId) {
        pinnedCategoryIds.mapNotNull { byId[it] }
    }
    val recentEntries = remember(recentCategoryIds, byId) {
        recentCategoryIds.mapNotNull { byId[it] }
    }
    // 搜索命中：原名、显示名（即备注名）、罗马音全命中，不区分大小写。
    val filteredEntries = remember(entries, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            entries
        } else {
            entries.filter { entry ->
                entry.category.name.lowercase().contains(q) ||
                    entry.displayName.lowercase().contains(q) ||
                    (entry.romaji?.lowercase()?.contains(q) == true)
            }
        }
    }

    RomiBottomSheet(
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true,
    ) {
        Column(modifier = Modifier.padding(bottom = 16.dp)) {
            // 顶部拖拽把手：与全局搜索弹层统一
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 10.dp, bottom = 10.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .background(colors.onSurfaceVariant.copy(alpha = 0.28f), RomiTokens.Radius.PillShape),
            )
            Text(
                text = "选择分组",
                style = MaterialTheme.typography.titleLarge,
                color = colors.onSurface,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            Spacer(modifier = Modifier.height(10.dp))
            // 无描边雾玫瑰胶囊搜索框：替代原生 OutlinedTextField 方框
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
                            text = "搜索分组",
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.onSurfaceVariant.copy(alpha = 0.7f),
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                        cursorBrush = SolidColor(colors.primary),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (query.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(percent = 50))
                            .clickable { query = "" },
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
            Spacer(modifier = Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                if (query.isBlank()) {
                    if (pinnedEntries.isNotEmpty()) {
                        item { SectionLabel(text = "置顶分组") }
                        items(pinnedEntries, key = { "pinned:${it.category.id}" }) { entry ->
                            CategoryPickerRow(
                                entry = entry,
                                isCurrent = entry.category.id == currentCategoryId,
                                isPinned = true,
                                onClick = { onJumpToCategory(entry.category.id) },
                                onLongClick = { rowActionsCategory = entry.category },
                            )
                        }
                    }
                    if (recentEntries.isNotEmpty()) {
                        item { SectionLabel(text = "最近打开") }
                        items(recentEntries, key = { "recent:${it.category.id}" }) { entry ->
                            CategoryPickerRow(
                                entry = entry,
                                isCurrent = entry.category.id == currentCategoryId,
                                isPinned = entry.category.id in pinnedCategoryIds,
                                onClick = { onJumpToCategory(entry.category.id) },
                                onLongClick = { rowActionsCategory = entry.category },
                            )
                        }
                    }
                    item { SectionLabel(text = "全部分组") }
                    items(entries, key = { "all:${it.category.id}" }) { entry ->
                        CategoryPickerRow(
                            entry = entry,
                            isCurrent = entry.category.id == currentCategoryId,
                            isPinned = entry.category.id in pinnedCategoryIds,
                            onClick = { onJumpToCategory(entry.category.id) },
                            onLongClick = { rowActionsCategory = entry.category },
                        )
                    }
                } else if (filteredEntries.isNotEmpty()) {
                    items(filteredEntries, key = { "filtered:${it.category.id}" }) { entry ->
                        CategoryPickerRow(
                            entry = entry,
                            isCurrent = entry.category.id == currentCategoryId,
                            isPinned = entry.category.id in pinnedCategoryIds,
                            onClick = { onJumpToCategory(entry.category.id) },
                            onLongClick = { rowActionsCategory = entry.category },
                        )
                    }
                } else {
                    item {
                        Text(
                            text = "没有找到分组",
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }

    // 长按一行的操作：设置中文备注 / 置顶|取消置顶。
    rowActionsCategory?.let { category ->
        val isPinned = category.id in pinnedCategoryIds
        RomiDialog(
            onDismissRequest = { rowActionsCategory = null },
            title = { Text(text = category.name) },
            text = {
                Column {
                    TextButton(
                        onClick = {
                            rowActionsCategory = null
                            aliasEditCategory = category
                        },
                    ) {
                        Text(text = "设置中文备注")
                    }
                    // P1: 从分组进作者页（看该作者的全部作品、最近阅读、同标签作品）。
                    if (onOpenAuthorPage != null) {
                        TextButton(
                            onClick = {
                                rowActionsCategory = null
                                onOpenAuthorPage(category.name)
                            },
                        ) {
                            Text(text = "打开作者页")
                        }
                    }
                    TextButton(
                        onClick = {
                            rowActionsCategory = null
                            onTogglePin(category.id)
                        },
                    ) {
                        Text(text = if (isPinned) "取消置顶" else "置顶")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { rowActionsCategory = null }) {
                    Text(text = "取消")
                }
            },
        )
    }

    // 设置中文备注：可填可清空，空字符串按清除处理。
    aliasEditCategory?.let { category ->
        var aliasText by remember(category) { mutableStateOf(category.alias.orEmpty()) }
        // P1: 换作者时把上一次的查询结果清掉，免得旧候选串到新作者名下。
        LaunchedEffect(category) { onResetAliasLookup?.invoke() }
        RomiDialog(
            onDismissRequest = { aliasEditCategory = null },
            title = { Text(text = "设置中文备注") },
            text = {
                Column {
                    Text(
                        text = category.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = aliasText,
                        onValueChange = { aliasText = it },
                        label = { Text(text = "中文备注名") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    // P1: 从公共库查中文名——查到是候选，点一下填进输入框，点“确定”才保存。
                    if (onLookupAlias != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        // 查询进行中时禁用按钮，免得重复点起多个查询。
                        TextButton(
                            onClick = { onLookupAlias(category.name) },
                            enabled = aliasLookupState != AliasLookupState.Loading,
                        ) {
                            Text(text = "从公共库查中文名")
                        }
                        when (val lookupState = aliasLookupState) {
                            AliasLookupState.Idle -> {}
                            AliasLookupState.Loading -> {
                                Text(
                                    text = "正在查询…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            is AliasLookupState.Success -> {
                                if (lookupState.fromCache) {
                                    Text(
                                        text = "以下是已缓存的结果",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                                lookupState.candidates.forEach { candidate ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { aliasText = candidate.chineseName }
                                            .padding(vertical = 8.dp),
                                    ) {
                                        Text(
                                            text = candidate.chineseName,
                                            style = MaterialTheme.typography.bodyLarge,
                                        )
                                        Text(
                                            text = buildString {
                                                append("来源：${candidate.source}")
                                                candidate.note?.let { append(" · $it") }
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            AliasLookupState.Empty -> {
                                Text(
                                    text = "公共库里没有这个作者的中文名",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            AliasLookupState.Offline -> {
                                Text(
                                    text = "当前离线，查不了，先直接填备注名吧",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            AliasLookupState.Error -> {
                                Text(
                                    text = "查询失败，稍后再试",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        aliasEditCategory = null
                        onSetAlias(category, aliasText)
                    },
                ) {
                    Text(text = "确定")
                }
            },
            dismissButton = {
                TextButton(onClick = { aliasEditCategory = null }) {
                    Text(text = "取消")
                }
            },
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun CategoryPickerRow(
    entry: CategoryPickerEntry,
    isCurrent: Boolean,
    isPinned: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // 点按 + 长按必须走同一个手势检测器：之前是 clickable 外面再套一个
            // pointerInput(detectTapGestures)，外层先把按下事件消费掉，里面的
            // clickable 收不到完整的一按一起，点按没反应（长按走外层所以正常）。
            // combinedClickable 是官方给点按+长按同存的做法。
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 代表封面拼图：该分组前 3 本的封面，没有 3 本就用有的；空分组放一个占位块。
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (entry.covers.isEmpty()) {
                Box(
                    modifier = Modifier
                        .width(30.dp)
                        .aspectRatio(2f / 3f)
                        .background(colors.surfaceContainerHighest, shape = RomiTokens.Radius.CoverShape),
                )
            } else {
                entry.covers.forEach { cover ->
                    MangaCover.Book(
                        data = cover,
                        modifier = Modifier.width(30.dp),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = entry.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isCurrent) colors.primary else colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isPinned) {
                    Text(
                        text = "置顶",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.primary,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
            if (entry.subtitle != null) {
                Text(
                    text = entry.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (entry.count != null) {
            Text(
                text = "${entry.count} 本",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}
