package eu.kanade.presentation.library.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import eu.kanade.presentation.theme.RomiTokens

/** 字母轨出现的最低条目数（Google Play Books 的规则：超过 25 个才显示）。 */
const val AZ_RAIL_MIN_ITEMS = 25

/** 字母轨的一格：字母 + 该字母下的本数；本数 0 表示没有，界面置灰不可点。 */
data class AzRailEntry(
    val letter: Char,
    val count: Int,
)

/**
 * P2: A–Z 字母轨（书架列表视图右侧，点字母/上下拖动跳到该首字母处）。
 *
 * 样式跟书架状态条（GroupFilterBar / TagFilterBar）一致：实色卡片
 * surfaceContainerLow + 16dp 圆角 + 发丝描边，宽度 44dp 保证触控区；
 * 字只用 labelSmall（11/14，App 字阶里“徽章数字、极小标注”那级）；
 * 颜色只用主题色——当前字母 primary、平时 onSurface、没有的字母 onSurface
 * 低透明度置灰、本数 onSurfaceVariant。不写死任何 hex。
 *
 * 手势：点按 + 按住拖动都跳；字母变化时给一次轻震动（TextHandleMove）。
 * 触点纵坐标按实测高度换算成字母序号，屏高变化不用改代码。
 */
@Composable
fun AzIndexRail(
    entries: List<AzRailEntry>,
    currentLetter: Char?,
    onLetterSelected: (Char) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    var railHeightPx by remember { mutableFloatStateOf(0f) }
    var lastLetter by remember { mutableStateOf<Char?>(null) }
    // onLetterSelected 换得比 entries 勤：动态视图里它闭包了分组折叠状态，
    // 折叠变了 entries 不变，pointerInput 不重启；用 rememberUpdatedState
    // 让手势协程永远调到最新的回调，不拿旧的折叠状态去算滚动位置。
    val currentOnLetterSelected by rememberUpdatedState(onLetterSelected)

    fun letterAt(yPx: Float): Char? {
        if (railHeightPx <= 0f || entries.isEmpty()) return null
        val index = ((yPx / railHeightPx) * entries.size).toInt().coerceIn(0, entries.lastIndex)
        return entries[index].letter
    }

    fun selectAt(yPx: Float) {
        val letter = letterAt(yPx) ?: return
        // 没有的字母不可点（置灰格不响应）。
        if ((entries.firstOrNull { it.letter == letter }?.count ?: 0) <= 0) return
        if (letter != lastLetter) {
            lastLetter = letter
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        currentOnLetterSelected(letter)
    }

    Surface(
        modifier = modifier.onSizeChanged { railHeightPx = it.height.toFloat() },
        shape = RomiTokens.Radius.CardShape,
        color = colors.surfaceContainerLow,
        border = BorderStroke(
            width = RomiTokens.Border.Hairline,
            color = colors.outlineVariant.copy(alpha = RomiTokens.Border.OutlineAlpha),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .width(RomiTokens.Sizing.TouchTargetMin)
                .pointerInput(entries) {
                    awaitPointerEventScope {
                        while (true) {
                            val down = awaitFirstDown()
                            selectAt(down.position.y)
                            // 按住拖动持续换字母；抬起结束本轮。
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null || !change.pressed) break
                                selectAt(change.position.y)
                            }
                        }
                    }
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            entries.forEach { entry ->
                val hasItems = entry.count > 0
                val isCurrent = entry.letter == currentLetter && hasItems
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(
                                SpanStyle(
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                ),
                            ) {
                                append(entry.letter.toString())
                            }
                            if (hasItems) {
                                append(" ")
                                withStyle(SpanStyle(color = colors.onSurfaceVariant)) {
                                    append(entry.count.toString())
                                }
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            isCurrent -> colors.primary
                            hasItems -> colors.onSurface
                            else -> colors.onSurface.copy(alpha = 0.35f)
                        },
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
