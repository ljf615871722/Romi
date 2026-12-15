package eu.kanade.presentation.reader.appbars

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import eu.kanade.presentation.browse.components.FengmanFilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.ui.home.roseLiquidGlass
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.Settings
import tachiyomi.core.common.preference.toggle
import tachiyomi.presentation.core.components.material.Slider
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.util.collectAsState

// V4.4: 阅读页悬浮快调入口。主题、亮度、全屏的偏好写入复用 ReaderPreferences，
// 实际生效仍由 ReaderActivity 中已有的订阅负责；本组件只透传回调，不触碰 Window。
private val quickSettingsThemes = listOf(
    "黑色" to 1,
    "灰色" to 2,
    "白色" to 0,
    "自动" to 3,
)

@Composable
fun ReaderQuickSettings(
    onBrightnessChange: (Int) -> Unit,
    onToggleFullscreen: () -> Unit,
    onThemeChange: (Int) -> Unit,
    onPreviousChapter: () -> Unit,
    enabledPrevious: Boolean,
    onNextChapter: () -> Unit,
    enabledNext: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val readerPreferences = remember { context.appGraph.readerPreferences }
    val customBrightness by readerPreferences.customBrightness.collectAsState()
    val brightnessValue by readerPreferences.customBrightnessValue.collectAsState()
    val readerTheme by readerPreferences.readerTheme.collectAsState()
    val fullscreen by readerPreferences.fullscreen.collectAsState()

    var showPanel by remember { mutableStateOf(false) }

    // 枫漫规范 v1：悬浮快调入口 = 静态雾玫瑰液态玻璃圆角钮（滚动内容/页面上不真采样）。
    val fabShape = MaterialTheme.shapes.large
    FloatingActionButton(
        onClick = { showPanel = true },
        modifier = modifier.roseLiquidGlass(shape = fabShape),
        shape = fabShape,
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Icon(imageVector = MaterialSymbols.Rounded.Settings, contentDescription = "阅读快调")
    }

    if (showPanel) {
        ModalBottomSheet(onDismissRequest = { showPanel = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "阅读快调",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    IconButton(onClick = { showPanel = false }) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Close,
                            contentDescription = "关闭快调面板",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Text(
                    text = "亮度（0 跟随系统，负值压暗，正值设定屏幕亮度）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    value = brightnessValue,
                    onValueChange = { value ->
                        // 拖动即时写入偏好；ReaderActivity 的亮度订阅会把值应用到 Window
                        readerPreferences.customBrightnessValue.set(value)
                        readerPreferences.customBrightness.set(true)
                        onBrightnessChange(value)
                    },
                    valueRange = -75..100,
                    steps = 0,
                )
                if (customBrightness.not()) {
                    Text(
                        text = "当前为系统亮度，拖动滑条将启用自定义亮度",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Text(
                    text = "背景主题",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    quickSettingsThemes.forEach { (label, value) ->
                        FengmanFilterChip(
                            selected = readerTheme == value,
                            onClick = {
                                readerPreferences.readerTheme.set(value)
                                onThemeChange(value)
                            },
                            label = { Text(label) },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "全屏阅读",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = fullscreen,
                        onCheckedChange = {
                            // 偏好变化由 ReaderActivity 的 fullscreen 订阅统一处理 inset
                            readerPreferences.fullscreen.toggle()
                            onToggleFullscreen()
                        },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    Button(
                        onClick = {
                            onPreviousChapter()
                            showPanel = false
                        },
                        enabled = enabledPrevious,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("上一章")
                    }
                    Button(
                        onClick = {
                            onNextChapter()
                            showPanel = false
                        },
                        enabled = enabledNext,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("下一章")
                    }
                }
            }
        }
    }
}
