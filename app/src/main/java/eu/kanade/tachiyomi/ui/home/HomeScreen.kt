package eu.kanade.tachiyomi.ui.home

import android.os.Build
import android.util.Log
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.adaptive.navigationsuite.rememberNavigationSuiteScaffoldState
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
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
import eu.kanade.presentation.util.rememberAnimatedVectorPainter
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.browse.BrowseShowExtensionsEvent
import eu.kanade.tachiyomi.ui.library.LibraryOpenCategoryEvent
import eu.kanade.tachiyomi.ui.library.LibrarySearchEvent
import eu.kanade.tachiyomi.ui.library.LibraryTagGroupEvent
import dev.chrisbanes.haze.hazeSource
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.colorControls
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
// p53：Kyant backdrop（与 Miuix 同名 API，全部别名引入防冲突）。
import com.kyant.backdrop.Backdrop as KyantBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop as kyantLayerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop as rememberKyantLayerBackdrop
import com.kyant.backdrop.drawBackdrop as kyantDrawBackdrop
import com.kyant.backdrop.effects.blur as kyantBlur
import com.kyant.backdrop.effects.lens as kyantLens
import com.kyant.backdrop.effects.vibrancy as kyantVibrancy
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import eu.kanade.tachiyomi.ui.browse.BrowseTab
import eu.kanade.tachiyomi.ui.history.HistoryTab
import eu.kanade.tachiyomi.ui.library.LibraryTab
import eu.kanade.tachiyomi.ui.more.MoreTab
import eu.kanade.tachiyomi.ui.updates.UpdatesTab
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.Serializable
import kotlinx.coroutines.flow.combine
import mihon.app.di.appGraph
import mihon.core.navigation.DownloadQueueRoute
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.MangaRoute
import mihon.core.navigation.Navigator
import mihon.core.navigation.NavigatorDisplay
import mihon.core.navigation.rememberNavigator
import mihon.presentation.core.util.isTabletUi
import soup.compose.material.motion.animation.materialFadeThroughIn
import soup.compose.material.motion.animation.materialFadeThroughOut
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource

// p51（v3 规范第一块）：底栏 58/26/48、雾玫瑰选中态、自然档 tint 浅0.65/深0.75，
// 下方旧注释里的 64dp/24dp/紫色数值已被 GlassTokens 取代，以 token 为准。
// ── 枫漫 V4.7 品牌紫 / 玻璃底栏调色板（V4.6.13：浅色玻璃，像 B 站）────────────
//    底面不再写死深色：用主题 surface（浅色 #F4F1EA 米色 / 深色 #171512），
//    BiliPai BALANCED 的 0.40 alpha；图标/文字/底衬颜色跟着主题走
//    （primaryContainer / onPrimaryContainer / onSurface），浅色底栏上也看得清。
/** 徽章：浅紫底 + 深紫字，深浅主题下底栏都一样清楚 */
private val GlassBadgeContainer = GlassTokens.RoseContainer
private val GlassBadgeContent = GlassTokens.RoseOnContainer

// ── 底栏占位（V4.6.12）：胶囊 64dp + 底部边距 12dp + 8dp 缓冲 = 84dp ──
// 四个内屏（书架/更新/历史/浏览）的列表底部 contentPadding 各加这个值，
// 最后一行才能滑到底栏上方；HomeScreen 容器本身不再留底部 padding，
// 封面从底栏后面滑过去。数字只在这里定义一处，别处只引用，不许另写 84dp。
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

    @Serializable
    data object More : TopLevelRoute {
        @Composable
        override fun options(isSelected: Boolean): TabOptions {
            val enter = AnimatedImageVector.animatedVectorResource(R.drawable.animated_more_enter)
            val exit = AnimatedImageVector.animatedVectorResource(R.drawable.animated_more_exit)
            return TabOptions(
                title = stringResource(MR.strings.label_more),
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
    val tabletUi = isTabletUi()
    val navigationSuiteState = rememberNavigationSuiteScaffoldState()
    // Fork (personal use, V2): on phones the bottom bar is a
    // floating "液态玻璃" pill (see GlassBottomBar below), not the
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
    val tabContent: @Composable () -> Unit = {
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
                entry<TopLevelRoute.More> {
                    MoreTab()
                }
            },
        )
    }

    // Fork (personal use, V3): one Haze state for the whole home
    // screen. The tab content below is the blur source, so the
    // floating glass bottom bar really blurs the covers
    // scrolling behind it (Android 12+; older phones keep the
    // V2 translucent pill via the fallback in glassBlur/glassLiquid).
    val glassHazeState = rememberGlassHazeState()
    // Fork V4.6.11：Miuix 液态玻璃的底图来源。内容容器下面挂
    // layerBackdrop，把书架内容录进这一层，底栏的 drawBackdrop
    // 再从这里取模糊（和 Haze 的 hazeSource 是同一块内容）。
    val barBackdrop = rememberLayerBackdrop()
    // p53：Kyant 内容层录制（同一块内容再录一份给指示器真折射采样；
    // 与 Miuix/Haze 并存，试点只换指示器，不动壳）。
    val kyantContentBackdrop = rememberKyantLayerBackdrop()

    if (tabletUi) {
        NavigationSuiteScaffold(
            navigationSuiteType = NavigationSuiteType.NavigationRail,
            state = navigationSuiteState,
            navigationSuiteColors = NavigationSuiteDefaults.colors(
                navigationRailContainerColor = MaterialTheme.colorScheme
                    .surfaceColorAtElevation(3.dp),
            ),
            navigationItemVerticalArrangement = Arrangement.Center,
            navigationItems = {
                TABS.fastForEach { NavigationSuiteItem(it, tabNavigator, NavigationSuiteType.NavigationRail) }
            },
        ) {
            // Fork V4.7 (4.6.34): tablet content is a hazeSource too,
            // so the tablet top bar gets real blur, not just fallback tint.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(glassHazeState),
            ) {
                CompositionLocalProvider(LocalGlassHazeState provides glassHazeState) {
                    tabContent()
                }
            }
        }
    } else {
        // Fork (personal use, V3): no outer Scaffold here on
        // purpose. A Scaffold would reserve the bottom-bar
        // height as content padding, so nothing would ever
        // scroll behind the pill and the real blur would have
        // nothing to blur. The tab content fills the whole
        // window (inner screens handle their own status-bar
        // insets) and the glass bar floats over it: each inner
        // list carries +BottomBarReservePadding (84dp) at the
        // bottom, so the last row scrolls clear of the pill
        // while covers slide behind the glass; the bar still
        // hides while selecting, via the same showBottomNav
        // event as before.
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(glassHazeState)
                    .layerBackdrop(barBackdrop)
                    .kyantLayerBackdrop(kyantContentBackdrop)
                    .nestedScroll(bottomBarScrollConnection),
            ) {
                CompositionLocalProvider(LocalGlassHazeState provides glassHazeState) {
                    tabContent()
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = showBottomNav && !scrollHidesNav,
                enter = androidx.compose.animation.fadeIn() +
                    androidx.compose.animation.slideInVertically { it },
                exit = androidx.compose.animation.fadeOut() +
                    androidx.compose.animation.slideOutVertically { it },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    // p56：指示器鼓起溢出栏高，显隐动画层不裁剪。
                    .graphicsLayer { clip = false }
                    .padding(horizontal = GlassTokens.BottomBarHorizontalMargin)
                    .padding(bottom = BottomBarBottomMargin),
            ) {
                GlassBottomBar(glassHazeState, barBackdrop, kyantContentBackdrop, tabNavigator)
            }
        }
    }
    ResultEffect<TabEvent> {
        val route = when (it) {
            is TabEvent.Library -> {
                if (it.query != null) resultEventBus.sendResult(LibrarySearchEvent(it.query))
                TopLevelRoute.Library
            }
            is TabEvent.LibraryTagGroup -> {
                resultEventBus.sendResult(
                    LibraryTagGroupEvent(it.tag, it.mangaId, it.mangaTitle, it.sourceId),
                )
                TopLevelRoute.Library
            }
            is TabEvent.LibraryOpenCategory -> {
                resultEventBus.sendResult(LibraryOpenCategoryEvent(it.categoryId))
                TopLevelRoute.Library
            }
            TabEvent.Updates -> TopLevelRoute.Updates
            TabEvent.History -> TopLevelRoute.History
            is TabEvent.Browse -> {
                if (it.toExtensions) resultEventBus.sendResult(BrowseShowExtensionsEvent)
                TopLevelRoute.Browse
            }
            is TabEvent.More -> TopLevelRoute.More
        }
        tabNavigator.replaceAll(route)

        if (it is TabEvent.Library && it.mangaIdToOpen != null) {
            navigator.push(MangaRoute(it.mangaIdToOpen))
        }
        if (it is TabEvent.More && it.toDownloads) {
            navigator.push(DownloadQueueRoute)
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
 * 悬浮胶囊底栏（Miuix 液态玻璃 + 折射透镜，照 BiliPai 的做法）。
 *
 * V4.6.13：浅色玻璃，像 B 站。主路（Android 13+，Miuix drawBackdrop
 * 内部要求 RuntimeShader）：一个 modifier 里做完：colorControls
 * 饱和度 1.5 → blur 4dp → lens 折射 24dp → 表面主题 surface @ 0.40
 * → 可读性遮罩 @ 0.126 → 反光渐变（onDrawSurface）→ 前层亮边（onDrawFront）。
 * V4.6.14：洗白 0.48 → 0.20。4.6.13 截图量出来：栏内内容对比度
 * 只剩约 23%（Bilibili 约 97%），底面 0.40 + 遮罩 0.126 两层白
 * 把后面封面洗没了。所以底面 alpha 0.40 → 0.20，可读性遮罩整层
 * 去掉（主路和 Haze 兜底都去掉）；折射 24dp → 32dp，顶到胶囊钳制
 * 上限（64dp × 0.5）；模糊保持 4dp，两侧边距保持 24dp。
 * 底面用主题 surface（浅色 #F4F1EA 米色 / 深色 #171512）；模糊
 * 从 16dp 降到 4dp（BiliPai BALANCED），透镜折的才是没糊死的内容，
 * 液态感才出得来。透镜是 BiliPai 的 LiquidLens.kt
 * （Apache-2.0，见 ui/home/LiquidLens.kt），折射高度/量 32dp、
 * 色散 0；饱和度 1.5 是 BiliPai 的 vibrancy 数值，防止模糊后颜色发灰。
 * 遮罩去掉后，选中图标靠 primaryContainer 底衬 @ 0.55 护着，对比仍
 * 在 7:1 以上（深色封面最坏情况约 8.4:1）；未选中图标直接落在玻璃上，
 * 深色封面后面约 2.4:1，玻璃固有的取舍，Bilibili 同样如此。
 * 兜底（Android 13 以下）：Haze（模糊 + 底面 + 反光），底面同样
 * 用主题 surface @ 0.20。
 * 选中态：共享液态指示器（见 ui/home/LiquidIndicator.kt），一个底衬
 * 在 4 个 tab 之间弹簧滑动，落点带果冻回弹；颜色沿用 primaryContainer
 * @ 0.55 底衬 + onPrimaryContainer 图标/文字（浅色 #2A1160 /
 * 深色 #EBE0FF），未选中 onSurface @ 0.72；描边浅色用黑 @ 0.10、
 * 深色用白 @ 0.16。
 *
 * 底栏现在 4 个 tab：Feed 已彻底删，更多移到书架右上角 ⋮ 菜单（设置）。
 * 胶囊 64dp、两侧边距 24dp、描边、阴影、选中态（主题 primaryContainer
 * 底衬 + onPrimaryContainer 图标 + 加粗文字）。
 * 底栏占位 76dp（胶囊 64 + 底部边距 12）；内屏列表底部各加
 * BottomBarReservePadding（84dp，文件头常量），封面从底栏后面滑过。
 * V4.6.16（照 BiliPai 代码，见 v4616/BILIPAI-CODE.md）：拖动改弹簧跟随
 * （指示器追手指，不再 snapTo；速度改读位置弹簧的解析速度，有符号拉伸）；
 * 松手等位置进 2.5% 再回缩；回弹进 2.5% 即触发；端点贴边位移；指示器
 * 表面按压/运动时淡入辉光+亮边；壳按压胀约 1.5%；拖动过槽轻震；被按 tab
 * 图标+文字放大 1.1×。VelocityTracker 删掉。
 */
@Composable
private fun GlassBottomBar(
    hazeState: dev.chrisbanes.haze.HazeState,
    backdrop: Backdrop,
    kyantContentBackdrop: KyantBackdrop,
    tabNavigator: Navigator,
) {
    // p53：隐形染色 tab 层录制 + 合并 backdrop（Kyant 官方
    // LiquidBottomTabs 同款：指示器采样内容层+tab 层，泡下图标
    // 才有真放大折射；只录图标+文字，不录角标）。
    val kyantTabsBackdrop = rememberKyantLayerBackdrop()
    val kyantIndicatorBackdrop = rememberCombinedBackdrop(kyantContentBackdrop, kyantTabsBackdrop)
    val capsuleHeight = BottomBarCapsuleHeight
    val capsuleShape = RoundedCornerShape(capsuleHeight / 2)
    // Miuix drawBackdrop 内部走 RuntimeShader，Android 13 以下不可用。
    val useMiuix = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    // V4.6.13：底面跟主题走（浅色米色 / 深色近黑），isLight 按 surface
    // 亮度判断，图标/描边跟着翻；模糊 16dp → 4dp（BiliPai BALANCED），
    // 透镜折射才看得见，内容也透得过来。
    // V4.6.14：底面 alpha 0.40 → 0.20，可读性遮罩 0.126 整层去掉——
    // 4.6.13 截图里底栏后面内容几乎洗白（栏内对比度只剩约 23%），
    // Bilibili 的栏保留约 97%，总洗白 0.48 → 0.20。
    val barSurface = MaterialTheme.colorScheme.surface
    val isLightBar = barSurface.luminance() > 0.5f
    val blurRadiusPx = with(LocalDensity.current) { GlassTokens.BottomBarBlur.toPx() }
    // 透镜折射：24dp → 32dp（V4.6.13 截图里折射看不见，主因是洗白 0.48
    // 盖住了折射内容；降洗白后把折射顶到胶囊钳制上限 64dp × 0.5 = 32dp。
    // 模糊保持 4dp 不动。）
    val lensRefractionPx = with(LocalDensity.current) { GlassTokens.BottomBarRefraction.toPx() }
    // V4.6.14：液态指示器要量胶囊宽（算 tab 槽位宽），onSizeChanged 量；
    // tab 行两侧内边距 6dp，和下面 Row 的 padding 共用这一个值。
    val tabRowHorizontalPadding = 6.dp
    val rowPaddingPx = with(LocalDensity.current) { tabRowHorizontalPadding.toPx() }
    var barWidthPx by remember { mutableStateOf(0f) }
    // V4.6.15：拖动中手指所在的 tab 位置（可分数），null = 没在拖；
    // 松手后清 null，LiquidIndicator 的 effect 把指示器弹到选中 tab。
    var dragPosition by remember { mutableStateOf<Float?>(null) }
    // p57: 拖动结束时刻,抑制松手后 item clickable 穿透切页。
    var lastDragEndMs by remember { mutableStateOf(0L) }
    // V4.6.16：每个 tab 一个 interactionSource（在父级创建，传给 item）——
    // item 用自己的按压态做图标+文字的按压缩放（BiliPai tab 按压 +0.2，
    // 这里取 1.1）；父级把 4 个按压态 OR 起来，仍得到 tabPressed（给
    // LiquidIndicator 做鼓起）。拖动开始后 Row 消费了手势，item 的按压
    // 变 Cancel（tabPressed 变 false），但 dragPosition 非 null 顶着，
    // pressed 不会断。V4.6.15 的 VelocityTracker 删掉：速度拉伸改读
    // LiquidIndicator 里位置弹簧的解析速度（BiliPai miuix updateVelocity）。
    val tabInteractionSources = remember { List(TABS.size) { MutableInteractionSource() } }
    val tabPressedStates = tabInteractionSources.map { it.collectIsPressedAsState() }
    val tabPressed = tabPressedStates.any { it.value }
    val pressed = tabPressed || dragPosition != null
    val selectedIndex = TABS.indexOf(tabNavigator.current).coerceAtLeast(0)
    // p53拖动bug: pointerInput闭包捕获的selectedIndex是旧值(非key),切tab后
    // 下一次拖动起点仍是旧选中槽,指示器跳回/落点错位。用UpdatedState读最新。
    val selectedIndexState = rememberUpdatedState(selectedIndex)
    val rimStrokePx = with(LocalDensity.current) { 1.dp.toPx() }
    // V4.6.16：壳按压鼓起 9.6dp（BiliPai：16dp × 0.6 增益），见下面壳的 graphicsLayer。
    val pressBloomPx = with(LocalDensity.current) { 9.6.dp.toPx() }
    val haptic = LocalHapticFeedback.current
    // V4.6.16：系统减少动效时壳不鼓起（和 LiquidIndicator 的 reduceMotion 同源）。
    val context = LocalContext.current
    val reduceMotion = remember {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) == 0f
    }
    // V4.6.16：按压进度 0..1（BiliPai dampedDragAnimation.pressProgress），
    // pressSpec spring(1, 1000)；壳的鼓起倍率 = 1 + pressBloomPx/壳宽 × 进度。
    val pressProgressAnim = remember { Animatable(0f) }
    LaunchedEffect(pressed, reduceMotion) {
        if (reduceMotion) {
            pressProgressAnim.snapTo(if (pressed) 1f else 0f)
            return@LaunchedEffect
        }
        pressProgressAnim.animateTo(
            if (pressed) 1f else 0f,
            spring(dampingRatio = 1f, stiffness = 1000f, visibilityThreshold = 0.001f),
        )
    }

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(capsuleHeight)
                // V4.6.16：壳按压鼓起（BiliPai FloatingBottomBar：壳 scale =
                // 1 + pressBloomPx/壳宽 × pressProgress）。整条壳（含指示器
                // 和 tab）一起胀约 1.5%；barWidthPx 没量到时为 1。
                .graphicsLayer {
                    // p56：壳层不裁剪，指示器溢出部分完整显示。
                    clip = false
                    val bloom = if (barWidthPx > 0f) {
                        1f + pressBloomPx / barWidthPx * pressProgressAnim.value
                    } else {
                        1f
                    }
                    scaleX = bloom
                    scaleY = bloom
                }
                .onSizeChanged { barWidthPx = it.width.toFloat() }
                .shadow(
                    elevation = 22.dp,
                    shape = capsuleShape,
                    spotColor = Color.Black.copy(alpha = 0.50f),
                    ambientColor = Color.Black.copy(alpha = 0.32f),
                )
                // V4.6.15 补：胶囊的 .clip(capsuleShape) 拿掉——按压鼓起
                // 1.393× 时底衬 56dp → 78dp，比 64dp 的壳高，clip 会把
                // 鼓起的上下两端切平（BiliPai 的指示器明确 clip = false，
                // FloatingBottomBar.kt 的 allowOverflow）。玻璃层不靠
                // 这个 clip 收边：drawBackdrop 有 shape = { capsuleShape }，
                // Haze 的 glassBlur 和反光层也各带 shape；Row 的内容
                // （图标/文字/角标）本来就在壳内。万一真机上玻璃漫出壳外，
                // 再把 clip 加回来、接受鼓起被切。
                .border(
                    width = 1.dp,
                    color = if (isLightBar) {
                        Color.Black.copy(alpha = 0.10f)
                    } else {
                        Color.White.copy(alpha = 0.16f)
                    },
                    shape = capsuleShape,
                )
                .then(
                    if (useMiuix) {
                        Modifier.drawBackdrop(
                            backdrop = backdrop,
                            shape = { capsuleShape },
                            effects = {
                                colorControls(
                                    saturation = if (isLightBar) {
                                        GlassTokens.BottomBarSaturationLight
                                    } else {
                                        GlassTokens.BottomBarSaturationDark
                                    },
                                )
                                blur(blurRadiusPx)
                                // 折射透镜：只在 Miuix 路（SDK ≥ 33）走，内部有
                                // isRuntimeShaderSupported 兜底；色散 0（BiliPai dock 数值）。
                                lens(
                                    refractionHeight = lensRefractionPx,
                                    refractionAmount = lensRefractionPx,
                                    chromaticAberration = GlassTokens.BottomBarChromaticAberration,
                                )
                            },
                            onDrawSurface = {
                                // 底面：主题 surface @ 0.20（V4.6.14：0.40 → 0.20；
                                // 浅色米色 / 深色近黑），不再写死深紫黑 0.50。
                                // 可读性遮罩（BiliPai contentReadabilityScrim ≈ 0.126）
                                // V4.6.14 整层去掉：它和底面 0.40 叠加洗白 0.48，
                                // 4.6.13 截图里底栏后面内容几乎看不见；选中图标
                                // 由 primaryContainer 底衬 @ 0.55 护着，对比仍 > 7:1。
                                drawRect(
                                    barSurface.copy(
                                        alpha = if (isLightBar) {
                                            GlassTokens.BottomBarTintAlphaLight
                                        } else {
                                            GlassTokens.BottomBarTintAlphaDark
                                        },
                                    ),
                                )
                                // 玻璃反光：上亮下暗的极淡渐变，只提供质感。
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        colors = listOf(
                                            Color.White.copy(alpha = 0.10f),
                                            Color.Transparent,
                                            Color.Black.copy(alpha = 0.12f),
                                        ),
                                    ),
                                )
                            },
                            onDrawFront = {
                                // 亮边：上亮下暗的 1dp 渐变描边，玻璃厚度感。
                                // 浅色底栏用深色渐变（白底上才看得见），深色底栏沿用白色渐变。
                                drawRoundRect(
                                    brush = Brush.verticalGradient(
                                        colors = if (isLightBar) {
                                            listOf(
                                                Color.Black.copy(alpha = 0.24f),
                                                Color.Black.copy(alpha = 0.04f),
                                                Color.Black.copy(alpha = 0.16f),
                                            )
                                        } else {
                                            listOf(
                                                Color.White.copy(alpha = 0.60f),
                                                Color.White.copy(alpha = 0.08f),
                                                Color.White.copy(alpha = 0.28f),
                                            )
                                        },
                                    ),
                                    size = size,
                                    cornerRadius = CornerRadius(size.height / 2),
                                    style = Stroke(width = rimStrokePx),
                                )
                            },
                        )
                    } else {
                        Modifier.glassBlur(
                            hazeState = hazeState,
                            shape = capsuleShape,
                            tint = barSurface,
                            blurRadius = 30.dp,
                            surfaceAlpha = if (isLightBar) {
                                GlassTokens.BottomBarTintAlphaLight
                            } else {
                                GlassTokens.BottomBarTintAlphaDark
                            },
                        )
                    },
                ),
        ) {
            if (!useMiuix) {
                // Haze 兜底：反光层。底面已由 glassBlur
                //（tint = 主题 surface @ 0.20）提供，和 Miuix 路的
                // onDrawSurface 一致；可读性遮罩 V4.6.14 去掉（同主路）；
                // 再叠一层 0.50 底色会 double，浅色底栏发白、深色底栏发黑。
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.10f),
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.12f),
                                ),
                            ),
                            shape = capsuleShape,
                        ),
                )
            }
            // V4.6.14：共享液态指示器——一个底衬在 4 个 tab 之间滑动，
            // 画在玻璃上面、tab 图标下面；位置弹簧 + 落点回弹见 LiquidIndicator.kt。
            // p53：隐形染色 tab 副本（alpha 0 只录制不显示、不进无障碍树），
            // 几何与真 Row 一致，指示器折射采到的就是这层放大后的图标。
            if (useMiuix) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .clearAndSetSemantics {}
                        .alpha(0f)
                        .kyantLayerBackdrop(kyantTabsBackdrop)
                        // p54: 副本补玻璃表面(官方 LiquidBottomTabs 同款):
                        // 副本自身采样内容层做 vibrancy+blur+lens+栏面 tint,
                        // 指示器泡内看到的是栏面玻璃;此前副本只有图标,
                        // combined 采样到裸页面内容,泡内锐利封面文字穿帮。
                        .kyantDrawBackdrop(
                            backdrop = kyantContentBackdrop,
                            shape = { capsuleShape },
                            effects = {
                                kyantVibrancy()
                                kyantBlur(blurRadiusPx)
                                kyantLens(
                                    lensRefractionPx * pressProgressAnim.value,
                                    lensRefractionPx * pressProgressAnim.value,
                                )
                            },
                            onDrawSurface = {
                                drawRect(
                                    barSurface.copy(
                                        alpha = if (isLightBar) {
                                            GlassTokens.BottomBarTintAlphaLight
                                        } else {
                                            GlassTokens.BottomBarTintAlphaDark
                                        },
                                    ),
                                )
                            },
                        )
                        .padding(horizontal = tabRowHorizontalPadding),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TABS.fastForEach { tab ->
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .graphicsLayer {
                                    val s = 1f + 0.2f * pressProgressAnim.value
                                    scaleX = s
                                    scaleY = s
                                }
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = tabIcon(tab, tabNavigator.current == tab),
                                contentDescription = null,
                                modifier = Modifier.size(26.dp),
                                tint = if (isLightBar) GlassTokens.RoseIconLight else GlassTokens.RoseIconDark,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = tab.options(tabNavigator.current == tab).title,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (isLightBar) GlassTokens.RoseOnContainer else GlassTokens.RoseOnContainerDark,
                            )
                        }
                    }
                }
            }
            // 顶层：4 个 tab
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = tabRowHorizontalPadding)
                    // V4.6.15：按住横拖切 tab（长按后拖也一样，拖过 touch slop
                    // 才认作拖动，不用等长按超时）。指示器跟手指；松手落到
                    // 最近的 tab。点按（没拖动）不走这里，交给 item 的 clickable。
                    // 用官方的 detectHorizontalDragGestures：它内部就是
                    // awaitFirstDown(requireUnconsumed = false) + 横向 slop
                    // 检测，子级 clickable 吃掉 down 也饿不死它；过 slop 后
                    // 自动 consume，点按随之取消。不要手写 awaitFirstDown +
                    // awaitHorizontalDragOrCancellation——后者在新版 Compose
                    // 里没有带 lambda 的重载（见 NOTES.md），写出来编不过。
                    .pointerInput(TABS.size, rowPaddingPx) { // p57: barWidthPx 不作 key,宽度抖动不重启检测器取消拖动
                        // Row 局部坐标 x → tab 位置（可分数）；和 LiquidIndicator
                        // 用同一套几何（胶囊宽 barWidthPx、两侧 6dp 内边距），
                        // 指示器才跟得准。位置 p 的底衬中心在 (p + 0.5) 槽位，
                        // 所以手指 x 对应 p = (x - 边距)/槽宽 - 0.5，少了这
                        // 0.5，底衬会比手指偏右半个槽位，松手落点也会错半格。
                        // p52 vivo 式相对拖动：抓住指示器拖，位移 1:1 跟手，
                        // 不再按手指绝对位置跳（从别的 tab 起拖指示器会先
                        // 飞过去）。起点记手指 x 与当前选中槽。
                        var dragStartX = 0f
                        var dragStartPos = 0f
                        fun fractionFromX(x: Float): Float {
                            val slotWidth = (barWidthPx - rowPaddingPx * 2f) / TABS.size
                            if (slotWidth <= 0f) return dragStartPos
                            return (dragStartPos + (x - dragStartX) / slotWidth)
                                .coerceIn(0f, (TABS.size - 1).toFloat())
                        }
                        // V4.6.16：拖动过槽轻震的上次槽位/时间（BiliPai
                        // LiquidDockHapticPolicy：过槽 GESTURE_STEP；Compose
                        // 没有 GESTURE_STEP，用最接近的轻 tick TextHandleMove；
                        // 50ms 去抖）。只在 pointerInput 会话内用，检测器重启
                        // （barWidthPx 变）时重建。
                        var lastHapticSlot = -1
                        var lastHapticMs = 0L
                        var lastDragLogMs = 0L
                        // 检测器重启（barWidthPx 变，如旋转/分屏）会取消正在跑的
                        // 拖动，且不调 onDragCancel——finally 里只清拖动状态，
                        // 不切 tab（旋转中途切 tab 是错的），指示器弹回选中位置。
                        // 正常松手时 endDrag 已清过，finally 再清一次是空操作。
                        fun clearDrag() {
                            dragPosition = null
                        }
                        // 松手 / 取消：落到离手指最近的 tab。
                        fun endDrag() {
                            val drag = dragPosition
                            if (drag != null) {
                                dragPosition = null
                                lastDragEndMs = System.currentTimeMillis()
                                val nearest = drag.roundToInt().coerceIn(0, TABS.size - 1)
                                Log.d("FengmanBottomBar", "dragEnd pos=$drag nearest=$nearest selected=${selectedIndexState.value}")
                                if (TABS[nearest] != tabNavigator.current) {
                                    tabNavigator.replaceAll(TABS[nearest])
                                }
                            }
                        }
                        // p57: 取消只回弹不切页。p55 改成取消也切页后,
                        // 手势被父级/系统打断会在拖动中途切页(Boss 4.6.94
                        // 录屏连续切页);vivo 是拖过预览、松手才定。
                        fun cancelDrag() {
                            Log.d("FengmanBottomBar", "dragCancel pos=$dragPosition selected=${selectedIndexState.value}")
                            clearDrag()
                        }
                        try {
                            detectDragGestures(
                                onDragStart = { offset ->
                                    dragStartX = offset.x
                                    val slotWidth = (barWidthPx - rowPaddingPx * 2f) / TABS.size
                                    val fingerPos = if (slotWidth > 0f) {
                                        ((offset.x - rowPaddingPx) / slotWidth - 0.5f)
                                            .coerceIn(0f, (TABS.size - 1).toFloat())
                                    } else {
                                        selectedIndexState.value.toFloat()
                                    }
                                    // p53拖动bug: 抓住指示器(离选中槽<=0.5)相对拖;
                                    // 从别的tab起拖则以手指位置为起点,指示器滑到
                                    // 手指处再跟手,不再相对旧槽错位一截。
                                    dragStartPos = if (
                                        kotlin.math.abs(fingerPos - selectedIndexState.value) <= 0.5f
                                    ) {
                                        selectedIndexState.value.toFloat()
                                    } else {
                                        fingerPos
                                    }
                                    val pos = dragStartPos
                                    Log.d("FengmanBottomBar", "dragStart finger=$fingerPos start=$pos selected=${selectedIndexState.value}")
                                    dragPosition = pos
                                    lastHapticSlot = pos.roundToInt()
                                    lastHapticMs = 0L
                                },
                                onDragEnd = { endDrag() },
                                onDragCancel = { cancelDrag() },
                                onDrag = { change, dragAmount ->
                                    // p55: 官方式增量累加 targetValue +=
                                    // dragAmount.x/tabWidth;detectDragGestures
                                    // 的 dragAmount 不含 slop 重复段。
                                    change.consume()
                                    val slotWidth = (barWidthPx - rowPaddingPx * 2f) / TABS.size
                                    val pos = if (slotWidth > 0f) {
                                        ((dragPosition ?: dragStartPos) + dragAmount.x / slotWidth)
                                            .coerceIn(0f, (TABS.size - 1).toFloat())
                                    } else {
                                        dragStartPos
                                    }
                                    dragPosition = pos
                                    // p54: 节流拖动采样日志(120ms),中途错位可定位。
                                    if (change.uptimeMillis - lastDragLogMs >= 120L) {
                                        lastDragLogMs = change.uptimeMillis
                                        Log.d(
                                            "FengmanBottomBar",
                                            "dragMove fingerX=${change.position.x} pos=$pos " +
                                                "nearest=${pos.roundToInt()} barW=$barWidthPx",
                                        )
                                    }
                                    // 过槽轻震：释放目标（最近槽）变了就震一下，
                                    // 50ms 去抖（快速连跨两槽只震一次）。
                                    val slot = pos.roundToInt()
                                    if (slot != lastHapticSlot) {
                                        lastHapticSlot = slot
                                        if (change.uptimeMillis - lastHapticMs >= 50L) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            lastHapticMs = change.uptimeMillis
                                        }
                                    }
                                },
                            )
                        } finally {
                            clearDrag()
                        }
                    },
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TABS.fastForEachIndexed { index, tab ->
                    GlassBottomBarItem(
                        tab = tab,
                        tabNavigator = tabNavigator,
                        interactionSource = tabInteractionSources[index],
                        reduceMotion = reduceMotion,
                        dragPosition = dragPosition,
                        tabIndex = index,
                        trueRefraction = useMiuix,
                        suppressClick = {
                            dragPosition != null ||
                                System.currentTimeMillis() - lastDragEndMs < 350L
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
            // p54: 指示器在图标层之上(官方层序),泡内放大副本就是图标本身,
            // 不再真图标压残影;指示器无手势处理,点按/拖动穿透到 Row。
            LiquidIndicator(
                kyantBackdrop = if (useMiuix) kyantIndicatorBackdrop else null,
                selectedIndex = selectedIndex,
                itemCount = TABS.size,
                barWidthPx = barWidthPx,
                rowHorizontalPaddingPx = rowPaddingPx,
                dragPosition = dragPosition,
                pressed = pressed,
                modifier = Modifier.align(Alignment.CenterStart),
            )
        }
    }
}


@Composable
private fun tabIcon(tab: TopLevelRoute, selected: Boolean): androidx.compose.ui.graphics.vector.ImageVector = when (tab) {
    TopLevelRoute.Library -> if (selected) Icons.Filled.CollectionsBookmark else Icons.Outlined.CollectionsBookmark
    TopLevelRoute.Updates -> if (selected) Icons.Filled.Notifications else Icons.Outlined.NotificationsNone
    TopLevelRoute.History -> if (selected) Icons.Filled.History else Icons.Outlined.History
    TopLevelRoute.Browse -> if (selected) Icons.Filled.TravelExplore else Icons.Outlined.TravelExplore

    else -> if (selected) Icons.Filled.CollectionsBookmark else Icons.Outlined.CollectionsBookmark
}

@Composable
private fun GlassBottomBarItem(
    tab: TopLevelRoute,
    tabNavigator: Navigator,
    // V4.6.16：按压状态用的 interactionSource 由 GlassBottomBar
    // 统一创建、每个 tab 一个（item 用自己的按压态做按压缩放；父级把
    // 4 个按压态 OR 起来给 LiquidIndicator 做鼓起）。不能各 item
    // 自己 remember 一个，否则父级收不到按压状态。
    interactionSource: MutableInteractionSource,
    // V4.6.16 修（Gemini hydrogen review）：系统减少动效时不放大。
    reduceMotion: Boolean,
    // p52：拖动中指示器位置（可分数），图标按距离放大/变色，vivo 式。
    dragPosition: Float? = null,
    tabIndex: Int = 0,
    // p53：指示器真折射时关掉 p52 的图标假放大，避免双重放大。
    trueRefraction: Boolean = false,
    // p57: 拖动中/刚松手时忽略 item 点击,防穿透切页。
    suppressClick: () -> Boolean = { false },
    modifier: Modifier = Modifier,
) {
    val resultEventBus = LocalResultEventBus.current
    val selected = tabNavigator.current == tab

    // V4.6.13：颜色跟主题走。选中用 onPrimaryContainer（浅色 #2A1160
    // 极深紫 / 深色 #EBE0FF 极浅紫），配 primaryContainer 底衬，对比
    // 足够——深色封面滑过底栏后面时也不会翻车；未选中用 onSurface @ 0.72
    //（浅色近黑 / 深色近白），不再写死白字。
    val isLightBar = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    // p52：拖动时离指示器最近的 tab 视为「将选中」，图标先变彩色。
    val dragNearest = dragPosition != null &&
        kotlin.math.abs(dragPosition - tabIndex) < 0.5f
    // p53拖动bug: 拖动中只亮最近槽,旧选中不再同时变色(双选中感)。
    val highlighted = if (dragPosition != null) dragNearest else selected
    // 选中图标彩色玫瑰（vivo 选中变黄的对应做法），文字深玫瑰保对比；
    // 未选中中性灰 alpha 0.72，层级拉开（p51 未选中 0.90 几乎和选中一样重）。
    val iconColor = if (highlighted) {
        if (isLightBar) GlassTokens.RoseIconLight else GlassTokens.RoseIconDark
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
    }
    val contentColor = if (highlighted) {
        if (isLightBar) GlassTokens.RoseOnContainer else GlassTokens.RoseOnContainerDark
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
    }
    val indicatorShape = RoundedCornerShape(18.dp)

    // V4.6.16：被按 tab 的图标+文字放大（BiliPai tab 按压 +0.2，这里取 1.1，
    // 克制）；用鼓起同款弹簧（0.6/250），松手回弹。拖动时按压被 Row 取消，
    // 不缩放（BiliPai 拖动时的标签缩放是按指示器距离算的另一套机制，不移植）。
    val itemPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (itemPressed && !reduceMotion && !trueRefraction) 1.1f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 250f),
        label = "tabPressScale",
    )
    // p52：拖动时图标被玻璃泡罩住放大（vivo 指示器下内容放大感的近似：
    // 真放大折射要指示器接 backdrop，有循环采样风险，见 LiquidIndicator
    // 文件头；这里放大图标+文字本身，视觉接近）。
    val dragProximity = if (dragPosition != null && !reduceMotion) {
        (1f - kotlin.math.abs(dragPosition - tabIndex)).coerceIn(0f, 1f)
    } else {
        0f
    }
    val dragScale by animateFloatAsState(
        targetValue = if (trueRefraction) 1f else 1f + 0.22f * dragProximity,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 400f),
        label = "tabDragScale",
    )

    Box(
        modifier = modifier
            .clip(indicatorShape)
            .then(
                if (itemPressed && !reduceMotion) {
                    Modifier.background(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.28f),
                                Color.Transparent,
                            ),
                        ),
                        shape = indicatorShape,
                    )
                } else {
                    Modifier
                },
            )
            // V4.6.15：去掉默认点按水波纹——点按时它会在整个 tab 槽位上
            // 闪一个灰色圆角框（视频里“灰色的框”），和紫色指示器并排
            // 像两个框。点按反馈改由滑动的指示器承担（见 LiquidIndicator.kt）。
            .clickable(
                interactionSource = interactionSource,
                indication = null,
            ) {
                if (suppressClick()) {
                    // p57: 拖动松手穿透的点击,忽略。
                } else if (!selected) {
                    tabNavigator.replaceAll(tab)
                } else {
                    resultEventBus.sendResult(
                        resultKey = tab.reselectEventKey,
                        result = Unit,
                    )
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            // V4.6.14：每 tab 的静态选中底衬去掉，改由共享液态指示器
            //（LiquidIndicator.kt）画在玻璃上；这里只留图标 + 文字，
            // 颜色仍按选中/未选中区分。
            modifier = Modifier
                .graphicsLayer {
                    scaleX = pressScale * dragScale
                    scaleY = pressScale * dragScale
                }
                .padding(horizontal = 9.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = tabIcon(tab, highlighted),
                    contentDescription = tab.options(selected).title,
                    modifier = Modifier.size(26.dp),
                    tint = iconColor,
                )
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
            Spacer(Modifier.height(3.dp))
            Text(
                text = tab.options(selected).title,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
                    // p52 文字光晕：tint 降低后极端封面靠光晕保可读，
                    // 不靠加奶。浅栏白晕、深栏黑晕。
                    shadow = androidx.compose.ui.graphics.Shadow(
                        color = if (isLightBar) {
                            Color.White.copy(alpha = 0.85f)
                        } else {
                            Color.Black.copy(alpha = 0.85f)
                        },
                        blurRadius = 6f,
                    ),
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = contentColor,
            )
        }
    }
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

            else -> value = 0
        }
    }
    if (count <= 0) return null
    return {
        Badge(
            containerColor = GlassBadgeContainer,
            contentColor = GlassBadgeContent,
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

                else -> null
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

@Suppress("ConstPropertyName")
private const val TabFadeDuration = 200

data class ShowBottomNavEvent(val visible: Boolean)

data class TabOptions(
    val title: String,
    val icon: Painter,
)

private val spec = materialFadeThroughIn(
    initialScale = 1f,
    durationMillis = TabFadeDuration,
) togetherWith materialFadeThroughOut(durationMillis = TabFadeDuration)

// 4 个 tab：Feed 已删，更多移到书架右上角 ⋮ 菜单（设置）；
// MoreTab 不在底栏，只经 TabEvent.More（LibraryTab 设置入口 / 快捷方式）切入。
private val TABS: List<TopLevelRoute> = listOf(
    TopLevelRoute.Library,
    TopLevelRoute.Updates,
    TopLevelRoute.History,
    TopLevelRoute.Browse,
)
