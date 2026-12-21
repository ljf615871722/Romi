package eu.kanade.presentation.library.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import eu.kanade.presentation.components.RomiBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.KeyboardArrowDown
import mihon.icons.materialsymbols.rounded.KeyboardArrowUp
import mihon.icons.materialsymbols.rounded.Settings
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds

/** 悬浮分类导航条停靠位置。 */
enum class HopperPosition {
    LEFT,
    CENTER,
    RIGHT,
}

/**
 * 长列表竖向分类导航胶囊：上/下箭头切换分组，中间按钮展开跳转面板，底部进入分组设置。
 *
 * 只依赖基本类型，供库列表外层直接接线；每个可点击区域不小于 44.dp。
 */
@Composable
fun CategoryHopper(
    groups: List<String>,
    currentIndex: Int,
    onJumpTo: (Int) -> Unit,
    onJumpNext: () -> Unit,
    onJumpPrevious: () -> Unit,
    onOpenJumpDialog: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    position: HopperPosition = HopperPosition.RIGHT,
    scrollSignal: Int = 0,
) {
    val colors = MaterialTheme.colorScheme
    val shapes = MaterialTheme.shapes
    val currentLabel = groups.getOrNull(currentIndex) ?: "无分组"

    var expanded by remember { mutableStateOf(false) }

    // 展开后 3 秒无操作自动收起，避免长期悬浮遮挡书架。
    LaunchedEffect(expanded) {
        if (!expanded) return@LaunchedEffect
        delay(3.seconds)
        expanded = false
    }

    // 列表滚动时立即收起：scrollSignal 变化即视为用户正在滚动浏览。
    LaunchedEffect(scrollSignal) {
        expanded = false
    }

    // CENTER 是旧持久化值，统一归到右边缘；不再放屏幕中间挡交互。
    val edgeAlignment = when (position) {
        HopperPosition.LEFT -> Alignment.CenterStart
        HopperPosition.CENTER, HopperPosition.RIGHT -> Alignment.CenterEnd
    }
    val handleShape = when (position) {
        HopperPosition.LEFT -> RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp)
        else -> RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp)
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = edgeAlignment,
    ) {
        if (!expanded) {
            // 收起态：贴屏幕边缘的小把手，只占一条窄边，中间区域零遮挡。
            Surface(
                shape = handleShape,
                color = colors.surfaceContainerHigh.copy(alpha = 0.9f),
                shadowElevation = 4.dp,
                tonalElevation = 1.dp,
                modifier = Modifier.padding(vertical = 16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 44.dp, height = 64.dp)
                        .clickable { expanded = true }
                        .semantics {
                            contentDescription = "展开分组跳转栏，当前：$currentLabel"
                            role = Role.Button
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (currentIndex >= 0) (currentIndex + 1).toString() else "0",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        } else {
            // 展开态：原完整胶囊，仍在侧边，不向屏幕中央延伸。
            Surface(
                shape = eu.kanade.presentation.theme.RomiTokens.Radius.DialogShape,
                color = colors.surfaceContainerHigh.copy(alpha = 0.96f),
                shadowElevation = 6.dp,
                tonalElevation = 2.dp,
                modifier = Modifier.padding(12.dp),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(vertical = 4.dp),
                ) {
                    HopperIconButton(
                        icon = MaterialSymbols.Rounded.KeyboardArrowUp,
                        description = "上一组",
                        onClick = {
                            onJumpPrevious()
                            expanded = false
                        },
                        enabled = currentIndex > 0,
                    )

                    // 中间按钮显示当前组序号，点击展开跳转面板。
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .padding(horizontal = 4.dp)
                            .clip(shapes.medium)
                            .background(colors.primaryContainer)
                            .clickable {
                                onOpenJumpDialog()
                                expanded = false
                            }
                            .semantics {
                                contentDescription = "跳转到分组，当前：$currentLabel"
                                role = Role.Button
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (currentIndex >= 0) (currentIndex + 1).toString() else "0",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = colors.onPrimaryContainer,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                        )
                    }

                    HopperIconButton(
                        icon = MaterialSymbols.Rounded.KeyboardArrowDown,
                        description = "下一组",
                        onClick = {
                            onJumpNext()
                            expanded = false
                        },
                        enabled = currentIndex in 0 until groups.lastIndex,
                    )

                    HorizontalDivider(
                        color = colors.outlineVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )

                    HopperIconButton(
                        icon = MaterialSymbols.Rounded.Settings,
                        description = "分组设置",
                        onClick = {
                            onOpenSettings()
                            expanded = false
                        },
                        small = true,
                    )
                }
            }
        }
    }
}

/**
 * 分组跳转面板：列出全部分组名称与序号，当前分组高亮。
 * onJumpTo 回调传目标分组索引，面板随后关闭。
 */
@Composable
fun HopperJumpSheet(
    groups: List<String>,
    currentIndex: Int,
    onJumpTo: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme

    RomiBottomSheet(
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true,
    ) {
        Column(modifier = Modifier.padding(bottom = 12.dp)) {
            Text(
                text = "跳转到分组",
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            HorizontalDivider(color = colors.outlineVariant)
            LazyColumn(
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                itemsIndexed(groups) { index, label ->
                    val selected = index == currentIndex
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .background(
                                color = if (selected) colors.secondaryContainer else colors.surfaceContainerLow,
                            )
                            .clickable {
                                onJumpTo(index)
                                onDismiss()
                            }
                            .semantics(mergeDescendants = true) {
                                contentDescription = "$label，第 ${index + 1} 组，${if (selected) "当前分组" else "点击跳转"}"
                                role = Role.Button
                                this.selected = selected
                            }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                    ) {
                        Text(
                            text = (index + 1).toString(),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                            modifier = Modifier.padding(end = 12.dp),
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) colors.onSecondaryContainer else colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "第 ${index + 1} 组",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                        )
                    }
                }
            }
            if (groups.isEmpty()) {
                Text(
                    text = "暂无分组",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** 胶囊内单个图标按钮：默认 48.dp 点击区，关闭时禁用点击与可访问焦点。 */
@Composable
private fun HopperIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    small: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val size = if (small) 44.dp else 48.dp
    Box(
        modifier = modifier
            .size(size)
            .clip(MaterialTheme.shapes.medium)
            .background(
                color = if (enabled) colors.surfaceContainerHighest else colors.surfaceContainer,
            )
            .then(
                if (enabled) {
                    Modifier.clickable(onClick = onClick)
                } else {
                    Modifier
                },
            )
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
            },
        contentAlignment = Alignment.Center,
    ) {
        // Icon 的 contentDescription 置空，避免与外层按钮语义重复播报。
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) colors.onSurface else colors.onSurfaceVariant,
            modifier = Modifier
                .size(if (small) 20.dp else 24.dp)
                .then(if (enabled) Modifier else Modifier.alpha(0.5f)),
        )
    }
}
