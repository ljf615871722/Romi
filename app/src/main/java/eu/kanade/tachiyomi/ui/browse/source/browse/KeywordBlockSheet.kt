package eu.kanade.tachiyomi.ui.browse.source.browse

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import eu.kanade.presentation.components.FengmanChip
import eu.kanade.presentation.theme.FengmanTokens
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import eu.kanade.presentation.theme.GlassTokens
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Add
import mihon.icons.materialsymbols.rounded.Block
import mihon.icons.materialsymbols.rounded.Check
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.FilterList
import mihon.icons.materialsymbols.rounded.KeyboardArrowRight
import mihon.icons.materialsymbols.rounded.Search
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * p48 关键词屏蔽弹层，布局照参考图2（更多菜单）+ 图3（管理页）：
 * 一级菜单行+图标+右箭头/开关状态；管理页开关、添加输入、预设组、
 * 当前关键词 chips（轻点切精确/包含，× 删除）。不搬参考图吉祥物。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeywordBlockSheet(
    state: KeywordBlockState,
    onEnabledChange: (Boolean) -> Unit,
    onAiBlockChange: (Boolean) -> Unit,
    onDeepEnabledChange: (Boolean) -> Unit,
    onAddKeyword: (String) -> Unit,
    onRemoveKeyword: (KeywordRule) -> Unit,
    onToggleExact: (KeywordRule) -> Unit,
    onTogglePresetGroup: (KeywordPresetGroup) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showManage by remember { mutableStateOf(false) }

    // p63 玻璃底弹（短弹窗档）：大圆角 + Dialog tint 强透面；
    // ModalBottomSheet 独立窗口走降级面，不采 Kyant backdrop。
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(
            topStart = GlassTokens.DialogCornerRadius,
            topEnd = GlassTokens.DialogCornerRadius,
        ),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
            alpha = if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) {
                GlassTokens.DialogTintAlphaLight
            } else {
                GlassTokens.DialogTintAlphaDark
            },
        ),
        // p68 半透明面关 tonal 防 surfaceTint 漂色。
        tonalElevation = 0.dp,
    ) {
        // p68 补 AdaptiveSheet 同款顶部高光+雾玫瑰发丝线
        // （内层 Box drawBehind，单层装饰不双层）。
        Box(
            modifier = Modifier.drawBehind {
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.10f),
                        0.35f to Color.Transparent,
                    ),
                )
                drawRect(
                    color = GlassTokens.RosePrimary.copy(
                        alpha = GlassTokens.DialogRoseHairlineAlpha,
                    ),
                    size = androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx()),
                )
            },
        ) {
        if (!showManage) {
            KeywordBlockMenu(
                state = state,
                onEnabledChange = onEnabledChange,
                onAiBlockChange = onAiBlockChange,
                onDeepEnabledChange = onDeepEnabledChange,
                onOpenManage = { showManage = true },
                onDismiss = onDismiss,
            )
        } else {
            KeywordBlockManage(
                state = state,
                onAddKeyword = onAddKeyword,
                onRemoveKeyword = onRemoveKeyword,
                onToggleExact = onToggleExact,
                onTogglePresetGroup = onTogglePresetGroup,
                onBack = { showManage = false },
            )
        }
        }
    }
}

@Composable
private fun KeywordBlockMenu(
    state: KeywordBlockState,
    onEnabledChange: (Boolean) -> Unit,
    onAiBlockChange: (Boolean) -> Unit,
    onDeepEnabledChange: (Boolean) -> Unit,
    onOpenManage: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(bottom = 32.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "更多",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss) {
                Icon(MaterialSymbols.Rounded.Close, contentDescription = "关闭")
            }
        }
        Spacer(Modifier.height(8.dp))

        SheetRow(
            icon = { Icon(MaterialSymbols.Rounded.Search, contentDescription = null) },
            title = "关键词屏蔽管理",
            trailing = {
                Icon(
                    MaterialSymbols.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            onClick = onOpenManage,
        )
        SheetRow(
            icon = { Icon(MaterialSymbols.Rounded.Block, contentDescription = null) },
            title = "屏蔽 AI 生成内容",
            trailing = {
                Text(
                    text = if (state.aiBlockEnabled) "已开启" else "未开启",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = state.aiBlockEnabled,
                    onCheckedChange = onAiBlockChange,
                )
            },
            onClick = { onAiBlockChange(!state.aiBlockEnabled) },
        )
        SheetRow(
            icon = { Icon(MaterialSymbols.Rounded.FilterList, contentDescription = null) },
            title = "启用关键词屏蔽",
            trailing = {
                Text(
                    text = if (state.enabled) "已开启" else "未开启",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = state.enabled,
                    onCheckedChange = onEnabledChange,
                )
            },
            onClick = { onEnabledChange(!state.enabled) },
        )
        SheetRow(
            icon = { Icon(MaterialSymbols.Rounded.Search, contentDescription = null) },
            title = "深度标签屏蔽",
            trailing = {
                Text(
                    text = if (state.deepEnabled) "已开启" else "未开启",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = state.deepEnabled,
                    onCheckedChange = onDeepEnabledChange,
                )
            },
            onClick = { onDeepEnabledChange(!state.deepEnabled) },
        )
        Text(
            text = "读取详情标签再屏蔽，列表加载会慢一点",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeywordBlockManage(
    state: KeywordBlockState,
    onAddKeyword: (String) -> Unit,
    onRemoveKeyword: (KeywordRule) -> Unit,
    onToggleExact: (KeywordRule) -> Unit,
    onTogglePresetGroup: (KeywordPresetGroup) -> Unit,
    onBack: () -> Unit,
) {
    var input by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.88f)
            .padding(horizontal = 24.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "关键词屏蔽",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onBack) {
                    Icon(MaterialSymbols.Rounded.Close, contentDescription = "返回")
                }
            }
            Spacer(Modifier.height(16.dp))
            // p50 开关只留一级菜单一处，管理页不再重复
            // 同两个开关；命名统一「关键词屏蔽/屏蔽 AI
            // 生成内容」，此处只显示当前状态。
            Text(
                text = "屏蔽状态",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "关键词屏蔽" +
                    (if (state.enabled) "已开启" else "未开启") +
                    " · 屏蔽 AI 生成内容" +
                    (if (state.aiBlockEnabled) "已开启" else "未开启") +
                    "（开关在上一级菜单）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            HorizontalDivider()
            Spacer(Modifier.height(16.dp))
            Text(
                text = "添加关键词",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("输入要屏蔽的关键词") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        onAddKeyword(input)
                        input = ""
                    },
                    enabled = input.isNotBlank(),
                ) {
                    Icon(MaterialSymbols.Rounded.Add, contentDescription = "添加")
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = "快速添加预设组",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "点击可快速添加或移除一组常用屏蔽关键词",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KeywordPresets.groups.forEach { group ->
                    val active = state.isGroupActive(group)
                    FengmanChip(
                        selected = active,
                        onClick = { onTogglePresetGroup(group) },
                        leadingIcon = if (active) {
                            {
                                Icon(
                                    MaterialSymbols.Rounded.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(FengmanTokens.Sizing.ChipIcon),
                                )
                            }
                        } else {
                            null
                        },
                        label = { Text(group.label) },
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "当前关键词",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primary,
                ) {
                    Text(
                        text = "${state.rules.size} 个",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                    )
                }
            }
            Text(
                text = "轻点关键词可切换「精确 / 包含」匹配（精确仅对英文词按整词匹配）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            if (state.rules.isEmpty()) {
                Text(
                    text = "暂无关键词，添加或点上方预设组即可开始屏蔽",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.rules.forEach { rule ->
                        KeywordChip(
                            rule = rule,
                            onToggleExact = { onToggleExact(rule) },
                            onRemove = { onRemoveKeyword(rule) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun KeywordChip(
    rule: KeywordRule,
    onToggleExact: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (rule.exact) colors.primary else colors.surfaceVariant,
        border = BorderStroke(
            1.dp,
            if (rule.exact) colors.primary else colors.outlineVariant,
        ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            // p50 触摸区扩到 48dp：整 chip 高至少 48，
            // × 用 48dp IconButton 包 20dp 图标。
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(start = 12.dp, end = 0.dp),
        ) {
            Text(
                text = if (rule.exact) "${rule.text} ·精确" else rule.text,
                style = MaterialTheme.typography.labelLarge,
                color = if (rule.exact) colors.onPrimary else colors.onSurfaceVariant,
                modifier = Modifier
                    .clickable(onClick = onToggleExact)
                    .padding(vertical = 12.dp),
            )
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    MaterialSymbols.Rounded.Close,
                    contentDescription = "删除 ${rule.text}",
                    tint = if (rule.exact) colors.onPrimary else colors.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun SheetRow(
    icon: @Composable () -> Unit,
    title: String,
    trailing: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Spacer(Modifier.width(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

