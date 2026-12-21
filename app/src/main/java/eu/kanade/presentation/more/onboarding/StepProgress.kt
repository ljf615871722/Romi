package eu.kanade.presentation.more.onboarding

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import eu.kanade.presentation.theme.RomiTokens

/** 四段式进度条，对应原型 .onb-steps / .onb-step-bar；4.7.72 起填充随步骤平滑过渡。 */
@Composable
internal fun StepProgress(currentStep: Int, totalSteps: Int) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(RomiTokens.Spacing.Small),
    ) {
        repeat(totalSteps) { index ->
            val isDone = index < currentStep
            val isCurrent = index == currentStep
            val scheme = MaterialTheme.colorScheme
            val fillFraction by animateFloatAsState(
                targetValue = when {
                    isDone -> 1f
                    isCurrent -> 0.5f
                    else -> 0f
                },
                animationSpec = tween(RomiTokens.Motion.StandardMs),
                label = "StepProgressFill",
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(RomiTokens.Radius.PillShape)
                    .background(scheme.surfaceVariant),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(fillFraction)
                        .background(
                            Brush.horizontalGradient(
                                listOf(scheme.primary, scheme.primary.copy(alpha = 0.65f)),
                            ),
                        ),
                )
            }
        }
    }
}
