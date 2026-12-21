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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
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
import eu.kanade.presentation.components.RomiRoseIconButton
import eu.kanade.presentation.theme.RomiTokens
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.KeyboardArrowDown
import mihon.icons.materialsymbols.rounded.KeyboardArrowRight

/**
 * 分组吸顶标题行（书架 v3，Boss 2026-12-15 18:48 修正）：
 * 折叠箭头做成淡雾玫瑰液态玻璃圆钮 + 组名 + 数量胶囊 +「动态」描边标签。
 * （Boss 否决了箭头前的汉字小圆，已去掉，只保留箭头玻璃钮。）
 *
 * - 实色吸顶条，不做玻璃；去掉 4.7.7 留下的假玻璃高光（frostedTopHighlight）。
 * - 箭头钮 / 组名点一下都是折叠展开；长按组名仍是改名。
 * - 箭头钮是淡雾玫瑰实色圆钮（内容层内不做仿玻璃，玻璃只给记录层外真采样）；
 *   数量胶囊和「动态」标签同样是实色/描边。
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
            .padding(start = 12.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
    ) {
        // 折叠箭头：淡雾玫瑰实色圆钮（30dp），点按区 ≥44dp。
        // 走设计系统 RomiRoseIconButton（实色 + 44dp 触控区 + 语义）。
        RomiRoseIconButton(
            onClick = onToggleCollapse,
            contentDescription = if (collapsed) "展开分组：$label" else "折叠分组：$label",
            minTouchWidth = RomiTokens.Sizing.TouchTargetMin,
            minTouchHeight = RomiTokens.Sizing.TouchTargetMin,
        ) {
            Icon(
                imageVector = if (collapsed) {
                    MaterialSymbols.Rounded.KeyboardArrowRight
                } else {
                    MaterialSymbols.Rounded.KeyboardArrowDown
                },
                contentDescription = null,
                tint = colors.onPrimaryContainer,
                modifier = Modifier.size(18.dp),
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
                .heightIn(min = RomiTokens.Sizing.TouchTargetMin)
                // 4.7.73 修复：Text 撑到 44dp 触控高后文字默认贴顶，
                // 需在最小高度内垂直居中，否则分组名比箭头钮/数量胶囊偏上。
                .wrapContentHeight(align = Alignment.CenterVertically)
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
                .padding(horizontal = 8.dp, vertical = 4.dp)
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
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}
