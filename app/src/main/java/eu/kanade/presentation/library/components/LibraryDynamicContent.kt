package eu.kanade.presentation.library.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import eu.kanade.core.preference.PreferenceMutableState
import eu.kanade.tachiyomi.ui.library.LibraryGroup
import eu.kanade.tachiyomi.ui.library.LibraryGroupLayout
import eu.kanade.tachiyomi.ui.library.LibraryItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tachiyomi.domain.library.model.LibraryDisplayMode
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.presentation.core.components.FastScrollLazyColumn
import tachiyomi.presentation.core.components.material.PullRefresh
import kotlin.time.Duration.Companion.seconds

/**
 * 动态分组长列表视图：所有分组在一个可滚动列表里，分组头吸顶、可折叠。
 * 与 [LibraryContent] 一样支持四种显示模式（列表 / 紧凑网格 / 封面网格 / 松散网格）。
 */
@Composable
fun LibraryDynamicContent(
    groups: List<LibraryGroup>,
    collapsedGroups: Set<String>,
    searchQuery: String?,
    selection: Set<Long>,
    contentPadding: PaddingValues,
    currentGroupIndex: Int,
    listState: LazyListState,
    onToggleGroupCollapsed: (String) -> Unit,
    onRefresh: suspend () -> Boolean,
    onCurrentGroupIndexChanged: (Int) -> Unit,
    onClickManga: (Long) -> Unit,
    onContinueReadingClicked: ((LibraryManga) -> Unit)?,
    onToggleSelection: (LibraryGroup, LibraryManga) -> Unit,
    onToggleRangeSelection: (LibraryGroup, LibraryManga) -> Unit,
    onGlobalSearchClicked: () -> Unit,
    getItemsForGroup: (LibraryGroup) -> List<LibraryItem>,
    getItemCountForGroup: (LibraryGroup) -> Int?,
    getDisplayMode: () -> PreferenceMutableState<LibraryDisplayMode>,
    getColumnsForOrientation: (Boolean) -> PreferenceMutableState<Int>,
    // J2K 同款：按标签精确过滤后未见匹配时的空态与返回（带默认值兼容旧调用）。
    tagGroupNotFound: Boolean = false,
    onClearTagGroupJump: () -> Unit = {},
    // V4.6.22: 空态返回到详情页的书（有来处漫画时）；没来处时仍只清筛选。
    tagReturnMangaTitle: String? = null,
    onReturnToManga: (() -> Unit)? = null,
    // V4.6.19：从详情页标签跳进来时，滚到与标签同名的分组；tagFilter 用来确认分组已是过滤后的。
    tagFilter: String? = null,
    pendingTagGroupJump: String? = null,
    onTagGroupJumpConsumed: () -> Unit = {},
    // P2: 当前分组是不是按标题排序（LibraryTab 从 ViewModel 的 currentGroupSort 算；
    // 字母轨只在按标题排序时显示，按最近等排序不显示）。
    isNameSorted: Boolean = false,
    // 长按分组名改名（key 是分组 key；不可改名的分组返回 false 时不挂长按）。
    canRenameGroup: (String) -> Boolean = { false },
    onRenameGroup: (String) -> Unit = {},
    // 滚动位置记忆：把当前分组布局上报给 ViewModel（存时扁平行号→分组锚点，
    // 冷启动恢复时分组锚点→扁平行号；布局随折叠/排序/显示模式变，每次变都上报）。
    onLayoutChanged: (List<LibraryGroupLayout>) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }

    // 必须 remember：getDisplayMode() 每次调用都会 new 一个 PreferenceMutableState
    // 并注册一条 changes() 订阅。不缓存会让 state 实例在重组间漂移、订阅丢失，
    // 导致切换「松散网格 / 封面网格」后偏好已变但排版不刷新。
    val displayMode by remember { getDisplayMode() }
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val columns by if (displayMode != LibraryDisplayMode.List) {
        // 照 LibraryPager.kt:69-77 的范式：仅非列表模式读取列数偏好
        remember(isLandscape) { getColumnsForOrientation(isLandscape) }
    } else {
        remember { androidx.compose.runtime.mutableIntStateOf(0) }
    }

    val safeIndex = currentGroupIndex.coerceIn(0, groups.lastIndex.coerceAtLeast(0))

    // 上一次的 safeIndex：只用来判断「用户是不是主动切换了分类」。
    var prevSafeIndex by remember { mutableIntStateOf(-1) }

    // key 里必须带 groups.isEmpty()：冷启动时 groups 先空后到，safeIndex 会
    // 从 0（空列表钳出来的）跳到上次的分类；只 key safeIndex 时，
    // 空列表那次就把 prevSafeIndex 记成 0，加载完那次 firstRun 已是 false，
    // 还是会自己滑下去——这是上一版的洞（Gemini 审出，2026-12-04）。
    // 空列表时直接 return、不记标记：首次有数据那次才消耗 firstRun。
    LaunchedEffect(safeIndex, groups.isEmpty()) {
        if (groups.isEmpty()) return@LaunchedEffect
        // 书架打开时绝不自动滚动——冷启动也一样：列表就停在顶部，
        // （从详情页回来时停在 listState 保持的上次位置，listState 已提升到 ViewModel）。
        // 只有用户主动切换分类（safeIndex 真的变化）时，才滚到对应分组头；
        // 只是数据重载（safeIndex 没变）也不滚，免得刷新时把位置拽回去。
        // V4.6.7/V4.6.8 的教训：之前首次组合时 shouldScroll = !hasRestoredPosition，
        // 冷启动时它是 false，于是 animateScrollToItem 还是把列表从顶部一路滑到
        // 上次的分类——视频里刚打开 App 就自己下滑，就是这一行。
        val firstRun = prevSafeIndex == -1
        val indexChanged = prevSafeIndex != safeIndex
        prevSafeIndex = safeIndex
        // V4.6.19：标签跳转进行中时不抢滚动——目标分组由下面的跳转 effect 负责。
        if (pendingTagGroupJump == null && !firstRun && indexChanged) {
            val headerIndex = groupHeaderIndex(groups, safeIndex, collapsedGroups, searchQuery, displayMode, columns)
            if (listState.firstVisibleItemIndex != headerIndex) {
                listState.animateScrollToItem(headerIndex)
            }
        }
        onCurrentGroupIndexChanged(safeIndex)
    }

    // V4.6.19：标签跳分组——书架里有与标签同名的分组时，直接滚到那个分组头。
    // 只认过滤后非空的同名分组：先验全部的分组成员都带该标签，验不过说明还是过滤前
    // 的数据（index 会算错），等下一轮；同名分组不存在也不滚。目标分组被折叠时先展开，
    // 等下一轮再滚；滚完（或确认不滚）后消费掉标记。
    LaunchedEffect(pendingTagGroupJump, tagFilter, groups, collapsedGroups) {
        val target = pendingTagGroupJump?.trim().takeIf { !it.isNullOrEmpty() } ?: return@LaunchedEffect
        if (tagFilter?.trim().equals(target, ignoreCase = true) != true) return@LaunchedEffect
        val groupsReady = groups.all { group ->
            group.items.all { item ->
                item.libraryManga.manga.genre?.any { it.equals(target, ignoreCase = true) } == true
            }
        }
        if (!groupsReady) return@LaunchedEffect
        val targetIndex = groups.indexOfFirst { group ->
            group.label.trim().equals(target, ignoreCase = true) && group.items.isNotEmpty()
        }
        if (targetIndex < 0) {
            // 没同名分组就不滚；但 groups 为空且不是“确实没找到”时是数据还没到，等下一轮，
            // 免得冷启动时把待跳标记提前消费掉。
            if (groups.isNotEmpty() || tagGroupNotFound) {
                onTagGroupJumpConsumed()
            }
            return@LaunchedEffect
        }
        val targetKey = groups[targetIndex].key
        if (targetKey in collapsedGroups) {
            onToggleGroupCollapsed(targetKey)
            return@LaunchedEffect
        }
        val headerIndex = groupHeaderIndex(groups, targetIndex, collapsedGroups, searchQuery, displayMode, columns)
        if (listState.firstVisibleItemIndex != headerIndex) {
            listState.scrollToItem(headerIndex)
        }
        onCurrentGroupIndexChanged(targetIndex)
        onTagGroupJumpConsumed()
    }

    // P2: A–Z 字母轨——只在列表视图 + 当前分组按标题排序 + 全库本数 > 25，
    // 且不在搜索/标签筛选/选择模式时显示（Google Play Books 的规则）。
    // 轨按分组头的名字算首字母（分组头显示的就是原名，备注名不参与）。
    val totalBooks = remember(groups) { groups.sumOf { it.items.size } }
    val azEntries = remember(groups) {
        buildAzRailEntries(groups.map { it.label to it.items.size })
    }
    val showAzRail = displayMode == LibraryDisplayMode.List &&
        isNameSorted && totalBooks > AZ_RAIL_MIN_ITEMS &&
        searchQuery.isNullOrEmpty() && tagFilter == null && selection.isEmpty()
    // 分组头在列表里的绝对索引（当前字母高亮 + 跳转都用它）。
    // 布局（组 key、组头索引、组内行数）由同一份 remember 算出，上报给 ViewModel
    // 做滚动位置记忆；headerIndices 从布局里取，保证两边永远是同一套算法。
    val layouts = remember(groups, collapsedGroups, searchQuery, displayMode, columns) {
        groupLayouts(groups, collapsedGroups, searchQuery, displayMode, columns)
    }
    val headerIndices = remember(layouts) { layouts.map { it.headerIndex } }
    LaunchedEffect(layouts) { onLayoutChanged(layouts) }
    val currentAzLetter = remember(listState.firstVisibleItemIndex, headerIndices, azEntries) {
        val firstVisible = listState.firstVisibleItemIndex
        val groupIndex = headerIndices.indexOfLast { it <= firstVisible }.coerceAtLeast(0)
        groups.getOrNull(groupIndex)?.label?.azInitial()
            ?.takeIf { letter -> azEntries.any { it.letter == letter && it.count > 0 } }
    }
    // 点到已折叠分组的字母时：先展开，等下一轮再滚（照 V4.6.19 标签跳转的写法）。
    var pendingAzGroupIndex by remember { mutableIntStateOf(-1) }
    LaunchedEffect(pendingAzGroupIndex, collapsedGroups) {
        if (pendingAzGroupIndex < 0) return@LaunchedEffect
        val key = groups.getOrNull(pendingAzGroupIndex)?.key ?: run {
            pendingAzGroupIndex = -1
            return@LaunchedEffect
        }
        if (key in collapsedGroups) return@LaunchedEffect // 还在等展开，下一轮再滚
        val headerIndex = headerIndices.getOrNull(pendingAzGroupIndex) ?: run {
            pendingAzGroupIndex = -1
            return@LaunchedEffect
        }
        if (listState.firstVisibleItemIndex != headerIndex) {
            listState.scrollToItem(headerIndex)
        }
        onCurrentGroupIndexChanged(pendingAzGroupIndex)
        pendingAzGroupIndex = -1
    }
    fun jumpToAzLetter(letter: Char) {
        val groupIndex = groups.indexOfFirst { it.label.azInitial() == letter && it.items.isNotEmpty() }
        if (groupIndex < 0) return
        val key = groups[groupIndex].key
        if (key in collapsedGroups) {
            pendingAzGroupIndex = groupIndex
            onToggleGroupCollapsed(key)
        } else {
            val headerIndex = headerIndices.getOrNull(groupIndex) ?: return
            scope.launch {
                if (listState.firstVisibleItemIndex != headerIndex) {
                    listState.scrollToItem(headerIndex)
                }
            }
            onCurrentGroupIndexChanged(groupIndex)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        PullRefresh(
            refreshing = isRefreshing,
            enabled = selection.isEmpty(),
            onRefresh = {
                scope.launch {
                    if (!onRefresh()) return@launch
                    isRefreshing = true
                    delay(1.seconds)
                    isRefreshing = false
                }
            },
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
            FastScrollLazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                contentPadding = PaddingValues(
                    top = contentPadding.calculateTopPadding(),
                    bottom = contentPadding.calculateBottomPadding(),
                    start = contentPadding.calculateStartPadding(LocalLayoutDirection.current),
                    end = contentPadding.calculateEndPadding(LocalLayoutDirection.current),
                ),
            ) {
                // J2K 同款：按标签过滤后没有匹配漫画时显示专门空态，跳过分组渲染。
                if (tagGroupNotFound) {
                    item(key = "tag_group_not_found") {
                        TagGroupNotFoundBanner(
                            onBack = onClearTagGroupJump,
                            returnMangaTitle = tagReturnMangaTitle,
                            onReturnToManga = onReturnToManga,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    return@FastScrollLazyColumn
                }

                if (!searchQuery.isNullOrEmpty()) {
                    item {
                        GlobalSearchItem(
                            modifier = Modifier.fillMaxWidth(),
                            searchQuery = searchQuery,
                            onClick = onGlobalSearchClicked,
                        )
                    }
                }

                groups.forEachIndexed { index, group ->
                    stickyHeaderGroup(key = "header:${group.key}") {
                        GroupHeaderRow(
                            label = group.label,
                            count = getItemCountForGroup(group) ?: group.items.size,
                            isDynamic = group.isDynamic,
                            collapsed = group.key in collapsedGroups,
                            onToggleCollapse = { onToggleGroupCollapsed(group.key) },
                            onRename = if (canRenameGroup(group.key)) {
                                { onRenameGroup(group.key) }
                            } else {
                                null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    if (group.key !in collapsedGroups) {
                        val items = getItemsForGroup(group)
                        when (displayMode) {
                            LibraryDisplayMode.List -> {
                                items(
                                    items = items,
                                    key = { "item:${group.key}:${it.id}" },
                                    contentType = { "library_list_item" },
                                ) { libraryItem ->
                                    Box(modifier = Modifier.animateItem()) {
                                        LibraryListMangaItem(
                                            libraryItem = libraryItem,
                                            selection = selection,
                                            onClickManga = onClickManga,
                                            onContinueReadingClicked = onContinueReadingClicked,
                                            onToggleSelection = { onToggleSelection(group, it) },
                                            onToggleRangeSelection = { onToggleRangeSelection(group, it) },
                                        )
                                    }
                                }
                            }
                            LibraryDisplayMode.CompactGrid, LibraryDisplayMode.CoverOnlyGrid -> {
                                val count = if (columns == 0) 3 else columns.coerceAtLeast(1)
                                val showTitle = displayMode is LibraryDisplayMode.CompactGrid
                                chunked(items, count).forEachIndexed { rowIndex, row ->
                                    item(key = "grid:${group.key}:$rowIndex") {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .animateItem()
                                                .padding(horizontal = 8.dp),
                                        ) {
                                            row.forEach { libraryItem ->
                                                Box(modifier = Modifier.weight(1f).padding(4.dp)) {
                                                    LibraryGridMangaItem(
                                                        libraryItem = libraryItem,
                                                        showTitle = showTitle,
                                                        comfortable = false,
                                                        selection = selection,
                                                        onClickManga = onClickManga,
                                                        onContinueReadingClicked = onContinueReadingClicked,
                                                        onToggleSelection = { onToggleSelection(group, it) },
                                                        onToggleRangeSelection = { onToggleRangeSelection(group, it) },
                                                    )
                                                }
                                            }
                                            // 不满一行补空占位格，避免末尾单个封面被 weight 撑满整行
                                            repeat(count - row.size) {
                                                Box(modifier = Modifier.weight(1f).padding(4.dp))
                                            }
                                        }
                                    }
                                }
                            }
                            LibraryDisplayMode.ComfortableGrid -> {
                                val count = if (columns == 0) 3 else columns.coerceAtLeast(1)
                                chunked(items, count).forEachIndexed { rowIndex, row ->
                                    item(key = "grid:${group.key}:$rowIndex") {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .animateItem()
                                                .padding(horizontal = 8.dp),
                                        ) {
                                            row.forEach { libraryItem ->
                                                Box(modifier = Modifier.weight(1f).padding(4.dp)) {
                                                    LibraryGridMangaItem(
                                                        libraryItem = libraryItem,
                                                        showTitle = true,
                                                        comfortable = true,
                                                        selection = selection,
                                                        onClickManga = onClickManga,
                                                        onContinueReadingClicked = onContinueReadingClicked,
                                                        onToggleSelection = { onToggleSelection(group, it) },
                                                        onToggleRangeSelection = { onToggleRangeSelection(group, it) },
                                                    )
                                                }
                                            }
                                            // 不满一行补空占位格，避免末尾单个封面被 weight 撑满整行
                                            repeat(count - row.size) {
                                                Box(modifier = Modifier.weight(1f).padding(4.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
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
                            top = contentPadding.calculateTopPadding(),
                            bottom = contentPadding.calculateBottomPadding(),
                            end = 4.dp,
                        ),
                )
            }
            }
        }
    }
}

/** 单个列表条目，复用 LibraryContent 同款 MangaListItem 与角标。 */
@Composable
private fun LibraryListMangaItem(
    libraryItem: LibraryItem,
    selection: Set<Long>,
    onClickManga: (Long) -> Unit,
    onContinueReadingClicked: ((LibraryManga) -> Unit)?,
    onToggleSelection: (LibraryManga) -> Unit,
    onToggleRangeSelection: (LibraryManga) -> Unit,
) {
    val manga = libraryItem.libraryManga.manga
    MangaListItem(
        isSelected = manga.id in selection,
        title = manga.title,
        coverData = manga.asMangaCover(),
        badge = {
            DownloadsBadge(count = libraryItem.badges.downloadCount)
            UnreadBadge(count = libraryItem.badges.unreadCount)
            LanguageBadge(
                isLocal = libraryItem.badges.isLocal,
                sourceLanguage = libraryItem.badges.sourceLanguage,
            )
            LastUpdatedBadge(epochMillis = libraryItem.badges.lastUpdated)
        },
        onLongClick = { onToggleRangeSelection(libraryItem.libraryManga) },
        onClick = {
            if (selection.isNotEmpty()) {
                onToggleSelection(libraryItem.libraryManga)
            } else {
                onClickManga(manga.id)
            }
        },
        onClickContinueReading = if (onContinueReadingClicked != null && libraryItem.unreadCount > 0) {
            { onContinueReadingClicked(libraryItem.libraryManga) }
        } else {
            null
        },
    )
}

/** 单个网格条目，紧凑/封面网格用 MangaCompactGridItem，松散网格用 MangaComfortableGridItem。 */
@Composable
private fun LibraryGridMangaItem(
    libraryItem: LibraryItem,
    showTitle: Boolean,
    comfortable: Boolean,
    selection: Set<Long>,
    onClickManga: (Long) -> Unit,
    onContinueReadingClicked: ((LibraryManga) -> Unit)?,
    onToggleSelection: (LibraryManga) -> Unit,
    onToggleRangeSelection: (LibraryManga) -> Unit,
) {
    val manga = libraryItem.libraryManga.manga
    val coverData = manga.asMangaCover()
    val badgesStart: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        DownloadsBadge(count = libraryItem.badges.downloadCount)
        UnreadBadge(count = libraryItem.badges.unreadCount)
    }
    val badgesEnd: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        LanguageBadge(
            isLocal = libraryItem.badges.isLocal,
            sourceLanguage = libraryItem.badges.sourceLanguage,
        )
        LastUpdatedBadge(epochMillis = libraryItem.badges.lastUpdated)
    }
    val click = {
        if (selection.isNotEmpty()) {
            onToggleSelection(libraryItem.libraryManga)
        } else {
            onClickManga(manga.id)
        }
    }
    val longClick = { onToggleRangeSelection(libraryItem.libraryManga) }
    val continueReading = if (onContinueReadingClicked != null && libraryItem.unreadCount > 0) {
        { onContinueReadingClicked(libraryItem.libraryManga) }
    } else {
        null
    }

    if (comfortable) {
        MangaComfortableGridItem(
            isSelected = manga.id in selection,
            title = manga.title,
            coverData = coverData,
            coverBadgeStart = badgesStart,
            coverBadgeEnd = badgesEnd,
            onLongClick = longClick,
            onClick = click,
            onClickContinueReading = continueReading,
        )
    } else {
        MangaCompactGridItem(
            isSelected = manga.id in selection,
            title = manga.title.takeIf { showTitle },
            coverData = coverData,
            coverBadgeStart = badgesStart,
            coverBadgeEnd = badgesEnd,
            onLongClick = longClick,
            onClick = click,
            onClickContinueReading = continueReading,
        )
    }
}

private fun <T> chunked(items: List<T>, size: Int): List<List<T>> =
    items.chunked(size.coerceAtLeast(1))

/**
 * 分组头吸顶。FastScrollLazyColumn 的 content lambda 是自定义 LazyListScope，
 * 这里统一走原生 stickyHeader 的扩展兼容写法。
 */
private fun LazyListScope.stickyHeaderGroup(
    key: String,
    content: @Composable () -> Unit,
) {
    stickyHeader(key = key) {
        content()
    }
}

/** 各分组在长列表里的布局（组 key、组头绝对索引、组内行数），滚动位置记忆上报用。 */
private fun groupLayouts(
    groups: List<LibraryGroup>,
    collapsedGroups: Set<String>,
    searchQuery: String?,
    displayMode: LibraryDisplayMode,
    columns: Int,
): List<LibraryGroupLayout> {
    val layouts = ArrayList<LibraryGroupLayout>(groups.size)
    var absolute = 0
    if (!searchQuery.isNullOrEmpty()) absolute += 1 // 全局搜索项占位
    val perRow = if (displayMode == LibraryDisplayMode.List) 1 else (if (columns == 0) 3 else columns.coerceAtLeast(1))
    for (i in groups.indices) {
        val headerIndex = absolute // 该组 sticky header
        absolute += 1
        var rowCount = 0
        if (groups[i].key !in collapsedGroups) {
            val count = groups[i].items.size
            rowCount = if (perRow == 1) count else (count + perRow - 1) / perRow
            absolute += rowCount
        }
        layouts += LibraryGroupLayout(groups[i].key, headerIndex, rowCount)
    }
    return layouts
}

/** 所有分组头的绝对索引（与 groupHeaderIndex 同一套算法，供字母轨高亮/跳转复用）。 */
private fun groupHeaderIndices(
    groups: List<LibraryGroup>,
    collapsedGroups: Set<String>,
    searchQuery: String?,
    displayMode: LibraryDisplayMode,
    columns: Int,
): List<Int> {
    return groupLayouts(groups, collapsedGroups, searchQuery, displayMode, columns)
        .map { it.headerIndex }
}

/** 计算某个分组头在 LazyColumn 中的绝对索引（含全局搜索项）。 */
private fun groupHeaderIndex(
    groups: List<LibraryGroup>,
    index: Int,
    collapsedGroups: Set<String>,
    searchQuery: String?,
    displayMode: LibraryDisplayMode,
    columns: Int,
): Int {
    return groupHeaderIndices(groups, collapsedGroups, searchQuery, displayMode, columns)
        .getOrElse(index) { 0 }
}
