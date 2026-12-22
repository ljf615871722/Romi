/*
 * Ported from Kyant0/AndroidLiquidGlass (kmp branch), Apache-2.0.
 * Copyright 2025 Kyant.
 * Source: app/src/commonMain/kotlin/com/kyant/backdrop/catalog/utils/InteractiveHighlight.kt
 *
 * 岚漫 p59 适配（其余同官方）：包名改到 ui.home.liquid；
 * RuntimeShader 需 API 33+，SDK < 33 时 shader 为 null，只留白色
 * Plus 叠加那一层（静态降级，运动不变）；去掉 @Language 注解
 * （不引入额外注解依赖）。offset 取 positionAnimation.value -
 * startPosition（相对按下点的位移）。
 */
package eu.kanade.tachiyomi.ui.home.liquid

import android.annotation.SuppressLint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.util.fastCoerceIn
import eu.kanade.presentation.theme.RomiTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@SuppressLint("NewApi")
class InteractiveHighlight(
    val animationScope: CoroutineScope,
    val position: (size: Size, offset: Offset) -> Offset = { _, offset -> offset }
) {
    private val pressProgressAnimationSpec = spring(
        RomiTokens.Motion.GlassBottomBar.HighlightDamping,
        RomiTokens.Motion.GlassBottomBar.HighlightStiffness,
        0.001f,
    )
    private val positionAnimationSpec = spring(
        RomiTokens.Motion.GlassBottomBar.HighlightDamping,
        RomiTokens.Motion.GlassBottomBar.HighlightStiffness,
        Offset.VisibilityThreshold,
    )

    private val pressProgressAnimation = Animatable(0f, 0.001f)
    private val positionAnimation =
        Animatable(Offset.Zero, Offset.VectorConverter, Offset.VisibilityThreshold)

    private var startPosition = Offset.Zero

    val pressProgress: Float get() = pressProgressAnimation.value
    val offset: Offset get() = positionAnimation.value - startPosition

    private val shader: RuntimeShader? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            RuntimeShader(
                """
                uniform float2 size;
                layout(color) uniform half4 color;
                uniform float radius;
                uniform float2 position;

                half4 main(float2 coord) {
                    float dist = distance(coord, position);
                    float intensity = smoothstep(radius, radius * 0.5, dist);
                    return color * intensity;
                }
                """
            )
        } else {
            null
        }

    val modifier: Modifier =
        Modifier.drawWithContent {
            val rawProgress = pressProgressAnimation.value
            val progress = if (rawProgress.isFinite()) rawProgress.coerceIn(0f, 1f) else 0f
            if (progress > 0f) {
                drawRect(
                    Color.White.copy(0.06f * progress),
                    blendMode = BlendMode.Plus
                )
                val shader = shader
                if (shader != null &&
                    size.width.isFinite() && size.height.isFinite() &&
                    size.width > 0f && size.height > 0f
                ) {
                    shader.apply {
                        val currentPosition = position(size, positionAnimation.value)
                        val width = size.width
                        val height = size.height
                        val px = if (currentPosition.x.isFinite()) currentPosition.x.fastCoerceIn(0f, width) else 0f
                        val py = if (currentPosition.y.isFinite()) currentPosition.y.fastCoerceIn(0f, height) else 0f
                        setFloatUniform("size", width, height)
                        setColorUniform("color", Color.White.copy(0.12f * progress).toArgb())
                        setFloatUniform("radius", (size.minDimension * 1.2f).takeIf { it.isFinite() } ?: 0f)
                        setFloatUniform("position", px, py)
                    }
                    drawRect(
                        ShaderBrush(shader),
                        blendMode = BlendMode.Plus
                    )
                }
            }
            drawContent()
        }

    val gestureModifier: Modifier =
        Modifier.pointerInput(animationScope) {
            // 与 DampedDragAnimation 一样，不能只靠“不消费事件”指望点击穿过。
            sharePointerInputWithSiblings()
            inspectDragGestures(
                onDragStart = { down ->
                    startPosition = down.position
                    animationScope.launch {
                        launch { pressProgressAnimation.animateTo(1f, pressProgressAnimationSpec) }
                        launch { positionAnimation.snapTo(startPosition) }
                    }
                },
                onDragEnd = {
                    animationScope.launch {
                        launch { pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec) }
                        launch { positionAnimation.animateTo(startPosition, positionAnimationSpec) }
                    }
                },
                onDragCancel = {
                    animationScope.launch {
                        launch { pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec) }
                        launch { positionAnimation.animateTo(startPosition, positionAnimationSpec) }
                    }
                }
            ) { change, _ ->
                animationScope.launch { positionAnimation.snapTo(change.position) }
            }
        }
}
