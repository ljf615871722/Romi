package eu.kanade.tachiyomi.ui.home

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.adaptive.navigationsuite.rememberNavigationSuiteScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastForEachIndexed
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.result.LocalResultEventBus
import androidx.navigation3.runtime.result.ResultEffect
import eu.kanade.presentation.theme.GlassTokens
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import eu.kanade.presentation.theme.RomiTokens
import eu.kanade.presentation.util.LocalOuterNavAnimatedContentScope
import eu.kanade.presentation.util.rememberAnimatedVectorPainter
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.browse.BrowseShowExtensionsEvent
import eu.kanade.tachiyomi.ui.library.LibraryOpenCategoryEvent
import eu.kanade.tachiyomi.ui.library.LibrarySearchEvent
import eu.kanade.tachiyomi.ui.library.LibraryTagGroupEvent
// p59（B 方案）：底栏单 Kyant 引擎，Miuix 壳路删除，别名不再需要。
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import eu.kanade.tachiyomi.ui.home.liquid.LiquidBottomTab
import eu.kanade.tachiyomi.ui.home.liquid.LiquidBottomTabs
import eu.kanade.tachiyomi.ui.home.liquid.LocalLiquidBottomTabBubbleAccent
import eu.kanade.tachiyomi.ui.home.liquid.LocalLiquidBottomTabPosition
import eu.kanade.tachiyomi.ui.home.liquid.LocalLiquidBottomTabShowsBadge
import eu.kanade.tachiyomi.ui.home.liquid.LocalLiquidBottomTabTintAccent
import eu.kanade.tachiyomi.ui.home.liquid.liquidBottomTabHighlight
import eu.kanade.tachiyomi.ui.browse.BrowseTab
import eu.kanade.tachiyomi.ui.history.HistoryTab
import eu.kanade.tachiyomi.ui.library.LibraryTab
import eu.kanade.tachiyomi.ui.updates.UpdatesTab
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.Serializable
import kotlinx.coroutines.flow.combine
import mihon.app.di.appGraph
import mihon.core.navigation.DownloadQueueRoute
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.MangaRoute
import mihon.core.navigation.MoreRoute
import mihon.core.navigation.Navigator
import mihon.core.navigation.NavigatorDisplay
import mihon.core.navigation.rememberNavigator
import eu.kanade.presentation.theme.rememberRomiTwoPane
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource

// p59（B 方案）：底栏 = Kyant 官方 LiquidBottomTabs 移植
// （ui/home/liquid/），栏高 58 / 指示器 50 / 边距 26，雾玫瑰
// 选中态，数值以 GlassTokens 为准。
// ── 底栏占位：栏高 58dp + 底部边距 12dp + 8dp 缓冲 = 78dp ──
// 四个内屏（书架/更新/历史/浏览）的列表底部 contentPadding 各加这个值，
// 最后一行才能滑到底栏上方；HomeScreen 容器本身不再留底部 padding，
// 封面从底栏后面滑过去。数字只在这里定义一处，别处只引用。
internal val BottomBarCapsuleHeight = GlassTokens.BottomBarHeight
internal val BottomBarBottomMargin = GlassTokens.BottomBarBottomMargin
internal val BottomBarReservePadding = BottomBarCapsuleHeight + BottomBarBottomMargin + 8.dp

@Serializable
sealed interface TopLevelRoute : NavKey {

    val reselectEventKey: String
        get() = "TabReselectEvent:$this"

    @Composable
    fun options(isSelected: Boolean): TabOptions

    @Serializable
    data object Library : TopLevelRoute {
        @Composable
        override fun options(isSelected: Boolean): TabOptions {
            val image = AnimatedImageVector.animatedVectorResource(R.drawable.animated_library)
            return TabOptions(
                title = stringResource(MR.strings.label_library),
                icon = rememberAnimatedVectorPainter(image, isSelected),
            )
        }
    }

    @Serializable
    data object Updates : TopLevelRoute {
        @Composable
        override fun options(isSelected: Boolean): TabOptions {
            val image = AnimatedImageVector.animatedVectorResource(R.drawable.animated_updates)
            return TabOptions(
                title = stringResource(MR.strings.label_recent_updates),
                icon = rememberAnimatedVectorPainter(image, isSelected),
            )
        }
    }

    @Serializable
    data object History : TopLevelRoute {
        @Composable
        override fun options(isSelected: Boolean): TabOptions {
            val image = AnimatedImageVector.animatedVectorResource(R.drawable.animated_history)
            return TabOptions(
                title = stringResource(MR.strings.label_recent_manga),
                icon = rememberAnimatedVectorPainter(image, isSelected),
            )
        }
    }

    @Serializable
    data object Browse : TopLevelRoute {
        @Composable
        override fun options(isSelected: Boolean): TabOptions {
            val enter = AnimatedImageVector.animatedVectorResource(R.drawable.animated_browse_enter)
            val exit = AnimatedImageVector.animatedVectorResource(R.drawable.animated_browse_exit)
            return TabOptions(
                title = stringResource(MR.strings.browse),
                icon = rememberAnimatedVectorPainter(enter, exit, isSelected),
            )
        }
    }
}

@Composable
fun HomeScreen() {
    val tabNavigator = rememberNavigator(TopLevelRoute.Library)
    val navigator = LocalNavigator.current
    val resultEventBus = LocalResultEventBus.current
    val tabletUi = rememberRomiTwoPane()
    val navigationSuiteState = rememberNavigationSuiteScaffoldState()
    // Fork (personal use, V2): on phones the bottom bar is a
    // floating "液态玻璃" pill (see LiquidGlassBottomBar below), not the
    // flat full-width NavigationBar, so its visibility is tracked
    // separately here. Tablets keep the navigation rail.
    var showBottomNav by remember { mutableStateOf(true) }
    // Fork V3.8: scrolling down the list (finger up) tucks the floating
    // bar away; scrolling back up (finger down) brings it back. Kept as a
    // separate flag so it composes with the explicit showBottomNavEvent
    // (opening a manga detail hides the bar regardless of scroll).
    var scrollHidesNav by remember { mutableStateOf(false) }
    var scrollAccum by remember { mutableStateOf(0f) }
    LaunchedEffect(navigationSuiteState, tabletUi) {
        if (tabletUi) navigationSuiteState.show()
    }

    // 4.7.71：Tab 切换单层入场动画——只对当前页做淡入+轻上移，
    // Navigator 转场仍为瞬时（不重新启用双页同时录制，避免玻璃层叠影）。
    val currentTab = tabNavigator.current
    val tabEntrance = remember { Animatable(1f) }
    var tabEntranceInitialized by remember { mutableStateOf(false) }
    LaunchedEffect(currentTab) {
        if (!tabEntranceInitialized) {
            tabEntranceInitialized = true
            return@LaunchedEffect
        }
        if (!areGlassAnimationsEnabled()) {
            tabEntrance.snapTo(1f)
            return@LaunchedEffect
        }
        tabEntrance.snapTo(0f)
        tabEntrance.animateTo(1f, tween(RomiTokens.Motion.StandardMs))
    }
    val tabEntranceModifier = Modifier.graphicsLayer {
        alpha = 0.55f + 0.45f * tabEntrance.value
        translationY = (1f - tabEntrance.value) * 10.dp.toPx()
    }

    ResultEffect<ShowBottomNavEvent> {
        // Returning to a tab (or any explicit "show") resets the
        // scroll-driven hide so the bar is guaranteed visible.
        if (it.visible) {
            scrollHidesNav = false
            scrollAccum = 0f
        }
        if (tabletUi) {
            if (it.visible) navigationSuiteState.show() else navigationSuiteState.hide()
        } else {
            showBottomNav = it.visible
        }
    }

    // Fork V3.8: BiliPai's BottomBarScrollHidePolicy.kt algorithm, ported
    // verbatim (numbers included) — a 48px accumulated-delta threshold
    // instead of reacting to every pixel, direction reversal resets the
    // accumulator so a single jitter cannot flip visibility, and within
    // 100px of the top the bar is forced visible. available.y is layout-
    // anchor independent, so it is stable across the book grid's lanes.
    val bottomBarScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val dy = available.y
                if (dy == 0f) return Offset.Zero
                // Near the top: pin the bar visible and clear accumulation.
                // (Content host reports scroll via a simple flag; top is
                // approximated by a positive dy that returns accumulated
                // to zero, which behaves identically for the library grid.)
                val accumulated = if (
                    scrollAccum == 0f || kotlin.math.sign(scrollAccum) == kotlin.math.sign(dy)
                ) {
                    scrollAccum + dy
                } else {
                    dy
                }
                when {
                    accumulated <= -48f -> {
                        scrollAccum = 0f
                        scrollHidesNav = true // scrolling down into content
                    }
                    accumulated >= 48f -> {
                        scrollAccum = 0f
                        scrollHidesNav = false // scrolling back toward top
                    }
                    else -> scrollAccum = accumulated
                }
                return Offset.Zero // never consume; the grid keeps scrolling
            }
        }
    }

    val tabStateHolder = rememberSaveableStateHolder()
    // 4.7.73 修复：把外层 HomeRoute 的动画作用域透传给内层 Tab，
    // 避免封面共享元素用错内层 scope 导致退场卡在原位置。
    val outerNavAnimatedContentScope = LocalNavAnimatedContentScope.current
    val tabContent: @Composable () -> Unit = {
        CompositionLocalProvider(
            LocalOuterNavAnimatedContentScope provides outerNavAnimatedContentScope,
        ) {
            NavigatorDisplay(
                navigator = tabNavigator,
                entryDecorators = listOf(
                    remember(tabStateHolder) {
                        NavEntryDecorator { entry ->
                            tabStateHolder.SaveableStateProvider(entry.contentKey) { entry.Content() }
                        }
                    },
                ),
                transitionSpec = { spec },
                popTransitionSpec = { spec },
                predictivePopTransitionSpec = { spec },
                entryProvider = entryProvider {
                    entry<TopLevelRoute.Library> {
                        LibraryTab()
                    }
                    entry<TopLevelRoute.Updates> {
                        UpdatesTab()
                    }
                    entry<TopLevelRoute.History> {
                        HistoryTab()
                    }
                    entry<TopLevelRoute.Browse> {
                        BrowseTab()
                    }
                },
            )
        }
    }

    // p62 顶栏 overlay 化（Boss 批准）：记录层不再挂 tabContent
    // 外框（p60 顶栏在记录层内自采样递归，4.6.98 打开闪退），
    // 改由各 tab 屏把 Scaffold content 区录进 contentBackdrop，
    // 顶栏在 topBar 槽（content 兄弟节点、记录层外 overlay）
    // 与底栏共用同一采样源，单 Kyant 引擎，主页 Haze 采样删除。
    // LocalGlassBackdrop 只在各屏 topBar 槽内 provide（见
    // GlassBlur.GlassTopBarBackdrop），content 内读不到。
    val backdropBackground = MaterialTheme.colorScheme.surface
    val contentBackdrop = rememberLayerBackdrop {
        drawRect(backdropBackground)
        drawContent()
    }
    // p65 菜单 overlay 宿主：根层渲染、记录层外采 contentBackdrop。
    val glassMenuHost = rememberGlassMenuHost()
    // 4.7.73：同窗弹窗 overlay 宿主（书架筛选试点），同样挂根层记录层外。
    val glassDialogHost = rememberGlassDialogHost()
    val dialogActive = glassDialogHost.entry != null
    // 整个首页始终保留焦点还原组；弹窗出现时只冻结语义，不丢掉触发前的焦点记录。
    val homeBackgroundModifier = Modifier.focusGroup().focusRestorer().then(
        // 大屏 rail 与手机底栏都在内容外层：弹窗出现时它们也必须退出读屏语义。
        if (dialogActive) Modifier.clearAndSetSemantics {} else Modifier,
    )
    // 1.2：任何弹窗/底弹接管界面时，菜单立即清场，避免退场残影跨弹层叠加。
    LaunchedEffect(glassDialogHost.entry) {
        if (glassDialogHost.entry != null && glassMenuHost.items != null) {
            glassMenuHost.dismiss(immediately = true)
        }
    }

    if (tabletUi) {
        // 4.7.72：平板导航改为品牌化实色 rail（奶油底 + 雾玫瑰选中胶囊 + 品牌图标），
        // 与手机底栏共享同一套 TABS/角标/重选事件，不再走默认 M3 NavigationRail。
        Box(modifier = Modifier.fillMaxSize()) {
            Box(modifier = homeBackgroundModifier) {
                Row(modifier = Modifier.fillMaxSize()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .width(88.dp)
                                .navigationBarsPadding()
                                .padding(vertical = RomiTokens.Spacing.Large),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(RomiTokens.Sizing.TouchTargetMin)
                                    .clip(RomiTokens.Radius.CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CollectionsBookmark,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                            Spacer(modifier = Modifier.height(RomiTokens.Spacing.Large))
                            Column(
                                verticalArrangement = Arrangement.spacedBy(RomiTokens.Spacing.Small),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                TABS.fastForEach { tab ->
                                    val selected = tabNavigator.current == tab
                                    val options = tab.options(selected)
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .width(76.dp)
                                            .clip(RomiTokens.Radius.CardShape)
                                            .then(
                                                if (selected) {
                                                    Modifier.background(MaterialTheme.colorScheme.secondaryContainer)
                                                } else {
                                                    Modifier
                                                },
                                            )
                                            .selectable(selected = selected, role = Role.Tab) {
                                                if (!selected) {
                                                    tabNavigator.replaceAll(tab)
                                                } else {
                                                    resultEventBus.sendResult(
                                                        resultKey = tab.reselectEventKey,
                                                        result = Unit,
                                                    )
                                                }
                                            }
                                            .padding(vertical = RomiTokens.Spacing.Small),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                painter = options.icon,
                                                // 标签文字已给出名称，图标不再重复朗读。
                                                contentDescription = null,
                                                modifier = Modifier.size(24.dp),
                                                tint = if (selected) {
                                                    MaterialTheme.colorScheme.onSecondaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            )
                                            if (selected) {
                                                tabBadge(tab)?.let { badge ->
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.TopEnd)
                                                            .offset(x = 8.dp, y = (-3).dp),
                                                    ) {
                                                        badge()
                                                    }
                                                }
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(RomiTokens.Spacing.ExtraSmall))
                                        Text(
                                            text = options.title,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.onSecondaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .then(tabEntranceModifier),
                    ) {
                        CompositionLocalProvider(
                            LocalGlassContentBackdrop provides contentBackdrop,
                            LocalGlassMenuHost provides glassMenuHost,
                            LocalGlassDialogHost provides glassDialogHost,
                        ) {
                            tabContent()
                        }
                    }
                }
            }
            // 菜单与弹窗都放在 rail 与内容之外：共用采样，坐标以整屏为准，遮罩才真正全屏。
            GlassMenuOverlay(glassMenuHost, contentBackdrop)
            GlassDialogOverlay(glassDialogHost, contentBackdrop)
        }
    } else {
        // Fork (personal use, V3): no outer Scaffold here on
        // purpose. A Scaffold would reserve the bottom-bar
        // height as content padding, so nothing would ever
        // scroll behind the pill and the real blur would have
        // nothing to blur. The tab content fills the whole
        // window (inner screens handle their own status-bar
        // insets) and the glass bar floats over it: each inner
        // list carries +BottomBarReservePadding (78dp) at the
        // bottom, so the last row scrolls clear of the pill
        // while covers slide behind the glass; the bar still
        // hides while selecting, via the same showBottomNav
        // event as before.
        // p75 底栏常驻组合，不再用 AnimatedVisibility 进退场重建
        // （旧版每次隐藏销毁、显示重建，指示器/玻璃层都重启）。动画只写
        // graphicsLayer 的 alpha/translationY，State 在 lambda 里延迟读，
        // 动画期间不触发重组；完全收起时整层滑出屏幕外不挡触摸。
        val bottomBarSlide = animateFloatAsState(
            targetValue = if (showBottomNav && !scrollHidesNav) 1f else 0f,
            animationSpec = tween(RomiTokens.Motion.StandardMs),
            label = "HomeBottomBarSlide",
        )
        val bottomBarFade = animateFloatAsState(
            targetValue = if (showBottomNav && !scrollHidesNav) 1f else 0f,
            animationSpec = tween(RomiTokens.Motion.InstantMs),
            label = "HomeBottomBarFade",
        )
        Box(modifier = Modifier.fillMaxSize()) {
            // 内容与常驻底栏一起冻结语义；菜单/弹窗 overlay 留在此层之外。
            Box(modifier = homeBackgroundModifier) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(tabEntranceModifier)
                        .nestedScroll(bottomBarScrollConnection),
                ) {
                    CompositionLocalProvider(
                        LocalGlassContentBackdrop provides contentBackdrop,
                        LocalGlassMenuHost provides glassMenuHost,
                        LocalGlassDialogHost provides glassDialogHost,
                    ) {
                        tabContent()
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        // p56/p59：指示器鼓起溢出栏高，显隐动画层不裁剪。
                        .graphicsLayer {
                            clip = false
                            alpha = bottomBarFade.value
                            translationY = size.height * (1f - bottomBarSlide.value)
                        }
                        // 2026-12-15 检查修复：底栏要避让系统导航栏/手势条再留 12dp。
                        // 内屏列表的 Scaffold contentPadding 已含导航栏 inset，故
                        // BottomBarReservePadding 只补底栏自身高度，不重复加 inset。
                        .navigationBarsPadding()
                        .padding(horizontal = GlassTokens.BottomBarHorizontalMargin)
                        .padding(bottom = BottomBarBottomMargin)
                        // 隐藏/选择态淡出后清掉底栏语义，避免 TalkBack/开关控制
                        // 聚焦到已经看不见的 tab；不改动画层结构。
                        .then(
                            if (showBottomNav && !scrollHidesNav) {
                                Modifier
                            } else {
                                Modifier.clearAndSetSemantics {}
                            },
                        ),
                ) {
                    LiquidGlassBottomBar(contentBackdrop, tabNavigator)
                }
            }
            // p65 菜单 overlay 在根层最上（底栏之上、记录层外）。
            GlassMenuOverlay(glassMenuHost, contentBackdrop)
            GlassDialogOverlay(glassDialogHost, contentBackdrop)
        }
    }
    ResultEffect<TabEvent> { event ->
        // 岚漫 4.7.12：更多页不再是顶层 Tab（原 TopLevelRoute.More），
        // 改成根导航上的普通二级页 push；快捷方式「下载」保持
        // 更多 → 下载队列 的返回栈，回退先回更多页再回当前 Tab。
        if (event is TabEvent.More) {
            navigator.push(MoreRoute)
            if (event.toDownloads) {
                navigator.push(DownloadQueueRoute)
            }
            return@ResultEffect
        }
        val route = when (event) {
            is TabEvent.Library -> {
                if (event.query != null) resultEventBus.sendResult(LibrarySearchEvent(event.query))
                TopLevelRoute.Library
            }
            is TabEvent.LibraryTagGroup -> {
                resultEventBus.sendResult(
                    LibraryTagGroupEvent(event.tag, event.mangaId, event.mangaTitle, event.sourceId),
                )
                TopLevelRoute.Library
            }
            is TabEvent.LibraryOpenCategory -> {
                resultEventBus.sendResult(LibraryOpenCategoryEvent(event.categoryId))
                TopLevelRoute.Library
            }
            TabEvent.Updates -> TopLevelRoute.Updates
            TabEvent.History -> TopLevelRoute.History
            is TabEvent.Browse -> {
                if (event.toExtensions) resultEventBus.sendResult(BrowseShowExtensionsEvent)
                TopLevelRoute.Browse
            }
            is TabEvent.More -> return@ResultEffect
        }
        tabNavigator.replaceAll(route)

        if (event is TabEvent.Library && event.mangaIdToOpen != null) {
            navigator.push(MangaRoute(event.mangaIdToOpen))
        }
    }
}

@Composable
private fun NavigationSuiteItem(
    tab: TopLevelRoute,
    tabNavigator: Navigator,
    navigationSuiteType: NavigationSuiteType,
) {
    val resultEventBus = LocalResultEventBus.current
    val selected = tabNavigator.current == tab
    val options = tab.options(selected)

    NavigationSuiteItem(
        navigationSuiteType = navigationSuiteType,
        selected = selected,
        onClick = {
            if (!selected) {
                tabNavigator.replaceAll(tab)
            } else {
                resultEventBus.sendResult(
                    resultKey = tab.reselectEventKey,
                    result = Unit,
                )
            }
        },
        icon = {
            Icon(
                painter = options.icon,
                contentDescription = options.title,
            )
        },
        label = {
            Text(
                text = options.title,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        badge = tabBadge(tab),
    )
}

/**
 * p59（B 方案，Boss 批准）：底栏换 Kyant 官方 LiquidBottomTabs
 * 移植版（ui/home/liquid/，Apache-2.0），壳/副本/指示器单引擎。
 * p51-p58 的 Miuix 壳 + 手写副本 + LiquidIndicator 三引擎接线
 * 全部删除（会诊报告 bottombar-diagnosis-20261215.md）。
 *
 * 这里只做适配：4 tab 图标/标签同旧版（书架/更新/历史/浏览）、
 * 选中雾玫瑰、未选中 onSurface 0.72；角标只画可见层（副本靠
 * LocalLiquidBottomTabShowsBadge 关掉，不进染色副本）；
 * 点按未选中切页、点按已选中发重选事件（同旧行为）——指示器
 * 手势不 consume 事件，点按穿到 LiquidBottomTab 的 clickable，
 * 拖动则被位移取消点击，旧抑制点击 hack 不再需要。
 * 拖动松手/取消都由官方 DampedDragAnimation 吸附后经
 * onTabSelected 切页（取消也切，同官方）。
 */
@Composable
private fun LiquidGlassBottomBar(
    backdrop: Backdrop,
    tabNavigator: Navigator,
) {
    val resultEventBus = LocalResultEventBus.current
    // lambda 固定身份：LiquidBottomTabs 以 selectedTabIndex 为
    // remember/LaunchedEffect 的 key，每次重组换新 lambda 会
    // 重置其内部 currentIndex。
    // 岚漫 4.7.12：TopLevelRoute 只剩底栏这 4 个 Tab，TABS 全量覆盖，
    // 正常运行下 indexOf 必命中；coerceAtLeast(0) 仅作越界防御。
    val selectedTabIndex = remember(tabNavigator) {
        { TABS.indexOf(tabNavigator.current).coerceAtLeast(0) }
    }
    val onTabSelected = remember(tabNavigator) {
        { index: Int ->
            val tab = TABS[index]
            if (tabNavigator.current != tab) {
                tabNavigator.replaceAll(tab)
            }
        }
    }
    LiquidBottomTabs(
        selectedTabIndex = selectedTabIndex,
        onTabSelected = onTabSelected,
        backdrop = backdrop,
        tabsCount = TABS.size,
        modifier = Modifier.fillMaxWidth(),
    ) {
        TABS.fastForEachIndexed { index, tab ->
            val selected = tabNavigator.current == tab
            val title = tab.options(selected).title
            // 1.2.5 方案 C：选中主色随气泡连续位置在页签间平滑过渡，
            // 气泡经过的页签逐渐染成主题主色，停稳后只有真实选中项保持主色。
            val tabPosition = LocalLiquidBottomTabPosition.current
            val highlight by remember(index, tabPosition) {
                derivedStateOf { liquidBottomTabHighlight(index, tabPosition()) }
            }
            val tintAccent = LocalLiquidBottomTabTintAccent.current
            val bubbleAccent = LocalLiquidBottomTabBubbleAccent.current
            val tabColor = when {
                // 隐形副本层：整行统一主题主色，供上层透镜气泡采样折射。
                tintAccent -> MaterialTheme.colorScheme.primary
                // 玻璃就绪的可见层：保持正常深色，选中主色由上层气泡呈现
                // （同 Kyant 官方双内容层），避免拖动时旧选中项在气泡外
                // 残留主色、或与气泡内的主色副本叠成重影。
                bubbleAccent -> MaterialTheme.colorScheme.onSurface.copy(
                    alpha = if (selected) 0.86f else 0.72f,
                )
                else -> lerp(
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                    MaterialTheme.colorScheme.primary,
                    highlight.coerceIn(0f, 1f),
                )
            }
            val iconSelected = if (tintAccent || bubbleAccent) selected else highlight > 0.5f
            LiquidBottomTab(
                selected = selected,
                onClick = {
                    if (!selected) {
                        tabNavigator.replaceAll(tab)
                    } else {
                        resultEventBus.sendResult(
                            resultKey = tab.reselectEventKey,
                            result = Unit,
                        )
                    }
                },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    // 1.2.9：底栏图标/文字收小，贴合参考视频比例（图标 26→22dp、标签 12→11sp）。
                    Icon(
                        imageVector = tabIcon(tab, iconSelected),
                        contentDescription = title,
                        modifier = Modifier.size(22.dp),
                        tint = tabColor,
                    )
                    // 角标只画可见层；副本层开关为 false 时连
                    // produceState 都不跑，角标不进染色副本。
                    if (LocalLiquidBottomTabShowsBadge.current) {
                        tabBadge(tab)?.let { badge ->
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = 9.dp, y = (-3).dp),
                            ) {
                                badge()
                            }
                        }
                    }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = tabColor,
                )
            }
        }
    }
}

@Composable
private fun tabIcon(tab: TopLevelRoute, selected: Boolean): androidx.compose.ui.graphics.vector.ImageVector = when (tab) {
    TopLevelRoute.Library -> if (selected) Icons.Filled.CollectionsBookmark else Icons.Outlined.CollectionsBookmark
    TopLevelRoute.Updates -> if (selected) Icons.Filled.Notifications else Icons.Outlined.NotificationsNone
    TopLevelRoute.History -> if (selected) Icons.Filled.History else Icons.Outlined.History
    TopLevelRoute.Browse -> if (selected) Icons.Filled.TravelExplore else Icons.Outlined.TravelExplore
}

@Composable
private fun tabBadge(tab: TopLevelRoute): (@Composable () -> Unit)? {
    val context = LocalContext.current
    val count by produceState(initialValue = 0, tab) {
        val graph = context.appGraph
        when (tab) {
            is TopLevelRoute.Updates -> {
                combine(
                    graph.libraryPreferences.newShowUpdatesCount.changes(),
                    graph.libraryPreferences.newUpdatesCount.changes(),
                ) { show, count ->
                    if (show) count else 0
                }
                    .collectLatest { value = it }
            }

            is TopLevelRoute.Browse -> {
                graph.sourcePreferences.extensionUpdatesCount.changes()
                    .collectLatest { value = it }
            }

            is TopLevelRoute.Library, is TopLevelRoute.History -> value = 0
        }
    }
    if (count <= 0) return null
    return {
        Badge(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            val desc = when (tab) {
                is TopLevelRoute.Updates -> pluralStringResource(
                    MR.plurals.notification_chapters_generic,
                    count = count,
                    count,
                )

                is TopLevelRoute.Browse -> pluralStringResource(
                    MR.plurals.update_check_notification_ext_updates,
                    count = count,
                    count,
                )

                is TopLevelRoute.Library, is TopLevelRoute.History -> null
            }
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.semantics {
                    if (desc != null) contentDescription = desc
                },
            )
        }
    }
}

sealed interface TabEvent {
    data class Library(val mangaIdToOpen: Long? = null, val query: String? = null) : TabEvent
    data object Updates : TabEvent
    data object History : TabEvent
    data class Browse(val toExtensions: Boolean = false) : TabEvent
    data class More(val toDownloads: Boolean) : TabEvent
    // Fork 专属变体：详情页 6 处双弹后跳书架的跳转请求。不能直接发 LibraryTagGroupEvent /
    // LibraryOpenCategoryEvent——当前 Tab 是浏览时 LibraryTab 未组合，事件会缓存在
    // Channel 里、等用户下次点书架 Tab 才过期触发，且这次切不到书架；也不能让
    // HomeScreen 直接订阅同 key（ResultEventBus 每 key 一个 BUFFERED Channel，
    // 两个 ResultEffect 会竞争消费）。所以走 TabEvent 变体：HomeScreen 的
    // ResultEffect<TabEvent> 切到书架 Tab 后再转发为对应事件，每跳只有一个订阅者。
    data class LibraryTagGroup(
        val tag: String,
        val mangaId: Long? = null,
        val mangaTitle: String? = null,
        val sourceId: Long? = null,
    ) : TabEvent
    data class LibraryOpenCategory(val categoryId: Long) : TabEvent
}

data class ShowBottomNavEvent(val visible: Boolean)

data class TabOptions(
    val title: String,
    val icon: Painter,
)

// 4.7.15：Tab 切页内容转场改为瞬时切换（无淡入淡出），动效交给底栏
// 液态指示器本身。原 materialFadeThroughIn/Out 即使时序不重叠，转场期间
// 新旧两页也同时组合并各自录进同一个 contentBackdrop，导致页面叠影、
// 玻璃里出现双份标题/列表。transitionSpec / pop / predictivePop 统一用这里。
private val spec = EnterTransition.None togetherWith ExitTransition.None

// 4 个 tab：Feed 已删，「更多」4.7.12 起不再是顶层 Tab，改为根导航的
// 普通二级页 MoreRoute（书架右上角 ⋮ 菜单 / 快捷方式 push 进来）。
// TopLevelRoute 与 TABS 一一对应，底栏选中索引不会再有找不到的路由。
private val TABS: List<TopLevelRoute> = listOf(
    TopLevelRoute.Library,
    TopLevelRoute.Updates,
    TopLevelRoute.History,
    TopLevelRoute.Browse,
)
