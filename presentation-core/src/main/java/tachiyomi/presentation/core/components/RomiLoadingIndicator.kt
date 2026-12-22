package tachiyomi.presentation.core.components

import android.animation.ValueAnimator
import android.os.Build
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 4.7.77：岚漫品牌加载动画「Rose Bloom」。
 *
 * 8 颗玫瑰色圆点在细环上做行波呼吸 + 中心柔光圆点脉动，
 * 替代旧版黑底圆形转圈与误用的列表骨架，深浅底/阅读器黑底都适用。
 * 系统关闭动画（开发者选项/无障碍减弱动态）时退化为静态图标。
 */
@Composable
fun RomiLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    val animatorsEnabled = Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
        ValueAnimator.areAnimatorsEnabled()

    val phase: Float
    val pulse: Float
    if (animatorsEnabled) {
        val transition = rememberInfiniteTransition(label = "RomiLoadingBloom")
        phase = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1400, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "RomiLoadingPhase",
        ).value
        pulse = transition.animateFloat(
            initialValue = 0.78f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "RomiLoadingPulse",
        ).value
    } else {
        phase = 0f
        pulse = 0.9f
    }

    Canvas(modifier = modifier.size(size)) {
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val minDim = this.size.minDimension
        val orbit = minDim * 0.34f
        val dotBase = minDim * 0.072f
        val petalCount = 8

        // 细环做基底，给黑底/浅底一个稳定的轮廓。
        drawCircle(
            color = color.copy(alpha = 0.14f),
            radius = orbit,
            center = center,
            style = Stroke(width = minDim * 0.022f, cap = StrokeCap.Round),
        )

        // 中心柔光。
        drawCircle(
            color = color.copy(alpha = 0.10f),
            radius = minDim * 0.20f * pulse,
            center = center,
        )
        drawCircle(
            color = color.copy(alpha = 0.55f),
            radius = minDim * 0.065f * pulse,
            center = center,
        )

        // 8 颗圆点行波：相位差产生绕环流动的呼吸感。
        repeat(petalCount) { index ->
            val angle = (index.toFloat() / petalCount) * 2f * PI.toFloat() - PI.toFloat() / 2f
            val wavePhase = (index.toFloat() / petalCount - phase + 1f) % 1f
            val wave = 0.5f + 0.5f * cos(wavePhase * 2f * PI.toFloat())
            val dotRadius = dotBase * (0.45f + 0.75f * wave) * pulse
            val dotCenter = Offset(
                x = center.x + orbit * cos(angle),
                y = center.y + orbit * sin(angle),
            )
            drawCircle(
                color = color.copy(alpha = 0.22f + 0.72f * wave),
                radius = dotRadius,
                center = dotCenter,
            )
        }
    }
}
