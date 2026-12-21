package eu.kanade.presentation.library.components

import android.view.ViewConfiguration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.category.visualName
import eu.kanade.presentation.theme.RomiTokens
import eu.kanade.tachiyomi.ui.library.LibraryGroupLayout
import eu.kanade.tachiyomi.ui.library.LibraryItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.presentation.core.components.material.PullRefresh
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds

/**
 * P3: 单列可折叠列表（J2K 单列 MVP）。全部的分组合并成一列纵向列表，每个分组一个区段，
 * 区段头吸顶（LazyColumn stickyHeader，复用 GroupHeaderRow：折叠箭头 + 组名 + 数量角标），
 * 点区段头折叠/展开；条目复用 MangaListItem（与 LibraryDynamicContent 同款角标与选择逻辑）。
 *
 * 与现有的 LibraryDynamicContent 的区别：区段固定是全部真实分类（不受动态分组维度影响），
 * 区段头显示备注名（有则用，没有用原名——P0 的备注名在这里也生效，动态分组那边只显示原名），
 * 并且只用列表模式（不跟 displayMode 走网格）；右侧是本文件自带的区段吸附快滑条。
 * 折叠状态与动态分组共用同一套 collapsedGroupKeys（同一分组在这两个单列视图里折叠状态一致）。
 */
private data class SingleColumnSection(
    val category: Category,
    val displayName: String,
    val items: List<LibraryItem>,
    val headerIndex: Int,
)

@Composable
fun SingleColumnListContent(
    categories: List<Category>,
    collapsedKeys: Set<String>,
    selection: Set<Long>,
    contentPadding: PaddingValues,
    listState: LazyListState,
    onToggleCollapse: (String) -> Unit,
    onRefresh: suspend () -> Boolean,
    onClickManga: (Long) -> Unit,
    onContinueReadingClicked: ((LibraryManga) -> Unit)?,
    onToggleSelection: (Category, LibraryManga) -> Unit,
    onToggleRangeSelection: (Category, LibraryManga) -> Unit,
    getItemsForCategory: (Category) -> List<LibraryItem>,
    // 长按分组名改名（key 是 "category:<id>"；不可改名的分组返回 false 时不挂长按）。
    canRenameGroup: (String) -> Boolean = { false },
    onRenameGroup: (String) -> Unit = {},
    // 滚动位置记忆：把当前区段布局上报给 ViewModel（与动态分组视图同款）。
    onLayoutChanged: (List<LibraryGroupLayout>) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }

    if (categories.isEmpty()) {
        Box(
            modifier = modifier.fillMaxSize().padding(contentPadding),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "书架里还没有分组",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    // 区段表：每个分组的头索引 + 条目。同一轮组合内算一次，LazyColumn 与快滑条共用，
    // 索引与实际渲染内容一定对得上。条目走 getItemsForCategory（已缓存的排序结果，
    // 与分组选择器弹层同款读法），组内筛选只对当前分组生效（与别处一致）。
    var headerIndex = 0
    val sections = categories.map { category ->
        val items = getItemsForCategory(category)
        val section = SingleColumnSection(
            category = category,
            displayName = category.alias?.takeIf { it.isNotBlank() } ?: category.visualName,
            items = items,
            headerIndex = headerIndex,
        )
        headerIndex += 1 + if ("category:${category.id}" in collapsedKeys) 0 else items.size
        section
    }

    // 滚动位置记忆：把当前区段布局（组 key、组头索引、组内行数）上报给 ViewModel。
    // 与 sections 同一轮组合算出，索引与实际渲染内容对得上；折叠的分组行数为 0。
    val sectionLayouts = sections.map { section ->
        val key = "category:${section.category.id}"
        LibraryGroupLayout(
            key = key,
            headerIndex = section.headerIndex,
            rowCount = if (key in collapsedKeys) 0 else section.items.size,
        )
    }
    LaunchedEffect(sectionLayouts) { onLayoutChanged(sectionLayouts) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val trackTopPx = with(density) { contentPadding.calculateTopPadding().toPx() }
        val trackBottomPx = with(density) { contentPadding.calculateBottomPadding().toPx() }
        val trackHeightPx = (constraints.maxHeight - trackTopPx - trackBottomPx).coerceAtLeast(0f)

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
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = contentPadding,
            ) {
                sections.forEach { section ->
                    val key = "category:${section.category.id}"
                    stickyHeader(key = "p3header:${section.category.id}") {
                        GroupHeaderRow(
                            label = section.displayName,
                            count = section.items.size,
                            isDynamic = false,
                            collapsed = key in collapsedKeys,
                            onToggleCollapse = { onToggleCollapse(key) },
                            onRename = if (canRenameGroup(key)) {
                                { onRenameGroup(key) }
                            } else {
                                null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (key !in collapsedKeys) {
                        items(
                            items = section.items,
                            key = { "p3item:${section.category.id}:${it.id}" },
                            contentType = { "library_list_item" },
                        ) { libraryItem ->
                            SingleColumnListMangaItem(
                                libraryItem = libraryItem,
                                selection = selection,
                                onClickManga = onClickManga,
                                onContinueReadingClicked = onContinueReadingClicked,
                                onToggleSelection = { onToggleSelection(section.category, it) },
                                onToggleRangeSelection = { onToggleRangeSelection(section.category, it) },
                            )
                        }
                    }
                }
            }
        }

        // 右侧区段吸附快滑条（覆盖在列表上，不挡条目点击——只有滑块本身可拖）。
        SectionSnapScroller(
            listState = listState,
            sections = sections,
            trackHeightPx = trackHeightPx,
            topPaddingPx = trackTopPx,
        )
    }
}

/** 单个列表条目，照抄 LibraryDynamicContent 的 LibraryListMangaItem（同款角标与选择逻辑）。 */
@Composable
private fun SingleColumnListMangaItem(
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

/**
 * P3: 区段吸附快滑条。样式跟现有书架 UI 走，不发明新视觉语言：
 * 滑块是 VerticalFastScroller 同款（主色 theme primary、48dp 长、12dp 宽、6dp 全圆头，
 * 平时淡出、滚动/拖动时出现、停 2 秒后淡出）；拖动时旁边气泡显示当前分组名，气泡是
 * GroupFilterBar 同款磨砂卡片（surfaceContainerHigh @ 0.92f + shapes.large 24dp 圆角 +
 * 主色字、48dp 高）；颜色只用主题色，不引入新颜色。
 * 拖动时按区段头吸附：滑块位置映射到区段，松手前列表就停在区段头上（scrollToItem）。
 */
@Composable
private fun SectionSnapScroller(
    listState: LazyListState,
    sections: List<SingleColumnSection>,
    trackHeightPx: Float,
    topPaddingPx: Float,
    modifier: Modifier = Modifier,
) {
    if (sections.size < 2 || trackHeightPx <= 0f) return
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val thumbHeightPx = with(density) { ThumbLength.toPx() }
    // 滑块行程：轨道高减去滑块自身高（VerticalFastScroller 同款算法）。
    val travelPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(0f)
    val sectionsState = rememberUpdatedState(sections)
    val travelState = rememberUpdatedState(travelPx)
    val topPaddingState = rememberUpdatedState(topPaddingPx)

    var isDragging by remember { mutableStateOf(false) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var draggedSection by remember { mutableIntStateOf(0) }

    // 拖动状态放顶层（不能放进下面的 if 条件里——remember 不能条件调用）。
    // 闭包里只读 state 对象 / rememberUpdatedState，读到的都是最新值。
    val dragState = rememberDraggableState { delta ->
        val travel = travelState.value
        val topPadding = topPaddingState.value
        val next = (dragOffsetY + delta).coerceIn(topPadding, topPadding + travel)
        dragOffsetY = next
        val fraction = if (travel > 0f) (next - topPadding) / travel else 0f
        val index = (fraction * (sectionsState.value.size - 1))
            .roundToInt()
            .coerceIn(0, sectionsState.value.size - 1)
        if (index != draggedSection) {
            draggedSection = index
            scope.launch {
                listState.scrollToItem(sectionsState.value[index].headerIndex)
            }
        }
    }

    // 当前区段：最后一个头索引 <= 首个可见项的区段（只在快滑条内部读滚动状态，
    // 列表本身不会因此每帧重组）。
    val firstVisible = listState.firstVisibleItemIndex
    val currentSection = sections.indexOfLast { it.headerIndex <= firstVisible }.coerceAtLeast(0)
    val shownSection = if (isDragging) draggedSection else currentSection

    // 滑块位置：拖动时跟手指走，否则跟当前区段走。
    val thumbOffsetY = if (isDragging) {
        dragOffsetY
    } else {
        topPaddingPx + currentSection.toFloat() / (sections.size - 1) * travelPx
    }

    // 显隐：滚动/拖动时出现，停 2 秒后淡出（VerticalFastScroller 同款节奏）。
    val thumbAlpha = remember { Animatable(0f) }
    val scrolling = listState.isScrollInProgress
    LaunchedEffect(isDragging, scrolling) {
        if (isDragging || scrolling) {
            thumbAlpha.snapTo(1f)
        } else {
            delay(ScrollBarVisibilityDuration)
            thumbAlpha.animateTo(0f, animationSpec = ImmediateFadeOutAnimationSpec)
        }
    }

    // 内容没超出屏幕就不显示滑块。
    val layoutInfo = listState.layoutInfo
    val canScroll = layoutInfo.totalItemsCount > 0 &&
        layoutInfo.visibleItemsInfo.size < layoutInfo.totalItemsCount
    if (!canScroll) return

    Box(modifier = modifier.fillMaxSize()) {
        // 分组名气泡：只在拖动时出现，贴在滑块左侧、与滑块同高（48dp）对齐。
        if (isDragging) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RomiTokens.Radius.CardShape,
                border = BorderStroke(
                    width = RomiTokens.Border.Hairline,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = RomiTokens.Border.OutlineAlpha),
                ),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(0, thumbOffsetY.roundToInt()) }
                    .padding(end = ThumbHitWidth)
                    .height(ThumbLength),
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = sections[shownSection].displayName,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        }

        // 滑块：44dp 宽点击区（触控下限），中间 12dp 主色圆头；
        // 只有滑块可见时才能拖（淡出后先滑列表让它出现，跟现有滚动条一致）。
        // 拖动修饰符挂在外层 44dp 点击区上（不是 12dp 的色条），手指好抓。
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(0, thumbOffsetY.roundToInt()) }
                .width(ThumbHitWidth)
                .height(ThumbLength)
                .alpha(thumbAlpha.value)
                .then(
                    if (thumbAlpha.value > 0f) {
                        Modifier.draggable(
                            orientation = Orientation.Vertical,
                            state = dragState,
                            onDragStarted = {
                                isDragging = true
                                dragOffsetY = thumbOffsetY
                                draggedSection = currentSection
                            },
                            onDragStopped = { isDragging = false },
                        )
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .width(ThumbThickness)
                    .height(ThumbLength)
                    .background(
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(ThumbThickness / 2),
                    ),
            )
        }
    }
}

private val ThumbLength = 48.dp
private val ThumbThickness = 12.dp
private val ThumbHitWidth = RomiTokens.Sizing.TouchTargetMin
private val ScrollBarVisibilityDuration = 2.seconds
private val ImmediateFadeOutAnimationSpec = tween<Float>(
    durationMillis = ViewConfiguration.getScrollBarFadeDuration(),
)
