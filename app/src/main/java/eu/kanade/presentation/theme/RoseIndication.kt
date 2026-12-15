package eu.kanade.presentation.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 枫漫规范 v1 §5：全局统一的轻按压反馈。
 *
 * 替换 Foundation 的默认灰 ripple（LocalIndication）：按下时在当前点击区叠一层
 * 很淡的雾玫瑰圆角色块，不扩散、不铺灰、不遮挡内容。
 * 时长：90ms 淡入 / 140ms 淡出——这是按压专用例外，不套用 Motion 的 120/200/300 三档。
 * Material3 组件内部显式调用的 ripple() 走 LocalRippleConfiguration（同色低透明度），
 * 两套反馈颜色一致。
 */
class RosePressIndication(private val color: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        RosePressNode(interactionSource, color)

    override fun equals(other: Any?): Boolean = other is RosePressIndication && other.color == color

    override fun hashCode(): Int = color.hashCode()
}

private class RosePressNode(
    private val interactionSource: InteractionSource,
    private val color: Color,
) : Modifier.Node(), DrawModifierNode {
    private val progress = Animatable(0f)
    private var pressCount = 0
    private var collectJob: Job? = null

    override fun onAttach() {
        collectJob = coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        pressCount++
                        progress.animateTo(1f, tween(durationMillis = FengmanTokens.Motion.PressInMs))
                    }
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        pressCount = (pressCount - 1).coerceAtLeast(0)
                        if (pressCount == 0) {
                            progress.animateTo(0f, tween(durationMillis = FengmanTokens.Motion.PressOutMs))
                        }
                    }
                }
            }
        }
    }

    override fun onDetach() {
        collectJob?.cancel()
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val fraction = progress.value
        if (fraction > 0f) {
            drawRoundRect(
                color = color.copy(alpha = color.alpha * fraction),
                cornerRadius = CornerRadius(FengmanTokens.Radius.Input.toPx()),
            )
        }
    }
}
