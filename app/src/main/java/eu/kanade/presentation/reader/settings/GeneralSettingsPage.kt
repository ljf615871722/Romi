package eu.kanade.presentation.reader.settings

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import android.content.Intent
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState as collectFlowAsState
import androidx.compose.runtime.getValue
import eu.kanade.presentation.components.RomiChip
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.setting.ReaderSettingsViewModel
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import eu.kanade.tachiyomi.ui.reader.translate.BubbleRenderStyle
import eu.kanade.tachiyomi.ui.reader.translate.CompositeTranslationEngine
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.util.system.hasDisplayCutout
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.CheckboxItem
import tachiyomi.presentation.core.components.HeadingItem
import tachiyomi.presentation.core.components.SettingsChipRow
import tachiyomi.presentation.core.components.SliderItem
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState

private val themes = listOf(
    MR.strings.black_background to 1,
    MR.strings.gray_background to 2,
    MR.strings.white_background to 0,
    MR.strings.automatic_background to 3,
)

private val flashColors = listOf(
    MR.strings.pref_flash_style_black to ReaderPreferences.FlashColor.BLACK,
    MR.strings.pref_flash_style_white to ReaderPreferences.FlashColor.WHITE,
    MR.strings.pref_flash_style_white_black to ReaderPreferences.FlashColor.WHITE_BLACK,
)

@Composable
internal fun ColumnScope.GeneralPage(viewModel: ReaderSettingsViewModel) {
    val readerTheme by viewModel.preferences.readerTheme.collectAsState()

    val flashPageState by viewModel.preferences.flashOnPageChange.collectAsState()

    val flashMillisPref = viewModel.preferences.flashDurationMillis
    val flashMillis by flashMillisPref.collectAsState()

    val flashIntervalPref = viewModel.preferences.flashPageInterval
    val flashInterval by flashIntervalPref.collectAsState()

    val flashColorPref = viewModel.preferences.flashColor
    val flashColor by flashColorPref.collectAsState()

    SettingsChipRow(MR.strings.pref_reader_theme) {
        themes.map { (labelRes, value) ->
            RomiChip(
                selected = readerTheme == value,
                onClick = { viewModel.preferences.readerTheme.set(value) },
                label = { Text(stringResource(labelRes)) },
            )
        }
        // p37 智能背景：底色按当前页边缘色自动定（白页
        // 白底、黑页黑底），上下空档与页面同色。
        RomiChip(
            selected = readerTheme == ReaderPreferences.ReaderTheme.SMART.value,
            onClick = {
                viewModel.preferences.readerTheme.set(ReaderPreferences.ReaderTheme.SMART.value)
            },
            label = { Text("智能") },
        )
    }

    CheckboxItem(
        label = stringResource(MR.strings.pref_show_page_number),
        pref = viewModel.preferences.showPageNumber,
    )

    val verticalNavigatorModes by viewModel.preferences.verticalNavigator.collectAsState()

    SettingsChipRow(MR.strings.pref_vertical_navigator) {
        ReadingMode.entries.filter { it != ReadingMode.DEFAULT }.forEach { mode ->
            RomiChip(
                selected = verticalNavigatorModes.contains(mode),
                onClick = {
                    val newModes = if (verticalNavigatorModes.contains(mode)) {
                        verticalNavigatorModes - mode
                    } else {
                        verticalNavigatorModes + mode
                    }
                    viewModel.preferences.verticalNavigator.set(newModes)
                },
                label = { Text(stringResource(mode.stringRes)) },
            )
        }
    }

    if (verticalNavigatorModes.isNotEmpty()) {
        val verticalNavigatorHeightPref = viewModel.preferences.verticalNavigatorHeight
        val verticalNavigatorHeight by verticalNavigatorHeightPref.collectAsState()

        CheckboxItem(
            label = stringResource(MR.strings.pref_webtoon_vertical_navigator_on_left),
            pref = viewModel.preferences.verticalNavigatorOnLeft,
        )

        SliderItem(
            label = stringResource(MR.strings.pref_vertical_navigator_height),
            value = verticalNavigatorHeight,
            valueRange = 65..100,
            steps = 6,
            onChange = { verticalNavigatorHeightPref.set(it) },
        )
    }

    CheckboxItem(
        label = stringResource(MR.strings.pref_fullscreen),
        pref = viewModel.preferences.fullscreen,
    )

    val isFullscreen by viewModel.preferences.fullscreen.collectAsState()
    if (LocalActivity.current?.hasDisplayCutout() == true && isFullscreen) {
        CheckboxItem(
            label = stringResource(MR.strings.pref_cutout_short),
            pref = viewModel.preferences.drawUnderCutout,
        )
    }

    CheckboxItem(
        label = stringResource(MR.strings.pref_keep_screen_on),
        pref = viewModel.preferences.keepScreenOn,
    )

    CheckboxItem(
        label = stringResource(MR.strings.pref_read_with_long_tap),
        pref = viewModel.preferences.readWithLongTap,
    )

    CheckboxItem(
        label = stringResource(MR.strings.pref_always_show_chapter_transition),
        pref = viewModel.preferences.alwaysShowChapterTransition,
    )

    CheckboxItem(
        label = stringResource(MR.strings.pref_page_transitions),
        pref = viewModel.preferences.pageTransitions,
    )

    CheckboxItem(
        label = stringResource(MR.strings.pref_flash_page),
        pref = viewModel.preferences.flashOnPageChange,
    )
    if (flashPageState) {
        SliderItem(
            value = flashMillis / ReaderPreferences.MILLI_CONVERSION,
            valueRange = 1..15,
            label = stringResource(MR.strings.pref_flash_duration),
            valueString = stringResource(MR.strings.pref_flash_duration_summary, flashMillis),
            onChange = { flashMillisPref.set(it * ReaderPreferences.MILLI_CONVERSION) },
            pillColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
        SliderItem(
            value = flashInterval,
            valueRange = 1..10,
            label = stringResource(MR.strings.pref_flash_page_interval),
            valueString = pluralStringResource(MR.plurals.pref_pages, flashInterval, flashInterval),
            onChange = {
                flashIntervalPref.set(it)
            },
            pillColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
        SettingsChipRow(MR.strings.pref_flash_with) {
            flashColors.map { (labelRes, value) ->
                RomiChip(
                    selected = flashColor == value,
                    onClick = { flashColorPref.set(value) },
                    label = { Text(stringResource(labelRes)) },
                )
            }
        }
    }

    // 日漫本地翻译：阅读设置只留引擎切换（看书时随手调）；
    // 模型下载/译文缓存管理在全局设置「数据与存储 → 日漫翻译」。
    // Sakura 本地大模型译文自然（约 1.26GB 首次下载），ML Kit 兜底。
    // 新标签按 Boss 规矩用中文硬编码，不进 i18n。
    HeadingItem(MR.strings.pref_page_translation)
    // p36 与其它设置项同排版：小标题走 HeadingItem、选项
    // 走 FlowRow 芯片（间距 8dp、左右 24dp，同
    // SettingsChipRow），说明降为 bodySmall 次要色，
    // 不再手写 Row 让芯片贴在一起、说明与标题同级。
    val engineChoice by viewModel.translationEngineChoice.collectFlowAsState()
    HeadingItem("翻译引擎")
    FlowRow(
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (BuildConfig.SAKURA_ENABLED) {
            RomiChip(
                selected = engineChoice == CompositeTranslationEngine.EngineChoice.Sakura,
                onClick = {
                    viewModel.setTranslationEngineChoice(
                        CompositeTranslationEngine.EngineChoice.Sakura,
                    )
                },
                label = { Text("Sakura（自然）") },
            )
        }
        RomiChip(
            selected = engineChoice == CompositeTranslationEngine.EngineChoice.MlKit,
            onClick = {
                viewModel.setTranslationEngineChoice(
                    CompositeTranslationEngine.EngineChoice.MlKit,
                )
            },
            label = { Text("ML Kit（兜底）") },
        )
        RomiChip(
            selected = engineChoice ==
                CompositeTranslationEngine.EngineChoice.IndexTranslate,
            onClick = {
                viewModel.setTranslationEngineChoice(
                    CompositeTranslationEngine.EngineChoice.IndexTranslate,
                )
            },
            label = { Text("联网 Index-Translate") },
        )
        RomiChip(
            selected = engineChoice ==
                CompositeTranslationEngine.EngineChoice.CustomOnline,
            onClick = {
                viewModel.setTranslationEngineChoice(
                    CompositeTranslationEngine.EngineChoice.CustomOnline,
                )
            },
            label = { Text("联网自定义") },
        )
    }
    Text(
        text = if (BuildConfig.SAKURA_ENABLED) {
            "Sakura 模型采用 CC BY-NC-SA 4.0，仅限非商用；默认不打包，首次需在设置中下载。"
        } else {
            "当前构建未启用 Sakura 模型（CC BY-NC-SA 4.0 禁商用），请使用 ML Kit 或联网翻译。"
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
    )
    // p50 未配好时直达全局日漫翻译设置（下模型/填 Key），
    // 经 MainActivity 的专用 action 打开数据与存储页。
    val setupHint by viewModel.translationSetupHint.collectFlowAsState()
    // 从全局设置回来重开阅读设置时刷新提示（下好/填好即消失）。
    LaunchedEffect(Unit) { viewModel.refreshTranslationSetupHint() }
    val activity = LocalActivity.current
    if (setupHint != null) {
        Text(
            text = setupHint.orEmpty(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
        )
        Button(
            onClick = {
                activity?.startActivity(
                    Intent(activity, MainActivity::class.java).apply {
                        action = "eu.kanade.tachiyomi.TRANSLATION_SETTINGS"
                        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    },
                )
            },
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
        ) {
            Text("去下载模型 / 填写 Key")
        }
    }
    // p19 气泡渲染方式（Boss 自己选，默认白框盖字）。
    val bubbleRenderStyle by viewModel.bubbleRenderStyle.collectFlowAsState()
    HeadingItem("气泡样式")
    FlowRow(
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RomiChip(
            selected = bubbleRenderStyle == BubbleRenderStyle.WhiteBox,
            onClick = { viewModel.setBubbleRenderStyle(BubbleRenderStyle.WhiteBox) },
            label = { Text("白框盖字") },
        )
        RomiChip(
            selected = bubbleRenderStyle == BubbleRenderStyle.Inpaint,
            onClick = { viewModel.setBubbleRenderStyle(BubbleRenderStyle.Inpaint) },
            label = { Text("去字修复") },
        )
    }
    Text(
        text = "联网翻译只发送识别出的日文文本、不发送图片，失败自动退回本地；" +
            "去字修复会按原文笔画擦除并回填气泡背景，背景太复杂时用神经模型补全，" +
            "模型未下载或失败退回白框。看译图时长按画面看原图、" +
            "松手恢复，右上角按钮切换原图/译图。模型下载、自定义接口与" +
            "译文缓存管理在全局设置「数据与存储 → 日漫翻译」",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
    )
}
