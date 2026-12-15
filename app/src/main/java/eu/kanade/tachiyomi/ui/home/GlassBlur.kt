package eu.kanade.tachiyomi.ui.home

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.rememberHazeState
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import eu.kanade.presentation.theme.GlassTokens

/**
 * Fork (personal use, V3/V3.4): real backdrop blur + liquid glass for the bottom bar.
 *
 * V3: [glassBlur] — Haze 2 backdrop blur (Apache-2.0, Maven Central).
 * V3.4: [glassLiquid] — Haze's official `haze-glass` material, which adds the
 * edge refraction / rim highlight / chromatic aberration seen in BiliPai's
 * screenshot. Optics parameters mirror BiliPai's BALANCED tuning
 * (blur 4dp, refraction 24dp, surfaceAlpha 0.40, whiteOverlay 0.04, vibrancy).
 * BiliPai itself is GPLv3 so no of its code was copied — this uses only the
 * Apache-2.0 Haze library APIs, same version already in the fork.
 *
 * V4.7: [glassBlur] 新增 [surfaceAlpha] 参数。原来内部把底色写死成 0.55，
 * 底栏没法把胶囊压成“深色玻璃”就只能再叠一层 0.55 深色罩，结果模糊被糊死、
 * 浅色页上看起来像一块灰色塑料板（V4.6.8 的病症）。现在底色不透明度由调用方
 * 决定：底栏传 0.80 得到深色玻璃，其余玻璃面沿用默认 0.55，行为不变。
 *
 * Real blur/refraction only works on Android 12+ (API 31). Below that the
 * modifiers fall back to the V2 translucent pill so older phones keep working.
 */
@Composable
fun rememberGlassHazeState(): HazeState = rememberHazeState()

/**
 * Fork V4.7: CompositionLocal carrying the home HazeState down to top bars,
 * so AppBar can blur content scrolling underneath it without every caller
 * threading a HazeState through. Default null = opaque bar (V4.1 behavior).
 * Same pattern as BiliPai v0.11.6's AdaptiveChrome.kt (LocalAdaptiveScaffoldHaze).
 */
val LocalGlassHazeState: ProvidableCompositionLocal<HazeState?> =
    compositionLocalOf { null }

/**
 * p62 顶栏 overlay 化（Boss 批准，修 p60 自采样闪退的结构版）：
 * 记录层下沉到各 tab 屏 Scaffold 的 content 区（顶栏在 topBar
 * 槽、是 content 的兄弟节点，天然在记录层外，同底栏官方结构），
 * 顶栏与底栏共用同一份 contentBackdrop 采样，一屏一引擎。
 *
 * 防自采样靠结构、不是靠自觉：
 * - [LocalGlassContentBackdrop] 由 HomeScreen 提供给整个 tabContent，
 *   只用于「录制」：各屏 content 区 Modifier.glassContentBackdrop()
 *   把自己录进去。内容子树里读不到采样入口。
 * - [LocalGlassBackdrop] 只由 [GlassTopBarBackdrop] 在各屏 topBar
 *   槽内 provide，AppBar 读它走 Kyant 玻璃。content 内的
 *   AppBar/弹窗/底 sheet 永远读到 null，走 Haze/实色旧路，
 *   不可能在记录层内采同一层（p60 4.6.98 闪退根因封死）。
 * 禁止在 content 子树内 provide LocalGlassBackdrop。
 */
val LocalGlassContentBackdrop: ProvidableCompositionLocal<LayerBackdrop?> =
    compositionLocalOf { null }

val LocalGlassBackdrop: ProvidableCompositionLocal<Backdrop?> =
    compositionLocalOf { null }

/** 各 tab 屏 content 区录制入口：无主页 backdrop 时原样返回。 */
@Composable
fun Modifier.glassContentBackdrop(): Modifier {
    val backdrop = LocalGlassContentBackdrop.current ?: return this
    return this.layerBackdrop(backdrop)
}

/** 只许包各屏 Scaffold 的 topBar 槽内容（记录层外 overlay）。 */
@Composable
fun GlassTopBarBackdrop(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalGlassBackdrop provides LocalGlassContentBackdrop.current,
    ) {
        content()
    }
}

/**
 * p62 玻璃顶栏（Kyant，p60 配方）：磨砂主导（blur 20dp）+ 轻折射
 * （lens 12dp）+ vibrancy，滚动时封面从栏后滑过被模糊折射。
 * 渐进过渡（vivo 思路）：栏面 tint 自上而下渐淡，底边融进
 * 内容不硬切；底边一线雾玫瑰作点缀。tint 浅 0.55 / 深 0.70，
 * 极端封面（纯黑/纯白）下标题对比度 ≥4.5（verify 镜像测算）。
 * SDK < 33 无 RuntimeShader：静态半透明面（同底栏降级口径）。
 */
fun Modifier.glassTopBar(
    backdrop: Backdrop,
    tint: Color,
    isLightTheme: Boolean,
): Modifier {
    val tintAlpha = if (isLightTheme) {
        GlassTokens.TopBarTintAlphaLight
    } else {
        GlassTokens.TopBarTintAlphaDark
    }
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return this.background(tint.copy(alpha = 0.85f))
    }
    val rose = if (isLightTheme) GlassTokens.RosePrimary else GlassTokens.RosePrimaryDark
    return this.drawBackdrop(
        backdrop = backdrop,
        shape = { RoundedCornerShape(0.dp) },
        effects = {
            vibrancy()
            blur(GlassTokens.TopBarBlur.toPx())
            lens(GlassTokens.TopBarLens.toPx(), GlassTokens.TopBarLens.toPx())
        },
        onDrawSurface = {
            drawRect(tint.copy(alpha = tintAlpha))
            // 渐进：顶部多压一层 tint 向下渐淡，底边融进内容。
            drawRect(
                brush = Brush.verticalGradient(
                    0f to tint.copy(alpha = 0.25f),
                    1f to Color.Transparent,
                ),
            )
            // 顶部高光（frostedTopHighlight 同配方，白 @0.10 渐隐）。
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.10f),
                    0.35f to Color.Transparent,
                ),
            )
            // 雾玫瑰底边线（点缀，只这一处）。
            drawRect(
                color = rose.copy(alpha = GlassTokens.TopBarRoseHairlineAlpha),
                topLeft = Offset(0f, size.height - 1.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx()),
            )
        },
    )
}

/**
 * p71 顶栏右上玻璃胶囊组（vivo 相册式，Boss 截图）：
 * 右侧图标收进一个胶囊。胶囊与顶栏同在 topBar 槽、
 * 记录层外 overlay，采同一 contentBackdrop（单引擎
 * Kyant），绝不进 content 记录层自采样（4.6.98 教训）。
 * 尺寸按枫漫：高 48dp 与触摸区同高，不照搬相册大
 * 胶囊；小面 blur/lens 各 8dp 收窄边缘衰减带防内框
 * （p66 教训），tint 叠在顶栏玻璃上只加一档，雾玫瑰
 * 面雾 + 全周描边克制。SDK<33 静态半透明胶囊降级。
 */
fun Modifier.glassActionCapsule(
    backdrop: Backdrop,
    tint: Color,
    isLightTheme: Boolean,
): Modifier {
    val shape = RoundedCornerShape(percent = 50)
    val rose = if (isLightTheme) GlassTokens.RosePrimary else GlassTokens.RosePrimaryDark
    val outlineAlpha = if (isLightTheme) {
        GlassTokens.TopBarCapsuleRoseOutlineAlphaLight
    } else {
        GlassTokens.TopBarCapsuleRoseOutlineAlphaDark
    }
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return this
            .background(tint.copy(alpha = 0.85f), shape)
            .drawBehind {
                drawRoundRect(
                    color = rose.copy(alpha = outlineAlpha),
                    cornerRadius = CornerRadius(size.height / 2f),
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
    }
    val tintAlpha = if (isLightTheme) {
        GlassTokens.TopBarCapsuleTintAlphaLight
    } else {
        GlassTokens.TopBarCapsuleTintAlphaDark
    }
    val mistAlpha = if (isLightTheme) {
        GlassTokens.TopBarCapsuleRoseMistAlphaLight
    } else {
        GlassTokens.TopBarCapsuleRoseMistAlphaDark
    }
    return this.drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            blur(GlassTokens.TopBarCapsuleBlur.toPx())
            lens(GlassTokens.TopBarCapsuleLens.toPx(), GlassTokens.TopBarCapsuleLens.toPx())
        },
        onDrawSurface = {
            drawRect(tint.copy(alpha = tintAlpha))
            drawRect(rose.copy(alpha = mistAlpha))
            // 顶部高光（与顶栏/菜单同配方，白 @0.10 渐隐）。
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.10f),
                    0.5f to Color.Transparent,
                ),
            )
            // 全周雾玫瑰描边（克制一线，含底弧）。
            drawRoundRect(
                color = rose.copy(alpha = outlineAlpha),
                cornerRadius = CornerRadius(size.height / 2f),
                style = Stroke(width = 1.dp.toPx()),
            )
        },
    )
}

/**
 * p68 独立窗短弹窗统一容器色：surfaceContainerHigh +
 * DialogTint（浅 0.85 / 深 0.88），与 AdaptiveSheet
 * 短弹窗同档。AlertDialog 等散落短弹窗一律读这里，
 * 不再默认实色/硬编码 alpha。长文本不读（实色）。
 */
@Composable
fun glassDialogContainerColor(): Color {
    val isLightTheme = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    return MaterialTheme.colorScheme.surfaceContainerHigh.copy(
        alpha = if (isLightTheme) {
            GlassTokens.DialogTintAlphaLight
        } else {
            GlassTokens.DialogTintAlphaDark
        },
    )
}

/**
 * p63 玻璃弹窗面（规范 §4.2 弹窗档）：同窗浮层传 [backdrop]
 * 走 Kyant 单引擎真采样（vibrancy + blur20 + lens16 + tint +
 * 顶部高光 + rim 高光 + 雾玫瑰顶边发丝线）；[backdrop] 为
 * null 或 SDK<33 走 §4.6 降级面（半透明 tint + 高光 + rim）。
 *
 * 禁止把 contentBackdrop 传进 Dialog/Popup 窗口内采样：
 * 独立窗口坐标系不同，Kyant 按 LayoutCoordinates 对齐会
 * 跨根抛错（对照实现需 try/catch 兜底才敢用），4.6.98
 * 自采样闪退的教训同类——结构上不许。AdaptiveSheet 等
 * Dialog 窗内只用降级面；真采样等弹窗 overlay 化再接。
 */
fun Modifier.glassDialogSurface(
    backdrop: Backdrop?,
    tint: Color,
    isLightTheme: Boolean,
    shape: Shape = RoundedCornerShape(GlassTokens.DialogCornerRadius),
    tintAlphaOverride: Float? = null,
    lensEnabled: Boolean = true,
    // p70：采样形与裁剪形分离。Kyant drawBackdrop 的
    // SDF/高光按「shape outline 铺满元素 bounds」算，
    // 把内缩的 InsetRoundedShape 传进去，玻璃面被算成
    // 大椭圆、底角圆弧不铺满（Boss 截图）。overscan
    // 菜单传铺满元素的标准 RoundedCornerShape 采样，
    // 可见形只由外层 clip(InsetRoundedShape) 决定，
    // 两形同心、玻璃面铺满裁剪形（含底弧）。
    backdropShape: Shape = shape,
    // p70 overscan 菜单全周描边：onDrawSurface 的顶边
    // rim/玫瑰线画在元素 y=0，被内缩 clip 裁掉，底弧
    // 更无描边，看着没铺满。传内缩量后按裁剪形同心
    // 画一圈 stroke（含底弧），随 reveal 形变走。
    outlineInsetPx: Float? = null,
    outlineCornerPx: Float = 0f,
    outlineRevealLeftPx: Float = 0f,
    outlineRevealBottomPx: Float = 0f,
): Modifier {
    val tintAlpha = tintAlphaOverride ?: if (isLightTheme) {
        GlassTokens.DialogTintAlphaLight
    } else {
        GlassTokens.DialogTintAlphaDark
    }
    val rose = if (isLightTheme) GlassTokens.RosePrimary else GlassTokens.RosePrimaryDark
    val rimAlpha = if (isLightTheme) {
        GlassTokens.DialogRimAlphaLight
    } else {
        GlassTokens.DialogRimAlphaDark
    }
    if (backdrop == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        // p68 三方核验：无模糊降级面不许用真采样档 tint
        // （0.68/0.78 压锐利内容吃字），强制抬到 0.88。
        val fallbackAlpha = maxOf(tintAlpha, GlassTokens.MenuTintAlpha)
        return this
            .clip(shape)
            .background(tint.copy(alpha = fallbackAlpha), shape)
            .drawBehind {
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.10f),
                        0.35f to Color.Transparent,
                    ),
                )
                drawRect(
                    color = rose.copy(alpha = GlassTokens.DialogRoseHairlineAlpha),
                    size = androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx()),
                )
            }
    }
    // p67：删 p66 tint 垫底（Boss 4.7.2 截图白框仍在，
    // inset 两版恒定约 24dp，与 blur/lens 改动无关，是
    // 采样面边缘衰减带；垫底只会把中心压得更白、框更
    // 明显）。菜单走 overscan 把衰减带推出裁剪外（见
    // GlassMenuOverlay），面层 tint 回全档保字。
    return this.drawBackdrop(
        backdrop = backdrop,
        shape = { backdropShape },
        effects = {
            vibrancy()
            blur(GlassTokens.DialogBlur.toPx())
            if (lensEnabled) {
                lens(GlassTokens.DialogLens.toPx(), GlassTokens.DialogLens.toPx())
            }
        },
        onDrawSurface = {
            drawRect(tint.copy(alpha = tintAlpha))
            // p70 菜单玫瑰雾：overscan 菜单（outlineInsetPx
            // 非空）面层叠雾玫瑰，粉要看得出但克制。
            if (outlineInsetPx != null) {
                drawRect(
                    rose.copy(
                        alpha = if (isLightTheme) {
                            GlassTokens.MenuRoseMistAlphaLight
                        } else {
                            GlassTokens.MenuRoseMistAlphaDark
                        },
                    ),
                )
            }
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.10f),
                    0.35f to Color.Transparent,
                ),
            )
            drawRect(
                color = Color.White.copy(alpha = rimAlpha),
                size = androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx()),
            )
            drawRect(
                color = rose.copy(alpha = GlassTokens.DialogRoseHairlineAlpha),
                topLeft = Offset(0f, 1.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx()),
            )
            // p70 全周描边与裁剪形同心同形（含底弧铺满），
            // 雾玫瑰发丝线，随 reveal 形变。
            if (outlineInsetPx != null) {
                val strokePx = 1.dp.toPx()
                val left = outlineInsetPx + outlineRevealLeftPx + strokePx / 2f
                val top = outlineInsetPx + strokePx / 2f
                val right = size.width - outlineInsetPx - strokePx / 2f
                val bottom = size.height - outlineInsetPx -
                    outlineRevealBottomPx - strokePx / 2f
                if (right > left && bottom > top) {
                    drawRoundRect(
                        color = rose.copy(
                            alpha = if (isLightTheme) {
                                GlassTokens.MenuRoseOutlineAlphaLight
                            } else {
                                GlassTokens.MenuRoseOutlineAlphaDark
                            },
                        ),
                        topLeft = Offset(left, top),
                        size = androidx.compose.ui.geometry.Size(
                            right - left,
                            bottom - top,
                        ),
                        cornerRadius = CornerRadius(
                            outlineCornerPx,
                            outlineCornerPx,
                        ),
                        style = Stroke(width = strokePx),
                    )
                }
            }
        },
    )
}

/**
 * p64：Dialog/Popup 窗口级模糊（FLAG_BLUR_BEHIND）已删。
 * Boss 4.7 真机：菜单打开整屏糊、双层错位。三方会诊
 * （Rumi+Gemini+DeepSeek）一致：该 flag 是窗口级，裁不到
 * 菜单/弹窗形状，vivo 上整屏糊。独立窗口又采不了 Kyant
 * backdrop，故弹窗/菜单走单层 tint 降级面（0.85-0.88
 * 透色不透形）；真局部模糊等 overlay 化进同窗再接
 * glassDialogSurface。禁止把 contentBackdrop 传进
 * Dialog/Popup（跨窗坐标抛错，4.6.98 教训）。
 */

/**
 * p65 菜单 overlay 化（Boss 要求一起做、不留下一工程）：
 * 溢出菜单不再走 DropdownMenu 独立 Popup 窗，改由 HomeScreen
 * 根层同窗 overlay 渲染（同底栏结构：记录层外、采同一份
 * contentBackdrop、单 Kyant 引擎），真透底模糊（blur14，
 * 透色不透形，vivo 相册菜单参考）。菜单在顶栏内渲染会被
 * TopAppBar 的 Surface clip 裁掉，故状态上提到主页根层，
 * AppBarActions 只报锚点矩形 + 菜单项。无 host 的屏
 * （详情/图源等）回落 p64 单层 DropdownMenu 降级面。
 * 防自采样：overlay 挂主页根 Box，content 记录层在各 tab
 * content 区内，菜单永远在记录层外（4.6.98 教训封死）。
 */
data class GlassMenuItem(
    val title: String,
    val icon: ImageVector? = null,
    val dividerBefore: Boolean = false,
    val onClick: () -> Unit,
)

class GlassMenuHostState {
    var items by mutableStateOf<List<GlassMenuItem>?>(null)
        private set
    var anchor by mutableStateOf(Rect.Zero)
        private set

    fun show(items: List<GlassMenuItem>, anchor: Rect) {
        this.items = items
        this.anchor = anchor
    }

    fun dismiss() {
        items = null
    }
}

val LocalGlassMenuHost: ProvidableCompositionLocal<GlassMenuHostState?> =
    compositionLocalOf { null }

@Composable
fun rememberGlassMenuHost(): GlassMenuHostState = remember { GlassMenuHostState() }


/**
 * p67 overscan + p69 形变裁剪形：元素比菜单大一圈，
 * outline 内缩回菜单矩形；展开/收回只动画 outline 的
 * 左/下内缩（从锚点右上液态长出），元素本身不缩放。
 * p69 根因：旧版 graphicsLayer scaleX/scaleY 缩放含
 * drawBackdrop 的整层，Kyant 采样坐标随层变换错位，
 * 菜单内出现封面重影双层（Boss 4.7.3 录屏逐帧）。
 * 裁剪形变不改变元素坐标，采样恒对齐、单层。
 */
private class InsetRoundedShape(
    private val insetPx: Float,
    private val cornerPx: Float,
    private val revealLeftPx: Float = 0f,
    private val revealBottomPx: Float = 0f,
) : Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val left = insetPx + revealLeftPx
        val top = insetPx
        val right = size.width - insetPx
        val bottom = (size.height - insetPx - revealBottomPx)
            .coerceAtLeast(top + 1f)
        return Outline.Rounded(
            RoundRect(
                rect = Rect(left, top, right.coerceAtLeast(left + 1f), bottom),
                cornerRadius = CornerRadius(cornerPx, cornerPx),
            ),
        )
    }
}

/** 只许挂 HomeScreen 根层（记录层外），backdrop 传 contentBackdrop。 */
@Composable
fun GlassMenuOverlay(host: GlassMenuHostState, backdrop: Backdrop) {
    // p67 vivo 菜单动画 + p69 修重影：从锚点右上液态
    // 长出、圆角由大变小、收回反向缩回按钮；形变只走
    // 裁剪 outline（见 InsetRoundedShape），禁止缩放含
    // drawBackdrop 的层——采样错位成重影双层。
    val progress = remember { Animatable(0f) }
    var displayed by remember { mutableStateOf<List<GlassMenuItem>?>(null) }
    LaunchedEffect(host.items) {
        if (host.items != null) {
            displayed = host.items
            progress.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 300f))
        } else if (displayed != null) {
            progress.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 420f))
            displayed = null
        }
    }
    val items = displayed ?: return
    val p = progress.value.coerceIn(0f, 1.15f)
    val density = LocalDensity.current
    val isLightTheme = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    var rootPos by remember { mutableStateOf(Offset.Zero) }
    // p68 收回动画期间不拦截返回/点外（scrim 同步）。
    BackHandler(enabled = host.items != null) { host.dismiss() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { rootPos = it.positionInWindow() },
    ) {
        // 点外关闭（透明 scrim，不糊背景、不压暗，同 vivo 菜单）。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = host.items != null,
                ) { host.dismiss() },
        )
        val menuWidthPx = with(density) { GlassTokens.MenuWidth.toPx() }
        val marginPx = with(density) { 8.dp.toPx() }
        // p67 overscan：玻璃元素四边各放大 MenuOverscan，
        // 采样边缘衰减带落在裁剪形之外，白框无处成形；
        // 菜单可见矩形位置/尺寸不变（offset 相应外移）。
        val overscanPx = with(density) { GlassTokens.MenuOverscan.toPx() }
        val x = (host.anchor.right - rootPos.x - menuWidthPx)
            .coerceAtLeast(marginPx) - overscanPx
        val y = host.anchor.bottom - rootPos.y +
            with(density) { 4.dp.toPx() } - overscanPx
        Box(
            modifier = Modifier
                .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                // p69：只淡入，绝不 scale 含采样的层。
                .graphicsLayer {
                    alpha = (p * 1.6f).coerceIn(0f, 1f)
                },
        ) {
            val pShape = p.coerceIn(0f, 1f)
            val menuHeightPx = with(density) {
                (GlassTokens.MenuRowHeight * items.size + 8.dp).toPx()
            }
            val shape = InsetRoundedShape(
                insetPx = overscanPx,
                cornerPx = with(density) {
                    (64f + (GlassTokens.MenuCornerRadius.value - 64f) * pShape).dp.toPx()
                },
                revealLeftPx = (1f - pShape) * menuWidthPx * 0.85f,
                revealBottomPx = (1f - pShape) * menuHeightPx * 0.92f,
            )
            Column(
                modifier = Modifier
                    .width(GlassTokens.MenuWidth + GlassTokens.MenuOverscan * 2)
                    // p68 三方核验：删 shadow。半透明玻璃面下
                    // shadow 按 inset 形透显成第二层内框，
                    // overscan 只治采样衰减带、治不了它；
                    // 浮起感靠 rim 高光 + 玫瑰发丝线。
                    .clip(shape)
                    .glassDialogSurface(
                        backdrop = backdrop,
                        tint = MaterialTheme.colorScheme.surfaceContainerHigh,
                        isLightTheme = isLightTheme,
                        shape = shape,
                        tintAlphaOverride = if (isLightTheme) {
                            GlassTokens.MenuGlassTintAlphaLight
                        } else {
                            GlassTokens.MenuGlassTintAlphaDark
                        },
                        // 菜单只磨砂不折射（vivo 菜单同款），
                        // lens 的 SDF 按元素尺寸算，与 overscan
                        // 裁剪形对不齐，关掉防边缘环。
                        lensEnabled = false,
                        // p70 同形铺满：采样形用铺满元素的
                        // 标准圆角（与裁剪形同心，圆角+overscan），
                        // 不再把内缩形传给 Kyant（大椭圆/底弧
                        // 不铺满根因）；可见形由 clip(shape) 定，
                        // 玻璃面铺满裁剪形含底弧。全周雾玫瑰
                        // 描边按裁剪形同心画。
                        backdropShape = RoundedCornerShape(
                            GlassTokens.MenuCornerRadius +
                                GlassTokens.MenuOverscan,
                        ),
                        outlineInsetPx = overscanPx,
                        outlineCornerPx = with(density) {
                            (64f + (GlassTokens.MenuCornerRadius.value - 64f) * pShape)
                                .dp.toPx()
                        },
                        outlineRevealLeftPx =
                            (1f - pShape) * menuWidthPx * 0.85f,
                        outlineRevealBottomPx =
                            (1f - pShape) * menuHeightPx * 0.92f,
                    )
                    .padding(
                        horizontal = GlassTokens.MenuOverscan,
                        vertical = GlassTokens.MenuOverscan + 4.dp,
                    ),
            ) {
                items.forEach { item ->
                    if (item.dividerBefore) {
                        HorizontalDivider(
                            // p70 分隔线雾玫瑰发丝，看得出粉。
                            color = (if (isLightTheme) {
                                GlassTokens.RosePrimary
                            } else {
                                GlassTokens.RosePrimaryDark
                            }).copy(alpha = 0.28f),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = GlassTokens.MenuRowHeight)
                            .clickable {
                                host.dismiss()
                                item.onClick()
                            }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        item.icon?.let { icon ->
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                // p70 菜单图标雾玫瑰（强调色可见）。
                                tint = if (isLightTheme) {
                                    GlassTokens.RoseIconLight
                                } else {
                                    GlassTokens.RoseIconDark
                                },
                                modifier = Modifier.size(19.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                        }
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.bodyLarge,
                            // p68 长标题单行省略，不换行撑高行。
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * V3 frosted-glass blur (kept as fallback and for non-liquid surfaces).
 *
 * @param surfaceAlpha 底色不透明度。越高越“实”、越深；越低越透、模糊越明显。
 *   默认 0.55 与原 V3 行为完全一致（顶部栏 / 玻璃卡片都用这个默认值）。
 */
fun Modifier.glassBlur(
    hazeState: HazeState,
    shape: Shape = RoundedCornerShape(28.dp),
    tint: Color,
    blurRadius: Dp = 25.dp,
    surfaceAlpha: Float = 0.55f,
): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        return this.background(tint.copy(alpha = 0.78f), shape)
    }
    return this
        .clip(shape)
        .hazeBlur(
            input = HazeInput.Sources(hazeState),
            style = HazeBlurStyle {
                blurRadius(blurRadius)
                backgroundColor(tint.copy(alpha = surfaceAlpha))
                // 着色 effect 压低到 0.14：只给模糊内容一点紫调，不再二次压暗模糊
                colorEffects(listOf(HazeColorEffect.tint(tint.copy(alpha = 0.14f))))
                fallbackColorEffect(HazeColorEffect.tint(tint.copy(alpha = 0.78f)))
                blurredEdgeTreatment(BlurredEdgeTreatment(shape))
            },
            performanceMode = HazePerformanceMode.Fixed(0.5f),
        )
}

/**
 * V3.4 liquid glass: real edge refraction + rim highlight + chromatic dispersion.
 * Uses Haze's official `haze-glass` module (hazeGlass), API 31+; below that it
 * degrades to the same translucent V2 pill as [glassBlur].
 *
 * @param cornerRadius pill corner radius — 28dp for the dock, or ~26dp for the
 *   selected-tab indicator circle-ish pill.
 */
@OptIn(ExperimentalHazeApi::class)
fun Modifier.glassLiquid(
    hazeState: HazeState,
    cornerRadius: Dp = 28.dp,
    tint: Color,
): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        return this.background(tint.copy(alpha = 0.78f), RoundedCornerShape(cornerRadius))
    }
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .clip(shape)
        .hazeGlass(
            input = HazeInput.Sources(hazeState),
            // BiliPai BALANCED mapped onto Haze Glass optics:
            //   backdrop blur 4dp, refraction height ~25% of short side,
            //   displacement 24dp (capped by Haze for the 64dp pill),
            //   shallow depth to avoid an extra blur cascade on the 2055-book grid.
            style = GlassStyle {
                shape(shape)
                optics(
                    refractionStrength = 0.85f,
                    refractionHeightFraction = 0.25f,
                    refractionDisplacement = 24.dp,
                    depth = 0.35f,
                    blurRadius = 4.dp,
                )
                // vibrancy: lift saturation of the refracted content (BiliPai sat 1.5x).
                tint(tint.copy(alpha = 0.40f))
                specularIntensity(0.42f)
                chromaticAberrationStrength(0.12f)
                alpha(1f)
            },
            // V3.7: sample at the lowest resolution so the full-screen cover
            // grid capture stays cheap while scrolling. The pill is small, so
            // visual quality loss is negligible; refraction/rim/dispersion
            // parameters above are unchanged.
            performanceMode = HazePerformanceMode.Performance,
        )
}

/**
 * Selected-tab circular glass bump, drawn on top of the liquid-glass pill.
 * Mirrors BiliPai's drawLiquidSphereSurface look (center glow + sweep rim)
 * but deliberately does NOT nest another refraction sample, which would
 * create dark seams ("黑虾线") at the bump boundary.
 */
fun Modifier.drawLiquidIndicator(isDark: Boolean): Modifier = drawBehind {
    val r = size.minDimension / 2f
    val corner = CornerRadius(r, r)
    // base translucent body
    drawRoundRect(
        color = if (isDark) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.55f),
        cornerRadius = corner,
    )
    // center soft glow
    drawRoundRect(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.30f),
                Color.White.copy(alpha = 0.06f),
                Color.Transparent,
            ),
            center = Offset(size.width / 2f, size.height * 0.52f),
            radius = size.minDimension * 0.85f,
        ),
        cornerRadius = corner,
    )
    // optical sweep rim (highlight -> mid -> shadow -> mid -> highlight)
    drawRoundRect(
        brush = Brush.sweepGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.55f),
                Color.White.copy(alpha = 0.18f),
                Color.Black.copy(alpha = 0.10f),
                Color.White.copy(alpha = 0.18f),
                Color.White.copy(alpha = 0.55f),
            ),
            center = Offset(size.width / 2f, size.height / 2f),
        ),
        cornerRadius = corner,
        style = Stroke(width = 1.5f),
    )
}

/**
 * Fork (personal use, V3.9): unified liquid-glass design language applied
 * across the app. These two helpers reuse the SAME Haze backdrop recipe as the
 * floating dock, so every glass surface looks consistent (24dp frosted blur +
 * surface tint + saturation lift), with no new dependencies.
 *
 * IMPORTANT performance note: these use [glassBlur] (HazeBlur), NOT the heavier
 * [glassLiquid] optics. Refraction/chromatic dispersion is reserved for the
 * small bottom pill only; running it on full-width top bars or every list card
 * would multiply the sampling cost and reintroduce the scrolling jank that
 * V3.7 fixed. Below API 31 both fall back to a translucent surface.
 */

/** Full-width frosted top bar: content scrolls underneath and is blurred. */
fun Modifier.glassTopBar(
    hazeState: HazeState,
    tint: Color,
): Modifier = glassBlur(
    hazeState = hazeState,
    shape = RoundedCornerShape(0.dp),
    tint = tint,
    blurRadius = 24.dp,
)

/** Frosted card surface for list items / stat cards. */
fun Modifier.glassCard(
    hazeState: HazeState,
    tint: Color,
    cornerRadius: Dp = 16.dp,
): Modifier = glassBlur(
    hazeState = hazeState,
    shape = RoundedCornerShape(cornerRadius),
    tint = tint,
    blurRadius = 14.dp,
)

/**
 * Fork V4.7 (4.6.34): hand-drawn frosted top highlight — white @ 0.10 fading
 * to transparent at 35% height. Same recipe as the bookshelf cards
 * (CommonMangaItem) and SectionCard, shared so every frosted surface uses
 * one value. Draw it on an element INSIDE the surface (below content, above
 * the surface background); on a Surface's own modifier it would be covered
 * by the Surface's background color (SectionCard's note).
 */
fun Modifier.frostedTopHighlight(): Modifier = drawBehind {
    drawRect(
        brush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.10f),
            0.35f to Color.Transparent,
        ),
    )
}
