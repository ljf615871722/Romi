/*
 * Ported from Kyant0/AndroidLiquidGlass (kmp branch), Apache-2.0.
 * Copyright 2025 Kyant.
 * Source: app/src/commonMain/kotlin/com/kyant/backdrop/catalog/components/LiquidBottomTab.kt
 *
 * 岚漫 p59 适配（其余逐行同官方）：包名改到 ui.home.liquid；
 * com.kyant.shapes.Capsule -> RoundedCornerShape(percent = 50)
 * （免加 shapes 依赖）；graphicsLayer 内变量改名 tabScale 防遮蔽。
 * 新增 LocalLiquidBottomTabShowsBadge：角标只画可见层、不进
 * 隐形染色副本，LiquidBottomTabs 在副本 Row 上 provide false，
 * 这是报告里唯一要动官方双画结构的地方。
 */
package eu.kanade.tachiyomi.ui.home.liquid

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal val LocalLiquidBottomTabScale =
    staticCompositionLocalOf { { 1f } }

/** true = 可见层（画角标）；false = 隐形染色副本（不画角标）。 */
internal val LocalLiquidBottomTabShowsBadge =
    staticCompositionLocalOf { true }

/** true = 隐形染色副本：所有图标/文字统一用主题主色，供上层透镜采样。 */
internal val LocalLiquidBottomTabTintAccent =
    staticCompositionLocalOf { false }

/** true = 玻璃模式用上层透镜气泡显示选中主色，可见内容层保持正常深色。 */
internal val LocalLiquidBottomTabBubbleAccent =
    staticCompositionLocalOf { false }

/** true = 可见内容层（可点击）；false = 隐形副本（不挂 clickable，避免重复命中/语义）。 */
internal val LocalLiquidBottomTabInteractive =
    staticCompositionLocalOf { true }

/** 气泡当前连续位置（页签索引浮点值）；页签据此让选中主色随气泡连续过渡。 */
internal val LocalLiquidBottomTabPosition =
    staticCompositionLocalOf<() -> Float> { { 0f } }

/**
 * 页签染色权重：气泡中心在哪个页签附近，哪个页签就越多地染成主题主色。
 * 距离 0 -> 1；0.35 以内基本全亮；0.35~1 平滑衰减；>=1 -> 0。
 */
internal fun liquidBottomTabHighlight(index: Int, position: Float): Float {
    if (!position.isFinite()) return 0f
    val distance = kotlin.math.abs(index - position)
    val t = (1f - ((distance - 0.35f) / 0.65f)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

@Composable
fun RowScope.LiquidBottomTab(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val scale = LocalLiquidBottomTabScale.current
    val interactive = LocalLiquidBottomTabInteractive.current
    val isSelected = selected
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        modifier
            .clip(RoundedCornerShape(percent = 50))
            .then(
                if (interactive) {
                    Modifier
                        // 1.2.9：去掉 Material 水波纹胶囊（按压时会多出一块粉色
                        // 半透明椭圆，和玻璃气泡叠成"双胶囊"）；按压反馈统一由
                        // 液态气泡放大 + InteractiveHighlight 承担，语义保留。
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            role = Role.Tab,
                            onClick = onClick
                        )
                        .semantics { this.selected = isSelected }
                } else {
                    Modifier
                }
            )
            .fillMaxHeight()
            .weight(1f)
            .graphicsLayer {
                val tabScale = scale()
                scaleX = tabScale
                scaleY = tabScale
            },
        verticalArrangement = Arrangement.spacedBy(2f.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content
    )
}
