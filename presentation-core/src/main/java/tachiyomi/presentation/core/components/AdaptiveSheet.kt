package tachiyomi.presentation.core.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidthIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import tachiyomi.presentation.core.theme.RomiCoreTokens

@Composable
fun AdaptiveSheet(
    isTabletUi: Boolean,
    enableImplicitDismiss: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    // p50 长文本设置面（如阅读设置）传实色不透明，
    // 漫画不透出来字才看得清；null 保持玻璃半透明，
    // 只给顶栏/底栏/短弹窗。Boss 2026-12-14 定。
    containerColor: Color? = null,
    // p63 玻璃弹窗面：app 层按 GlassTokens 算好 tint/rim
    // 传入（本模块读不到 app token）。长文本
    // 实色面 isGlassSurface=false，不画高光/rim。
    // Dialog 独立窗口不采 Kyant backdrop（跨窗坐标抛错，
    // 见 GlassBlur.glassDialogSurface 注释），窗内降级面。
    isGlassSurface: Boolean = containerColor == null,
    rimColor: Color = RomiCoreTokens.Brand.PureWhite.copy(alpha = 0.45f),
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    if (isTabletUi) {
        var targetAlpha by remember { mutableFloatStateOf(0f) }
        val alpha by animateFloatAsState(
            targetValue = targetAlpha,
            animationSpec = sheetAnimationSpec,
            label = "alpha",
        )
        val internalOnDismissRequest: () -> Unit = {
            // p68 淡出播完再回调（原先设 0 立刻回调，
            // 退场动画实际看不见）。
            scope.launch {
                targetAlpha = 0f
                kotlinx.coroutines.delay(SHEET_ANIMATION_MS.toLong())
                onDismissRequest()
            }
        }
        Box(
            modifier = Modifier
                .clickable(
                    interactionSource = null,
                    indication = null,
                    enabled = enableImplicitDismiss,
                    onClick = internalOnDismissRequest,
                )
                .fillMaxSize()
                .alpha(alpha),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier
                    .requiredWidthIn(max = 460.dp)
                    .clickable(
                        interactionSource = null,
                        indication = null,
                        onClick = {},
                    )
                    .systemBarsPadding()
                    .padding(vertical = 16.dp)
                    .then(modifier),
                // 4.7.71：弹窗圆角走 RomiCoreTokens，避免核心模块硬编码。
                shape = RomiCoreTokens.Radius.DialogShape,
                color = containerColor
                    ?: MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                content = {
                    BackHandler(
                        enabled = enableImplicitDismiss && remember { derivedStateOf { alpha > 0f } }.value,
                        onBack = internalOnDismissRequest,
                    )
                    // Fork V4.7 (4.6.34): frosted sheet — top highlight on a Box
                    // inside the Surface (on the Surface's own modifier it would be
                    // covered by its background color; SectionCard's note). Same
                    // white @ 0.10 -> transparent recipe as the bookshelf cards.
                    Box(
                        modifier = if (isGlassSurface) {
                            Modifier.drawBehind {
                                // 顶部高光（白 @0.10 渐隐，玻璃配方）。
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        0f to RomiCoreTokens.Brand.PureWhite.copy(alpha = 0.10f),
                                        0.35f to Color.Transparent,
                                    ),
                                )
                                // rim 高光顶边（不再画雾玫瑰发丝线，与 RomiDialog 统一）。
                                drawRect(
                                    color = rimColor,
                                    size = androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx()),
                                )
                            }
                        } else {
                            Modifier
                        },
                    ) {
                        content()
                    }
                },
            )

            LaunchedEffect(Unit) {
                targetAlpha = 1f
            }
        }
    } else {
        val anchoredDraggableState = rememberSaveable(saver = AnchoredDraggableState.Saver()) {
            AnchoredDraggableState(initialValue = 1)
        }
        // p75 弹窗首帧：anchors 要等 onSizeChanged 才建立，之前 offset 为
        // NaN、兜底 0 会让弹窗在最终位置闪一帧再跳回底部滑入。anchors
        // 就绪前整面透明，就绪后再启动上滑动画，首帧不再闪位/闪高。
        var anchorsReady by remember { mutableStateOf(false) }
        val flingBehavior = AnchoredDraggableDefaults.flingBehavior(
            state = anchoredDraggableState,
            positionalThreshold = { _: Float -> with(density) { 56.dp.toPx() } },
            animationSpec = sheetAnimationSpec,
        )
        val internalOnDismissRequest = {
            if (anchoredDraggableState.settledValue == 0) {
                scope.launch { anchoredDraggableState.animateTo(1) }
            }
        }
        Box(
            modifier = Modifier
                .clickable(
                    interactionSource = null,
                    indication = null,
                    onClick = internalOnDismissRequest,
                )
                .fillMaxSize()
                .onSizeChanged {
                    if (it.height > 0) {
                        val anchors = DraggableAnchors {
                            0 at 0f
                            1 at it.height.toFloat()
                        }
                        anchoredDraggableState.updateAnchors(anchors)
                        anchorsReady = true
                    }
                },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .clickable(
                        interactionSource = null,
                        indication = null,
                        onClick = {},
                    )
                    .then(
                        if (enableImplicitDismiss) {
                            Modifier.nestedScroll(
                                remember(anchoredDraggableState) {
                                    anchoredDraggableState.preUpPostDownNestedScrollConnection {
                                        scope.launch { anchoredDraggableState.settle(sheetAnimationSpec) }
                                    }
                                },
                            )
                        } else {
                            Modifier
                        },
                    )
                    .then(modifier)
                    .offset {
                        IntOffset(
                            0,
                            anchoredDraggableState.offset
                                .takeIf { it.isFinite() }
                                ?.roundToInt()
                                ?: 0,
                        )
                    }
                    .anchoredDraggable(
                        state = anchoredDraggableState,
                        orientation = Orientation.Vertical,
                        enabled = enableImplicitDismiss,
                        flingBehavior = flingBehavior,
                    )
                    .navigationBarsPadding()
                    .statusBarsPadding()
                    .alpha(if (anchorsReady) 1f else 0f),
                // 4.7.71：弹窗圆角走 RomiCoreTokens，避免核心模块硬编码。
                shape = RomiCoreTokens.Radius.DialogShape,
                color = containerColor
                    ?: MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                content = {
                    BackHandler(
                        enabled = enableImplicitDismiss && anchoredDraggableState.targetValue == 0,
                        onBack = internalOnDismissRequest,
                    )
                    // Fork V4.7 (4.6.34): frosted sheet — top highlight on a Box
                    // inside the Surface (see tablet branch note above).
                    Box(
                        modifier = if (isGlassSurface) {
                            Modifier.drawBehind {
                                // 顶部高光（白 @0.10 渐隐，玻璃配方）。
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        0f to RomiCoreTokens.Brand.PureWhite.copy(alpha = 0.10f),
                                        0.35f to Color.Transparent,
                                    ),
                                )
                                // rim 高光顶边（不再画雾玫瑰发丝线，与 RomiDialog 统一）。
                                drawRect(
                                    color = rimColor,
                                    size = androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx()),
                                )
                            }
                        } else {
                            Modifier
                        },
                    ) {
                        content()
                    }
                },
            )

            LaunchedEffect(anchoredDraggableState, anchorsReady) {
                if (!anchorsReady) return@LaunchedEffect
                scope.launch { anchoredDraggableState.animateTo(0) }
                snapshotFlow { anchoredDraggableState.settledValue }
                    .drop(1)
                    .filter { it == 1 }
                    .collectLatest {
                        onDismissRequest()
                    }
            }
        }
    }
}

private fun <T> AnchoredDraggableState<T>.preUpPostDownNestedScrollConnection(
    onFling: (velocity: Float) -> Unit,
) = object : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        val delta = available.toFloat()
        return if (delta < 0 && source == NestedScrollSource.UserInput) {
            dispatchRawDelta(delta).toOffset()
        } else {
            Offset.Zero
        }
    }

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        return if (source == NestedScrollSource.UserInput) {
            dispatchRawDelta(available.toFloat()).toOffset()
        } else {
            Offset.Zero
        }
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        val toFling = available.toFloat()
        return if (toFling < 0 && offset > anchors.minPosition()) {
            onFling(toFling)
            // since we go to the anchor with tween settling, consume all for the best UX
            available
        } else {
            Velocity.Zero
        }
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        onFling(available.toFloat())
        return if (targetValue != settledValue) {
            available
        } else {
            Velocity.Zero
        }
    }

    private fun Float.toOffset(): Offset = Offset(0f, this)

    @JvmName("velocityToFloat")
    private fun Velocity.toFloat() = this.y

    @JvmName("offsetToFloat")
    private fun Offset.toFloat(): Float = this.y
}

private const val SHEET_ANIMATION_MS = 300

private val sheetAnimationSpec = tween<Float>(durationMillis = SHEET_ANIMATION_MS)
