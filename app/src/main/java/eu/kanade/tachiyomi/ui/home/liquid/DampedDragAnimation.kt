/*
 * Ported from Kyant0/AndroidLiquidGlass (kmp branch), Apache-2.0.
 * Copyright 2025 Kyant.
 * Source: app/src/commonMain/kotlin/com/kyant/backdrop/catalog/utils/DampedDragAnimation.kt
 *
 * 岚漫 p59 适配（其余逐行同官方）：包名改到 ui.home.liquid；
 * kotlin.time.Clock -> android.os.SystemClock.uptimeMillis()（单调时钟，
 * VelocityTracker 要的就是 uptime 口径）；awaitFrame() -> withFrameNanos { }。
 */
package eu.kanade.tachiyomi.ui.home.liquid

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.MutatorMutex
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.IntSize
import eu.kanade.presentation.theme.RomiTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs

class DampedDragAnimation(
    private val animationScope: CoroutineScope,
    val initialValue: Float,
    val valueRange: ClosedRange<Float>,
    val visibilityThreshold: Float,
    val initialScale: Float,
    val pressedScale: Float,
    val onDragStarted: DampedDragAnimation.(position: Offset) -> Unit,
    val onDragStopped: DampedDragAnimation.() -> Unit,
    val onDrag: DampedDragAnimation.(size: IntSize, dragAmount: Offset) -> Unit,
) {
    private val valueAnimationSpec =
        spring(
            RomiTokens.Motion.GlassBottomBar.IndicatorDamping,
            RomiTokens.Motion.GlassBottomBar.IndicatorStiffness,
            visibilityThreshold,
        )
    private val velocityAnimationSpec =
        spring(
            RomiTokens.Motion.GlassBottomBar.VelocityDamping,
            RomiTokens.Motion.GlassBottomBar.VelocityStiffness,
            visibilityThreshold * 10f,
        )
    private val pressProgressAnimationSpec =
        spring(
            RomiTokens.Motion.GlassBottomBar.PressDamping,
            RomiTokens.Motion.GlassBottomBar.PressStiffness,
            0.001f,
        )
    private val scaleXAnimationSpec =
        spring(
            RomiTokens.Motion.GlassBottomBar.ScaleXDamping,
            RomiTokens.Motion.GlassBottomBar.ScaleXStiffness,
            0.001f,
        )
    private val scaleYAnimationSpec =
        spring(
            RomiTokens.Motion.GlassBottomBar.ScaleYDamping,
            RomiTokens.Motion.GlassBottomBar.ScaleYStiffness,
            0.001f,
        )

    private val valueAnimation =
        Animatable(initialValue, visibilityThreshold)
    private val velocityAnimation =
        Animatable(0f, 5f)
    private val pressProgressAnimation =
        Animatable(0f, 0.001f)
    private val scaleXAnimation =
        Animatable(initialScale, 0.001f)
    private val scaleYAnimation =
        Animatable(initialScale, 0.001f)

    private val mutatorMutex = MutatorMutex()

    private val velocityTracker = VelocityTracker()

    val value: Float get() = valueAnimation.value
    val progress: Float
        get() {
            val span = valueRange.endInclusive - valueRange.start
            if (!span.isFinite() || span == 0f) return 0f
            val raw = (value - valueRange.start) / span
            return if (raw.isFinite()) raw.coerceIn(0f, 1f) else 0f
        }
    val targetValue: Float get() = valueAnimation.targetValue
    val pressProgress: Float get() = pressProgressAnimation.value
    val scaleX: Float get() = scaleXAnimation.value
    val scaleY: Float get() = scaleYAnimation.value
    val velocity: Float get() = velocityAnimation.value

    val modifier: Modifier = Modifier.pointerInput(Unit) {
        // 透明手势层压在页签内容上方：显式共享命中，点按才能同时到达下层 clickable。
        sharePointerInputWithSiblings()
        inspectDragGestures(
            onDragStart = { down ->
                onDragStarted(down.position)
                press()
            },
            onDragEnd = {
                onDragStopped()
                release()
            },
            onDragCancel = {
                onDragStopped()
                release()
            }
        ) { change, dragAmount ->
            onDrag(size, dragAmount)
        }
    }

    fun press() {
        velocityTracker.resetTracking()
        animationScope.launch {
            launch { pressProgressAnimation.animateTo(1f, pressProgressAnimationSpec) }
            launch { scaleXAnimation.animateTo(pressedScale, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(pressedScale, scaleYAnimationSpec) }
        }
    }

    fun release() {
        animationScope.launch {
            withFrameNanos { }
            if (value != targetValue) {
                val threshold = (valueRange.endInclusive - valueRange.start) * 0.025f
                snapshotFlow { valueAnimation.value }
                    .filter { abs(it - valueAnimation.targetValue) < threshold }
                    .first()
            }
            launch { pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec) }
            launch { scaleXAnimation.animateTo(initialScale, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(initialScale, scaleYAnimationSpec) }
        }
    }

    fun updateValue(value: Float) {
        val targetValue = value.coerceIn(valueRange)
        animationScope.launch {
            launch { valueAnimation.animateTo(targetValue, valueAnimationSpec) { updateVelocity() } }
        }
    }

    fun animateToValue(value: Float) {
        animationScope.launch {
            mutatorMutex.mutate {
                press()
                val targetValue = value.coerceIn(valueRange)
                launch { valueAnimation.animateTo(targetValue, valueAnimationSpec) }
                if (velocity != 0f) {
                    launch { velocityAnimation.animateTo(0f, velocityAnimationSpec) }
                }
                release()
            }
        }
    }

    private fun updateVelocity() {
        velocityTracker.addPosition(
            SystemClock.uptimeMillis(),
            Offset(value, 0f)
        )
        val span = valueRange.endInclusive - valueRange.start
        // 4.7.23 闪退修复：区间为 0 / 非有限时除零会出 NaN，宁可不更新速度。
        if (!span.isFinite() || span == 0f) return
        val rawVelocity = velocityTracker.calculateVelocity().x
        if (!rawVelocity.isFinite()) return
        val targetVelocity = rawVelocity / span
        if (!targetVelocity.isFinite()) return
        animationScope.launch { velocityAnimation.animateTo(targetVelocity, velocityAnimationSpec) }
    }
}
