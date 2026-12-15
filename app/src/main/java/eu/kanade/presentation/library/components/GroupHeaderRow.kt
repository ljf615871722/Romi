package eu.kanade.presentation.library.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.ui.home.frostedTopHighlight
import eu.kanade.tachiyomi.ui.home.roseLiquidGlass
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.KeyboardArrowDown
import mihon.icons.materialsymbols.rounded.KeyboardArrowRight

/**
 * 分组吸顶标题行：左侧折叠箭头 + 组名 + 数量角标 +「动态」标签。
 * （Boss 2026-12-05：右侧排序 / 刷新两个按钮删了——刷新只是重排不是检查更新，
 * 排序是唯一单组排序入口但只存内存、重启就没；两个都用不上。）
 *
 * [collapsed] 为 false 时，子元素外部的 AnimatedVisibility 可平滑收起/展开附属内容；
 * 本组件自身仅负责标题行的渲染与点击回调。
 */
@Composable
fun GroupHeaderRow(
    label: String,
    count: Int,
    isDynamic: Boolean,
    collapsed: Boolean,
    onToggleCollapse: () -> Unit,
    // 长按分组名改名（为 null 时不挂长按）。点名字也是折叠/展开，与箭头一致；
    // 4.6.27 的教训：不要把 clickable 和 pointerInput detectTapGestures 叠在一起，
    // 外层会吃掉点击——用 combinedClickable。
    onRename: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shapes = MaterialTheme.shapes
    val typography = MaterialTheme.typography

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            // Fork V4.7 (4.6.34): frosted group header — surface 0.85 + top
            // highlight, same hand-drawn recipe as the bookshelf cards. No Haze:
            // headers are sticky and numerous; per-header blur would cost scrolling.
            .background(colors.surfaceContainerLow)
            .frostedTopHighlight()
            .padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
    ) {
        // 折叠箭头：44.dp 点击区。
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
                .clip(shapes.small)
                .clickable(onClick = onToggleCollapse)
                .semantics(mergeDescendants = true) {
                    contentDescription = if (collapsed) "展开分组：$label" else "折叠分组：$label"
                    role = Role.Button
                }
                .padding(horizontal = 10.dp),
        ) {
            Icon(
                imageVector = if (collapsed) {
                    MaterialSymbols.Rounded.KeyboardArrowRight
                } else {
                    MaterialSymbols.Rounded.KeyboardArrowDown
                },
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }

        Text(
            text = label,
            style = typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 4.dp)
                .then(
                    if (onRename != null) {
                        Modifier.combinedClickable(
                            onClick = onToggleCollapse,
                            onLongClick = onRename,
                        )
                    } else {
                        Modifier
                    },
                ),
        )

        // 数量角标（p75 Boss 红框：雾玫瑰液态玻璃 pill）。
        Text(
            text = count.toString(),
            style = typography.labelMedium,
            color = colors.onPrimaryContainer,
            modifier = Modifier
                .roseLiquidGlass(RoundedCornerShape(percent = 50))
                .padding(horizontal = 8.dp, vertical = 2.dp)
                .semantics {
                    contentDescription = "共 $count 项"
                },
        )

        // 动态分组小标签，仅动态分组显示。
        AnimatedVisibility(
            visible = isDynamic,
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            Text(
                text = "动态",
                style = typography.labelSmall,
                color = colors.onPrimaryContainer,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .roseLiquidGlass(RoundedCornerShape(percent = 50))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}
