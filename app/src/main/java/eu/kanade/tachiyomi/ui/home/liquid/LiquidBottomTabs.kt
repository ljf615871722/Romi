/*
 * Ported from Kyant0/AndroidLiquidGlass (kmp branch), Apache-2.0.
 * Copyright 2025 Kyant.
 * Source: app/src/commonMain/kotlin/com/kyant/backdrop/catalog/components/LiquidBottomTabs.kt
 *
 * 岚漫 p59 适配：
 * - 包名改到 ui.home.liquid；Capsule -> RoundedCornerShape(percent = 50)。
 * - accent 官方蓝 -> 主题 primary；containerColor 沿用岚漫液体玻璃 token。
 * - 尺寸等比：栏高 64 -> 58、内容/气泡高 56 -> 50（GlassTokens），padding 横 4 不变；
 *   pressedScale = 70/50（官方 78/56 同量级）。
 * - isLightTheme 看 App 主题 surface 亮度，不跟系统深色。
 * - SDK < 33 / 减弱动效：静态半透明壳 + 圆盘指示器，DampedDragAnimation 运动保留。
 * - 1.2.4：手势挂可见内容 Row 祖先节点，避免透明层挡选中页签点击；宽度/RTL 变化用
 *   rememberUpdatedState 读最新值。
 * - 1.2.8：恢复官方双内容层 + 上层透镜气泡结构：
 *   1) 可见内容 Row 正常深色；
 *   2) 隐形副本 Row（alpha 0 + layerBackdrop）把胶囊玻璃与主题主色图标录进 tabsBackdrop；
 *   3) 上层移动胶囊气泡采 combined(screenBackdrop, tabsBackdrop)，折射气泡内的主题色
 *      图标/文字，静止是选中椭圆，按压/拖拽放大为液态透镜；不重复绘制可见图标。
 *   仅绘制层复制，副本 Row 不挂点击/语义（LocalLiquidBottomTabInteractive=false）。
 */
package eu.kanade.tachiyomi.ui.home.liquid

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import eu.kanade.presentation.theme.GlassTokens
import eu.kanade.presentation.theme.RomiTokens
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

@Composable
fun LiquidBottomTabs(
    selectedTabIndex: () -> Int,
    onTabSelected: (index: Int) -> Unit,
    backdrop: Backdrop,
    tabsCount: Int,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    val isLightTheme = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val containerColor = GlassTokens.liquidGlassContainerColor(isLightTheme)
    // 1.2.9：隐形副本层所有图标/文字统一染成主题主色（同 Kyant 官方
    // graphicsLayer(colorFilter = tint(accent))），确保气泡采样到的是
    // 纯净主色副本，不会混入可见层的深色图标造成重影。
    val accentColor = MaterialTheme.colorScheme.primary
    val haptic = LocalHapticFeedback.current

    // SDK < 33 无 RuntimeShader：静态半透明壳 + 运动保留。
    // 系统关闭动画（开发者选项/无障碍减弱动态效果）时不跑 Shader 玻璃。
    val useGlass = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        eu.kanade.tachiyomi.ui.home.areGlassAnimationsEnabled()
    val capsuleShape = RoundedCornerShape(percent = 50)
    // 4.7.25：实测尺寸；首帧未量出宽高前不画任何 drawBackdrop 玻璃层，
    // 避免 Kyant 外扩采样层（lens padding）在尺寸未就绪时以直角矩形漏出。
    var barSize by remember { mutableStateOf(IntSize.Zero) }
    val hasValidBarSize = barSize.width > 0 && barSize.height > 0

    val tabsBackdrop = rememberLayerBackdrop()

    BoxWithConstraints(
        modifier.onSizeChanged { barSize = it },
        contentAlignment = Alignment.CenterStart
    ) {
        val density = LocalDensity.current
        // 4.7.23 闪退修复：约束异常/首帧未定时避免除零出 NaN（tabWidth 兜底 1px）。
        val rawTabWidth = with(density) {
            (constraints.maxWidth.toFloat() - 8f.dp.toPx()) / tabsCount
        }
        val tabWidth = rawTabWidth.takeIf { it.isFinite() && it > 0f } ?: 1f
        val edgePaddingPx = with(density) { 4.dp.toPx() }
        val barWidthPx = constraints.maxWidth.toFloat()
        val barHeightPx = with(density) { GlassTokens.BottomBarHeight.toPx() }

        val offsetAnimation = remember { Animatable(0f) }
        // 宽度变化（旋转/分屏）后必须按新约束重建，否则拖拽边缘会继续使用旧宽度。
        val panelOffset by remember(density, constraints.maxWidth) {
            derivedStateOf {
                val maxWidth = constraints.maxWidth.toFloat()
                val rawOffset = offsetAnimation.value
                if (!maxWidth.isFinite() || maxWidth <= 0f || !rawOffset.isFinite()) {
                    0f
                } else {
                    val fraction = (rawOffset / maxWidth).fastCoerceIn(-1f, 1f)
                    with(density) {
                        (4f.dp.toPx() * fraction.sign * EaseOut.transform(abs(fraction)))
                            .takeIf { it.isFinite() } ?: 0f
                    }
                }
            }
        }

        val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
        val animationScope = rememberCoroutineScope()
        // 1.2.4：旋转/分屏或 RTL 切换后，手势 lambda 必须读到最新宽度与方向。
        val currentTabWidth by rememberUpdatedState(tabWidth)
        val currentIsLtr by rememberUpdatedState(isLtr)
        val currentTabsCount by rememberUpdatedState(tabsCount)

        var currentIndex by remember(selectedTabIndex) {
            mutableIntStateOf(selectedTabIndex())
        }

        val dampedDragAnimation = remember(animationScope, tabsCount) {
            DampedDragAnimation(
                animationScope = animationScope,
                initialValue = selectedTabIndex().toFloat(),
                valueRange = 0f..(tabsCount - 1).toFloat(),
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = 70f / 50f,
                onDragStarted = {},
                onDragStopped = {
                    val targetIndex = targetValue
                        .fastRoundToInt()
                        .fastCoerceIn(0, (currentTabsCount - 1).coerceAtLeast(0))
                    currentIndex = targetIndex
                    animateToValue(targetIndex.toFloat())
                    // 1.2.10：animateToValue 不再内部按压/松手，拖拽松手在此释放按压态，
                    // 气泡带着速度拉伸滑向目标页签后恢复静止胶囊。
                    release()
                    animationScope.launch {
                        offsetAnimation.animateTo(
                            0f,
                            spring(
                                dampingRatio = RomiTokens.Motion.GlassBottomBar.OffsetDamping,
                                stiffness = RomiTokens.Motion.GlassBottomBar.OffsetStiffness,
                                visibilityThreshold =
                                    RomiTokens.Motion.GlassBottomBar.OffsetVisibilityThreshold,
                            ),
                        )
                    }
                },
                onDrag = { _, dragAmount ->
                    if (dragAmount.x.isFinite()) {
                        val direction = if (currentIsLtr) 1f else -1f
                        val nextValue = targetValue + dragAmount.x / currentTabWidth * direction
                        if (nextValue.isFinite()) {
                            updateValue(
                                nextValue.fastCoerceIn(0f, (currentTabsCount - 1).coerceAtLeast(0).toFloat()),
                            )
                        }
                        animationScope.launch {
                            val nextOffset = offsetAnimation.value + dragAmount.x
                            if (nextOffset.isFinite()) offsetAnimation.snapTo(nextOffset)
                        }
                    }
                }
            )
        }

        LaunchedEffect(selectedTabIndex) {
            snapshotFlow { selectedTabIndex() }
                .collectLatest { index ->
                    if (currentIndex != index) {
                        currentIndex = index
                        dampedDragAnimation.animateToValue(index.toFloat())
                    }
                }
        }

        LaunchedEffect(dampedDragAnimation) {
            snapshotFlow { currentIndex }
                .drop(1)
                .collectLatest { index ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onTabSelected(index)
                }
        }

        val interactiveHighlight = remember(animationScope, isLtr, tabWidth, edgePaddingPx) {
            InteractiveHighlight(
                animationScope = animationScope,
                position = { size, _ ->
                    val rawValue = dampedDragAnimation.value
                        .takeIf { it.isFinite() }
                        ?.coerceIn(0f, (tabsCount - 1).coerceAtLeast(0).toFloat())
                        ?: 0f
                    val raw = (rawValue + 0.5f) * tabWidth
                    val width = if (size.width.isFinite()) size.width else 0f
                    val height = if (size.height.isFinite()) size.height else 0f
                    val x = if (isLtr) {
                        edgePaddingPx + raw + panelOffset
                    } else {
                        width - edgePaddingPx - raw + panelOffset
                    }
                    Offset(
                        x = if (x.isFinite()) x else 0f,
                        y = if (height.isFinite()) height / 2f else 0f,
                    )
                }
            )
        }

        val bubbleBackdrop = rememberCombinedBackdrop(backdrop, tabsBackdrop)
        val bubbleActive by remember(dampedDragAnimation) {
            derivedStateOf { dampedDragAnimation.pressProgress > 0.01f }
        }
        val tabPositionProvider = remember(dampedDragAnimation) {
            { dampedDragAnimation.value }
        }
        val panelOffsetProvider: () -> Float = { panelOffset }
        val contentHeight = GlassTokens.BottomBarContentHeight
        val glassReady = useGlass && hasValidBarSize
        // 1.2.9：按参考视频，点击/拖动时页签图标与文字保持原大小，不随按压放大；
        // 液态放大交给上层透镜气泡自身的缩放与折射来完成。
        val glassScaleProvider: () -> Float = { 1f }

        // 1) 胶囊玻璃底层（只画玻璃）。
        Box(
            Modifier
                .graphicsLayer {
                    translationX = panelOffset
                    shape = capsuleShape
                    clip = true
                }
                .then(
                    when {
                        glassReady -> Modifier.drawBackdrop(
                            backdrop = backdrop,
                            shape = { capsuleShape },
                            effects = {
                                blur(GlassTokens.LiquidGlassBlur.toPx())
                            },
                            shadow = { NoDropShadow },
                            onDrawSurface = { drawRect(containerColor) }
                        )
                        useGlass -> Modifier
                        else -> Modifier
                            .background(containerColor.copy(alpha = 0.85f), capsuleShape)
                            .border(
                                width = 1.dp,
                                color = if (isLightTheme) {
                                    Color.Black.copy(alpha = 0.10f)
                                } else {
                                    Color.White.copy(alpha = 0.16f)
                                },
                                shape = capsuleShape
                            )
                    }
                )
                .then(interactiveHighlight.modifier)
                .height(GlassTokens.BottomBarHeight)
                .fillMaxWidth()
        )

        // 2) 降级模式（SDK<33 / 减弱动效）的静态选中圆盘，位于内容下层。
        if (!useGlass) {
            Box(
                Modifier
                    .height(GlassTokens.BottomBarHeight)
                    .fillMaxWidth()
            ) {
                Box(
                    Modifier
                        .size(GlassTokens.BottomBarSelectionDiscSize)
                        .graphicsLayer {
                            val maxIndex = (tabsCount - 1).coerceAtLeast(0).toFloat()
                            val rawValue = dampedDragAnimation.value
                                .takeIf { it.isFinite() }
                                ?.coerceIn(0f, maxIndex)
                                ?: 0f
                            val rawCenter = (rawValue + 0.5f) * tabWidth
                            val centerX = if (isLtr) {
                                edgePaddingPx + rawCenter + panelOffset
                            } else {
                                barWidthPx - edgePaddingPx - rawCenter + panelOffset
                            }
                            translationX = if (centerX.isFinite()) centerX - size.width / 2f else 0f
                            translationY = barHeightPx / 2f - size.height / 2f
                        }
                        .background(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            capsuleShape,
                        )
                        .border(
                            width = 1.dp,
                            color = if (isLightTheme) {
                                Color.White.copy(alpha = 0.16f)
                            } else {
                                Color.White.copy(alpha = 0.06f)
                            },
                            shape = capsuleShape,
                        )
                )
            }
        }

        // 3) 可见内容层（唯一可点击/可读屏的内容）。手势挂在全高祖先 Box 上，
        // 与页签 clickable 共享命中路径，不会挡住当前选中页签的重选点击。
        Box(
            Modifier
                .height(GlassTokens.BottomBarHeight)
                .fillMaxWidth()
                .then(interactiveHighlight.gestureModifier)
                .then(dampedDragAnimation.modifier),
            contentAlignment = Alignment.CenterStart
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(contentHeight)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = {
                    CompositionLocalProvider(
                        LocalLiquidBottomTabScale provides glassScaleProvider,
                        LocalLiquidBottomTabPosition provides tabPositionProvider,
                        LocalLiquidBottomTabShowsBadge provides true,
                        LocalLiquidBottomTabTintAccent provides false,
                        LocalLiquidBottomTabBubbleAccent provides glassReady,
                        LocalLiquidBottomTabInteractive provides true,
                    ) {
                        content()
                    }
                }
            )
        }

        if (glassReady) {
            // 4) 隐形主色副本 Row：只录进 tabsBackdrop 供上层气泡采样，不显示、不点击、不读屏。
            CompositionLocalProvider(
                LocalLiquidBottomTabScale provides glassScaleProvider,
                LocalLiquidBottomTabPosition provides tabPositionProvider,
                LocalLiquidBottomTabShowsBadge provides false,
                LocalLiquidBottomTabTintAccent provides true,
                LocalLiquidBottomTabBubbleAccent provides false,
                LocalLiquidBottomTabInteractive provides false,
            ) {
                Row(
                    Modifier
                        .clearAndSetSemantics {}
                        .alpha(0f)
                        .layerBackdrop(tabsBackdrop)
                        .graphicsLayer {
                            translationX = panelOffset
                        }
                        .drawBackdrop(
                            backdrop = backdrop,
                            shape = { capsuleShape },
                            effects = {
                                val progress = dampedDragAnimation.pressProgress.safeUnit()
                                blur(GlassTokens.LiquidGlassBlur.toPx())
                                lens(
                                    GlassTokens.LiquidGlassLens.toPx() * progress,
                                    GlassTokens.LiquidGlassLens.toPx() * progress,
                                )
                            },
                            highlight = {
                                val progress = dampedDragAnimation.pressProgress.safeUnit()
                                if (progress > 0.001f) {
                                    Highlight.Default.copy(alpha = progress)
                                } else {
                                    null
                                }
                            },
                            shadow = { NoDropShadow },
                            onDrawSurface = { drawRect(containerColor) }
                        )
                        .height(contentHeight)
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                        .graphicsLayer(colorFilter = ColorFilter.tint(accentColor)),
                    verticalAlignment = Alignment.CenterVertically,
                    content = { content() }
                )
            }

            // 5) 常驻液态玻璃胶囊气泡：采 combined(屏幕, 主色底栏副本)，静止=选中椭圆，
            // 切换/拖拽时按压放大成液态透镜，折射气泡内的主题色图标/文字。
            Box(
                Modifier
                    .padding(horizontal = 4.dp)
                    .graphicsLayer {
                        translationX = if (isLtr) {
                            dampedDragAnimation.value * tabWidth + panelOffset
                        } else {
                            size.width - (dampedDragAnimation.value + 1f) * tabWidth + panelOffset
                        }
                    }
                    .drawBackdrop(
                        backdrop = bubbleBackdrop,
                        shape = { capsuleShape },
                        effects = {
                            val progress = dampedDragAnimation.pressProgress.safeUnit()
                            lens(
                                lerpSafe(
                                    GlassTokens.BubbleRestRefractionHeight.toPx(),
                                    GlassTokens.BubblePressRefractionHeight.toPx(),
                                    progress,
                                ),
                                lerpSafe(
                                    GlassTokens.BubbleRestRefractionAmount.toPx(),
                                    GlassTokens.BubblePressRefractionAmount.toPx(),
                                    progress,
                                ),
                                chromaticAberration = true,
                            )
                        },
                        highlight = {
                            val progress = dampedDragAnimation.pressProgress.safeUnit()
                            Highlight.Default.copy(
                                alpha = lerpSafe(
                                    GlassTokens.BubbleHighlightRestAlpha.safeUnit(),
                                    0.85f,
                                    progress,
                                ),
                            )
                        },
                        shadow = {
                            val progress = dampedDragAnimation.pressProgress.safeUnit()
                            Shadow(alpha = 0.10f * progress)
                        },
                        innerShadow = {
                            val progress = dampedDragAnimation.pressProgress.safeUnit()
                            InnerShadow(
                                radius = 8.dp * progress,
                                alpha = 0.75f * progress,
                            )
                        },
                        layerBlock = {
                            scaleX = dampedDragAnimation.scaleX
                            scaleY = dampedDragAnimation.scaleY
                            val velocity = dampedDragAnimation.velocity / 10f
                            scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                            scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                        },
                        onDrawSurface = {
                            val progress = dampedDragAnimation.pressProgress.safeUnit()
                            // 1.2.10：按压态乳白罩太厚显得发白，降到极轻一层，
                            // 保留玻璃通透感与主色图标清晰度（副本层采样已保证不透影）。
                            if (isLightTheme) {
                                drawRect(Color.White.copy(alpha = 0.02f * (1f - progress)))
                                drawRect(Color.White.copy(alpha = 0.04f * progress))
                            } else {
                                drawRect(Color.White.copy(alpha = 0.02f * (1f - progress)))
                                drawRect(Color.Black.copy(alpha = 0.06f * progress))
                            }
                        },
                    )
                    .height(contentHeight)
                    .fillMaxWidth(1f / tabsCount)
            )

            // 6) 拖尾小液滴（只在交互期间出现，纯绘制不挂手势/语义）。
            if (bubbleActive) {
                Box(
                    Modifier
                        .height(GlassTokens.BottomBarHeight)
                        .fillMaxWidth()
                ) {
                    BubbleTrailDrop(
                        dampedDragAnimation = dampedDragAnimation,
                        tabWidth = tabWidth,
                        isLtr = isLtr,
                        edgePaddingPx = edgePaddingPx,
                        barWidthPx = barWidthPx,
                        barHeightPx = barHeightPx,
                        tabsCount = tabsCount,
                        panelOffset = panelOffsetProvider,
                        sizeDp = GlassTokens.BottomBarBubbleTrailSize,
                        lagFactor = 0.55f,
                        alphaFactor = 1f,
                        isLightTheme = isLightTheme,
                    )
                    BubbleTrailDrop(
                        dampedDragAnimation = dampedDragAnimation,
                        tabWidth = tabWidth,
                        isLtr = isLtr,
                        edgePaddingPx = edgePaddingPx,
                        barWidthPx = barWidthPx,
                        barHeightPx = barHeightPx,
                        tabsCount = tabsCount,
                        panelOffset = panelOffsetProvider,
                        sizeDp = GlassTokens.BottomBarBubbleTrailSecondarySize,
                        lagFactor = 1f,
                        alphaFactor = 0.68f,
                        isLightTheme = isLightTheme,
                    )
                }
            }
        }
    }
}

/**
 * 拖尾小液滴：跟随移动中的主气泡滞后出现，停稳/松手后自动淡出。
 * 只做轻量玻璃圆（背景/细亮边），不各自采样 backdrop，控制 GPU 开销。
 */
@Composable
private fun BubbleTrailDrop(
    dampedDragAnimation: DampedDragAnimation,
    tabWidth: Float,
    isLtr: Boolean,
    edgePaddingPx: Float,
    barWidthPx: Float,
    barHeightPx: Float,
    tabsCount: Int,
    panelOffset: () -> Float,
    sizeDp: Dp,
    lagFactor: Float,
    alphaFactor: Float,
    isLightTheme: Boolean,
) {
    val fillColor = MaterialTheme.colorScheme.primaryContainer.copy(
        alpha = if (isLightTheme) 0.22f else 0.16f,
    )
    val rimColor = Color.White.copy(alpha = if (isLightTheme) 0.45f else 0.18f)
    Box(
        Modifier
            .size(sizeDp)
            .graphicsLayer {
                val maxIndex = (tabsCount - 1).coerceAtLeast(0).toFloat()
                val rawValue = dampedDragAnimation.value
                    .takeIf { it.isFinite() }
                    ?.coerceIn(0f, maxIndex)
                    ?: 0f
                val rawCenter = (rawValue + 0.5f) * tabWidth
                val centerX = if (isLtr) {
                    edgePaddingPx + rawCenter + panelOffset()
                } else {
                    barWidthPx - edgePaddingPx - rawCenter + panelOffset()
                }
                val activity = dampedDragAnimation.pressProgress.safeUnit()
                val motion = (dampedDragAnimation.targetValue - dampedDragAnimation.value)
                    .takeIf { it.isFinite() } ?: 0f
                val speed = dampedDragAnimation.velocity
                    .takeIf { it.isFinite() } ?: 0f
                val screenMotion = if (isLtr) motion else -motion
                val screenSpeed = if (isLtr) speed else -speed
                val directionSource = if (abs(screenMotion) > 0.001f) screenMotion else screenSpeed
                val direction = when {
                    directionSource > 0f -> 1f
                    directionSource < 0f -> -1f
                    else -> 0f
                }
                val baseLag = (
                    abs(screenMotion).coerceIn(0f, 2f) * tabWidth * 0.30f +
                        abs(screenSpeed).coerceIn(0f, 2f) * tabWidth * 0.05f
                    ).coerceIn(0f, tabWidth * 0.85f)
                val lag = baseLag * lagFactor
                val strength = (
                    abs(screenMotion) * 0.85f + abs(screenSpeed) * 0.25f
                    ).coerceIn(0f, 1f)
                val scaleFactor = lerpSafe(0.45f, 1f, activity)
                translationX = if (centerX.isFinite()) {
                    centerX - direction * lag - size.width / 2f
                } else {
                    0f
                }
                translationY = barHeightPx / 2f - size.height / 2f
                scaleX = scaleFactor
                scaleY = scaleFactor
                alpha = (
                    strength * activity * alphaFactor *
                        RomiTokens.Motion.GlassBottomBar.BubbleTrailOpacity
                    ).coerceIn(0f, 1f)
            }
            .background(fillColor, RoundedCornerShape(percent = 50))
            .border(1.dp, rimColor, RoundedCornerShape(percent = 50))
    )
}

// 4.7.25：不投影的透明阴影，避免首帧灰矩形，底栏设计不要灰影。
private val NoDropShadow = Shadow(
    radius = 0.dp,
    offset = DpOffset.Zero,
    color = Color.Transparent,
    alpha = 0f,
    blendMode = BlendMode.SrcOver,
)

// 4.7.23 闪退修复：数值兜底工具。
private fun Float.safeUnit(): Float = if (isFinite()) coerceIn(0f, 1f) else 0f

private fun lerpSafe(a: Float, b: Float, fraction: Float): Float {
    if (!a.isFinite() || !b.isFinite()) return if (a.isFinite()) a else 0f
    val t = fraction.safeUnit()
    val v = a + (b - a) * t
    return if (v.isFinite()) v.coerceIn(minOf(a, b), maxOf(a, b)) else a
}
