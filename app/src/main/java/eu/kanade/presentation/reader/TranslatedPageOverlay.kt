package eu.kanade.presentation.reader

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import eu.kanade.presentation.theme.RomiTokens
import eu.kanade.tachiyomi.ui.home.liquidGlassSurface
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.Image
import mihon.icons.materialsymbols.rounded.Info
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** 译图页滑动翻页方向判定（纯逻辑，verify 镜像判例覆盖）。 */
enum class OverlaySwipe { Forward, Backward, None }

/** p40 点按分区动作（与阅读器 navigation 分区一致，由 Activity 映射）。 */
enum class OverlayTapAction { Forward, Backward, Menu }

/** p40 双击缩放：未放大时放大到 2.5 倍，已放大复位（同原图 viewer）。 */
fun overlayDoubleTapScale(current: Float): Float =
    if (current <= 1.01f) 2.5f else 1f

/**
 * p40 fling 判定：位移够阈值走原滑动判定；位移过半且松手
 * 速度够快、速度主轴与位移同向时也翻页（快甩不用拖满
 * 48dp），慢拖小位移不误翻。速度单位 px/s。
 */
fun overlayFlingDirection(
    dx: Float,
    dy: Float,
    vx: Float,
    vy: Float,
    vertical: Boolean,
    reversed: Boolean,
    thresholdPx: Float,
): OverlaySwipe {
    val byDistance = overlaySwipeDirection(dx, dy, vertical, reversed, thresholdPx)
    if (byDistance != OverlaySwipe.None) return byDistance
    if (maxOf(abs(dx), abs(dy)) < thresholdPx * 0.5f) return OverlaySwipe.None
    if (maxOf(abs(vx), abs(vy)) < 1200f) return OverlaySwipe.None
    val velocityDominantY = abs(vy) >= abs(vx)
    val displacementDominantY = abs(dy) >= abs(dx)
    if (velocityDominantY != displacementDominantY) return OverlaySwipe.None
    val sameSign = if (velocityDominantY) (vy < 0) == (dy < 0) else (vx < 0) == (dx < 0)
    if (!sameSign) return OverlaySwipe.None
    return overlaySwipeDirection(dx, dy, vertical, reversed, thresholdPx * 0.5f)
}

/**
 * p6 重写判定（4.6.54 真机：上下滑多次不翻页）：
 * - 实际滑动的主导轴决定方向：竖滑上=下一页/下=上一页，
 *   横滑 LTR 左=下一页、RTL 相反。阅读模式是横向时竖滑
 *   也认（旧判定把非模式轴当副轴吞掉，看起来就是滑不动）。
 * - 阈值放宽到调用方 48dp；只要求主导轴大于另一轴，
 *   不再要求 1.5 倍。
 */
fun overlaySwipeDirection(
    dx: Float,
    dy: Float,
    vertical: Boolean,
    reversed: Boolean,
    thresholdPx: Float,
): OverlaySwipe {
    val absX = abs(dx)
    val absY = abs(dy)
    if (maxOf(absX, absY) < thresholdPx) return OverlaySwipe.None
    if (absX == absY) return OverlaySwipe.None
    return if (absY > absX) {
        if (dy < 0) OverlaySwipe.Forward else OverlaySwipe.Backward
    } else {
        val forward = if (reversed) dx > 0 else dx < 0
        if (forward) OverlaySwipe.Forward else OverlaySwipe.Backward
    }
}

/**
 * 未缩放拖动的主轴锁定（p7，真机：译图可上下左右随意拖、松手
 * 不回位像被拖着跑）：位移只保留主导轴分量，副轴归零；
 * 主导轴未定（位移小于 slop）时不动。纯逻辑，verify 镜像覆盖。
 */
fun overlayAxisLockedOffset(dx: Float, dy: Float, slopPx: Float): Offset {
    val absX = abs(dx)
    val absY = abs(dy)
    if (maxOf(absX, absY) < slopPx) return Offset.Zero
    return if (absY >= absX) Offset(0f, dy) else Offset(dx, 0f)
}


/** p39 译图显示裁剪区（像素坐标，right/bottom 为开区间）。 */
data class OverlayCropRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/**
 * p39 译图缩小定位：原图 viewer 开「裁边」时解码即裁掉
 * 页边白/黑边再 Fit，内容放大到贴边；译图覆盖层旧版
 * 对未裁的整页 Fit，页边留白还在，内容就比原图小一圈
 * （录屏量得译图内容宽约原图 92%）。译图显示须与原图
 * 同裁边、同缩放档、同边距（见 ReaderActivity 传参）。
 * 这里按原图裁边的语义找四边近白/近黑均匀边带：
 * 每边以该边中位色为参照，整行/列 98% 采样像素与参照
 * 接近才算边带；单边最多裁 25%，裁完至少留一半面积，
 * 整页皆边带时不裁。纯逻辑部分 verify 镜像覆盖。
 */
fun overlayCropRect(bitmap: Bitmap, cropBorders: Boolean): OverlayCropRect {
    val w = bitmap.width
    val h = bitmap.height
    val full = OverlayCropRect(0, 0, w, h)
    if (!cropBorders || w < 16 || h < 16) return full
    val step = maxOf(1, minOf(w, h) / 256)
    fun isBorderLine(pixels: IntArray): Boolean {
        if (pixels.isEmpty()) return false
        val sorted = pixels.sorted()
        val ref = sorted[sorted.size / 2]
        val rr = android.graphics.Color.red(ref)
        val rg = android.graphics.Color.green(ref)
        val rb = android.graphics.Color.blue(ref)
        // 只裁近白/近黑边带，彩色画面边缘不误裁。
        val nearWhite = rr >= 240 && rg >= 240 && rb >= 240
        val nearBlack = rr <= 15 && rg <= 15 && rb <= 15
        if (!nearWhite && !nearBlack) return false
        var close = 0
        for (px in pixels) {
            if (abs(android.graphics.Color.red(px) - rr) <= 24 &&
                abs(android.graphics.Color.green(px) - rg) <= 24 &&
                abs(android.graphics.Color.blue(px) - rb) <= 24
            ) {
                close++
            }
        }
        // p43 贴边气泡缩图根治：旧 98% 均匀判定下，气泡
        // 抵住页边占一小段就让整行/列不算边带，裁边提前
        // 停、src 变大、Fit 缩放比变小，整图被迫缩小留白
        // 变大。放宽到 92%：小段贴边气泡不挡裁边，画面
        // 大面积压边仍不误裁。
        return close * 100 >= pixels.size * 92
    }
    fun rowPixels(y: Int): IntArray {
        val xs = (0 until w step step).toList()
        return IntArray(xs.size) { bitmap.getPixel(xs[it], y) }
    }
    fun colPixels(x: Int): IntArray {
        val ys = (0 until h step step).toList()
        return IntArray(ys.size) { bitmap.getPixel(x, ys[it]) }
    }
    var top = 0
    while (top < h / 4 && isBorderLine(rowPixels(top))) top++
    var bottom = h
    while (bottom > h - h / 4 && bottom > top && isBorderLine(rowPixels(bottom - 1))) bottom--
    var left = 0
    while (left < w / 4 && isBorderLine(colPixels(left))) left++
    var right = w
    while (right > w - w / 4 && right > left && isBorderLine(colPixels(right - 1))) right--
    if (right - left < w / 2 || bottom - top < h / 2) return full
    return OverlayCropRect(left, top, right, bottom)
}

/**
 * p39 译图目标矩形：按阅读器缩放档算（与原图同档）。
 * 返回 (dstOffset, dstSize) 像素。纯逻辑，verify 镜像覆盖。
 * scaleTypeValue 与 ReaderPreferences.ScaleType.value 一致：
 * 1 适应屏幕 / 2 拉伸 / 3 适应宽度 / 4 适应高度 /
 * 5 原始大小 / 6 智能适应（竖页等同适应屏幕）。
 */
fun overlayDstRect(
    srcWidth: Int,
    srcHeight: Int,
    containerWidth: Int,
    containerHeight: Int,
    scaleTypeValue: Int,
): Pair<Offset, Size> {
    if (srcWidth <= 0 || srcHeight <= 0 || containerWidth <= 0 || containerHeight <= 0) {
        return Offset.Zero to Size.Zero
    }
    val cw = containerWidth.toFloat()
    val ch = containerHeight.toFloat()
    val scale = when (scaleTypeValue) {
        3 -> cw / srcWidth
        4 -> ch / srcHeight
        5 -> 1f
        else -> minOf(cw / srcWidth, ch / srcHeight)
    }
    val dstW = if (scaleTypeValue == 2) cw else srcWidth * scale
    val dstH = if (scaleTypeValue == 2) ch else srcHeight * scale
    return Offset((cw - dstW) / 2f, (ch - dstH) / 2f) to Size(dstW, dstH)
}

/**
 * 日漫本地翻译的译图覆盖层：全屏盖在阅读器上。
 * 未缩放时单指滑动翻页（翻页后自动翻译下一页，见
 * ReaderViewModel.onPageSelected）；双指缩放、缩放后拖动看图，
 * 双击复位。
 *
 * p36 交互（对照 Sumi 三模式 / VeneraX 顶栏切换）：
 * 右上角按钮在原图/译图间切换且不退出翻译模式（翻页
 * 仍自动翻译）；长按画面预览对侧、松手恢复，长按
 * 350ms 且位移不超 slop 才触发，滑动/缩放不误触。
 * 退出翻译仍走底栏「译」。信息层级：平时左上只留
 * 感叹号详情按钮，点开才看引擎/耗时/诊断/手势说明；
 * 翻译中只留一张进度卡（去掉重复的中央转圈）。
 * 样式对齐阅读器顶/底栏与页码牌：surface 0.88 底、
 * shapes.large、outlineVariant 淡描边、onSurface 字。
 *
 * p6 手势重写（4.6.54 真机滑不动）：
 * - 只用一个 pointerInput：旧版滑动检测与 detectTapGestures
 *   两个检测器并行，tap 检测器会消费 position change，
 *   滑动位移累积受消费影响；现合并为单一 awaitEachGesture，
 *   双击自己判。
 * - 位移用 positionChangeIgnoreConsumed 累积，子组件消费
 *   事件也不影响滑动判定。
 * - awaitFirstDown(requireUnconsumed = false)，不被已消费的
 *   down 挡住。
 */
@Composable
fun TranslatedPageOverlay(
    bitmap: Bitmap?,
    isTranslating: Boolean,
    diagnostics: String? = null,
    // p13 实时进度（Boss 反馈：没进度、不知道哪个源翻的）：
    // progressLabel 如「翻译中 3/8 气泡 · 38%」/「识别中…」，
    // fraction 为 null 时进度条不定式；engineLabel 为常驻引擎
    // 徽标（Sakura 翻译/ML Kit 翻译（回退：…）/缓存译文）。
    progressLabel: String? = null,
    progressFraction: Float? = null,
    engineLabel: String? = null,
    verticalSwipe: Boolean = true,
    reversedSwipe: Boolean = false,
    onSwipeForward: () -> Unit = {},
    onSwipeBackward: () -> Unit = {},
    onDismiss: () -> Unit,
    // p32 主线程阻塞定位：覆盖层显示期间每秒在主线程
    // delay(1000) 测漂移，实际间隔超 1250ms 说明主线程
    // 被堵（后台推理抢 CPU/同步 IO），回调入操作日志。
    onMainThreadStall: (Long) -> Unit = {},
    // p36 原图/译图切换入操作日志（original=切到原图，
    // peek=true 为长按预览、false 为按钮切换）。
    onOriginalToggle: (Boolean, Boolean) -> Unit = { _, _ -> },
    // p37 译图底色跟随阅读器背景色设置（含智能背景采样
    // 色），不再写死黑色——白页上下不再是刺眼黑边。
    backgroundColor: Color = Color.Black,
    // p38：菜单可见时控件下移避开顶栏，不与顶栏重叠；
    // 控件点击回调给 Activity 做点按穿透抑制（见下）。
    menuVisible: Boolean = false,
    // 全屏时菜单关闭后系统栏会隐藏（非全屏则一直显示），
    // 只用于两颗圆按钮计算收起后的稳定停靠位。
    fullscreen: Boolean = true,
    onControlTap: () -> Unit = {},
    // p50 控件实际可见状态上报：Activity 的顶部点按抑制
    // 只在控件真可见时生效，淡出后不再吞点按（像断触）。
    onControlsVisibleChanged: (Boolean) -> Unit = {},
    // p39 与原图同尺寸：缩放档/裁边跟阅读器设置，边距
    // 由调用方按 viewer 同款 insets 给 imageModifier。
    imageScaleTypeValue: Int = 1,
    cropBorders: Boolean = false,
    imageModifier: Modifier = Modifier,
    // p39 点画面切换菜单（覆盖层吞点按，viewer 收不到，
    // 菜单唤出后无处隐藏）；显示参数入操作日志定位。
    onTapToggleMenu: () -> Unit = {},
    onDisplayInfo: (String) -> Unit = {},
    // p41 点按分区/菜单切换定位日志。
    onTapLog: (String) -> Unit = {},
    // p40 点按分区：按阅读器 navigation 分区判定（左右翻页/
    // 中心菜单），左右区立即响应不延迟；pageKey 让缩放/详情
    // 状态按页而非 bitmap 实例（流式换图不复位）；onRetry
    // 为详情里的重新翻译入口（退出/取消不占重翻位）。
    resolveTapAction: (Offset) -> OverlayTapAction = { OverlayTapAction.Menu },
    pageKey: String = "",
    onRetry: () -> Unit = {},
    // p43 整章预译：详情里入口 + 进度小牌（不打扰阅读）。
    pretranslateLabel: String? = null,
    pretranslateRunning: Boolean = false,
    onPretranslateChapter: () -> Unit = {},
    onCancelPretranslate: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (bitmap == null && !isTranslating) return
    // p23 卡顿：asImageBitmap 每重组新建包装、graphicsLayer
    // 参数形式每帧读 swipeOffset 触发整层重组重绘大图。
    // 包装 remember 住，位移改 graphicsLayer lambda 延迟读取，
    // 跟手只走图层变换不重组 Image。
    val imageBitmap = remember(bitmap) { bitmap?.asImageBitmap() }
    val pageBackdrop = rememberLayerBackdrop()
    val isLightTheme = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    // p39 裁边区只随 bitmap/开关算一次，不每帧扫像素。
    val cropRect = remember(bitmap, cropBorders) {
        bitmap?.let { overlayCropRect(it, cropBorders) }
    }
    var pendingMenuTap by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    var scale by remember(pageKey) { mutableFloatStateOf(1f) }
    var offset by remember(pageKey) { mutableStateOf(Offset.Zero) }
    // 跟手位移用 Animatable：松手未翻页时动画回弹到零，不瞬移、
    // 不停在半路（p7）。翻页时先复位再回调。
    val swipeOffset = remember(pageKey) {
        Animatable<Offset, AnimationVector2D>(Offset.Zero, Offset.VectorConverter)
    }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    // p36：showingOriginal 不随 bitmap 重置——切到原图后
    // 翻页仍看原图、后台照常翻译，点「看译图」回来；
    // 退出翻译（覆盖层离场）后自动复位。peeking 为长按
    // 预览对侧，松手恢复。detailExpanded 点状态牌展开。
    var showingOriginal by rememberSaveable { mutableStateOf(false) }
    var peeking by remember { mutableStateOf(false) }
    var detailExpanded by remember(pageKey) { mutableStateOf(false) }
    val effectiveOriginal = showingOriginal xor peeking
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val infoDescription = stringResource(MR.strings.romi_translation_detail)
    val toggleOriginalDescription = if (effectiveOriginal) {
        stringResource(MR.strings.romi_view_translated)
    } else {
        stringResource(MR.strings.romi_view_original)
    }
    // p40 控件自动淡出：沉浸时感叹号/看原图不常驻遮挡
    // 顶部气泡，无操作 3.5s 淡出，点画面/翻页/菜单出现
    // 时唤回；翻译中进度卡与展开的详情不淡出。
    var controlsVisible by remember(pageKey) { mutableStateOf(true) }
    val controlsAlpha by animateFloatAsState(
        targetValue = if (controlsVisible || menuVisible || detailExpanded) 1f else 0f,
        animationSpec = tween(RomiTokens.Motion.StandardMs),
        label = "overlayControlsAlpha",
    )
    LaunchedEffect(controlsVisible, menuVisible, detailExpanded) {
        onControlsVisibleChanged(controlsVisible || menuVisible || detailExpanded)
    }
    // 顶栏打开即视为有操作：关闭顶栏后控件/按钮保持可见，
    // 由下方 3.5s 计时再淡出（避免关闭后按钮停在不可见态）。
    LaunchedEffect(menuVisible) {
        if (menuVisible) controlsVisible = true
    }
    LaunchedEffect(controlsVisible, menuVisible, detailExpanded, isTranslating, bitmap) {
        if (controlsVisible && !menuVisible && !detailExpanded && !isTranslating) {
            delay(3_500L)
            controlsVisible = false
        }
    }
    var lastTapTime by remember(pageKey) { mutableLongStateOf(0L) }
    // 4.7.71：主线程阻塞监控只在翻译进行中运行，译完/切原图后不再每秒唤醒主线程。
    LaunchedEffect(isTranslating) {
        if (!isTranslating) return@LaunchedEffect
        var lastMs = System.currentTimeMillis()
        while (true) {
            delay(1_000L)
            val nowMs = System.currentTimeMillis()
            val driftMs = nowMs - lastMs - 1_000L
            if (driftMs in 251L..10_000L) onMainThreadStall(driftMs)
            lastMs = nowMs
        }
    }
    val thresholdPx = with(LocalDensity.current) { 48.dp.toPx() }
    val tapSlopPx = with(LocalDensity.current) { 24.dp.toPx() }
    // p39 操作日志定位：译图位图/裁剪区/容器/缩放档，
    // 与原图对照即可确认缩小出在哪一环。
    LaunchedEffect(bitmap, cropRect, containerSize, imageScaleTypeValue, cropBorders) {
        if (bitmap != null && cropRect != null && containerSize != IntSize.Zero) {
            val dst = overlayDstRect(
                cropRect.width, cropRect.height,
                containerSize.width, containerSize.height,
                imageScaleTypeValue,
            ).second
            onDisplayInfo(
                "bitmap=${bitmap.width}x${bitmap.height}" +
                    " crop=${cropRect.left},${cropRect.top}-${cropRect.right},${cropRect.bottom}" +
                    " container=${containerSize.width}x${containerSize.height}" +
                    " scaleType=$imageScaleTypeValue cropBorders=$cropBorders" +
                    " 缩放比=${"%.3f".format(dst.width / cropRect.width)}",
            )
        }
    }

    // p32 看原图点几次才切换：旧版 Button 是全屏手势 Box
    // 的子组件，父级 awaitEachGesture 对每个事件全量
    // consume()（含按钮区域的 down/up），与 Button 的
    // clickable 抢同一手势，忙时点击被吞要多点几次。
    // 对照 Compose 官方手势模型：子组件先消费、父级不应
    // 全量 consume。现按钮移到手势层外做兄弟节点盖在
    // 上层，事件先到按钮，手势层只管图面滑动/缩放。
    Box(modifier = modifier.fillMaxSize()) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            // p26/p36：手势层本身透明；底色只在显示译图时
            // 由内层图面 Box 承担（p37 跟随背景色设置/智能
            // 背景），翻译中/看原图/长按预览时透出原图。
            .onSizeChanged { containerSize = it }
            .then(
                if (bitmap == null) {
                    // p40 翻译中无译图：手势透传给 viewer，
                    // 原图可正常缩放/点按，只留进度卡+取消。
                    Modifier
                } else {
                    Modifier.pointerInput(
                        pageKey,
                        showingOriginal,
                        verticalSwipe,
                        reversedSwipe,
                        thresholdPx,
                        tapSlopPx,
                    ) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    controlsVisible = true
                    var snapJob: kotlinx.coroutines.Job? = null
                    var moveTotal = Offset.Zero
                    var velocity = Offset.Zero
                    var lastMoveMs = down.uptimeMillis
                    var lastDragTotal = Offset.Zero
                    val downTime = down.uptimeMillis
                    var dragTotal = Offset.Zero
                    var multiTouch = false
                    var pressed = true
                    var peeked = false
                    // p36 长按预览、p40 缩放时也可长按看原图
                    // （松手恢复缩放译图，状态不丢）；450ms
                    // 未动才切对侧，滑动/双指即取消，不抢手势。
                    val peekJob = if (bitmap != null) {
                        scope.launch {
                            delay(450L)
                            if (pressed && !multiTouch &&
                                abs(moveTotal.x) < tapSlopPx &&
                                abs(moveTotal.y) < tapSlopPx
                            ) {
                                peeking = true
                                peeked = true
                                onOriginalToggle(!showingOriginal, true)
                            }
                        }
                    } else {
                        null
                    }
                    scope.launch { swipeOffset.stop() }
                    while (pressed) {
                        val event = awaitPointerEvent()
                        if (event.changes.size > 1) multiTouch = true
                        moveTotal += event.changes.firstOrNull { it.id == down.id }
                            ?.positionChangeIgnoreConsumed() ?: Offset.Zero
                        if (multiTouch ||
                            abs(moveTotal.x) >= tapSlopPx ||
                            abs(moveTotal.y) >= tapSlopPx
                        ) {
                            peekJob?.cancel()
                            pendingMenuTap?.cancel()
                            if (peeking) peeking = false
                        }
                        if (multiTouch || scale > 1.01f) {
                            // 缩放后才自由平移；缩回接近 1 时吸附复位，
                            // 防轻微捏合后整页被拖着跑不回位（p7）。
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            scale = (scale * zoom).coerceIn(1f, 5f)
                            if (scale <= 1.01f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                val maxX = containerSize.width * (scale - 1f) / 2f
                                val maxY = containerSize.height * (scale - 1f) / 2f
                                val next = offset + pan
                                offset = Offset(
                                    next.x.coerceIn(-maxX, maxX),
                                    next.y.coerceIn(-maxY, maxY),
                                )
                            }
                            dragTotal = Offset.Zero
                        } else {
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.first()
                            dragTotal += change.positionChangeIgnoreConsumed()
                            // 未缩放只跟手主轴、副轴锁定；阻尼 0.85
                            // 让跟手有翻页感而不是整图被拖走。
                            val locked = overlayAxisLockedOffset(
                                dragTotal.x,
                                dragTotal.y,
                                tapSlopPx,
                            )
                            // p32 跟手合并：旧版每个 move 事件
                            // launch 一个 snapTo 协程塞主线程队列，
                            // 拖动时与点击/绘制抢帧；现取消上一
                            // 个未执行 snap，只留最新位移。
                            snapJob?.cancel()
                            snapJob = scope.launch {
                                swipeOffset.snapTo(locked * 0.85f)
                            }
                        }
                        val nowMs = event.changes.firstOrNull()?.uptimeMillis ?: lastMoveMs
                        val dtMs = nowMs - lastMoveMs
                        if (dtMs > 0) {
                            velocity = (dragTotal - lastDragTotal) * (1000f / dtMs)
                            lastMoveMs = nowMs
                            lastDragTotal = dragTotal
                        }
                        event.changes.forEach { it.consume() }
                        pressed = event.changes.any { it.pressed }
                    }
                    peekJob?.cancel()
                    if (peeking) peeking = false
                    if (multiTouch) {
                        scope.launch {
                            swipeOffset.animateTo(Offset.Zero, tween(RomiTokens.Motion.StandardMs))
                        }
                        return@awaitEachGesture
                    }
                    val isTap = abs(moveTotal.x) < tapSlopPx &&
                        abs(moveTotal.y) < tapSlopPx
                    // 长按预览松手只恢复，不算点按/双击。
                    if (peeked && isTap) return@awaitEachGesture
                    if (isTap) {
                        // p40 点按分区恢复：左右区立即翻页不延迟，
                        // 中心区才等双击判定切菜单；缩放时点按
                        // 只切菜单/双击缩放，不翻页。
                        val fraction = if (containerSize.width > 0 &&
                            containerSize.height > 0
                        ) {
                            Offset(
                                down.position.x / containerSize.width,
                                down.position.y / containerSize.height,
                            )
                        } else {
                            Offset(0.5f, 0.5f)
                        }
                        val tapAction = if (scale > 1.01f) {
                            OverlayTapAction.Menu
                        } else {
                            resolveTapAction(fraction)
                        }
                        onTapLog(
                            "action=$tapAction x=${fraction.x} y=${fraction.y}" +
                                " menuVisible=$menuVisible controlsVisible=$controlsVisible" +
                                " scale=$scale showingOriginal=$showingOriginal",
                        )
                        when (tapAction) {
                            OverlayTapAction.Forward -> {
                                pendingMenuTap?.cancel()
                                lastTapTime = 0L
                                onSwipeForward()
                            }
                            OverlayTapAction.Backward -> {
                                pendingMenuTap?.cancel()
                                lastTapTime = 0L
                                onSwipeBackward()
                            }
                            OverlayTapAction.Menu -> {
                                if (downTime - lastTapTime in 1..300) {
                                    // p40 双击放大到点/再双击复位，
                                    // 同原图 viewer，不切换菜单。
                                    pendingMenuTap?.cancel()
                                    val target = overlayDoubleTapScale(scale)
                                    if (target <= 1.01f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = target
                                        val center = Offset(
                                            containerSize.width / 2f,
                                            containerSize.height / 2f,
                                        )
                                        val maxX = containerSize.width * (target - 1f) / 2f
                                        val maxY = containerSize.height * (target - 1f) / 2f
                                        val anchored = (down.position - center) * (1f - target)
                                        offset = Offset(
                                            anchored.x.coerceIn(-maxX, maxX),
                                            anchored.y.coerceIn(-maxY, maxY),
                                        )
                                    }
                                    scope.launch { swipeOffset.snapTo(Offset.Zero) }
                                    lastTapTime = 0L
                                } else {
                                    lastTapTime = downTime
                                    // p39 中心单击切换菜单：延迟
                                    // 320ms 等双击判定。
                                    pendingMenuTap?.cancel()
                                    pendingMenuTap = scope.launch {
                                        delay(320L)
                                        onTapLog("中心点按延迟到期，切换菜单")
                                        onTapToggleMenu()
                                    }
                                }
                            }
                        }
                        return@awaitEachGesture
                    }
                    if (scale > 1.01f) {
                        scope.launch {
                            swipeOffset.animateTo(Offset.Zero, tween(RomiTokens.Motion.StandardMs))
                        }
                        return@awaitEachGesture
                    }
                    val direction = overlayFlingDirection(
                        dragTotal.x,
                        dragTotal.y,
                        velocity.x,
                        velocity.y,
                        verticalSwipe,
                        reversedSwipe,
                        thresholdPx,
                    )
                    when (direction) {
                        OverlaySwipe.Forward, OverlaySwipe.Backward -> {
                            // 翻页后复位：先归零再回调，新页不带旧位移。
                            scope.launch { swipeOffset.snapTo(Offset.Zero) }
                            if (direction == OverlaySwipe.Forward) {
                                onSwipeForward()
                            } else {
                                onSwipeBackward()
                            }
                        }
                        // 未达阈值：松手回弹到原位。
                        OverlaySwipe.None -> scope.launch {
                            swipeOffset.animateTo(Offset.Zero, tween(RomiTokens.Motion.StandardMs))
                        }
                    }
                }
                    }
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (imageBitmap != null) {
            // 采样源常驻：切原图/长按预览时不卸载录制层，只隐藏译图内容，
            // 避免玻璃按钮的 layerBackdrop 失去宿主节点。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(pageBackdrop)
                    .background(if (effectiveOriginal) Color.Transparent else backgroundColor),
                contentAlignment = Alignment.Center,
            ) {
                if (!effectiveOriginal) {
                    // p39 与原图同尺寸：按裁边区 + 缩放档绘制，
                    // imageModifier 带 viewer 同款 insets 边距。
                    Canvas(
                        modifier = imageModifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x + swipeOffset.value.x
                                translationY = offset.y + swipeOffset.value.y
                            },
                    ) {
                        val rect = cropRect ?: return@Canvas
                        val (dstOffset, dstSize) = overlayDstRect(
                            srcWidth = rect.width,
                            srcHeight = rect.height,
                            containerWidth = size.width.roundToInt(),
                            containerHeight = size.height.roundToInt(),
                            scaleTypeValue = imageScaleTypeValue,
                        )
                        drawImage(
                            image = imageBitmap,
                            srcOffset = IntOffset(rect.left, rect.top),
                            srcSize = IntSize(rect.width, rect.height),
                            dstOffset = IntOffset(
                                dstOffset.x.roundToInt(),
                                dstOffset.y.roundToInt(),
                            ),
                            dstSize = IntSize(
                                dstSize.width.roundToInt(),
                                dstSize.height.roundToInt(),
                            ),
                            filterQuality = FilterQuality.Medium,
                        )
                    }
                }
            }
        }

    }
        // p36 信息层级：左上同一位置只出现一个元素——
        // 状态牌/进度卡在手势层外（同 p32 按钮），点击不被吞。
        // 翻译中是进度卡，译图/原图时是状态小牌；
        // 引擎、耗时、诊断、手势说明点感叹号才展开，不常驻堆叠。
        // p38/4.7.65：顶栏（含状态栏 inset）实际高度随字号可能
        // 高于 64dp，菜单打开时控件不再贴顶栏底边下移（旧版会
        // 被顶栏盖住半截）。卡片/进度框统一用一次 200ms 位移
        // 从顶部让到顶栏下方；状态栏高度取不含显隐变化的
        // statusBarsIgnoringVisibility，并进同一次动画，避免系统栏
        // 200ms 后显隐再跳一次（顿两下）。
        val statusBarHeight = with(LocalDensity.current) {
            WindowInsets.statusBarsIgnoringVisibility.getTop(this).toDp()
        }
        val controlsTopOffset by animateDpAsState(
            targetValue = when {
                menuVisible -> statusBarHeight + 80.dp
                fullscreen -> 16.dp
                else -> statusBarHeight + 16.dp
            },
            animationSpec = tween(RomiTokens.Motion.StandardMs),
            label = "overlayControlTop",
        )
        // 两颗圆按钮固定停在常态位置（非全屏在状态栏下，全屏贴顶）；
        // 顶栏打开时顶栏覆盖此区且按钮淡出藏到顶栏下，既不露半截
        // 也不与进度框/详情卡重叠；关闭时随顶栏滑出用 200ms 淡入
        // 一次复位，不做位移，消除收起的二次跳位。
        val buttonRestTopOffset = when {
            fullscreen -> 16.dp - 4.dp
            else -> statusBarHeight + 16.dp - 4.dp
        }
        val buttonAlpha by animateFloatAsState(
            targetValue = if (menuVisible) {
                0f
            } else if (controlsVisible || detailExpanded) {
                1f
            } else {
                0f
            },
            animationSpec = tween(RomiTokens.Motion.StandardMs),
            label = "overlayButtonAlpha",
        )
        val cardColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f)
        val cardBorder = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
        )
        if (isTranslating || progressLabel != null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset { IntOffset(0, controlsTopOffset.roundToPx()) }
                    // 有译图时右侧还有原图/译图圆按钮，给按钮留出
                    // 右侧通道，窄屏进度框不挤到按钮下面（字挤）。
                    .padding(
                        start = 16.dp,
                        end = if (bitmap != null) 72.dp else 16.dp,
                        bottom = 16.dp,
                    ),
                shape = RomiTokens.Radius.DialogShape,
                color = cardColor,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                border = cardBorder,
            ) {
                Column(
                    modifier = Modifier
                        .width(264.dp)
                        .padding(
                            horizontal = RomiTokens.Spacing.Large,
                            vertical = RomiTokens.Spacing.Medium,
                        ),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = progressLabel ?: stringResource(MR.strings.romi_translating),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        // p40 百分比只留一处：标签已含 % 时右侧
                        // 不再重复；取消挨着进度（右上只管原图/译图）。
                        if (progressFraction != null &&
                            progressLabel?.contains("%") != true
                        ) {
                            Text(
                                text = "${(progressFraction * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        TextButton(
                            onClick = {
                                onControlTap()
                                controlsVisible = true
                                onDismiss()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
                            Text(
                                text = stringResource(MR.strings.action_cancel),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    if (progressFraction != null) {
                        LinearProgressIndicator(
                            progress = { progressFraction },
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp),
                        )
                    } else {
                        LinearProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp),
                        )
                    }
                }
            }
        } else if (bitmap != null) {
            // 4.7.71：感叹号详情按钮常驻，展开时淡出，避免与详情卡同时响应点按。
            // 48dp 点击区 + 40dp 圆形视觉；外层 padding 减 4dp 保持圆心原位。
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .graphicsLayer { alpha = if (detailExpanded) 0f else buttonAlpha }
                    .offset { IntOffset(0, buttonRestTopOffset.roundToPx()) }
                    .padding(
                        start = 12.dp,
                        end = 16.dp,
                        bottom = 16.dp,
                    )
                    .size(RomiTokens.Sizing.TopBarAction)
                    .clip(CircleShape)
                    .clickable(enabled = !menuVisible && controlsVisible && !detailExpanded) {
                        onControlTap()
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        controlsVisible = true
                        detailExpanded = true
                    }
                    .semantics { contentDescription = infoDescription }
                    .then(
                        if (!menuVisible && controlsVisible && !detailExpanded) {
                            Modifier
                        } else {
                            Modifier.clearAndSetSemantics {}
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(RomiTokens.Sizing.OverlayButton)
                        .liquidGlassSurface(pageBackdrop, isLightTheme, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(RomiTokens.Sizing.IconMedium),
                    )
                }
            }

            // 4.7.71：详情卡入场淡入 + 轻微缩放，退出快速淡出（单层无跳闪）。
            AnimatedVisibility(
                visible = detailExpanded,
                modifier = Modifier.align(Alignment.TopStart),
                enter = fadeIn(tween(RomiTokens.Motion.StandardMs)) +
                    scaleIn(
                        initialScale = 0.94f,
                        animationSpec = tween(RomiTokens.Motion.StandardMs),
                    ),
                exit = fadeOut(tween(RomiTokens.Motion.InstantMs)),
            ) {
                Surface(
                    onClick = {
                        onControlTap()
                        controlsVisible = true
                        detailExpanded = !detailExpanded
                    },
                    modifier = Modifier
                        .graphicsLayer { alpha = controlsAlpha }
                        .offset { IntOffset(0, controlsTopOffset.roundToPx()) }
                        .padding(
                            start = RomiTokens.Spacing.Large,
                            end = 72.dp,
                            bottom = RomiTokens.Spacing.Large,
                        ),
                    shape = RomiTokens.Radius.DialogShape,
                    color = cardColor,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    border = cardBorder,
                ) {
                    Column(
                        modifier = Modifier
                            .width(264.dp)
                            .padding(
                                horizontal = RomiTokens.Spacing.Large,
                                vertical = RomiTokens.Spacing.Medium,
                            ),
                        verticalArrangement = Arrangement.spacedBy(
                            RomiTokens.Spacing.Small,
                        ),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 28.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = engineLabel ?: stringResource(MR.strings.romi_translation_label),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = MaterialSymbols.Rounded.Close,
                                contentDescription = stringResource(MR.strings.romi_collapse),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        if (diagnostics != null) {
                            Text(
                                text = diagnostics,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(
                                alpha = RomiTokens.Border.OutlineAlpha,
                            ),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(
                                RomiTokens.Spacing.Small,
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                onClick = {
                                    onControlTap()
                                    detailExpanded = false
                                    onRetry()
                                },
                                shape = RomiTokens.Radius.PillShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp,
                                modifier = Modifier.weight(1f)
                                    .heightIn(min = RomiTokens.Sizing.TouchTargetMin),
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = stringResource(MR.strings.romi_retranslate),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Surface(
                                onClick = {
                                    onControlTap()
                                    detailExpanded = false
                                    if (pretranslateRunning) {
                                        onCancelPretranslate()
                                    } else {
                                        onPretranslateChapter()
                                    }
                                },
                                shape = RomiTokens.Radius.PillShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp,
                                modifier = Modifier.weight(1f)
                                    .heightIn(min = RomiTokens.Sizing.TouchTargetMin),
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = stringResource(
                                            if (pretranslateRunning) {
                                                MR.strings.romi_cancel_pretranslate
                                            } else {
                                                MR.strings.romi_pretranslate_chapter
                                            },
                                        ),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        // p43 预译进度小牌：感叹号下方，淡出跟随控件，
        // 翻页阅读时瞥一眼知道进度，不遮气泡主体。
        // 4.7.71：小牌出现/消失也带动画，不再硬切。
        AnimatedVisibility(
            visible = pretranslateLabel != null && !detailExpanded,
            modifier = Modifier.align(Alignment.TopStart),
            enter = fadeIn(tween(RomiTokens.Motion.StandardMs)) +
                slideInVertically(
                    animationSpec = tween(RomiTokens.Motion.StandardMs),
                    initialOffsetY = { -it / 4 },
                ),
            exit = fadeOut(tween(RomiTokens.Motion.InstantMs)),
        ) {
            Surface(
                modifier = Modifier
                    .graphicsLayer { alpha = controlsAlpha }
                    .offset {
                        val progressGap = if (isTranslating || progressLabel != null) {
                            84.dp
                        } else {
                            60.dp
                        }
                        IntOffset(0, (controlsTopOffset + progressGap).roundToPx())
                    }
                    .padding(start = 16.dp)
                    .then(
                        if (controlsVisible || menuVisible || detailExpanded) {
                            Modifier
                        } else {
                            Modifier.clearAndSetSemantics {}
                        },
                    ),
                shape = RomiTokens.Radius.PillShape,
                color = cardColor,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                border = cardBorder,
            ) {
                Text(
                    text = pretranslateLabel.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(
                        horizontal = RomiTokens.Spacing.Medium,
                        vertical = RomiTokens.Spacing.Small,
                    ),
                )
            }
        }
        // p36：按钮与顶/底栏、页码牌同一套（半透明 surface
        // 小牌），不再是实心 primary 大按钮；翻译中无译图
        // 可切，按钮作「取消」逃生口，仍在手势层外（p32）。
        if (bitmap != null) {
            // 48dp 点击区 + 40dp 圆形视觉；外层 padding 减 4dp 保持圆心原位。
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .graphicsLayer { alpha = buttonAlpha }
                    .offset { IntOffset(0, buttonRestTopOffset.roundToPx()) }
                    .padding(
                        start = 16.dp,
                        end = 12.dp,
                        bottom = 16.dp,
                    )
                    .size(RomiTokens.Sizing.TopBarAction)
                    .clip(CircleShape)
                    .clickable(enabled = !menuVisible && (controlsVisible || detailExpanded)) {
                        onControlTap()
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        controlsVisible = true
                        showingOriginal = !showingOriginal
                        onOriginalToggle(showingOriginal, false)
                    }
                    .semantics {
                        contentDescription = toggleOriginalDescription
                    }
                    .then(
                        if (!menuVisible && (controlsVisible || detailExpanded)) {
                            Modifier
                        } else {
                            Modifier.clearAndSetSemantics {}
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(RomiTokens.Sizing.OverlayButton)
                        .liquidGlassSurface(pageBackdrop, isLightTheme, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.Image,
                        contentDescription = null,
                        tint = if (effectiveOriginal) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.size(RomiTokens.Sizing.IconMedium),
                    )
                }
            }
        }
    }
}
