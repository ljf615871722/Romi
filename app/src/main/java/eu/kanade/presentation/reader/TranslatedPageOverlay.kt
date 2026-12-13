package eu.kanade.presentation.reader

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import kotlinx.coroutines.launch
import kotlin.math.abs

/** 译图页滑动翻页方向判定（纯逻辑，verify 镜像判例覆盖）。 */
enum class OverlaySwipe { Forward, Backward, None }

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

/**
 * 日漫本地翻译的译图覆盖层：全屏盖在阅读器上。
 * 未缩放时单指滑动翻页（翻页后自动翻译下一页，见
 * ReaderViewModel.onPageSelected）；双指缩放、缩放后拖动看图，
 * 双击复位；点右上角按钮或再点底栏"翻译"切回原图。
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
    modifier: Modifier = Modifier,
) {
    if (bitmap == null && !isTranslating) return

    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    // 跟手位移用 Animatable：松手未翻页时动画回弹到零，不瞬移、
    // 不停在半路（p7）。翻页时先复位再回调。
    val swipeOffset = remember(bitmap) {
        Animatable<Offset, AnimationVector2D>(Offset.Zero, Offset.VectorConverter)
    }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val scope = rememberCoroutineScope()
    // 临时手势诊断：上次滑动位移与判定，真机确认翻页后删。
    var gestureDebug by remember(bitmap) { mutableStateOf<String?>(null) }
    var lastTapTime by remember(bitmap) { mutableLongStateOf(0L) }
    val thresholdPx = with(LocalDensity.current) { 48.dp.toPx() }
    val tapSlopPx = with(LocalDensity.current) { 24.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { containerSize = it }
            .pointerInput(bitmap, verticalSwipe, reversedSwipe, thresholdPx, tapSlopPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downTime = down.uptimeMillis
                    var dragTotal = Offset.Zero
                    var multiTouch = false
                    var pressed = true
                    scope.launch { swipeOffset.stop() }
                    while (pressed) {
                        val event = awaitPointerEvent()
                        if (event.changes.size > 1) multiTouch = true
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
                            scope.launch { swipeOffset.snapTo(locked * 0.85f) }
                        }
                        event.changes.forEach { it.consume() }
                        pressed = event.changes.any { it.pressed }
                    }
                    if (multiTouch) {
                        scope.launch {
                            swipeOffset.animateTo(Offset.Zero, tween(180))
                        }
                        return@awaitEachGesture
                    }
                    val isTap = abs(dragTotal.x) < tapSlopPx &&
                        abs(dragTotal.y) < tapSlopPx
                    if (isTap) {
                        if (downTime - lastTapTime in 1..300) {
                            scale = 1f
                            offset = Offset.Zero
                            scope.launch { swipeOffset.snapTo(Offset.Zero) }
                            lastTapTime = 0L
                        } else {
                            lastTapTime = downTime
                        }
                        return@awaitEachGesture
                    }
                    if (scale > 1.01f) {
                        scope.launch {
                            swipeOffset.animateTo(Offset.Zero, tween(180))
                        }
                        return@awaitEachGesture
                    }
                    val direction = overlaySwipeDirection(
                        dragTotal.x,
                        dragTotal.y,
                        verticalSwipe,
                        reversedSwipe,
                        thresholdPx,
                    )
                    gestureDebug = "滑 dx=${dragTotal.x.toInt()} dy=${dragTotal.y.toInt()} " +
                        "判定=$direction"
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
                            swipeOffset.animateTo(Offset.Zero, tween(200))
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = stringResource(MR.strings.action_translate_page),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x + swipeOffset.value.x,
                        translationY = offset.y + swipeOffset.value.y,
                    ),
            )
        }

        if (isTranslating && bitmap == null) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }

        // p13 左上角常驻：引擎徽标 + 实时进度条（中文标签，
        // 样式同诊断小字黑底白字，不挡右上角「看原图」）。
        if (engineLabel != null || progressLabel != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(16.dp),
            ) {
                if (engineLabel != null) {
                    Text(
                        text = "译：$engineLabel",
                        color = Color.White,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                if (progressLabel != null) {
                    Column(
                        modifier = Modifier
                            .padding(top = if (engineLabel != null) 8.dp else 0.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(text = progressLabel, color = Color.White)
                        if (progressFraction != null) {
                            LinearProgressIndicator(
                                progress = { progressFraction },
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(top = 6.dp)
                                    .width(160.dp),
                            )
                        } else {
                            LinearProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(top = 6.dp)
                                    .width(160.dp),
                            )
                        }
                    }
                }
            }
        }

        if (diagnostics != null && bitmap != null) {
            Text(
                text = diagnostics,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }

        gestureDebug?.let { debug ->
            Text(
                text = debug,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }

        Button(
            onClick = onDismiss,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(16.dp),
        ) {
            Text(stringResource(MR.strings.action_show_original_page))
        }
    }
}
