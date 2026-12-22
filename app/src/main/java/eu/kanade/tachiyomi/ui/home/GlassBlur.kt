package eu.kanade.tachiyomi.ui.home

import android.animation.ValueAnimator
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import eu.kanade.presentation.theme.RomiTokens
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.util.lerp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import eu.kanade.presentation.theme.GlassTokens
import eu.kanade.presentation.theme.rememberRomiTwoPane
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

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
    val backdrop = LocalGlassContentBackdrop.current
    return if (backdrop != null) this.layerBackdrop(backdrop) else this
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
 * 4.7.75：二级页统一 Kyant 页面 backdrop（Haze 全量移除）。
 * 内容区挂 `.layerBackdrop(backdrop)` 录制，topBar 槽 provide
 * [LocalGlassBackdrop] 同窗采样；记录层在内容区、顶栏在兄弟槽位，
 * 结构上杜绝记录层内自采样。
 */
@Composable
fun rememberGlassPageBackdrop(
    background: Color = MaterialTheme.colorScheme.background,
): LayerBackdrop = rememberLayerBackdrop {
    drawRect(background)
    drawContent()
}

/** 4.7.75：二级页工具栏/自定义头部统一玻璃底；无 Kyant backdrop 时回落实色。 */
@Composable
fun Modifier.romiTopBarSurface(
    tint: Color = MaterialTheme.colorScheme.surfaceContainerLow,
): Modifier {
    val backdrop = LocalGlassBackdrop.current
    val isLightTheme = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    return if (backdrop != null) {
        glassTopBar(backdrop, tint, isLightTheme)
    } else {
        background(tint)
    }
}

/**
 * p62 玻璃顶栏（Kyant，p60 配方）：磨砂主导（blur 20dp）+ 轻折射
 * （lens 12dp）+ vibrancy，滚动时封面从栏后滑过被模糊折射。
 * 渐进过渡（vivo 思路）：栏面 tint 自上而下渐淡，底边融进
 * 内容不硬切。p72d：底边雾玫瑰发丝线已按 Boss 要求删除，
 * 顶栏只留玻璃自身中性高光。tint 浅 0.55 / 深 0.70，
 * 极端封面（纯黑/纯白）下标题对比度 ≥4.5（verify 镜像测算）。
 * SDK < 33 无 RuntimeShader：静态半透明面（同底栏降级口径）。
 */
/**
 * 4.7.73：设置里的「减弱液态玻璃效果」开关。
 * 开启后所有 Kyant/Haze 实时玻璃统一走静态磨砂降级，省 GPU、防低端机掉帧。
 */
object RomiGlassPerformance {
    var reduceEffects by mutableStateOf(false)
}

internal fun areGlassAnimationsEnabled(): Boolean =
    !RomiGlassPerformance.reduceEffects &&
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled())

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
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !areGlassAnimationsEnabled()) {
        return this.background(tint.copy(alpha = 0.85f))
    }
    return this.drawBackdrop(
        backdrop = backdrop,
        shape = { RoundedCornerShape(0.dp) },
        effects = {
            vibrancy()
            blur(GlassTokens.TopBarBlur.toPx())
            lens(GlassTokens.TopBarLens.toPx(), GlassTokens.TopBarLens.toPx())
        },
        // 4.7.75：满宽顶栏不要 Kyant 默认高光/投影——矩形内描边+投影会在
        // 状态栏/顶栏四周画出白边白线，浅色深色都像“不沉浸”。只保留 tint 渐变。
        highlight = null,
        shadow = null,
        onDrawSurface = {
            drawRect(tint.copy(alpha = tintAlpha))
            // 渐进：顶部多压一层 tint 向下渐淡，底边融进内容。
            drawRect(
                brush = Brush.verticalGradient(
                    0f to tint.copy(alpha = 0.25f),
                    1f to Color.Transparent,
                ),
            )
        },
    )
}

/**
 * p72 统一玻璃面：与底栏 Kyant 官方 LiquidBottomTabs 共用同一
 * tint 色（FAFAFA/121212）、同一高光（Highlight.Default）和同一
 * vibrancy；blur/lens 按元素尺寸传入（胶囊 lens 收到 10dp）。
 * SDK<33 无采样源降级：静态半透明面（LiquidGlassFallbackAlpha
 * 0.96，与弹窗/菜单同档）+ 一圈细边。
 */
fun Modifier.liquidGlassSurface(
    backdrop: Backdrop?,
    isLightTheme: Boolean,
    shape: Shape,
    tint: Color = GlassTokens.liquidGlassContainerColor(isLightTheme),
    blurRadius: Dp = GlassTokens.LiquidGlassBlur,
    lensRadius: Dp = GlassTokens.LiquidGlassLens,
): Modifier {
    if (backdrop == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        !areGlassAnimationsEnabled()
    ) {
        return this
            .background(tint.copy(alpha = GlassTokens.LiquidGlassFallbackAlpha), shape)
            .border(
                width = 1.dp,
                color = if (isLightTheme) {
                    Color.Black.copy(alpha = 0.10f)
                } else {
                    Color.White.copy(alpha = 0.16f)
                },
                shape = shape,
            )
    }
    return this.drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            blur(blurRadius.toPx())
            if (lensRadius.value > 0f) {
                lens(lensRadius.toPx(), lensRadius.toPx())
            }
        },
        highlight = { Highlight.Default },
        shadow = null,
        onDrawSurface = {
            drawRect(tint)
        },
    )
}

/**
 * p71 顶栏右上玻璃胶囊组（vivo 相册式，Boss 截图）：
 * 右侧图标收进一个胶囊。胶囊与顶栏同在 topBar 槽、
 * 记录层外 overlay，采同一 contentBackdrop（单引擎
 * Kyant），绝不进 content 记录层自采样（4.6.98 教训）。
 * 尺寸按岚漫：高 48dp 与触摸区同高，不照搬相册大
 * 胶囊；p72 验收修正：tint 色/高光与底栏一致，lens
 * 从 24 收到 10dp（48dp 高的半高折射会夸张）。
 */
fun Modifier.glassActionCapsule(
    backdrop: Backdrop,
    isLightTheme: Boolean,
): Modifier = liquidGlassSurface(
    backdrop = backdrop,
    isLightTheme = isLightTheme,
    shape = RoundedCornerShape(percent = 50),
    tint = GlassTokens.liquidGlassTintColor(isLightTheme)
        .copy(alpha = GlassTokens.TopBarCapsuleTintAlpha),
    blurRadius = GlassTokens.TopBarCapsuleBlur,
    lensRadius = GlassTokens.TopBarCapsuleLens,
)

/**
 * p68 独立窗短弹窗统一容器色：surfaceContainerHigh +
 * DialogTint（0.96），与 AdaptiveSheet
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
 * 顶部高光 + rim 高光，不画雾玫瑰发丝线）；[backdrop] 为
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
    blurRadius: Dp = GlassTokens.DialogBlur,
    lensEnabled: Boolean = true,
    // p70：采样形与裁剪形分离。Kyant drawBackdrop 的
    // SDF/高光按「shape outline 铺满元素 bounds」算，
    // 把内缩的 InsetRoundedShape 传进去，玻璃面被算成
    // 大椭圆、底角圆弧不铺满（Boss 截图）。overscan
    // 菜单传铺满元素的标准 RoundedCornerShape 采样，
    // 可见形只由外层 clip(InsetRoundedShape) 决定，
    // 两形同心、玻璃面铺满裁剪形（含底弧）。
    backdropShape: Shape = shape,
    // p70 overscan 菜单中性细边：onDrawSurface 的顶边
    // rim 画在元素 y=0，被内缩 clip 裁掉，底弧更无描边，
    // 看着没铺满。传内缩量后按裁剪形同心画一圈中性
    // white 细边（含底弧），随 reveal 形变走；p72d 起
    // 不再画雾玫瑰发丝线。
    outlineInsetPx: Float? = null,
    outlineCornerPx: Float = 0f,
    outlineRevealLeftPx: Float = 0f,
    outlineRevealBottomPx: Float = 0f,
    // 1.1：弹窗/底弹同窗真玻璃的雾玫瑰面雾强度（菜单仍走 outlineInsetPx 分支）。
    roseMistAlpha: Float = 0f,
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
    if (backdrop == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        !areGlassAnimationsEnabled()
    ) {
        // p68 三方核验：无模糊降级面不许用真采样档 tint
        // （0.68/0.78 压锐利内容吃字），强制抬到 0.96。
        val fallbackAlpha = maxOf(tintAlpha, GlassTokens.MenuTintAlpha)
        return this
            .clip(shape)
            .background(tint.copy(alpha = fallbackAlpha), shape)
            .drawBehind {
                if (roseMistAlpha > 0f) {
                    drawRect(rose.copy(alpha = roseMistAlpha))
                }
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.10f),
                        0.35f to Color.Transparent,
                    ),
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
            blur(blurRadius.toPx())
            if (lensEnabled) {
                lens(GlassTokens.DialogLens.toPx(), GlassTokens.DialogLens.toPx())
            }
        },
        onDrawSurface = {
            drawRect(tint.copy(alpha = tintAlpha))
            // p70 菜单玫瑰雾：overscan 菜单（outlineInsetPx
            // 非空）面层叠雾玫瑰，粉要看得出但克制。
            // 1.2：允许调用方用 roseMistAlpha 覆盖菜单默认雾玫瑰强度。
            if (outlineInsetPx != null || roseMistAlpha > 0f) {
                val mist = if (roseMistAlpha > 0f) {
                    roseMistAlpha
                } else if (isLightTheme) {
                    GlassTokens.MenuRoseMistAlphaLight
                } else {
                    GlassTokens.MenuRoseMistAlphaDark
                }
                drawRect(rose.copy(alpha = mist))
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
            // p72c：菜单边缘只留玻璃自身的中性高光细边（与底栏一致），
            // 不再画全周雾玫瑰描边；雾玫瑰只留图标/分隔线/克制面雾。
            if (outlineInsetPx != null) {
                val strokePx = 1.dp.toPx()
                val left = outlineInsetPx + outlineRevealLeftPx + strokePx / 2f
                val top = outlineInsetPx + strokePx / 2f
                val right = size.width - outlineInsetPx - strokePx / 2f
                val bottom = size.height - outlineInsetPx -
                    outlineRevealBottomPx - strokePx / 2f
                if (right > left && bottom > top) {
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = rimAlpha * 0.55f),
                            1f to Color.White.copy(alpha = rimAlpha * 0.18f),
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
 * backdrop，故弹窗/菜单走单层 tint 降级面（0.96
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
    // 1.2：外部弹层/页面顶替菜单时立即清场，不播放退场残影。
    var dismissImmediately by mutableStateOf(false)

    fun show(items: List<GlassMenuItem>, anchor: Rect) {
        this.items = items
        this.anchor = anchor
        this.dismissImmediately = false
    }

    fun dismiss(immediately: Boolean = false) {
        dismissImmediately = immediately
        items = null
    }
}

val LocalGlassMenuHost: ProvidableCompositionLocal<GlassMenuHostState?> =
    compositionLocalOf { null }

@Composable
fun rememberGlassMenuHost(): GlassMenuHostState = remember { GlassMenuHostState() }

/**
 * 4.7.75：通用同窗弹窗 overlay 宿主（覆盖全 App 弹窗/底弹）。
 *
 * 与菜单同构：挂各页面根层（记录层外），直接采该页 backdrop，
 * 单 Kyant 引擎真模糊/折射，不再走独立 Dialog 窗口的静态雾面降级。
 * 防自采样：content 在记录层内只调用 host.show；overlay 永远渲染在记录层外。
 */
enum class GlassDialogMode { Sheet, Dialog }

class GlassDialogEntry(
    /** 同一次展示的稳定身份：宿主每帧重建 entry 时，手势/焦点仍留在同一会话。 */
    val sessionKey: Any,
    val mode: GlassDialogMode,
    val solid: Boolean,
    val dismissOnBackPress: Boolean,
    val dismissOnClickOutside: Boolean,
    val dismissOnDrag: Boolean,
    val onDismiss: () -> Unit,
    val content: @Composable () -> Unit,
)

class GlassDialogHostState {
    var entry by mutableStateOf<GlassDialogEntry?>(null)
        private set
    private var activeToken: Any? = null
    private var activeSessionKey: Any? = null

    fun show(onDismiss: () -> Unit, content: @Composable () -> Unit) {
        show(
            token = content,
            mode = GlassDialogMode.Sheet,
            solid = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            dismissOnDrag = true,
            onDismiss = onDismiss,
            content = content,
        )
    }

    fun show(
        token: Any,
        mode: GlassDialogMode,
        solid: Boolean,
        dismissOnBackPress: Boolean,
        dismissOnClickOutside: Boolean,
        dismissOnDrag: Boolean,
        onDismiss: () -> Unit,
        content: @Composable () -> Unit,
    ) {
        val sameSession = activeToken === token && activeSessionKey != null
        if (!sameSession) activeSessionKey = Any()
        activeToken = token
        val sessionKey = activeSessionKey!!
        entry = GlassDialogEntry(
            sessionKey = sessionKey,
            mode = mode,
            solid = solid,
            dismissOnBackPress = dismissOnBackPress,
            dismissOnClickOutside = dismissOnClickOutside,
            dismissOnDrag = dismissOnDrag,
            onDismiss = onDismiss,
            content = content,
        )
    }

    fun hide() {
        activeToken = null
        activeSessionKey = null
        entry = null
    }

    /** 仅当当前显示的是该 token 对应的弹窗时才收起，避免误关后开的新弹窗。 */
    fun hide(token: Any) {
        if (activeToken === token) hide()
    }
}

val LocalGlassDialogHost: ProvidableCompositionLocal<GlassDialogHostState?> =
    compositionLocalOf { null }

@Composable
fun rememberGlassDialogHost(): GlassDialogHostState = remember { GlassDialogHostState() }

/** 只许挂页面根层（记录层外），backdrop 传该页 contentBackdrop。 */
@Composable
fun GlassDialogOverlay(
    host: GlassDialogHostState,
    backdrop: Backdrop,
) {
    val activeEntry = host.entry
    // 退场动画期间 activeEntry 已为 null，需要保留最后一份内容继续绘制。
    val lastEntry = remember { mutableStateOf<GlassDialogEntry?>(null) }
    SideEffect { if (activeEntry != null) lastEntry.value = activeEntry }
    val entry = activeEntry ?: lastEntry.value ?: return
    val visible = activeEntry != null
    val colors = MaterialTheme.colorScheme
    val isLightTheme = colors.surface.luminance() > 0.5f
    val isTabletUi = rememberRomiTwoPane()
    val isDialog = entry.mode == GlassDialogMode.Dialog
    val isSheetPhone = !isDialog && !isTabletUi
    // 返回键只在当前会话仍活跃时处理；退出动画期间旧内容不能再次触发关闭。
    BackHandler(enabled = activeEntry != null) {
        if (activeEntry?.dismissOnBackPress == true) activeEntry?.onDismiss?.invoke()
    }

    // 自定义弹窗不会自动建立 Android 的对话框焦点/朗读边界：手动补齐。
    val focusManager = LocalFocusManager.current
    val panelFocusRequester = remember { FocusRequester() }
    val dialogPaneTitle = stringResource(MR.strings.romi_dialog_pane_title)
    var hadActiveDialog by remember { mutableStateOf(false) }
    LaunchedEffect(visible, activeEntry?.sessionKey) {
        if (visible) {
            hadActiveDialog = true
            withFrameNanos { }
            panelFocusRequester.requestFocus()
        } else if (hadActiveDialog) {
            hadActiveDialog = false
            // 退场动画期间面板仍在树上，先强制移出被约束的焦点，再让首页还原组接回。
            focusManager.clearFocus(force = true)
            withFrameNanos { }
            focusManager.moveFocus(FocusDirection.Next)
        }
    }
    val surfaceShape = if (isDialog) {
        RoundedCornerShape(GlassTokens.DialogCornerRadius)
    } else if (isTabletUi) {
        RoundedCornerShape(GlassTokens.DialogCornerRadius)
    } else {
        RoundedCornerShape(
            topStart = GlassTokens.DialogCornerRadius,
            topEnd = GlassTokens.DialogCornerRadius,
        )
    }

    // 1.1：岚漫展开/收起动效——遮罩淡入淡出，Sheet 弹簧上滑、Dialog 弹性缩放。
    val panelEnter = if (isDialog || isTabletUi) {
        scaleIn(
            animationSpec = spring(
                dampingRatio = RomiTokens.Motion.GlassDialog.DialogEnterDamping,
                stiffness = RomiTokens.Motion.GlassDialog.DialogEnterStiffness,
            ),
            initialScale = 0.94f,
        ) + fadeIn(tween(RomiTokens.Motion.StandardMs))
    } else {
        slideInVertically(
            animationSpec = spring(
                dampingRatio = RomiTokens.Motion.GlassDialog.SheetEnterDamping,
                stiffness = RomiTokens.Motion.GlassDialog.SheetEnterStiffness,
            ),
            initialOffsetY = { it / 4 },
        ) + fadeIn(tween(RomiTokens.Motion.StandardMs))
    }
    val panelExit = if (isDialog || isTabletUi) {
        scaleOut(tween(RomiTokens.Motion.InstantMs), targetScale = 0.96f) +
            fadeOut(tween(RomiTokens.Motion.InstantMs))
    } else {
        slideOutVertically(
            tween(RomiTokens.Motion.InstantMs),
            targetOffsetY = { it / 3 },
        ) + fadeOut(tween(RomiTokens.Motion.InstantMs))
    }

    // 1.1：Sheet 下滑关闭。区分轻扫、慢拖和小抖动；阈值仍为 72dp 或 700dp/s。
    val density = LocalDensity.current
    val dragThreshold = with(density) { 72.dp.toPx() }
    val flingVelocityThreshold = with(density) { 700.dp.toPx() }
    var dragOffset by remember(entry.sessionKey) { mutableFloatStateOf(0f) }
    var dragging by remember(entry.sessionKey) { mutableStateOf(false) }
    val currentActiveEntry by rememberUpdatedState(activeEntry)

    // 松手后再回弹；新拖动会取消回弹并从当前偏移接管，不会跳回顶部。
    LaunchedEffect(entry.sessionKey, dragging) {
        if (!dragging) {
            animate(
                initialValue = dragOffset,
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = RomiTokens.Motion.GlassDialog.SheetReturnDamping,
                    stiffness = RomiTokens.Motion.GlassDialog.SheetReturnStiffness,
                ),
            ) { value, _ ->
                dragOffset = value
            }
        }
    }

    val tintAlpha = when {
        entry.solid -> 1f
        isDialog -> if (isLightTheme) 0.88f else 0.90f
        else -> if (isLightTheme) {
            GlassTokens.MenuGlassTintAlphaLight
        } else {
            GlassTokens.MenuGlassTintAlphaDark
        }
    }
    val mistAlpha = when {
        entry.solid -> 0f
        isDialog -> if (isLightTheme) 0.06f else 0.08f
        else -> if (isLightTheme) 0.08f else 0.10f
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(RomiTokens.Motion.StandardMs)),
            exit = fadeOut(tween(RomiTokens.Motion.InstantMs)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (isLightTheme) 0.24f else 0.38f))
                    // 遮罩只用触摸点按检测，不注册 clickable，避免读屏或键盘多出一个不可见按钮。
                    .pointerInput(Unit) {
                        detectTapGestures {
                            val current = currentActiveEntry ?: return@detectTapGestures
                            if (current.dismissOnClickOutside) {
                                current.onDismiss()
                            }
                        }
                    },
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                // 1.2：导航栏与输入法边距放在同一层，先消耗导航栏再补 IME 差值，
                // 键盘弹起时底弹紧贴键盘顶，不会再被额外加一条导航栏高度隔开。
                .then(
                    if (isSheetPhone) {
                        Modifier
                            .navigationBarsPadding()
                            .imePadding()
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = if (isDialog || isTabletUi) Alignment.Center else Alignment.BottomCenter,
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = panelEnter,
                exit = panelExit,
            ) {
                val containerModifier = if (isDialog) {
                    Modifier
                        .systemBarsPadding()
                        .padding(horizontal = 24.dp)
                        .widthIn(min = 280.dp, max = 560.dp)
                } else if (isTabletUi) {
                    Modifier
                        .systemBarsPadding()
                        .padding(16.dp)
                        .widthIn(max = 460.dp)
                        .fillMaxWidth()
                } else {
                    Modifier
                        .statusBarsPadding()
                        .widthIn(max = 460.dp)
                        .fillMaxWidth()
                }
                val surfaceModifier = if (entry.solid) {
                    Modifier
                        .clip(surfaceShape)
                        .background(colors.surfaceContainerHigh, surfaceShape)
                } else {
                    Modifier.glassDialogSurface(
                        backdrop = backdrop,
                        tint = colors.surfaceContainerHigh,
                        isLightTheme = isLightTheme,
                        shape = surfaceShape,
                        tintAlphaOverride = tintAlpha,
                        roseMistAlpha = mistAlpha,
                    )
                }
                val dragModifier = if (isSheetPhone && entry.dismissOnDrag) {
                    Modifier
                        .pointerInput(entry.sessionKey) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                var overSlop = 0f
                                val started = awaitVerticalTouchSlopOrCancellation(down.id) { change, over ->
                                    change.consume()
                                    overSlop = over
                                } ?: return@awaitEachGesture
                                // 先接管回弹，再从用户当前拖到的位置继续累加。
                                dragging = true
                                dragOffset = (dragOffset + overSlop).coerceAtLeast(0f)
                                val tracker = VelocityTracker()
                                tracker.addPosition(down.uptimeMillis, down.position)
                                tracker.addPosition(started.uptimeMillis, started.position)
                                val completed = drag(started.id) { change ->
                                    val dy = change.positionChange().y
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    if (dy != 0f) change.consume()
                                    dragOffset = (dragOffset + dy).coerceAtLeast(0f)
                                }
                                if (completed) {
                                    val downwardVelocity = tracker.calculateVelocity().y
                                    val shouldDismiss = dragOffset > dragThreshold ||
                                        downwardVelocity > flingVelocityThreshold
                                    if (shouldDismiss && currentActiveEntry?.dismissOnDrag == true) {
                                        currentActiveEntry?.onDismiss?.invoke()
                                    } else {
                                        dragging = false
                                    }
                                } else {
                                    dragging = false
                                }
                            }
                        }
                        .graphicsLayer { translationY = dragOffset }
                } else {
                    Modifier
                }
                val panelInteractionModifier = Modifier
                    .focusRequester(panelFocusRequester)
                    .focusProperties { onExit = { FocusRequester.Cancel } }
                    .focusGroup()
                    .semantics {
                        isTraversalGroup = true
                        paneTitle = dialogPaneTitle
                    }
                    // 只占命中区域，不抢点击也不暴露空按钮语义：点面板空白处不应穿透到遮罩。
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) awaitPointerEvent()
                        }
                    }
                Box(
                    modifier = containerModifier
                        .then(surfaceModifier)
                        .then(dragModifier)
                        .then(panelInteractionModifier),
                ) {
                    CompositionLocalProvider(LocalGlassDialogHost provides host) {
                        entry.content()
                    }
                }
            }
        }
    }
}

/**
 * 4.7.75：页面级弹窗宿主包装：记录层内提供 host，记录层外渲染 overlay。
 * 页面已有 contentBackdrop 时零额外采样成本，全 App 弹窗/底弹走同窗真玻璃。
 */
@Composable
fun RomiGlassDialogHost(
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val host = rememberGlassDialogHost()
    val dialogActive = host.entry != null
    CompositionLocalProvider(LocalGlassDialogHost provides host) {
        Box(modifier = modifier) {
            // 底层内容始终保留组合/状态，只冻结语义；退出后焦点从上次位置恢复。
            // clearAndSetSemantics 必须只包内容，不能包住 overlay，否则弹窗本身也被清掉。
            Box(
                modifier = Modifier.focusGroup().focusRestorer().then(
                    if (dialogActive) Modifier.clearAndSetSemantics {} else Modifier,
                ),
            ) {
                content()
            }
            GlassDialogOverlay(host, backdrop)
        }
    }
}


/**
 * p72 菜单内缩裁剪形：元素四边各留 overscan，可见菜单回缩一圈。
 * 与 `glassDialogSurface` 的采样形（外圆角 = 内圆角 + overscan）
 * 同心，玻璃面/底弧完整；blur 衰减带落在裁剪外。
 */
private class InsetRoundedShape(
    private val insetPx: Float,
    private val cornerPx: Float,
) : Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline = Outline.Rounded(
        RoundRect(
            rect = Rect(
                insetPx,
                insetPx,
                size.width - insetPx,
                size.height - insetPx,
            ),
            cornerRadius = CornerRadius(cornerPx, cornerPx),
        ),
    )
}

/**
 * 1.2 菜单形变裁剪形：从「更多」按钮下方的一颗胶囊/圆滴，平滑形变为
 * 完整菜单矩形。由 graphicsLayer 每帧读取进度求值，不触发重组。
 *
 * 旧版只按菜单右上角裁出一个小矩形，起点悬在按钮下方且与文字一起硬裁，
 * 收起时留下孤立粉色块；现在起止矩形都锚在按钮右下方，内容单独淡入，
 * 展开/收起不再出现半截字或漂浮残影。
 */
private class MenuMorphShape(
    private val progress: Float,
    private val overscanPx: Float,
    private val menuWidthPx: Float,
    private val menuHeightPx: Float,
    private val startSizePx: Float,
    private val startCornerPx: Float,
    private val endCornerPx: Float,
) : Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val p = progress.coerceIn(0f, 1f)
        val endRight = size.width - overscanPx
        val endLeft = (endRight - menuWidthPx).coerceAtLeast(overscanPx)
        val endTop = overscanPx
        val endBottom = (endTop + menuHeightPx).coerceAtMost(size.height - overscanPx)

        // 起点：紧贴按钮右下方（菜单右上角）的一颗圆润玻璃滴
        val startRight = endRight
        val startLeft = (startRight - startSizePx).coerceAtLeast(endLeft)
        val startTop = endTop
        val startBottom = (startTop + startSizePx).coerceAtMost(endBottom)

        val left = lerp(startLeft, endLeft, p)
        val right = lerp(startRight, endRight, p)
        val top = lerp(startTop, endTop, p)
        val bottom = lerp(startBottom, endBottom, p)
        val corner = lerp(startCornerPx, endCornerPx, p)
        return Outline.Rounded(
            RoundRect(
                rect = Rect(left, top, right, bottom),
                cornerRadius = CornerRadius(corner, corner),
            ),
        )
    }
}

/** 只许挂 HomeScreen 根层（记录层外），backdrop 传 contentBackdrop。 */
@Composable
fun GlassMenuOverlay(host: GlassMenuHostState, backdrop: Backdrop) {
    // 1.2：菜单重做——从「更多」按钮右下方的一颗玻璃滴平滑形变为完整菜单，
    // 内容只在菜单接近展开完成时整体淡入，避免半截字/漂浮残影；
    // 点击菜单项立即清场，不把退场残影留给下一个页面或弹层。
    val progress = remember { Animatable(0f) }
    var displayed by remember { mutableStateOf<List<GlassMenuItem>?>(null) }
    var rootPos by remember { mutableStateOf(Offset.Zero) }
    var elementSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(host.items) {
        val incoming = host.items
        if (incoming != null) {
            if (displayed == null) progress.snapTo(0f)
            displayed = incoming
        } else if (displayed != null) {
            if (host.dismissImmediately) {
                host.dismissImmediately = false
                progress.snapTo(0f)
            } else {
                progress.animateTo(
                    0f,
                    spring(
                        dampingRatio = RomiTokens.Motion.GlassMenu.DismissDamping,
                        stiffness = RomiTokens.Motion.GlassMenu.DismissStiffness,
                    ),
                )
            }
            displayed = null
            elementSize = IntSize.Zero
        }
    }
    // 等采样层量出真实高度后再起展开动画，首帧不会闪。
    LaunchedEffect(host.items, displayed, elementSize) {
        if (host.items != null && displayed != null && elementSize != IntSize.Zero) {
            progress.animateTo(
                1f,
                spring(
                    dampingRatio = RomiTokens.Motion.GlassMenu.ExpandDamping,
                    stiffness = RomiTokens.Motion.GlassMenu.ExpandStiffness,
                ),
            )
        }
    }
    BackHandler(enabled = host.items != null) { host.dismiss() }

    // 根层常驻，提前量好窗口坐标，展开首帧不会因 rootPos=0 跳位。
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { rootPos = it.positionInWindow() },
    ) {
        val items = displayed
        if (items != null) {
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
            val density = LocalDensity.current
            val isLightTheme = MaterialTheme.colorScheme.surface.luminance() > 0.5f
            val colors = MaterialTheme.colorScheme
            val rose = if (isLightTheme) GlassTokens.RosePrimary else GlassTokens.RosePrimaryDark
            val accent = colors.primary
            val menuWidthPx = with(density) { GlassTokens.MenuWidth.toPx() }
            val marginPx = with(density) { 8.dp.toPx() }
            val overscanPx = with(density) { GlassTokens.MenuOverscan.toPx() }
            val cornerPx = with(density) { GlassTokens.MenuCornerRadius.toPx() }
            // 起始形态：44dp 圆润玻璃滴（≈ 按钮高度），圆角=半高保持正圆。
            val startPillPx = with(density) { 44.dp.toPx() }
            val startCornerPx = startPillPx / 2f
            val measured = elementSize != IntSize.Zero
            val targetVisibleHeightPx = if (measured) {
                (elementSize.height - overscanPx * 2f).coerceAtLeast(startPillPx)
            } else {
                startPillPx
            }
            val finalViewportWidthPx = menuWidthPx + overscanPx * 2f
            val finalViewportHeightPx = targetVisibleHeightPx + overscanPx * 2f

            val anchorRightPx = host.anchor.right - rootPos.x
            val menuLeftPx = (anchorRightPx - menuWidthPx).coerceAtLeast(marginPx)
            val visibleRightPx = menuLeftPx + menuWidthPx
            val visibleTopPx = host.anchor.bottom - rootPos.y +
                with(density) { 4.dp.toPx() }
            val viewportX = (visibleRightPx + overscanPx - finalViewportWidthPx).roundToInt()
            val viewportY = (visibleTopPx - overscanPx).roundToInt()

            val visibleShape = InsetRoundedShape(
                insetPx = overscanPx,
                cornerPx = cornerPx,
            )
            Box(
                modifier = Modifier
                    .offset { IntOffset(viewportX, viewportY) }
                    .size(
                        width = with(density) { finalViewportWidthPx.toDp() },
                        height = with(density) { finalViewportHeightPx.toDp() },
                    )
                    .graphicsLayer {
                        shape = MenuMorphShape(
                            progress = progress.value,
                            overscanPx = overscanPx,
                            menuWidthPx = menuWidthPx,
                            menuHeightPx = targetVisibleHeightPx,
                            startSizePx = startPillPx,
                            startCornerPx = startCornerPx,
                            endCornerPx = cornerPx,
                        )
                        clip = true
                    },
                contentAlignment = Alignment.TopEnd,
            ) {
                // 采样层始终按最终尺寸固定铺在右上锚点，不随动画重排/缩放；
                // 形变只发生在外层 clip。
                Column(
                    modifier = Modifier
                        .wrapContentWidth(Alignment.End, unbounded = true)
                        .wrapContentHeight(Alignment.Top, unbounded = true)
                        .width(GlassTokens.MenuWidth + GlassTokens.MenuOverscan * 2)
                        .onSizeChanged { elementSize = it }
                        .glassDialogSurface(
                            backdrop = backdrop,
                            tint = GlassTokens.liquidGlassTintColor(isLightTheme),
                            isLightTheme = isLightTheme,
                            shape = visibleShape,
                            tintAlphaOverride = if (isLightTheme) 0.78f else 0.82f,
                            roseMistAlpha = if (isLightTheme) 0.06f else 0.08f,
                            blurRadius = GlassTokens.MenuBlur,
                            lensEnabled = false,
                            backdropShape = RoundedCornerShape(
                                GlassTokens.MenuCornerRadius + GlassTokens.MenuOverscan,
                            ),
                            outlineInsetPx = overscanPx,
                            outlineCornerPx = cornerPx,
                        )
                        .padding(horizontal = GlassTokens.MenuOverscan, vertical = GlassTokens.MenuOverscan)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                ) {
                    // 内容独立淡入：菜单形变接近完成后再亮出文字，收起时先淡出，
                    // 不会被裁剪形切出半截字。
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                alpha = ((progress.value - 0.52f) / 0.30f).coerceIn(0f, 1f)
                            },
                    ) {
                        items.forEach { item ->
                            if (item.dividerBefore) {
                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                        .fillMaxWidth()
                                        .height(1.dp)
                                        .background(accent.copy(alpha = 0.22f)),
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = GlassTokens.MenuRowHeight)
                                    .clip(RoundedCornerShape(percent = 50))
                                    .clickable {
                                        // 菜单项触发跳转/弹层：立即清场，避免退场残影叠在新界面上。
                                        displayed = null
                                        elementSize = IntSize.Zero
                                        host.dismiss()
                                        item.onClick()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                item.icon?.let { icon ->
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .background(
                                                color = accent.copy(alpha = if (isLightTheme) 0.12f else 0.16f),
                                                shape = RoundedCornerShape(percent = 50),
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = accent,
                                            modifier = Modifier.size(17.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                }
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                                    color = colors.onSurface,
                                    // 长标题单行省略，不换行撑高行。
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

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
