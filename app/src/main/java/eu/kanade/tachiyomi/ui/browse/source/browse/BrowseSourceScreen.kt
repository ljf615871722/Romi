package eu.kanade.tachiyomi.ui.browse.source.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import eu.kanade.presentation.components.RomiChip
import eu.kanade.presentation.theme.RomiTokens
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.navigation3.runtime.result.ResultEffect
import com.kyant.backdrop.backdrops.layerBackdrop
import dev.zacsweers.metrox.viewmodel.assistedMetroViewModel
import eu.kanade.presentation.browse.BrowseSourceContent
import eu.kanade.presentation.browse.MissingSourceScreen
import eu.kanade.presentation.browse.components.BrowseSourceToolbar
import eu.kanade.presentation.browse.components.RemoveMangaDialog
import eu.kanade.presentation.category.components.ChangeCategoryDialog
import eu.kanade.presentation.manga.DuplicateMangaDialog
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.home.LocalGlassBackdrop
import eu.kanade.tachiyomi.ui.home.RomiGlassDialogHost
import eu.kanade.tachiyomi.ui.home.rememberGlassPageBackdrop
import eu.kanade.tachiyomi.ui.home.romiTopBarSurface
import eu.kanade.tachiyomi.ui.browse.source.browse.BrowseSourceViewModel.Listing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import mihon.core.navigation.CategoryRoute
import mihon.core.navigation.LocalAssistUrl
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.MangaRoute
import mihon.core.navigation.SourcePreferencesRoute
import mihon.core.navigation.WebViewRoute
import mihon.feature.migration.dialog.MigrateMangaDialog
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Block
import mihon.icons.materialsymbols.rounded.FilterList
import mihon.icons.materialsymbols.rounded.Verified
import mihon.icons.materialsymbols.roundedfilled.Favorite
import mihon.presentation.core.util.collectAsLazyPagingItems
import tachiyomi.core.common.Constants
import tachiyomi.domain.library.model.LibraryDisplayMode
import tachiyomi.domain.source.model.StubSource
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.source.local.LocalSource

@Composable
fun BrowseSourceScreen(
    sourceId: Long,
    listingQuery: String?,
    restoreFromSnapshot: Boolean = false,
) {
    val viewModel =
        assistedMetroViewModel<BrowseSourceViewModel, BrowseSourceViewModel.Factory> {
            create(
                sourceId = sourceId,
                listingQuery = listingQuery,
                restoreFromSnapshot = restoreFromSnapshot,
            )
        }
    val state by viewModel.state.collectAsState()

    val navigator = LocalNavigator.current
    val setAssistUrl = LocalAssistUrl.current
    val navigateUp: () -> Unit = {
        when {
            !state.isUserQuery && state.toolbarQuery != null -> viewModel.setToolbarQuery(null)
            else -> navigator.pop()
        }
    }

    val source = state.source
    if (source == null) {
        LoadingScreen()
        return
    }

    if (source is StubSource) {
        MissingSourceScreen(
            source = source,
            navigateUp = navigateUp,
        )
        return
    }

    // 4.7.13：列表状态提到页面层，点漫画时把滚动位置记进快照；从书架“返回《xxx》”重建时再定位回来。
    val gridState = rememberLazyGridState()
    val listState = rememberLazyListState()
    val mangaList = viewModel.mangaPagerFlowFlow.collectAsLazyPagingItems()

    val scrollRestore = state.scrollRestore
    LaunchedEffect(scrollRestore) {
        val restore = scrollRestore ?: return@LaunchedEffect
        // 等第一页数据到手再定位。
        snapshotFlow { mangaList.itemCount }.first { it > 0 }
        val useGrid = viewModel.displayMode != LibraryDisplayMode.List
        // 目标在已加载页之后（Paging 每页 25、首载 75）：先滚到已加载末尾触发翻页，加载够了再精确定位。
        var attempts = 0
        while (mangaList.itemCount <= restore.index && attempts < 12) {
            attempts++
            val before = mangaList.itemCount
            val last = (before - 1).coerceAtLeast(0)
            if (useGrid) gridState.scrollToItem(last) else listState.scrollToItem(last)
            val appended = withTimeoutOrNull(1200L) {
                snapshotFlow { mangaList.itemCount }.first { it != before }
            }
            if (appended == null) break
        }
        val exact = restore.index < mangaList.itemCount
        val target = if (exact) restore.index else (mangaList.itemCount - 1).coerceAtLeast(0)
        val offset = if (exact) restore.offset else 0
        if (useGrid) {
            gridState.scrollToItem(target, offset)
        } else {
            listState.scrollToItem(target, offset)
        }
        viewModel.consumeScrollRestore()
    }

    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val uriHandler = LocalUriHandler.current
    val snackbarHostState = remember { SnackbarHostState() }

    // 4.7.75：Haze 移除，图源列表页统一 Kyant backdrop（内容录制 + 顶栏同窗采样）。
    val contentBackdrop = rememberGlassPageBackdrop()

    // 新增：已保存搜索 chips 的刷新计数器（保存/删除后 +1 触发重读）。
    var savedSearchesVersion by remember { mutableStateOf(0) }
    var showKeywordBlockSheet by remember { mutableStateOf(false) }
    val savedSearches = remember(savedSearchesVersion, sourceId) {
        viewModel.getSavedSearches()
    }

    val onHelpClick = { uriHandler.openUri(LocalSource.HELP_URL) }
    val onWebViewClick = f@{
        val httpSource = source as? HttpSource ?: return@f
        navigator.push(
            WebViewRoute(
                url = httpSource.getHomeUrl(),
                initialTitle = httpSource.name,
                sourceId = httpSource.id,
            ),
        )
    }

    LaunchedEffect(source) {
        setAssistUrl((source as? HttpSource)?.getHomeUrl())
    }

    RomiGlassDialogHost(
        backdrop = contentBackdrop,
        modifier = Modifier.fillMaxSize(),
    ) {
    Scaffold(
        topBar = {
            CompositionLocalProvider(LocalGlassBackdrop provides contentBackdrop) {
                Column(
                    modifier = Modifier
                        .romiTopBarSurface(MaterialTheme.colorScheme.surfaceContainerLow)
                        .pointerInput(Unit) {},
                ) {
                    BrowseSourceToolbar(
                        searchQuery = state.toolbarQuery,
                        onSearchQueryChange = viewModel::setToolbarQuery,
                        source = source,
                        displayMode = viewModel.displayMode,
                        onDisplayModeChange = { viewModel.displayMode = it },
                        navigateUp = navigateUp,
                        onWebViewClick = onWebViewClick,
                        onHelpClick = onHelpClick,
                        onSettingsClick = { navigator.push(SourcePreferencesRoute(sourceId)) },
                        onSearch = viewModel::search,
                        glassEnabled = false,
                        backgroundColor = Color.Transparent,
                    )

                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = MaterialTheme.padding.small),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    RomiChip(
                        selected = state.listing == Listing.Popular,
                        onClick = {
                            viewModel.resetFilters()
                            viewModel.setListing(Listing.Popular)
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = MaterialSymbols.RoundedFilled.Favorite,
                                contentDescription = null,
                                modifier = Modifier
                                    .size(RomiTokens.Sizing.ChipIcon),
                            )
                        },
                        label = {
                            Text(text = stringResource(MR.strings.popular))
                        },
                    )
                    if (source.supportsLatest) {
                        RomiChip(
                            selected = state.listing == Listing.Latest,
                            onClick = {
                                viewModel.resetFilters()
                                viewModel.setListing(Listing.Latest)
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = MaterialSymbols.Rounded.Verified,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(RomiTokens.Sizing.ChipIcon),
                                )
                            },
                            label = {
                                Text(text = stringResource(MR.strings.latest))
                            },
                        )
                    }
                    if (state.filters.isNotEmpty()) {
                        RomiChip(
                            selected = state.listing is Listing.Search,
                            onClick = viewModel::openFilterSheet,
                            leadingIcon = {
                                Icon(
                                    imageVector = MaterialSymbols.Rounded.FilterList,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(RomiTokens.Sizing.ChipIcon),
                                )
                            },
                            label = {
                                Text(text = stringResource(MR.strings.action_filter))
                            },
                        )
                    }
                }

                // 新增：已保存搜索 chips，横向可滚动；点按应用，长按删除。
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = MaterialTheme.padding.small),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    // 「保存当前搜索」chip：把当前搜索词与筛选条件持久化。
                    RomiChip(
                        selected = false,
                        onClick = {
                            viewModel.saveCurrentSearch()
                            savedSearchesVersion++
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = MaterialSymbols.RoundedFilled.Favorite,
                                contentDescription = null,
                                modifier = Modifier.size(RomiTokens.Sizing.ChipIcon),
                            )
                        },
                        label = { Text(text = "保存当前搜索") },
                    )
                    // p48「关键词屏蔽」chip：紧跟「保存当前搜索」之后（Boss 指定位置），
                    // 点开底部弹层（菜单+管理页，样式照参考图）。
                    RomiChip(
                        selected = state.keywordBlock.enabled &&
                            state.keywordBlock.rules.isNotEmpty(),
                        onClick = { showKeywordBlockSheet = true },
                        leadingIcon = {
                            Icon(
                                imageVector = MaterialSymbols.Rounded.Block,
                                contentDescription = null,
                                modifier = Modifier.size(RomiTokens.Sizing.ChipIcon),
                            )
                        },
                        label = { Text(text = "关键词屏蔽") },
                    )
                    savedSearches.forEach { name ->
                        RomiChip(
                            selected = false,
                            onClick = { viewModel.applySavedSearch(name) },
                            label = { Text(text = name) },
                            // 只拦截长按；普通点击仍交给 FilterChip 的 onClick 处理。
                            modifier = Modifier.pointerInput(name) {
                                detectTapGestures(
                                    onLongPress = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        viewModel.deleteSavedSearch(name)
                                        savedSearchesVersion++
                                    },
                                )
                            },
                        )
                    }
                }

                HorizontalDivider()
                }
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(contentBackdrop),
        ) {
            BrowseSourceContent(
                source = source,
                mangaList = mangaList,
                columns = viewModel.getColumnsPreference(LocalConfiguration.current.orientation),
                displayMode = viewModel.displayMode,
                snackbarHostState = snackbarHostState,
                contentPadding = paddingValues,
                onWebViewClick = onWebViewClick,
                onHelpClick = { uriHandler.openUri(Constants.URL_HELP) },
                onLocalSourceHelpClick = onHelpClick,
                onMangaClick = { manga ->
                    // 4.7.13：离开图源列表页前记一份快照（页签/搜索词/筛选/滚动位置）。
                    val isList = viewModel.displayMode == LibraryDisplayMode.List
                    val scrollIndex = if (isList) listState.firstVisibleItemIndex else gridState.firstVisibleItemIndex
                    val scrollOffset = if (isList) listState.firstVisibleItemScrollOffset else gridState.firstVisibleItemScrollOffset
                    viewModel.saveBrowseSnapshot(scrollIndex, scrollOffset)
                    navigator.push(MangaRoute(manga.id, true))
                },
                gridState = gridState,
                listState = listState,
                onMangaLongClick = { manga ->
                    scope.launch(Dispatchers.IO) {
                        val duplicates = viewModel.getDuplicateLibraryManga(manga)
                        when {
                            manga.favorite -> viewModel.setDialog(BrowseSourceViewModel.Dialog.RemoveManga(manga))
                            duplicates.isNotEmpty() -> viewModel.setDialog(
                                BrowseSourceViewModel.Dialog.AddDuplicateManga(manga, duplicates),
                            )
                            else -> viewModel.addFavorite(manga)
                        }
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                },
            )
        }
    }
    }

    val onDismissRequest = { viewModel.setDialog(null) }
    when (val dialog = state.dialog) {
        is BrowseSourceViewModel.Dialog.Filter -> {
            SourceFilterDialog(
                onDismissRequest = onDismissRequest,
                filters = state.filters,
                onReset = viewModel::resetFilters,
                onFilter = { viewModel.search(filters = state.filters) },
                onUpdate = viewModel::setFilters,
            )
        }
        is BrowseSourceViewModel.Dialog.AddDuplicateManga -> {
            DuplicateMangaDialog(
                duplicates = dialog.duplicates,
                onDismissRequest = onDismissRequest,
                onConfirm = { viewModel.addFavorite(dialog.manga) },
                onOpenManga = { navigator.push(MangaRoute(it.id)) },
                onMigrate = { viewModel.setDialog(BrowseSourceViewModel.Dialog.Migrate(dialog.manga, it)) },
            )
        }

        is BrowseSourceViewModel.Dialog.Migrate -> {
            MigrateMangaDialog(
                current = dialog.current,
                target = dialog.target,
                // Initiated from the context of [dialog.target] so we show [dialog.current].
                onClickTitle = { navigator.push(MangaRoute(dialog.current.id)) },
                onDismissRequest = onDismissRequest,
            )
        }
        is BrowseSourceViewModel.Dialog.RemoveManga -> {
            RemoveMangaDialog(
                onDismissRequest = onDismissRequest,
                onConfirm = {
                    viewModel.changeMangaFavorite(dialog.manga)
                },
                mangaToRemove = dialog.manga,
            )
        }
        is BrowseSourceViewModel.Dialog.ChangeMangaCategory -> {
            ChangeCategoryDialog(
                initialSelection = dialog.initialSelection,
                onDismissRequest = onDismissRequest,
                onEditCategories = { navigator.push(CategoryRoute) },
                onConfirm = { include, _ ->
                    viewModel.changeMangaFavorite(dialog.manga)
                    viewModel.moveMangaToCategories(dialog.manga, include)
                },
            )
        }
        else -> {}
    }

    if (showKeywordBlockSheet) {
        KeywordBlockSheet(
            state = state.keywordBlock,
            onEnabledChange = viewModel::setKeywordBlockEnabled,
            onAiBlockChange = viewModel::setAiKeywordBlockEnabled,
            onDeepEnabledChange = viewModel::setKeywordBlockDeepEnabled,
            onAddKeyword = viewModel::addKeyword,
            onRemoveKeyword = viewModel::removeKeyword,
            onToggleExact = viewModel::toggleKeywordExact,
            onTogglePresetGroup = viewModel::toggleKeywordPresetGroup,
            onDismiss = { showKeywordBlockSheet = false },
        )
    }

    ResultEffect<BrowseSearchEvent> {
        if (it.genre) viewModel.searchGenre(it.query) else viewModel.search(it.query)
    }
}

data class BrowseSearchEvent(val query: String, val genre: Boolean = false)
