package eu.kanade.presentation.library.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.KeyboardArrowDown
import mihon.icons.materialsymbols.rounded.KeyboardArrowRight

/**
 * 分组吸顶标题行（书架 v3 方案 B，Boss 2026-12-15 18:12 定）：
 * 左侧淡雾玫瑰圆形组标（分组首字）+ 折叠箭头 + 组名 + 数量胶囊 +「动态」描边标签。
 *
 * - 实色吸顶条，不做玻璃；去掉 4.7.7 留下的假玻璃高光（frostedTopHighlight）。
 * - 组标 / 箭头 / 组名点一下都是折叠展开；长按组名仍是改名。
 * - 玫瑰只用在 24dp 组标和数量胶囊上，小面积点缀；「动态」改成细描边标签。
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
            .background(colors.surfaceContainerLow)
            .drawBehind {
                // 吸顶条底部细分隔线，和下面卡片区分开。
                val stroke = 1.dp.toPx()
                drawLine(
                    color = colors.outlineVariant.copy(alpha = 0.6f),
                    start = Offset(0f, size.height - stroke / 2),
                    end = Offset(size.width, size.height - stroke / 2),
                    strokeWidth = stroke,
                )
            }
            .padding(start = 12.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
    ) {
        // 组标 + 折叠箭头：同一个点击区（至少 44dp 高），点组标或箭头都折叠/展开。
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
                .padding(end = 6.dp),
        ) {
            // 24dp 淡雾玫瑰圆形组标：分组名第一个字（中文备注名优先）。
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(colors.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label.firstOrNull()?.toString().orEmpty(),
                    style = typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onPrimaryContainer,
                    maxLines = 1,
                )
            }
            Icon(
                imageVector = if (collapsed) {
                    MaterialSymbols.Rounded.KeyboardArrowRight
                } else {
                    MaterialSymbols.Rounded.KeyboardArrowDown
                },
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier
                    .padding(start = 2.dp)
                    .size(18.dp),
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

        // 数量胶囊：淡雾玫瑰实底全圆。
        Text(
            text = count.toString(),
            style = typography.labelMedium,
            color = colors.onPrimaryContainer,
            modifier = Modifier
                .clip(RoundedCornerShape(percent = 50))
                .background(colors.primaryContainer)
                .padding(horizontal = 8.dp, vertical = 2.dp)
                .semantics {
                    contentDescription = "共 $count 项"
                },
        )

        // 动态分组小标签：细描边，不铺底。
        AnimatedVisibility(
            visible = isDynamic,
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            Text(
                text = "动态",
                style = typography.labelSmall,
                color = colors.tertiary,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .clip(shapes.small)
                    .border(1.dp, colors.tertiary.copy(alpha = 0.55f), shapes.small)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}
