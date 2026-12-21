package eu.kanade.presentation.components

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults.rememberTooltipPositionProvider
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import eu.kanade.presentation.theme.GlassTokens
import eu.kanade.presentation.theme.RomiTokens
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import dev.chrisbanes.haze.HazeState
import eu.kanade.tachiyomi.ui.home.GlassMenuItem
import eu.kanade.tachiyomi.ui.home.LocalGlassBackdrop
import eu.kanade.tachiyomi.ui.home.LocalGlassMenuHost
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import eu.kanade.tachiyomi.ui.home.LocalGlassHazeState
import eu.kanade.tachiyomi.ui.home.glassActionCapsule
import eu.kanade.tachiyomi.ui.home.glassTopBar
import kotlinx.coroutines.flow.drop
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.ArrowBack
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.MoreVert
import mihon.icons.materialsymbols.rounded.Search
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.clearFocusOnSoftKeyboardHide
import tachiyomi.presentation.core.util.runOnEnterKeyPressed
import tachiyomi.presentation.core.util.secondaryItemAlpha
import tachiyomi.presentation.core.util.showSoftKeyboard

/**
 * p72c：胶囊按钮按下气泡的采样源（contentBackdrop + 胶囊玻璃层），
 * 与底栏指示器的 combinedBackdrop 同构。由 AppBar 在胶囊处 provide；
 * 无胶囊/非玻璃屏为 null，按钮回落普通 IconButton。
 */
private val LocalCapsuleBubbleBackdrop = compositionLocalOf<Backdrop?> { null }

@Composable
fun AppBar(
    title: String?,

    modifier: Modifier = Modifier,
    backgroundColor: Color? = null,
    // Text
    subtitle: String? = null,
    // Up button
    navigateUp: (() -> Unit)? = null,
    navigationIcon: ImageVector? = null,
    // Menu
    actions: @Composable RowScope.() -> Unit = {},
    // Action mode
    actionModeCounter: Int = 0,
    onCancelActionMode: () -> Unit = {},
    actionModeActions: @Composable RowScope.() -> Unit = {},

    scrollBehavior: TopAppBarScrollBehavior? = null,
    // Fork V3.9: optional glass top bar. When provided, the bar blurs content
    // scrolling underneath it (same Haze recipe as the floating dock). null keeps
    // the original opaque bar, so all existing callers are unaffected.
    hazeState: HazeState? = null,
) {
    val isActionMode by remember(actionModeCounter) {
        derivedStateOf { actionModeCounter > 0 }
    }

    AppBar(
        modifier = modifier,
        backgroundColor = backgroundColor,
        hazeState = hazeState,
        titleContent = {
            if (isActionMode) {
                AppBarTitle(actionModeCounter.toString())
            } else {
                AppBarTitle(title, subtitle = subtitle)
            }
        },
        navigateUp = navigateUp,
        navigationIcon = navigationIcon,
        actions = {
            if (isActionMode) {
                actionModeActions()
            } else {
                actions()
            }
        },
        isActionMode = isActionMode,
        onCancelActionMode = onCancelActionMode,
        scrollBehavior = scrollBehavior,
    )
}

@Composable
fun AppBar(
    // Title
    titleContent: @Composable () -> Unit,

    modifier: Modifier = Modifier,
    backgroundColor: Color? = null,
    // Up button
    navigateUp: (() -> Unit)? = null,
    navigationIcon: ImageVector? = null,
    // Menu
    actions: @Composable RowScope.() -> Unit = {},
    // Action mode
    isActionMode: Boolean = false,
    onCancelActionMode: () -> Unit = {},

    scrollBehavior: TopAppBarScrollBehavior? = null,
    hazeState: HazeState? = null,
    // p71：搜索展开时右侧不套胶囊（给输入框留宽），
    // SearchToolbar 传 searchQuery == null。
    glassCapsuleActions: Boolean = true,
    // 4.7.73：详情页顶栏在 hero 未滚动时需保持透明，由调用方按背景 alpha 门控玻璃。
    glassEnabled: Boolean = true,
) {
    // Fork V4.7: glass top bar. The state may come from the explicit hazeState
    // parameter (secondary pages) or LocalGlassHazeState (legacy provider; p75
    // 起 HomeScreen 不再 provide). With a state the bar blurs content scrolling
    // underneath it using the full glassTopBar recipe (GlassTokens.TopBarBlur 20dp +
    // surface tint 浅 0.55 / 深 0.70 + readability scrim, fallbackColorEffect covers the V4.1
    // "content showing through" concern); without one it keeps the V4.1 opaque
    // surfaceContainerLow bar. The overflow menu stays opaque (V4.6.20 decision).
    // p62 顶栏 overlay 化：LocalGlassBackdrop 只由各 tab 屏在
    // Scaffold topBar 槽内 provide（记录层外），读到即走 Kyant
    // 玻璃（渐进模糊+雾玫瑰线，与底栏同一采样源、单引擎）。
    // content 子树内永远读到 null——p60 在记录层内自采样递归
    // 闪退（4.6.98）结构上不可能再发生。无 Kyant 时回落 Haze
    // 旧路（详情/图源等未迁屏自传 hazeState），再无则实色。
    val glassBackdrop = LocalGlassBackdrop.current
    val effectiveHazeState = hazeState ?: LocalGlassHazeState.current
    val surfaceColor = backgroundColor ?: MaterialTheme.colorScheme.surfaceContainerLow
    val hasGlass = glassBackdrop != null || effectiveHazeState != null
    val effectiveGlassEnabled = glassEnabled || isActionMode
    val isLightTheme = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    Column(
        modifier = modifier.then(
            when {
                // p75 顶栏单引擎：显式 hazeState（二级页自建）保持旧 Haze 路；
                // 主页只 provide Kyant contentBackdrop，走 Kyant。若有遗留
                // LocalGlassHazeState 残留也不抢 Kyant 分支，避免双引擎采样。
                hazeState != null && effectiveGlassEnabled -> Modifier.glassTopBar(
                    hazeState,
                    tint = surfaceColor,
                )
                glassBackdrop != null && effectiveGlassEnabled -> Modifier.glassTopBar(
                    glassBackdrop,
                    tint = surfaceColor,
                    isLightTheme = isLightTheme,
                )
                effectiveHazeState != null && effectiveGlassEnabled ->
                    Modifier.glassTopBar(effectiveHazeState, tint = surfaceColor)
                else -> Modifier.background(surfaceColor)
            },
        ),
    ) {
        TopAppBar(
            navigationIcon = {
                if (isActionMode) {
                    IconButton(onClick = onCancelActionMode) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Close,
                            contentDescription = stringResource(MR.strings.action_cancel),
                        )
                    }
                } else {
                    navigateUp?.let {
                        IconButton(onClick = it) {
                            UpIcon(navigationIcon = navigationIcon)
                        }
                    }
                }
            },
            title = titleContent,
            actions = {
                // p71 vivo 相册式：主页玻璃顶栏右侧图标收进
                // 一个玻璃胶囊（搜索/筛选/更多同组）。胶囊在
                // topBar 槽记录层外采同一 backdrop；无玻璃的
                // 屏（详情/图源未迁）保持原样不套胶囊。高 48
                // 与触摸区同高，尺寸适合岚漫不照搬相册。
                if (glassBackdrop != null && glassCapsuleActions && effectiveGlassEnabled) {
                    // p72c：胶囊玻璃单独一层并录进 capsuleBackdrop；
                    // 胶囊内按钮气泡采 content + 胶囊玻璃，与底栏
                    // 指示器的 combinedBackdrop 同构（单 Kyant 引擎，
                    // 气泡层在记录层外，不在层内采自己）。
                    val capsuleBackdrop = rememberLayerBackdrop()
                    val bubbleBackdrop = rememberCombinedBackdrop(
                        glassBackdrop,
                        capsuleBackdrop,
                    )
                    Box(
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .height(GlassTokens.TopBarCapsuleHeight),
                    ) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .layerBackdrop(capsuleBackdrop)
                                .glassActionCapsule(
                                    glassBackdrop,
                                    isLightTheme = isLightTheme,
                                ),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxHeight()
                                .padding(horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // p72 与底栏选中态同一雾玫瑰：胶囊内图标统一
                            // RoseIcon 浅/深，克制不艳俗（filter 激活色仍优先）。
                            CompositionLocalProvider(
                                LocalContentColor provides (
                                    if (isLightTheme) {
                                        GlassTokens.RoseIconLight
                                    } else {
                                        GlassTokens.RoseIconDark
                                    }
                                ),
                                LocalCapsuleBubbleBackdrop provides bubbleBackdrop,
                            ) {
                                actions()
                            }
                        }
                    }
                } else {
                    actions()
                }
            },
            colors = if (hasGlass) {
                // BiliPai AdaptiveChrome pattern: with a state, both container
                // colors go transparent so the glass shows through.
                TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                )
            } else {
                TopAppBarDefaults.topAppBarColors(
                    containerColor = backgroundColor ?: MaterialTheme.colorScheme.surfaceContainerLow,
                )
            },
            scrollBehavior = scrollBehavior,
            // 顶栏顶部 inset 用不随系统栏显隐变化的稳定值，避免系统栏
            // 切显隐时顶栏高度跟着 inset 跳动、触发整页重排卡顿。
            windowInsets = WindowInsets.statusBarsIgnoringVisibility.only(
                WindowInsetsSides.Horizontal + WindowInsetsSides.Top,
            ),
        )
    }
}

@Composable
fun AppBarTitle(
    title: String?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    Column(modifier = modifier) {
        title?.let {
            Text(
                text = it,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        subtitle?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.basicMarquee(
                    repeatDelayMillis = 2_000,
                ),
            )
        }
    }
}

@Composable
fun AppBarActions(
    actions: List<AppBar.AppBarAction>,
) {
    var showMenu by remember { mutableStateOf(false) }

    actions.filterIsInstance<AppBar.Action>().map {
        TooltipBox(
            positionProvider = rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
            tooltip = {
                PlainTooltip {
                    Text(it.title)
                }
            },
            state = rememberTooltipState(),
            focusable = false,
        ) {
            CapsuleActionIcon(
                icon = it.icon,
                contentDescription = it.title,
                onClick = it.onClick,
                enabled = it.enabled,
                tint = it.iconTint ?: LocalContentColor.current,
            )
        }
    }

    val overflowActions = actions.filterIsInstance<AppBar.OverflowAction>()
    // p65：主页内菜单走同窗 overlay 真玻璃（host 在 HomeScreen
    // 根层渲染、记录层外采 backdrop）；无 host 回落 DropdownMenu。
    val glassMenuHost = LocalGlassMenuHost.current
    var menuAnchor by remember { mutableStateOf(Rect.Zero) }
    val menuOpen = glassMenuHost?.items != null || showMenu
    if (overflowActions.isNotEmpty()) {
        TooltipBox(
            positionProvider = rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
            tooltip = {
                PlainTooltip {
                    Text(stringResource(MR.strings.action_menu_overflow_description))
                }
            },
            state = rememberTooltipState(),
            focusable = false,
        ) {
            CapsuleActionIcon(
                icon = MaterialSymbols.Rounded.MoreVert,
                contentDescription = stringResource(MR.strings.action_menu_overflow_description),
                onClick = {
                    if (glassMenuHost != null) {
                        glassMenuHost.show(
                            overflowActions.map { action ->
                                GlassMenuItem(
                                    title = action.title,
                                    icon = action.icon,
                                    dividerBefore = action.dividerBefore,
                                    onClick = action.onClick,
                                )
                            },
                            menuAnchor,
                        )
                    } else {
                        showMenu = !showMenu
                    }
                },
                modifier = Modifier.onGloballyPositioned {
                    menuAnchor = it.boundsInWindow()
                },
                selected = menuOpen,
            )
        }

        // 4.7.21（Step B）菜单统一：样式（22dp 圆角 / 宽 188-240 /
        // surfaceContainerHigh 0.88 / tonal+shadow 归零）全部由共享
        // DropdownMenu 提供，本处不再内联复制一份配方。
        // 有 glassMenuHost 时仍走 GlassMenuOverlay 真采样玻璃。
        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
        ) {
            overflowActions.forEach { action ->
                if (action.dividerBefore) {
                    // vivo 发丝分隔线：通栏细线低 alpha。
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    )
                }
                DropdownMenuItem(
                    onClick = {
                        action.onClick()
                        showMenu = false
                    },
                    leadingIcon = action.icon?.let { icon ->
                        {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                            )
                        }
                    },
                    text = { Text(action.title, fontWeight = FontWeight.Normal) },
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

/**
 * p72c 胶囊按钮：按下/展开气泡与底栏 LiquidBottomTabs 指示器
 * 同一套配方——同胶囊形、同黑/白 0.10 底、同 Highlight.Default、
 * 同 lens(10dp/14dp, chromatic) + shadow + innerShadow、同 1.4
 * 按下缩放；图标 1.2 缩放（同底栏 tab 内容）。选中态（菜单展开）
 * 保持 0.10 底气泡，不再另画 M3 圆片。气泡采 combinedBackdrop
 * （content + 胶囊玻璃层），与底栏指示器同源；无胶囊时回落
 * 普通 IconButton。
 */
@Composable
private fun CapsuleActionIcon(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = LocalContentColor.current,
    selected: Boolean = false,
) {
    val bubbleBackdrop = LocalCapsuleBubbleBackdrop.current
    if (bubbleBackdrop == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
            )
        }
        return
    }

    val isLightTheme = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val bubbleVisible by animateFloatAsState(
        targetValue = if (selected || isPressed) 1f else 0f,
        animationSpec = spring(
            dampingRatio = RomiTokens.Motion.GlassBubbleDamping,
            stiffness = RomiTokens.Motion.GlassBubbleStiffness,
        ),
        label = "capsuleBubbleVisible",
    )
    val pressProgress by animateFloatAsState(
        targetValue = if (isPressed) 1f else 0f,
        animationSpec = spring(
            dampingRatio = RomiTokens.Motion.GlassBubbleFadeDamping,
            stiffness = RomiTokens.Motion.GlassBubbleFadeStiffness,
        ),
        label = "capsuleBubblePress",
    )
    Box(
        modifier = modifier.size(RomiTokens.Sizing.TopBarAction),
        contentAlignment = Alignment.Center,
    ) {
        // 不活跃时不组合气泡：drawBackdrop 即使填充透明也会把
        // combined layer 再画一遍，静止态会出现一块重复玻璃。
        if (bubbleVisible > 0.01f || pressProgress > 0.01f) {
            Box(
                modifier = Modifier
                    .size(RomiTokens.Sizing.OverlayButton)
                    .drawBackdrop(
                        backdrop = bubbleBackdrop,
                        shape = { RoundedCornerShape(percent = 50) },
                        effects = {
                            lens(
                                10f.dp.toPx() * pressProgress,
                                14f.dp.toPx() * pressProgress,
                                chromaticAberration = true,
                            )
                        },
                        highlight = {
                            Highlight.Default.copy(alpha = pressProgress * bubbleVisible)
                        },
                        shadow = { Shadow(alpha = pressProgress * bubbleVisible) },
                        innerShadow = {
                            InnerShadow(
                                radius = 8f.dp * pressProgress,
                                alpha = pressProgress * bubbleVisible,
                            )
                        },
                        layerBlock = {
                            val bubbleScale = lerp(1f, 1.4f, pressProgress)
                            scaleX = bubbleScale
                            scaleY = bubbleScale
                        },
                        onDrawSurface = {
                            drawRect(
                                color = if (isLightTheme) {
                                    Color.Black.copy(alpha = 0.10f)
                                } else {
                                    Color.White.copy(alpha = 0.10f)
                                },
                                alpha = bubbleVisible * (1f - pressProgress),
                            )
                            drawRect(
                                color = Color.Black.copy(alpha = 0.03f),
                                alpha = pressProgress * bubbleVisible,
                            )
                        },
                    ),
            )
        }
        Box(
            modifier = Modifier
                .size(RomiTokens.Sizing.TopBarAction)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                )
                .graphicsLayer {
                    val iconScale = lerp(1f, 1.2f, pressProgress)
                    scaleX = iconScale
                    scaleY = iconScale
                    alpha = if (enabled) 1f else 0.38f
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
            )
        }
    }
}

/**
 * @param searchEnabled Set to false if you don't want to show search action.
 * @param searchQuery If null, use normal toolbar.
 * @param placeholderText If null, [MR.strings.action_search_hint] is used.
 */
@Composable
fun SearchToolbar(
    searchQuery: String?,
    onChangeSearchQuery: (String?) -> Unit,
    modifier: Modifier = Modifier,
    titleContent: @Composable () -> Unit = {},
    navigateUp: (() -> Unit)? = null,
    searchEnabled: Boolean = true,
    placeholderText: String? = null,
    onSearch: (String) -> Unit = {},
    onClickCloseSearch: () -> Unit = { onChangeSearchQuery(null) },
    actions: @Composable RowScope.() -> Unit = {},
    scrollBehavior: TopAppBarScrollBehavior? = null,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    hazeState: HazeState? = null,
    // 4.7.71：外层容器已自带玻璃时传 Color.Transparent，让顶栏透明透出外层模糊面。
    backgroundColor: Color? = null,
) {
    val focusRequester = remember { FocusRequester() }
    val searchFieldState = rememberTextFieldState(searchQuery.orEmpty())
    val currentOnChangeSearchQuery by rememberUpdatedState(onChangeSearchQuery)
    val searchOpen by rememberUpdatedState(searchQuery != null)

    LaunchedEffect(searchFieldState) {
        snapshotFlow { searchFieldState.text.toString() }
            .drop(1)
            .collect { if (searchOpen) currentOnChangeSearchQuery(it) }
    }
    LaunchedEffect(searchQuery) {
        when {
            searchQuery == null -> searchFieldState.clearText()
            searchQuery != searchFieldState.text.toString() -> {
                searchFieldState.setTextAndPlaceCursorAtEnd(searchQuery)
            }
        }
    }

    AppBar(
        modifier = modifier,
        backgroundColor = backgroundColor,
        titleContent = {
            if (searchQuery == null) return@AppBar titleContent()

            val keyboardController = LocalSoftwareKeyboardController.current
            val focusManager = LocalFocusManager.current

            val searchAndClearFocus: () -> Unit = f@{
                val query = searchFieldState.text.toString()
                if (query.isBlank()) return@f
                onSearch(query)
                focusManager.clearFocus()
                keyboardController?.hide()
                focusManager.moveFocus(FocusDirection.Next)
            }

            BasicTextField(
                state = searchFieldState,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .runOnEnterKeyPressed(action = searchAndClearFocus)
                    .showSoftKeyboard(remember { searchQuery.isEmpty() })
                    .clearFocusOnSoftKeyboardHide(),
                textStyle = MaterialTheme.typography.titleMedium.copy(
                    color = MaterialTheme.colorScheme.onBackground,
                    fontWeight = FontWeight.Normal,
                    fontSize = 18.sp,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                onKeyboardAction = { searchAndClearFocus() },
                lineLimits = TextFieldLineLimits.SingleLine,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.onBackground),
                interactionSource = interactionSource,
                decorator = TextFieldDefaults.decorator(
                    state = searchFieldState,
                    enabled = true,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    outputTransformation = null,
                    interactionSource = interactionSource,
                    placeholder = {
                        Text(
                            modifier = Modifier.secondaryItemAlpha(),
                            text = (placeholderText ?: stringResource(MR.strings.action_search_hint)),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Normal,
                            ),
                        )
                    },
                    container = {},
                ),
            )
        },
        navigateUp = if (searchQuery == null) navigateUp else onClickCloseSearch,
        actions = {
            key("search") {
                val onClick = { onChangeSearchQuery("") }

                if (!searchEnabled) {
                    // Don't show search action
                } else if (searchQuery == null) {
                    TooltipBox(
                        positionProvider = rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
                        tooltip = {
                            PlainTooltip {
                                Text(stringResource(MR.strings.action_search))
                            }
                        },
                        state = rememberTooltipState(),
                        focusable = false,
                    ) {
                        IconButton(
                            onClick = onClick,
                        ) {
                            Icon(
                                MaterialSymbols.Rounded.Search,
                                contentDescription = stringResource(MR.strings.action_search),
                            )
                        }
                    }
                } else if (searchQuery.isNotEmpty()) {
                    TooltipBox(
                        positionProvider = rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
                        tooltip = {
                            PlainTooltip {
                                Text(stringResource(MR.strings.action_reset))
                            }
                        },
                        state = rememberTooltipState(),
                        focusable = false,
                    ) {
                        IconButton(
                            onClick = {
                                searchFieldState.clearText()
                                onClick()
                                focusRequester.requestFocus()
                            },
                        ) {
                            Icon(
                                MaterialSymbols.Rounded.Close,
                                contentDescription = stringResource(MR.strings.action_reset),
                            )
                        }
                    }
                }
            }

            key("actions") { actions() }
        },
        isActionMode = false,
        scrollBehavior = scrollBehavior,
        hazeState = hazeState,
        glassCapsuleActions = searchQuery == null,
    )
}

@Composable
fun UpIcon(
    modifier: Modifier = Modifier,
    navigationIcon: ImageVector? = null,
) {
    val icon = navigationIcon
        ?: MaterialSymbols.AutoMirroredRounded.ArrowBack
    Icon(
        imageVector = icon,
        contentDescription = stringResource(MR.strings.action_bar_up_description),
        modifier = modifier,
    )
}

sealed interface AppBar {
    sealed interface AppBarAction

    data class Action(
        val title: String,
        val icon: ImageVector,
        val iconTint: Color? = null,
        val onClick: () -> Unit,
        val enabled: Boolean = true,
    ) : AppBarAction

    data class OverflowAction(
        val title: String,
        val icon: ImageVector? = null,
        val dividerBefore: Boolean = false,
        val onClick: () -> Unit,
    ) : AppBarAction
}
