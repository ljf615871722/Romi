/*
 * Ported from Kyant0/AndroidLiquidGlass (kmp branch), Apache-2.0.
 * Copyright 2025 Kyant.
 * Source: app/src/commonMain/kotlin/com/kyant/backdrop/catalog/components/LiquidBottomTabs.kt
 *
 * 岚漫 p59 适配（结构/参数其余逐行同官方，差异全列 NOTES.md）：
 * - 包名改到 ui.home.liquid；Capsule -> RoundedCornerShape(percent = 50)。
 * - accent 官方蓝 -> 雾玫瑰（主题语义色）；containerColor 保留官方 FAFAFA/121212 @ 0.4。
 * - 尺寸等比：栏高 64 -> 58、内容行高 56 -> 50（GlassTokens），
 *   padding 横 4 不变；pressedScale 沿用官方量级。
 * - isLightTheme 不看系统深色、看 App 主题 surface 亮度（Boss 在
 *   App 里切深浅色时栏面/accent 跟着翻，官方 catalog 无此需求）。
 * - SDK < 33 降级：lens/RuntimeShader 不可用，壳与选中圆盘改静态半透明面，
 *   DampedDragAnimation 运动（拖动/吸附）原样保留。
 * - 4.7.18（Step 1）：单内容层结构（玻璃分层：胶囊玻璃/指示器玻璃/
 *   唯一内容 Row/透明手势层），删染色副本与裁剪。
 * - 1.2.3：玻璃弹簧参数模型化，手势修饰符移到内容 Row 祖先节点。
 * - 1.2.5 方案 C：静止柔光圆盘（内容下层）+ 切换/拖拽时的液态玻璃透镜气泡
 *   （内容上层，录制内容层后真折射放大图标）+ 拖尾小液滴 + 页签主色随气泡
 *   连续染色。手势仍留在内容 Row，上层透镜/拖尾只绘制、不挂 pointerInput/semantics。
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.zIndex
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import eu.kanade.presentation.theme.GlassTokens
import eu.kanade.presentation.theme.RomiTokens
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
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
    val bubbleSurfaceTint = MaterialTheme.colorScheme.primaryContainer.copy(
        alpha = if (isLightTheme) 0.06f else 0.05f,
    )
    val bubbleSurfaceHighlight = if (isLightTheme) {
        Color.White.copy(alpha = 0.08f)
    } else {
        Color.White.copy(alpha = 0.03f)
    }
    val haptic = LocalHapticFeedback.current

    // SDK < 33 无 RuntimeShader：静态半透明壳 + 运动保留（见文件头）。
    // 系统关闭动画（开发者选项/无障碍减弱动态效果）时不跑 Shader 玻璃，
    // 直接走静态降级面，降低 GPU 占用并尊重前庭敏感用户。
    val useGlass = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        eu.kanade.tachiyomi.ui.home.areGlassAnimationsEnabled()
    val capsuleShape = RoundedCornerShape(percent = 50)
    // 4.7.25：底栏实测尺寸；首帧未量出宽高前不画任何 drawBackdrop 玻璃层，
    // 避免 Kyant 外扩采样层（lens padding）在尺寸未就绪时以直角矩形漏出。
    var barSize by remember { mutableStateOf(IntSize.Zero) }
    val hasValidBarSize = barSize.width > 0 && barSize.height > 0

    // 1.2.6 方案 C：把整个底栏（胶囊玻璃 + 圆盘 + 内容 Row）录进 barBackdrop，
    // 上层透镜气泡只采 barBackdrop 本地坐标（与录制层同边界同父节点），
    // 既能在图标上层做真实折射/放大，又不会像 combinedBackdrop 那样错位采样整屏。
    val barBackdrop = rememberLayerBackdrop()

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
        // 高光层 Row / 指示器的绘制坐标从外框算起，内容区四周有 4dp padding，
        // 计算圆心时要补回来（否则比选中格中心偏左 4dp）。
        val edgePaddingPx = with(density) { 4.dp.toPx() }
        val barWidthPx = constraints.maxWidth.toFloat()
        val barHeightPx = with(density) { GlassTokens.BottomBarHeight.toPx() }
        val discDiameterPx = with(density) { GlassTokens.BottomBarSelectionDiscSize.toPx() }
        val bubbleDiameterPx = with(density) { GlassTokens.BottomBarBubbleSize.toPx() }
        val bubbleRestScale = if (bubbleDiameterPx > 0f) {
            (discDiameterPx / bubbleDiameterPx).fastCoerceIn(0.2f, 1f)
        } else {
            0.65f
        }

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
        // 1.2.4：旋转/分屏或 RTL 切换后，手势 lambda 必须读到最新宽度与方向，
        // 不能停留在首次 remember 捕获的旧 tabWidth / isLtr。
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
                    // 外部切页（点 tab / 事件总线）且指示器还没到位时，才由这里
                    // 同步并吸附；拖拽落点已在 onDragStopped 里设好 currentIndex
                    // 并 animateToValue，避免同一次切换吸附两遍产生二次脉冲。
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
                    // 4.7.71：切换 tab 给一次很轻的触觉刻度，跟随底栏液态吸附手感。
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

        // 按压/拖拽/切换期间 pressProgress > 0；用它驱动上层透镜气泡的显隐与收放。
        // 只在跨越阈值时重组，避免每帧重组整个底栏。
        val bubbleActive by remember(dampedDragAnimation) {
            derivedStateOf { dampedDragAnimation.pressProgress > 0.01f }
        }
        val tabPositionProvider = remember(dampedDragAnimation) {
            { dampedDragAnimation.value }
        }
        val panelOffsetProvider: () -> Float = { panelOffset }

        // 1.2.6 方案 C 层级（参考视频结构）：
        // 录制层（zIndex 0）：胶囊玻璃 → 静止柔光圆盘 → 唯一内容 Row（录进 barBackdrop）
        // 上层透镜（zIndex 1）：拖尾液滴 + 玻璃透镜气泡；透镜只采 barBackdrop 本地坐标，
        // 在图标上层真实折射/放大，且不采整屏 backdrop，不会漏封面或坐标错位。
        Box(
            Modifier
                .zIndex(0f)
                .height(GlassTokens.BottomBarHeight)
                .fillMaxWidth()
                .layerBackdrop(barBackdrop)
        ) {
        // 1) 胶囊玻璃（只画玻璃，不挂内容）
        Box(
            Modifier
                .graphicsLayer {
                    translationX = panelOffset
                    // 4.7.25：外层显式按胶囊形状裁剪，任何首帧外扩层/阴影都裁回胶囊轮廓，
                    // 不会出现比胶囊大一圈的直角矩形框。
                    shape = capsuleShape
                    clip = true
                }
                .then(
                    when {
                        useGlass && hasValidBarSize -> Modifier.drawBackdrop(
                            backdrop = backdrop,
                            shape = { capsuleShape },
                            effects = {
                                blur(GlassTokens.LiquidGlassBlur.toPx())
                            },
                            // 4.7.25：显式关掉 Kyant 默认阴影（首帧 mask 未就绪时会露出
                            // 灰色矩形阴影层，且底栏设计本就不要灰影）。
                            shadow = { NoDropShadow },
                            onDrawSurface = { drawRect(containerColor) }
                        )
                        // 首帧尺寸未就绪：玻璃层先不画，等实际宽高量出后再绘制。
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

        // 2) 静止选中柔光圆盘：在内容下层，图标/文字保持清晰。
        // 玻璃模式下按压/移动时让位给上层透镜气泡；SDK<33 降级时始终显示并跟手移动。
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
                        alpha = if (useGlass) {
                            (1f - dampedDragAnimation.pressProgress.safeUnit()).coerceIn(0f, 1f)
                        } else {
                            1f
                        }
                    }
                    .background(
                        MaterialTheme.colorScheme.primaryContainer.copy(
                            alpha = if (useGlass) 0.20f else 0.55f,
                        ),
                        capsuleShape,
                    )
                    .border(
                        width = 1.dp,
                        color = if (isLightTheme) {
                            Color.White.copy(alpha = 0.10f)
                        } else {
                            Color.White.copy(alpha = 0.04f)
                        },
                        shape = capsuleShape,
                    )
            )
        }

        // 3) 唯一内容层（含手势）：图标/文字只画这一次；拖拽手势与页签 clickable
        // 挂在同一祖先节点上，不再用覆盖在当前页签上的独立透明兄弟层挡住重选点击
        // （1.2.4：Compose 没有 sharePointerInputWithSiblings，靠祖先命中路径共享）。
        // 外层全尺寸 Box 保持与胶囊同高，Row 内容垂直居中。
        Box(
            Modifier
                .height(GlassTokens.BottomBarHeight)
                .fillMaxWidth()
        ) {
            CompositionLocalProvider(
                LocalLiquidBottomTabPosition provides tabPositionProvider,
            ) {
                Row(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = panelOffset
                        }
                        .then(interactiveHighlight.gestureModifier)
                        .then(dampedDragAnimation.modifier)
                        .padding(horizontal = 4f.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = content
                )
            }
        }
        } // 录制层结束

        // 4) 移动液态玻璃透镜气泡 + 拖尾（内容上层，只绘制，不挂手势/语义）
        if (useGlass && hasValidBarSize && bubbleActive) {
            Box(
                Modifier
                    .zIndex(1f)
                    .height(GlassTokens.BottomBarHeight)
                    .fillMaxWidth()
            ) {
                // 4a) 拖尾小液滴（在主气泡下层）：按离目标的页签距离 + 速度滞后。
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

                // 4b) 上层透镜气泡：采 barBackdrop 本地坐标（胶囊玻璃 + 图标文字），
                // 真实折射/放大经过的页签图标；用 layout offset 定位，保证采样坐标对齐。
                Box(
                    Modifier
                        .size(GlassTokens.BottomBarBubbleSize)
                        .offset {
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
                            val x = if (centerX.isFinite()) {
                                centerX - bubbleDiameterPx / 2f
                            } else {
                                0f
                            }
                            IntOffset(
                                x.roundToInt(),
                                ((barHeightPx - bubbleDiameterPx) / 2f).roundToInt(),
                            )
                        }
                        .drawBackdrop(
                            backdrop = barBackdrop,
                            shape = { capsuleShape },
                            // Kyant 官方要求：缩放/透明度放进 layerBlock，不能放外层 graphicsLayer，
                            // 否则采样 backdrop 会跟着缩放/偏移，出现错位重影。
                            layerBlock = {
                                val activity = dampedDragAnimation.pressProgress.safeUnit()
                                val motion = (dampedDragAnimation.targetValue - dampedDragAnimation.value)
                                    .takeIf { it.isFinite() } ?: 0f
                                val speed = dampedDragAnimation.velocity
                                    .takeIf { it.isFinite() } ?: 0f
                                val screenMotion = if (isLtr) motion else -motion
                                val screenSpeed = if (isLtr) speed else -speed
                                val stretch = (
                                    1f +
                                        abs(screenMotion) *
                                        RomiTokens.Motion.GlassBottomBar.BubbleStretchPerTab +
                                        abs(screenSpeed) *
                                        RomiTokens.Motion.GlassBottomBar.BubbleStretchPerVelocity
                                    ).coerceIn(
                                    1f,
                                    1f + RomiTokens.Motion.GlassBottomBar.BubbleStretchMax,
                                )
                                val baseScale = lerpSafe(bubbleRestScale, 1f, activity)
                                val squash = 1f - (stretch - 1f) * 0.28f
                                scaleX = baseScale * stretch
                                scaleY = baseScale * squash
                                alpha = activity
                            },
                            effects = {
                                val motion = (
                                    dampedDragAnimation.targetValue - dampedDragAnimation.value
                                    ).takeIf { it.isFinite() } ?: 0f
                                val speed = dampedDragAnimation.velocity
                                    .takeIf { it.isFinite() } ?: 0f
                                val energy = (
                                    abs(motion) * 0.55f + abs(speed) * 0.30f
                                    ).coerceIn(0f, 1f)
                                bubbleLens(
                                    refractionHeight = bubbleDiameterPx * 0.38f,
                                    refractionAmount = bubbleDiameterPx * 0.18f,
                                    chromaticAberration = lerpSafe(
                                        GlassTokens.BubbleChromaticRest.safeUnit(),
                                        GlassTokens.BubbleChromaticPress.safeUnit(),
                                        energy,
                                    ),
                                )
                            },
                            highlight = {
                                Highlight.Default.copy(alpha = 0.68f)
                            },
                            shadow = { NoDropShadow },
                            onDrawSurface = {
                                drawRect(bubbleSurfaceTint)
                                drawRect(bubbleSurfaceHighlight)
                            },
                        )
                )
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

// 4.7.25：不投影的透明阴影。Kyant drawBackdrop 默认 Shadow.Default，
// 首帧阴影 mask 未就绪时会露出一圈比胶囊大的直角灰色矩形；底栏设计
// 本就不要灰影，显式传透明阴影彻底关掉。
private val NoDropShadow = Shadow(
    radius = 0.dp,
    offset = DpOffset.Zero,
    color = Color.Transparent,
    alpha = 0f,
    blendMode = BlendMode.SrcOver,
)

// 4.7.23 闪退修复：数值兜底工具。
// NaN 会穿透 `<= 0` / `coerceIn` 等比较（返回 false / 原样返回），必须先 isFinite。
private fun Float.safeUnit(): Float = if (isFinite()) coerceIn(0f, 1f) else 0f

private fun lerpSafe(a: Float, b: Float, fraction: Float): Float {
    if (!a.isFinite() || !b.isFinite()) return if (a.isFinite()) a else 0f
    val t = fraction.safeUnit()
    val v = a + (b - a) * t
    return if (v.isFinite()) v.coerceIn(minOf(a, b), maxOf(a, b)) else a
}
