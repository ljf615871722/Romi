/*
 * Ported from Kyant0/AndroidLiquidGlass (kmp branch), Apache-2.0.
 * Copyright 2025 Kyant.
 * Source: app/src/commonMain/kotlin/com/kyant/backdrop/catalog/components/LiquidBottomTabs.kt
 *
 * 枫漫 p59 适配（结构/参数其余逐行同官方，差异全列 NOTES.md）：
 * - 包名改到 ui.home.liquid；Capsule -> RoundedCornerShape(percent = 50)。
 * - accent 官方蓝 -> 雾玫瑰（GlassTokens.RosePrimary / RosePrimaryDark）；
 *   containerColor 保留官方 FAFAFA/121212 @ 0.4。
 * - 尺寸等比：栏高 64 -> 58、指示器/副本行 56 -> 50（GlassTokens），
 *   padding 横 4 不变；pressedScale 78/56 -> 70/50 = 1.4（同量级，
 *   泡鼓起 70dp 溢出 58 栏上下各约 6dp）。
 * - isLightTheme 不看系统深色、看 App 主题 surface 亮度（Boss 在
 *   App 里切深浅色时栏面/accent 跟着翻，官方 catalog 无此需求）。
 * - 角标开关：副本 Row 额外 provide LocalLiquidBottomTabShowsBadge=false。
 * - SDK < 33 降级：lens/RuntimeShader 不可用，壳与泡改静态半透明面，
 *   DampedDragAnimation 运动（拖动/鼓起/吸附）原样保留；
 *   combinedBackdrop 因此提前 remember（官方写在指示器 modifier 里）。
 * - 4.7.18（Step 1）：单内容层结构（玻璃分层：胶囊玻璃/指示器玻璃/
 *   唯一内容 Row/透明手势层），删染色副本与裁剪。
 * - 4.7.19（Step 2）：指示器 Box 内叠一层 Canvas 边缘棱镜带
 *   （1.25dp sweep 渐变细边，随指示器缩放/位移，不采样内容）。
 * - 4.7.22：底栏胶囊磨砂调参 blur 18dp / tint 0.6（token 改值）。
 * - 4.7.23：指示器改 BubbleLens（Kyant runtimeShader 边缘 7-tap 色散
 *   + 静止基础折射/高光），真折射气泡；SDK33+ 撤掉 Canvas 棱镜描边，
 *   仅 SDK<33 静态降级保留。
 * - 4.7.26：点按 Tab 加一次性"肥皂泡"反馈（泡体+高光内圈+小水珠，
 *   覆盖在内容层之上画、不采样不碰单内容层）；气泡只是纯绘制，不参与
 *   手势，拖拽超过 touchSlop 不触发。选中实心玫瑰图标在 HomeScreen。
 */
package eu.kanade.tachiyomi.ui.home.liquid

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import eu.kanade.presentation.theme.GlassTokens
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.sign
import kotlin.math.abs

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

    // SDK < 33 无 RuntimeShader：静态半透明壳 + 运动保留（见文件头）。
    val useGlass = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val capsuleShape = RoundedCornerShape(percent = 50)
    // 4.7.25：底栏实测尺寸；首帧未量出宽高前不画任何 drawBackdrop 玻璃层，
    // 避免 Kyant 外扩采样层（lens padding）在尺寸未就绪时以直角矩形漏出。
    var barSize by remember { mutableStateOf(IntSize.Zero) }
    val hasValidBarSize = barSize.width > 0 && barSize.height > 0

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
        // 高光层 Row 的绘制坐标从外框算起，内容区四周有 4dp padding，
        // 计算高光圆心时要补回来（否则比选中格中心偏左 4dp）。
        val edgePaddingPx = with(density) { 4.dp.toPx() }

        val offsetAnimation = remember { Animatable(0f) }
        val panelOffset by remember(density) {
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

        var currentIndex by remember(selectedTabIndex) {
            mutableIntStateOf(selectedTabIndex())
        }

        // 4.7.26：点按肥皂泡状态。progress 1f = 空闲不画；每次点按从 0 跑到 1。
        val tapBubbleProgress = remember { Animatable(1f) }
        var tapBubbleCenter by remember { mutableStateOf(Offset.Unspecified) }
        var tapBubbleSeq by remember { mutableIntStateOf(0) }
        LaunchedEffect(tapBubbleSeq) {
            if (tapBubbleSeq > 0) {
                tapBubbleProgress.snapTo(0f)
                tapBubbleProgress.animateTo(1f, tween(520, easing = EaseOut))
            }
        }

        val dampedDragAnimation = remember(animationScope) {
            DampedDragAnimation(
                animationScope = animationScope,
                initialValue = selectedTabIndex().toFloat(),
                valueRange = 0f..(tabsCount - 1).toFloat(),
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                // 4.7.26：按住鼓起的气泡放大一点（70 -> 76dp，参考视频泡感更明显）。
                pressedScale = 76f / 50f,
                onDragStarted = {},
                onDragStopped = {
                    val targetIndex = targetValue.fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
                    currentIndex = targetIndex
                    animateToValue(targetIndex.toFloat())
                    animationScope.launch {
                        offsetAnimation.animateTo(
                            0f,
                            spring(1f, 300f, 0.5f)
                        )
                    }
                },
                onDrag = { _, dragAmount ->
                    if (dragAmount.x.isFinite()) {
                        val nextValue = (targetValue + dragAmount.x / tabWidth * if (isLtr) 1f else -1f)
                        if (nextValue.isFinite()) {
                            updateValue(nextValue.fastCoerceIn(0f, (tabsCount - 1).toFloat()))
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
                    onTabSelected(index)
                }
        }

        val interactiveHighlight = remember(animationScope, isLtr, tabWidth, edgePaddingPx) {
            InteractiveHighlight(
                animationScope = animationScope,
                position = { size, offset ->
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

        // 2026-12-16 Boss：单内容层结构（防止重影的根本改法）。
        // 从下到上：胶囊玻璃 → 指示器玻璃 → 唯一的内容 Row → 透明手势层。
        // 图标/文字只画一份，始终在玻璃之上，不进任何折射/模糊/裁剪副本。

        // 1) 胶囊玻璃（只画玻璃，不挂内容；去掉点按整行放大，避免内容错位）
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
                                vibrancy()
                                blur(GlassTokens.LiquidGlassBlur.toPx())
                                lens(
                                    GlassTokens.LiquidGlassLens.toPx(),
                                    GlassTokens.LiquidGlassLens.toPx(),
                                )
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

        // 2) 指示器玻璃（只画玻璃；位置/缩放/折射沿用原参数）
        Box(
            Modifier
                .padding(horizontal = 4f.dp)
                .graphicsLayer {
                    val rawValue = dampedDragAnimation.value
                        .takeIf { it.isFinite() }
                        ?.coerceIn(0f, (tabsCount - 1).coerceAtLeast(0).toFloat())
                        ?: 0f
                    val layerWidth = if (size.width.isFinite()) size.width else 0f
                    val tx = if (isLtr) {
                        rawValue * tabWidth + panelOffset
                    } else {
                        layerWidth - (rawValue + 1f) * tabWidth + panelOffset
                    }
                    translationX = if (tx.isFinite()) tx else 0f
                }
                .then(
                    when {
                        useGlass && hasValidBarSize -> Modifier.drawBackdrop(
                            backdrop = backdrop,
                            shape = { capsuleShape },
                            effects = {
                                // 4.7.23 闪退修复：progress/位移/色散全部先过 isFinite
                                // 与 coerceIn，任何 NaN 都回落安全值，不再流进 shader 和圆角计算。
                                val progress = dampedDragAnimation.pressProgress.safeUnit()
                                // 4.7.23 玻璃气泡（路线 A）：静止也有微小折射 + 边缘光谱色散，
                                // 按住时折射/色散增强；全部只作用于玻璃采样，内容层仍是唯一一份。
                                val restHeight = GlassTokens.BubbleRestRefractionHeight.toPx().safeNonNegative()
                                val pressHeight = GlassTokens.BubblePressRefractionHeight.toPx().safeNonNegative()
                                val restAmount = GlassTokens.BubbleRestRefractionAmount.toPx().safeNonNegative()
                                val pressAmount = GlassTokens.BubblePressRefractionAmount.toPx().safeNonNegative()
                                val lensHeight = lerpSafe(restHeight, pressHeight, progress)
                                val lensAmount = lerpSafe(restAmount, pressAmount, progress)
                                val chromatic = lerpSafe(
                                    GlassTokens.BubbleChromaticRest.safeUnit(),
                                    GlassTokens.BubbleChromaticPress.safeUnit(),
                                    progress,
                                )
                                bubbleLens(
                                    refractionHeight = lensHeight,
                                    refractionAmount = lensAmount,
                                    chromaticAberration = chromatic,
                                )
                            },
                            highlight = {
                                val progress = dampedDragAnimation.pressProgress.safeUnit()
                                val restAlpha = GlassTokens.BubbleHighlightRestAlpha.safeUnit()
                                val alpha = lerpSafe(restAlpha, 1f, progress).coerceIn(0f, 1f)
                                Highlight.Default.copy(alpha = alpha)
                            },
                            // 2026-12-15 Boss：点按/切换底栏不要交互阴影（灰影），
                            // 去掉官方 pressed shadow / innerShadow，只保留玻璃高光与折射。
                            // 4.7.25：此前只省了参数、Kyant 默认阴影仍生效，这里显式关死。
                            shadow = { NoDropShadow },
                            layerBlock = {
                                applyDampedDragScale(dampedDragAnimation)
                            },
                            onDrawSurface = {
                                val progress = dampedDragAnimation.pressProgress.safeUnit()
                                drawRect(
                                    if (isLightTheme) Color.Black.copy(0.1f)
                                    else Color.White.copy(0.1f),
                                    alpha = (1f - progress).coerceIn(0f, 1f)
                                )
                                drawRect(Color.Black.copy(alpha = (0.03f * progress).coerceIn(0f, 1f)))
                            }
                        )
                        // 首帧尺寸未就绪：玻璃层先不画。
                        useGlass -> Modifier
                        else -> Modifier
                            .graphicsLayer {
                                applyDampedDragScale(dampedDragAnimation)
                            }
                            .background(
                                if (isLightTheme) {
                                    GlassTokens.RoseContainer.copy(alpha = 0.55f)
                                } else {
                                    GlassTokens.RoseContainerDark.copy(alpha = 0.55f)
                                },
                                capsuleShape
                            )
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
                .height(GlassTokens.BottomBarIndicatorHeight)
                .fillMaxWidth(1f / tabsCount)
        ) {
            // 4.7.23：SDK 33+ 已由 bubbleLens 真折射边缘色散，4.7.19 的
            // Canvas 棱镜描边撤下（避免描边 + 折射双彩虹）；仅 SDK<33 无
            // 着色器降级路径继续保留这圈静态彩边。
            if (!useGlass) {
                Canvas(Modifier.matchParentSize()) {
                    val press = dampedDragAnimation.pressProgress.safeUnit()
                    val rawSpeed = dampedDragAnimation.velocity / 600f
                    val speedFactor = if (rawSpeed.isFinite()) rawSpeed.fastCoerceIn(0f, 1f) else 0f
                    val baseAlpha = if (isLightTheme) {
                        GlassTokens.PrismBandAlphaLight.safeUnit()
                    } else {
                        GlassTokens.PrismBandAlphaDark.safeUnit()
                    }
                    val alpha = (baseAlpha + press * 0.18f + speedFactor * 0.10f)
                        .takeIf { it.isFinite() }?.fastCoerceIn(0f, 0.95f) ?: 0f
                    val band = GlassTokens.PrismBandWidth.toPx().safeNonNegative()
                    val inset = band / 2f
                    val bandWidth = size.width - band
                    val bandHeight = size.height - band
                    if (band.isFinite() && band > 0f &&
                        bandWidth.isFinite() && bandHeight.isFinite() &&
                        bandWidth > 0f && bandHeight > 0f
                    ) {
                        drawRoundRect(
                            brush = Brush.sweepGradient(
                                colors = GlassTokens.PrismBandColors.map { it.copy(alpha = alpha) },
                                center = Offset(size.width / 2f, size.height / 2f)
                            ),
                            topLeft = Offset(inset, inset),
                            size = Size(bandWidth, bandHeight),
                            cornerRadius = CornerRadius(bandHeight / 2f),
                            style = Stroke(width = band)
                        )
                    }
                }
            }
        }

        // 3) 唯一内容层：图标/文字只画这一次，在玻璃之上、不进任何采样
        Row(
            Modifier
                .graphicsLayer {
                    translationX = panelOffset
                }
                .height(GlassTokens.BottomBarIndicatorHeight)
                .fillMaxWidth()
                // 4.7.26：初始轮次旁听按下/抬起（不消费事件，不影响子项 clickable 与
                // 拖拽手势），位移未超过 touchSlop 才算一次点按，在触点冒肥皂泡。
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val start = down.position
                        var moved = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val dx = change.position.x - start.x
                            val dy = change.position.y - start.y
                            val dist = kotlin.math.hypot(dx.toDouble(), dy.toDouble())
                            if (!dist.isNaN() && dist > viewConfiguration.touchSlop) moved = true
                        }
                        if (!moved && start.x.isFinite() && start.y.isFinite()) {
                            tapBubbleCenter = start
                            tapBubbleSeq++
                        }
                    }
                }
                .padding(horizontal = 4f.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )

        // 4.7.26：肥皂泡覆盖层（画在内容层之上，纯 Canvas 不参与布局/手势）。
        Canvas(Modifier.matchParentSize()) {
            val raw = tapBubbleProgress.value
            val center = tapBubbleCenter
            if (!raw.isFinite() || raw <= 0f || raw >= 1f) return@Canvas
            if (!center.x.isFinite() || !center.y.isFinite()) return@Canvas
            val p = raw.coerceIn(0f, 1f)
            val heightPx = size.height
            if (!heightPx.isFinite() || heightPx <= 0f) return@Canvas
            // 内容 Row 垂直居中于 58dp 胶囊里，触点坐标是 Row 局部坐标，补回顶边距。
            val rowInset = ((heightPx - GlassTokens.BottomBarIndicatorHeight.toPx()) / 2f)
                .takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
            val c = Offset(center.x, center.y + rowInset)
            if (!c.x.isFinite() || !c.y.isFinite()) return@Canvas

            val expand = 1f - (1f - p) * (1f - p)
            val radius = (13f + 18f * expand).dp.toPx()
            if (!radius.isFinite() || radius <= 0f) return@Canvas
            val fadeIn = (p / 0.12f).coerceIn(0f, 1f)
            val fadeOut = (1f - ((p - 0.45f) / 0.55f).coerceIn(0f, 1f))
            val alpha = (fadeIn * fadeOut).coerceIn(0f, 1f)
            if (alpha <= 0f) return@Canvas

            val rose = if (isLightTheme) GlassTokens.RosePrimary else GlassTokens.RosePrimaryDark
            // 泡体：淡白+极淡玫瑰
            drawCircle(
                color = Color.White.copy(alpha = (if (isLightTheme) 0.26f else 0.10f) * alpha),
                radius = radius,
                center = c,
            )
            drawCircle(
                color = rose.copy(alpha = 0.07f * alpha),
                radius = radius,
                center = c,
            )
            // 外圈玫瑰描边 + 内圈高光
            drawCircle(
                color = rose.copy(alpha = 0.42f * alpha),
                radius = radius,
                center = c,
                style = Stroke(width = 1.5f.dp.toPx()),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.62f * alpha),
                radius = radius * 0.86f,
                center = c,
                style = Stroke(width = 1f.dp.toPx()),
            )
            // 小水珠：泡右下角伴随，随泡向外散一点
            val dropRadius = radius * 0.20f
            val dropCenter = Offset(c.x + radius * 0.84f, c.y + radius * 0.44f)
            if (dropRadius.isFinite() && dropRadius > 0f && dropCenter.x.isFinite() && dropCenter.y.isFinite()) {
                drawCircle(
                    color = rose.copy(alpha = 0.12f * alpha),
                    radius = dropRadius,
                    center = dropCenter,
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.34f * alpha),
                    radius = dropRadius,
                    center = dropCenter,
                )
                drawCircle(
                    color = rose.copy(alpha = 0.45f * alpha),
                    radius = dropRadius,
                    center = dropCenter,
                    style = Stroke(width = 1f.dp.toPx()),
                )
            }
        }

        // 4) 透明手势层：只保留指示器范围的拖拽/点按，不参与绘制
        Box(
            Modifier
                .padding(horizontal = 4f.dp)
                .graphicsLayer {
                    val rawValue = dampedDragAnimation.value
                        .takeIf { it.isFinite() }
                        ?.coerceIn(0f, (tabsCount - 1).coerceAtLeast(0).toFloat())
                        ?: 0f
                    val layerWidth = if (size.width.isFinite()) size.width else 0f
                    val tx = if (isLtr) {
                        rawValue * tabWidth + panelOffset
                    } else {
                        layerWidth - (rawValue + 1f) * tabWidth + panelOffset
                    }
                    translationX = if (tx.isFinite()) tx else 0f
                }
                .then(interactiveHighlight.gestureModifier)
                .then(dampedDragAnimation.modifier)
                .height(GlassTokens.BottomBarIndicatorHeight)
                .fillMaxWidth(1f / tabsCount)
        )
    }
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

private fun Float.safeNonNegative(): Float = if (isFinite()) coerceAtLeast(0f) else 0f

private fun lerpSafe(a: Float, b: Float, fraction: Float): Float {
    if (!a.isFinite() || !b.isFinite()) return if (a.isFinite()) a else 0f
    val t = fraction.safeUnit()
    val v = a + (b - a) * t
    return if (v.isFinite()) v.coerceIn(minOf(a, b), maxOf(a, b)) else a
}

private fun GraphicsLayerScope.applyDampedDragScale(animation: DampedDragAnimation) {
    val baseScaleX = scaleX.takeIf { it.isFinite() }?.coerceIn(0.25f, 3f) ?: 1f
    val baseScaleY = scaleY.takeIf { it.isFinite() }?.coerceIn(0.25f, 3f) ?: 1f
    val velocity = (animation.velocity / 10f)
        .takeIf { it.isFinite() }
        ?.coerceIn(-1f, 1f)
        ?: 0f
    val squeezeX = (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
    val squeezeY = (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
    val denomX = (1f - squeezeX).coerceAtLeast(0.1f)
    val denomY = (1f - squeezeY).coerceAtLeast(0.1f)
    scaleX = (baseScaleX / denomX).takeIf { it.isFinite() }?.coerceIn(0.25f, 3f) ?: 1f
    scaleY = (baseScaleY * denomY).takeIf { it.isFinite() }?.coerceIn(0.25f, 3f) ?: 1f
}
