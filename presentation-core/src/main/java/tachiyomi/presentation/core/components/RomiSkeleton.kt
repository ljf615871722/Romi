package tachiyomi.presentation.core.components

import android.animation.ValueAnimator
import android.os.Build
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import tachiyomi.presentation.core.theme.RomiCoreTokens

/**
 * 岚漫骨架屏呼吸透明度（4.7.75 抽公共）：尊重系统「移除动画」开关，
 * 关闭时退化为静态占位。
 */
@Composable
fun romiSkeletonPulseAlpha(): Float {
    val animatorsEnabled = Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
        ValueAnimator.areAnimatorsEnabled()
    return if (animatorsEnabled) {
        val transition = rememberInfiniteTransition(label = "RomiSkeletonPulse")
        val alpha by transition.animateFloat(
            initialValue = 0.36f,
            targetValue = 0.72f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "RomiSkeletonAlpha",
        )
        alpha
    } else {
        0.52f
    }
}

/** 4.7.75：通用骨架占位块（替代零散转圈），圆角/呼吸走统一 token。 */
@Composable
fun RomiSkeletonBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(RomiCoreTokens.Radius.Label),
) {
    val pulseAlpha = romiSkeletonPulseAlpha()
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = pulseAlpha)),
    )
}

/**
 * 岚漫 4.7.72：统一列表骨架屏（封面 + 标题/副标题占位），
 * 呼吸动画尊重系统「移除动画」开关，关闭时退化为静态占位。
 */
@Composable
fun RomiSkeletonList(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val pulseAlpha = romiSkeletonPulseAlpha()

    val coverShape = RoundedCornerShape(RomiCoreTokens.Radius.Cover)
    val lineShape = RoundedCornerShape(RomiCoreTokens.Radius.Label)

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(RomiCoreTokens.Spacing.Large),
        verticalArrangement = Arrangement.spacedBy(RomiCoreTokens.Spacing.Medium),
    ) {
        repeat(6) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RomiCoreTokens.Spacing.Medium),
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 56.dp, height = 78.dp)
                        .clip(coverShape)
                        .background(scheme.surfaceContainerHigh.copy(alpha = pulseAlpha)),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(RomiCoreTokens.Spacing.Small),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.72f)
                            .height(14.dp)
                            .clip(lineShape)
                            .background(scheme.surfaceContainerHigh.copy(alpha = pulseAlpha)),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.46f)
                            .height(12.dp)
                            .clip(lineShape)
                            .background(scheme.surfaceContainerHigh.copy(alpha = pulseAlpha)),
                    )
                }
            }
        }
    }
}
