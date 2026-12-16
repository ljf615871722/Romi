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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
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
    val accentColor =
        if (isLightTheme) GlassTokens.RosePrimary
        else GlassTokens.RosePrimaryDark
    val containerColor = GlassTokens.liquidGlassContainerColor(isLightTheme)

    // SDK < 33 无 RuntimeShader：静态半透明壳 + 运动保留（见文件头）。
    val useGlass = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val capsuleShape = RoundedCornerShape(percent = 50)

    val tabsBackdrop = rememberLayerBackdrop()
    val combinedBackdrop = rememberCombinedBackdrop(backdrop, tabsBackdrop)

    BoxWithConstraints(
        modifier,
        contentAlignment = Alignment.CenterStart
    ) {
        val density = LocalDensity.current
        val tabWidth = with(density) {
            (constraints.maxWidth.toFloat() - 8f.dp.toPx()) / tabsCount
        }
        // 高光层 Row 的绘制坐标从外框算起，内容区四周有 4dp padding，
        // 计算高光圆心时要补回来（否则比选中格中心偏左 4dp）。
        val edgePaddingPx = with(density) { 4.dp.toPx() }

        val offsetAnimation = remember { Animatable(0f) }
        val panelOffset by remember(density) {
            derivedStateOf {
                val fraction = (offsetAnimation.value / constraints.maxWidth).fastCoerceIn(-1f, 1f)
                with(density) {
                    4f.dp.toPx() * fraction.sign * EaseOut.transform(abs(fraction))
                }
            }
        }

        val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
        val animationScope = rememberCoroutineScope()

        var currentIndex by remember(selectedTabIndex) {
            mutableIntStateOf(selectedTabIndex())
        }

        val dampedDragAnimation = remember(animationScope) {
            DampedDragAnimation(
                animationScope = animationScope,
                initialValue = selectedTabIndex().toFloat(),
                valueRange = 0f..(tabsCount - 1).toFloat(),
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = 70f / 50f,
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
                    updateValue(
                        (targetValue + dragAmount.x / tabWidth * if (isLtr) 1f else -1f)
                            .fastCoerceIn(0f, (tabsCount - 1).toFloat())
                    )
                    animationScope.launch {
                        offsetAnimation.snapTo(offsetAnimation.value + dragAmount.x)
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
                    val raw = (dampedDragAnimation.value + 0.5f) * tabWidth
                    Offset(
                        if (isLtr) {
                            edgePaddingPx + raw + panelOffset
                        } else {
                            size.width - edgePaddingPx - raw + panelOffset
                        },
                        size.height / 2f
                    )
                }
            )
        }

        Row(
            Modifier
                .graphicsLayer {
                    translationX = panelOffset
                }
                .then(
                    if (useGlass) {
                        Modifier.drawBackdrop(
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
                            layerBlock = {
                                val progress = dampedDragAnimation.pressProgress
                                val scale = lerp(1f, 1f + 16f.dp.toPx() / size.width, progress)
                                scaleX = scale
                                scaleY = scale
                            },
                            onDrawSurface = { drawRect(containerColor) }
                        )
                    } else {
                        Modifier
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
                .padding(4f.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )

        CompositionLocalProvider(
            LocalLiquidBottomTabScale provides {
                // 2026-12-16 Boss：染色副本缩小到 1.08 倍，避免压出双份字边轮廓。
                lerp(1f, 1.08f, dampedDragAnimation.pressProgress)
            },
            LocalLiquidBottomTabShowsBadge provides false
        ) {
            Row(
                Modifier
                    .clearAndSetSemantics {}
                    .alpha(0f)
                    .then(
                        if (useGlass) {
                            Modifier
                                .layerBackdrop(tabsBackdrop)
                                .graphicsLayer {
                                    translationX = panelOffset
                                }
                                .drawBackdrop(
                                    backdrop = backdrop,
                                    shape = { capsuleShape },
                                    effects = {
                                        val progress = dampedDragAnimation.pressProgress
                                        vibrancy()
                                        blur(GlassTokens.LiquidGlassBlur.toPx())
                                        lens(
                                            GlassTokens.LiquidGlassLens.toPx() * progress,
                                            GlassTokens.LiquidGlassLens.toPx() * progress,
                                        )
                                    },
                                    highlight = {
                                        val progress = dampedDragAnimation.pressProgress
                                        Highlight.Default.copy(alpha = progress)
                                    },
                                    onDrawSurface = { drawRect(containerColor) }
                                )
                        } else {
                            Modifier
                        }
                    )
                    .then(interactiveHighlight.modifier)
                    .height(GlassTokens.BottomBarIndicatorHeight)
                    .fillMaxWidth()
                    .padding(horizontal = 4f.dp)
                    .graphicsLayer(colorFilter = ColorFilter.tint(accentColor)),
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }

        Box(
            Modifier
                .padding(horizontal = 4f.dp)
                .graphicsLayer {
                    translationX =
                        if (isLtr) dampedDragAnimation.value * tabWidth + panelOffset
                        else size.width - (dampedDragAnimation.value + 1f) * tabWidth + panelOffset
                }
                .then(interactiveHighlight.gestureModifier)
                .then(dampedDragAnimation.modifier)
                .then(
                    if (useGlass) {
                        Modifier.drawBackdrop(
                            backdrop = combinedBackdrop,
                            shape = { capsuleShape },
                            effects = {
                                val progress = dampedDragAnimation.pressProgress
                                lens(
                                    6f.dp.toPx() * progress,
                                    8f.dp.toPx() * progress,
                                    chromaticAberration = true
                                )
                            },
                            highlight = {
                                val progress = dampedDragAnimation.pressProgress
                                Highlight.Default.copy(alpha = progress)
                            },
                            // 2026-12-15 Boss：点按/切换底栏不要交互阴影（灰影），
                            // 去掉官方 pressed shadow / innerShadow，只保留玻璃高光与折射。
                            layerBlock = {
                                scaleX = dampedDragAnimation.scaleX
                                scaleY = dampedDragAnimation.scaleY

                                val velocity = dampedDragAnimation.velocity / 10f
                                scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                                scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                            },
                            onDrawSurface = {
                                val progress = dampedDragAnimation.pressProgress
                                drawRect(
                                    if (isLightTheme) Color.Black.copy(0.1f)
                                    else Color.White.copy(0.1f),
                                    alpha = 1f - progress
                                )
                                drawRect(Color.Black.copy(alpha = 0.03f * progress))
                            }
                        )
                    } else {
                        Modifier
                            .graphicsLayer {
                                scaleX = dampedDragAnimation.scaleX
                                scaleY = dampedDragAnimation.scaleY

                                val velocity = dampedDragAnimation.velocity / 10f
                                scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                                scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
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
        )
    }
}
