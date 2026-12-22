package tachiyomi.presentation.core.components

import android.animation.ValueAnimator
import android.os.Build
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import tachiyomi.presentation.core.theme.RomiCoreTokens

/**
 * 岚漫品牌加载动画「花信 · Petal Bloom」（1.1 选定方案 A）。
 *
 * 6 片玫瑰花瓣沿圆周依次呼吸明暗、伸缩径向距离，每循环缓慢转过一瓣（六重对称无缝），
 * 中心花蕊脉动；深浅底各有适配色阶。系统关闭动画时停在静态构图。
 */
@Composable
fun RomiLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    color: Color = MaterialTheme.colorScheme.primary,
    darkBackground: Boolean? = null,
) {
    val isDark = darkBackground ?: (MaterialTheme.colorScheme.surface.luminance() < 0.5f)
    val animatorsEnabled = Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
        ValueAnimator.areAnimatorsEnabled()

    val phase: Float
    val pulse: Float
    if (animatorsEnabled) {
        val transition = rememberInfiniteTransition(label = "RomiPetalBloom")
        phase = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = RomiCoreTokens.Motion.LoadingCycleMs, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "RomiPetalPhase",
        ).value
        pulse = 0.5f + 0.5f * sin(2f * PI.toFloat() * phase)
    } else {
        // 静态构图：停在两片高亮花瓣的平衡姿态
        phase = 0.08f
        pulse = 0.6f
    }

    Canvas(modifier = modifier.size(size)) {
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val minDim = this.size.minDimension
        val orbitBase = minDim * 0.161f
        val orbitWave = minDim * 0.039f
        val petalWBase = minDim * 0.064f
        val petalWWave = minDim * 0.014f
        val petalHBase = minDim * 0.122f
        val petalHWave = minDim * 0.028f
        val petalCount = 6

        val glowColor = if (isDark) lerp(color, RomiCoreTokens.Brand.PureWhite, 0.32f) else color
        val innerColor = color
        val outerColor = if (isDark) {
            lerp(color, RomiCoreTokens.Brand.MistPink, 0.42f)
        } else {
            lerp(color, RomiCoreTokens.Brand.MistRose, 0.38f)
        }

        // 中心柔光
        val haloRadius = minDim * (0.128f + 0.022f * pulse)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    glowColor.copy(alpha = if (isDark) 0.20f else 0.15f),
                    Color.Transparent,
                ),
                center = center,
                radius = haloRadius,
            ),
            radius = haloRadius,
            center = center,
        )

        val rotation = 360f * phase / petalCount
        val petals = Array(petalCount) { index ->
            val raw = 0.5f + 0.5f * cos(2f * PI.toFloat() * (phase - index.toFloat() / petalCount))
            val wave = raw.pow(1.35f)
            val thetaDeg = -90f + rotation + index * 360f / petalCount
            val theta = thetaDeg * PI.toFloat() / 180f
            val dist = orbitBase + orbitWave * wave
            Petal(
                x = center.x + cos(theta) * dist,
                y = center.y + sin(theta) * dist,
                rotation = thetaDeg + 90f,
                width = petalWBase + petalWWave * wave,
                height = petalHBase + petalHWave * wave,
                alpha = 0.16f + 0.84f * wave,
                wave = wave,
            )
        }

        // 花瓣外发光（径向渐变模拟柔和光晕，避免 API 限制的 BlurEffect）
        petals.forEach { petal ->
            if (petal.wave > 0.04f) {
                val glowR = petal.height * 0.82f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            glowColor.copy(alpha = 0.20f * petal.wave),
                            Color.Transparent,
                        ),
                        center = Offset(petal.x, petal.y),
                        radius = glowR,
                    ),
                    radius = glowR,
                    center = Offset(petal.x, petal.y),
                )
            }
        }

        // 花瓣本体：径向渐变椭圆
        petals.forEach { petal ->
            rotate(degrees = petal.rotation, pivot = Offset(petal.x, petal.y)) {
                drawOval(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            outerColor.copy(alpha = petal.alpha),
                            innerColor.copy(alpha = petal.alpha),
                        ),
                        start = Offset(petal.x, petal.y - petal.height / 2f),
                        end = Offset(petal.x, petal.y + petal.height / 2f),
                    ),
                    topLeft = Offset(petal.x - petal.width / 2f, petal.y - petal.height / 2f),
                    size = Size(petal.width, petal.height),
                )
            }
        }

        // 中心花蕊与高光
        val coreRadius = minDim * (0.019f + 0.004f * pulse)
        drawCircle(
            color = innerColor,
            radius = coreRadius,
            center = center,
        )
        drawCircle(
            color = RomiCoreTokens.Brand.PureWhite.copy(alpha = 0.75f),
            radius = coreRadius * 0.32f,
            center = Offset(center.x - coreRadius * 0.35f, center.y - coreRadius * 0.45f),
        )
    }
}

private data class Petal(
    val x: Float,
    val y: Float,
    val rotation: Float,
    val width: Float,
    val height: Float,
    val alpha: Float,
    val wave: Float,
)
