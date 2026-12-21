package eu.kanade.presentation.library.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.AdaptiveSheet
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.components.SearchToolbar
import eu.kanade.presentation.theme.GlassTokens
import eu.kanade.presentation.theme.RomiTokens
import eu.kanade.tachiyomi.ui.home.LocalGlassBackdrop
import eu.kanade.tachiyomi.ui.home.liquidGlassSurface
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.QueryStats
import mihon.icons.materialsymbols.rounded.Explore
import mihon.icons.materialsymbols.rounded.FilterList
import mihon.icons.materialsymbols.rounded.FlipToBack
import mihon.icons.materialsymbols.rounded.Folder
import mihon.icons.materialsymbols.rounded.KeyboardArrowDown
import mihon.icons.materialsymbols.rounded.KeyboardArrowUp
import mihon.icons.materialsymbols.rounded.Refresh
import mihon.icons.materialsymbols.rounded.SelectAll
import mihon.icons.materialsymbols.rounded.MoreVert
import mihon.icons.materialsymbols.rounded.Search
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.clickableNoIndication
import tachiyomi.presentation.core.theme.active

@Composable
fun LibraryToolbar(
    hasActiveFilters: Boolean,
    selectedCount: Int,
    title: LibraryToolbarTitle,
    // P0: 点标题打开分组选择器（为 null 时标题不可点）。
    onClickTitle: (() -> Unit)? = null,
    onClickUnselectAll: () -> Unit,
    onClickSelectAll: () -> Unit,
    onClickInvertSelection: () -> Unit,
    onClickFilter: () -> Unit,
    onClickRefresh: () -> Unit,
    onClickGlobalUpdate: () -> Unit,
    onClickOpenRandomManga: () -> Unit,
    // Fork V4.6.11：更多页移到这里（底栏不再有更多 tab）；菜单里显示“更多”。
    onClickSettings: () -> Unit,
    searchQuery: String?,
    onSearchQueryChange: (String?) -> Unit,
    // Fork V4.6.21：轮换搜索提示（书架真实数据随机挑），搜索框为空时当 placeholder；
    // 为 null 时 SearchToolbar 回落默认提示。
    searchHint: String? = null,
    // P1: 全局搜索入口、组内筛选（为 null 时不显示对应入口）。
    onClickGlobalSearch: (() -> Unit)? = null,
    onClickGroupFilter: (() -> Unit)? = null,
    // 一键展开/折叠全部分组（为 null 时不显示该菜单项；hasCollapsedGroups 决定文案）。
    onClickToggleAllGroups: (() -> Unit)? = null,
    hasCollapsedGroups: Boolean = false,
    scrollBehavior: TopAppBarScrollBehavior?,
) = when {
    selectedCount > 0 -> LibrarySelectionToolbar(
        selectedCount = selectedCount,
        onClickUnselectAll = onClickUnselectAll,
        onClickSelectAll = onClickSelectAll,
        onClickInvertSelection = onClickInvertSelection,
    )
    else -> LibraryRegularToolbar(
        title = title,
        // P0: 点标题打开分组选择器。
        onClickTitle = onClickTitle,
        hasFilters = hasActiveFilters,
        searchQuery = searchQuery,
        onSearchQueryChange = onSearchQueryChange,
        searchHint = searchHint,
        onClickFilter = onClickFilter,
        onClickRefresh = onClickRefresh,
        onClickGlobalUpdate = onClickGlobalUpdate,
        onClickOpenRandomManga = onClickOpenRandomManga,
        onClickSettings = onClickSettings,
        // P1: 全局搜索入口、组内筛选。
        onClickGlobalSearch = onClickGlobalSearch,
        onClickGroupFilter = onClickGroupFilter,
        // 一键展开/折叠全部分组。
        onClickToggleAllGroups = onClickToggleAllGroups,
        hasCollapsedGroups = hasCollapsedGroups,
        scrollBehavior = scrollBehavior,
    )
}

@Composable
private fun LibraryRegularToolbar(
    title: LibraryToolbarTitle,
    // P0: 点标题打开分组选择器（为 null 时标题不可点）。
    onClickTitle: (() -> Unit)? = null,
    hasFilters: Boolean,
    searchQuery: String?,
    onSearchQueryChange: (String?) -> Unit,
    searchHint: String? = null,
    onClickFilter: () -> Unit,
    onClickRefresh: () -> Unit,
    onClickGlobalUpdate: () -> Unit,
    onClickOpenRandomManga: () -> Unit,
    onClickSettings: () -> Unit,
    // P1: 全局搜索入口、组内筛选（为 null 时不显示对应入口）。
    onClickGlobalSearch: (() -> Unit)? = null,
    onClickGroupFilter: (() -> Unit)? = null,
    // 一键展开/折叠全部分组（为 null 时不显示该菜单项；hasCollapsedGroups 决定文案）。
    onClickToggleAllGroups: (() -> Unit)? = null,
    hasCollapsedGroups: Boolean = false,
    scrollBehavior: TopAppBarScrollBehavior?,
) {
    // Fork V4.6.21：搜索打开时，右上角多一个可视化查询构造器入口（J2K 同款），
    // 点字段就把 token 追加到搜索框里。
    var showSearchBuilder by remember { mutableStateOf(false) }

    SearchToolbar(
        titleContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = if (onClickTitle != null) {
                    Modifier
                        .clickableNoIndication(onClick = onClickTitle)
                        .semantics {
                            contentDescription = "选择分组"
                            role = Role.Button
                        }
                } else {
                    Modifier
                },
            ) {
                Text(
                    text = title.text,
                    maxLines = 1,
                    modifier = Modifier.weight(1f, false),
                    overflow = TextOverflow.Ellipsis,
                )
                if (title.numberOfManga != null) {
                    LibraryCountPill(count = title.numberOfManga)
                }
            }
        },
        searchQuery = searchQuery,
        onChangeSearchQuery = onSearchQueryChange,
        // Fork V4.6.21：搜索框为空时显示轮换提示（为 null 时用默认提示）。
        placeholderText = searchHint,
        actions = {
            val filterTint = if (hasFilters) MaterialTheme.colorScheme.active else LocalContentColor.current
            AppBarActions(
                listOfNotNull(
                    if (searchQuery != null) {
                        AppBar.Action(
                            title = stringResource(MR.strings.action_library_search_builder),
                            icon = MaterialSymbols.Rounded.QueryStats,
                            onClick = { showSearchBuilder = true },
                        )
                    } else {
                        null
                    },
                    AppBar.Action(
                        title = stringResource(MR.strings.action_filter),
                        icon = MaterialSymbols.Rounded.FilterList,
                        iconTint = filterTint,
                        onClick = onClickFilter,
                    ),
                    AppBar.OverflowAction(
                        // Fork V4.6.20：原来的更多页，菜单里叫“更多”（之前叫设置，但点的
                        // 其实是更多页；更多页本身标题就是 label_more）。
                        title = stringResource(MR.strings.label_more),
                        icon = MaterialSymbols.Rounded.MoreVert,
                        onClick = onClickSettings,
                    ),
                    // 顶栏整理：全局搜索收进更多菜单（原来是顶栏图标，和书架内搜索
                    // 共用放大镜图标，两个并排还挤掉了标题）。菜单里是带文字的
                    // 入口，不会和搜索图标混淆，搜索打开时也不用藏。
                    if (onClickGlobalSearch != null) {
                        AppBar.OverflowAction(
                            title = stringResource(MR.strings.action_global_search),
                            icon = MaterialSymbols.Rounded.Search,
                            onClick = onClickGlobalSearch,
                        )
                    } else {
                        null
                    },
                    AppBar.OverflowAction(
                        title = stringResource(MR.strings.action_update_library),
                        icon = MaterialSymbols.Rounded.Refresh,
                        onClick = onClickGlobalUpdate,
                    ),
                    AppBar.OverflowAction(
                        title = stringResource(MR.strings.action_update_category),
                        icon = MaterialSymbols.Rounded.Folder,
                        onClick = onClickRefresh,
                    ),
                    AppBar.OverflowAction(
                        title = stringResource(MR.strings.action_open_random_manga),
                        icon = MaterialSymbols.Rounded.Explore,
                        dividerBefore = true,
                        onClick = onClickOpenRandomManga,
                    ),
                    // P1: 组内筛选（只对当前分组生效）。
                    if (onClickGroupFilter != null) {
                        AppBar.OverflowAction(
                            title = stringResource(MR.strings.action_group_filter),
                            icon = MaterialSymbols.Rounded.FilterList,
                            onClick = onClickGroupFilter,
                        )
                    } else {
                        null
                    },
                    // 一键展开/折叠全部分组：有折叠的显示“展开全部”，全展开了显示“折叠全部”。
                    if (onClickToggleAllGroups != null) {
                        AppBar.OverflowAction(
                            title = if (hasCollapsedGroups) "展开全部" else "折叠全部",
                            icon = if (hasCollapsedGroups) {
                                MaterialSymbols.Rounded.KeyboardArrowDown
                            } else {
                                MaterialSymbols.Rounded.KeyboardArrowUp
                            },
                            onClick = onClickToggleAllGroups,
                        )
                    } else {
                        null
                    },
                ),
            )
        },
        scrollBehavior = scrollBehavior,
    )

    if (showSearchBuilder && searchQuery != null) {
        AdaptiveSheet(
            onDismissRequest = { showSearchBuilder = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            LibrarySearchBuilderSheet(
                onInsertToken = { token ->
                    val current = searchQuery.orEmpty()
                    onSearchQueryChange(
                        if (current.isBlank()) token else "${current.trimEnd()} $token",
                    )
                    showSearchBuilder = false
                },
                onDismiss = { showSearchBuilder = false },
            )
        }
    }
}

// 书架 v3（Boss 2026-12-15 18:48）：总数胶囊可点（整行标题打开分组选择器），
// 做成雾玫瑰液态玻璃按钮。它在顶栏槽、记录层外 overlay，走 liquidGlassSurface
// 真采样（同顶栏胶囊配方 blur/lens），tint 换雾玫瑰容器色；无 backdrop 时降级半透面。
@Composable
private fun LibraryCountPill(count: Int) {
    val isLightTheme = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    Surface(
        modifier = Modifier
            .padding(start = RomiTokens.Spacing.Small)
            .liquidGlassSurface(
                backdrop = LocalGlassBackdrop.current,
                isLightTheme = isLightTheme,
                shape = RomiTokens.Radius.PillShape,
                tint = MaterialTheme.colorScheme.primaryContainer.copy(
                    alpha = if (isLightTheme) {
                        GlassTokens.CountPillTintAlphaLight
                    } else {
                        GlassTokens.CountPillTintAlphaDark
                    },
                ),
                blurRadius = GlassTokens.TopBarCapsuleBlur,
                lensRadius = GlassTokens.TopBarCapsuleLens,
            ),
        shape = RomiTokens.Radius.PillShape,
        color = Color.Transparent,
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = RomiTokens.Spacing.Small,
                vertical = RomiTokens.Spacing.ExtraSmall,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "$count",
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
            )
            Spacer(modifier = Modifier.width(RomiTokens.Spacing.ExtraSmall))
            Text(
                text = "部",
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun LibrarySelectionToolbar(
    selectedCount: Int,
    onClickUnselectAll: () -> Unit,
    onClickSelectAll: () -> Unit,
    onClickInvertSelection: () -> Unit,
) {
    AppBar(
        titleContent = { Text(text = "$selectedCount") },
        actions = {
            AppBarActions(
                listOf(
                    AppBar.Action(
                        title = stringResource(MR.strings.action_select_all),
                        icon = MaterialSymbols.Rounded.SelectAll,
                        onClick = onClickSelectAll,
                    ),
                    AppBar.Action(
                        title = stringResource(MR.strings.action_select_inverse),
                        icon = MaterialSymbols.Rounded.FlipToBack,
                        onClick = onClickInvertSelection,
                    ),
                ),
            )
        },
        isActionMode = true,
        onCancelActionMode = onClickUnselectAll,
    )
}

@Immutable
data class LibraryToolbarTitle(
    val text: String,
    val numberOfManga: Int? = null,
)
