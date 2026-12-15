package eu.kanade.tachiyomi.ui.home

import android.content.Context
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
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
): Modifier {
    val tintAlpha = if (isLightTheme) {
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
        return this
            .clip(shape)
            .background(tint.copy(alpha = tintAlpha), shape)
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
    return this.drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            blur(GlassTokens.DialogBlur.toPx())
            lens(GlassTokens.DialogLens.toPx(), GlassTokens.DialogLens.toPx())
        },
        onDrawSurface = {
            drawRect(tint.copy(alpha = tintAlpha))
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
        },
    )
}

/**
 * p63 窗口跨窗模糊（Boss：vivo 菜单透底带模糊，不是清透；
 * 模糊要够，透色不透形，字压得住）。Dialog/Popup 独立
 * 窗口采不了 Kyant backdrop，改用系统 cross-window blur
 * （API 31+ FLAG_BLUR_BEHIND + blurBehindRadius，AOSP
 * 磨砂口径约 80px）：系统把窗口后面的画面糊掉，玻璃面
 * tint 只透色。设备不支持/省电模式时系统自动忽略，
 * tint alpha 仍按极端底对比度 ≥4.5 定，不靠模糊保字。
 * 长文本/阅读设置实色面不调用（滤镜页要看清漫画）。
 */
@Composable
fun DialogBlurBehind(enabled: Boolean = true) {
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    val radiusPx = with(LocalDensity.current) { GlassTokens.DialogWindowBlur.roundToPx() }
    SideEffect {
        window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        window.attributes = window.attributes.apply {
            blurBehindRadius = radiusPx
        }
    }
}

/** Popup（DropdownMenu）版：无 Window，改根 View 的 LayoutParams。 */
@Composable
fun PopupBlurBehind() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val view = LocalView.current
    val radiusPx = with(LocalDensity.current) { GlassTokens.DialogWindowBlur.roundToPx() }
    SideEffect {
        runCatching {
            val root = view.rootView
            val params = root.layoutParams as? WindowManager.LayoutParams
                ?: return@runCatching
            if (params.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND == 0 ||
                params.blurBehindRadius != radiusPx
            ) {
                params.flags = params.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                params.blurBehindRadius = radiusPx
                val windowManager = view.context
                    .getSystemService(Context.WINDOW_SERVICE) as WindowManager
                windowManager.updateViewLayout(root, params)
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
