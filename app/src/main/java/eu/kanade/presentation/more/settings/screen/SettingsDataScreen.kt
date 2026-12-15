package eu.kanade.presentation.more.settings.screen

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import android.content.ClipData
import android.content.ClipboardManager
import androidx.core.content.getSystemService
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MultiChoiceSegmentedButtonRow
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState as collectFlowAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.core.net.toUri
import com.hippo.unifile.UniFile
import eu.kanade.presentation.more.settings.Preference
import eu.kanade.presentation.more.settings.screen.data.StorageInfo
import eu.kanade.presentation.more.settings.widget.BasePreferenceWidget
import eu.kanade.presentation.more.settings.widget.PrefsHorizontalPadding
import eu.kanade.presentation.util.relativeTimeSpanString
import eu.kanade.tachiyomi.data.backup.create.BackupCreateWorker
import eu.kanade.tachiyomi.data.backup.restore.BackupRestoreWorker
import eu.kanade.tachiyomi.data.export.LibraryExporter
import eu.kanade.tachiyomi.data.export.LibraryExporter.ExportOptions
import eu.kanade.tachiyomi.util.system.DeviceUtil
import eu.kanade.tachiyomi.ui.reader.translate.TranslationEngine
import eu.kanade.tachiyomi.util.system.toast
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import logcat.LogPriority
import mihon.app.di.appGraph
import mihon.core.navigation.CreateBackupRoute
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.RestoreBackupRoute
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.Help
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.storage.displayablePath
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.backup.service.BackupPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.storage.service.StoragePreferences
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import eu.kanade.presentation.theme.GlassTokens
import eu.kanade.tachiyomi.ui.home.glassDialogContainerColor
import androidx.compose.ui.unit.dp

@Serializable
data object SettingsDataScreen : SearchableSettings {

    val restorePreferenceKeyString = MR.strings.label_backup

    const val HELP_URL = "https://mihon.app/docs/faq/storage"

    @ReadOnlyComposable
    @Composable
    override fun getTitleRes() = MR.strings.label_data_storage

    @Composable
    override fun RowScope.AppBarAction() {
        val uriHandler = LocalUriHandler.current
        IconButton(onClick = { uriHandler.openUri(HELP_URL) }) {
            Icon(
                imageVector = MaterialSymbols.AutoMirroredRounded.Help,
                contentDescription = stringResource(MR.strings.tracking_guide),
            )
        }
    }

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current
        val backupPreferences = remember { context.appGraph.backupPreferences }
        val storagePreferences = remember { context.appGraph.storagePreferences }

        return listOf(
            getStorageLocationPref(storagePreferences = storagePreferences),
            Preference.PreferenceItem.InfoPreference(stringResource(MR.strings.pref_storage_location_info)),

            getBackupAndRestoreGroup(backupPreferences = backupPreferences),
            getDataGroup(),
            getExportGroup(),
            *getTranslationGroups().toTypedArray(),
        )
    }

    @Composable
    fun storageLocationPicker(
        storageDirPref: tachiyomi.core.common.preference.Preference<String>,
    ): ManagedActivityResultLauncher<Uri?, Uri?> {
        val context = LocalContext.current

        return rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocumentTree(),
        ) { uri ->
            if (uri != null) {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION

                // For some reason InkBook devices do not implement the SAF properly. Persistable URI grants do not
                // work. However, simply retrieving the URI and using it works fine for these devices. Access is not
                // revoked after the app is closed or the device is restarted.
                // This also holds for some Samsung devices. Thus, we simply execute inside of a try-catch block and
                // ignore the exception if it is thrown.
                try {
                    context.contentResolver.takePersistableUriPermission(uri, flags)
                } catch (e: SecurityException) {
                    logcat(LogPriority.ERROR, e)
                    context.toast(MR.strings.file_picker_uri_permission_unsupported)
                }

                UniFile.fromUri(context, uri)?.let {
                    storageDirPref.set(it.uri.toString())
                }
            }
        }
    }

    @Composable
    fun storageLocationText(
        storageDirPref: tachiyomi.core.common.preference.Preference<String>,
    ): String {
        val context = LocalContext.current
        val storageDir by storageDirPref.collectAsState()

        if (storageDir == storageDirPref.defaultValue()) {
            return stringResource(MR.strings.no_location_set)
        }

        return remember(storageDir) {
            val file = UniFile.fromUri(context, storageDir.toUri())
            file?.displayablePath
        } ?: stringResource(MR.strings.invalid_location, storageDir)
    }

    @Composable
    private fun getStorageLocationPref(
        storagePreferences: StoragePreferences,
    ): Preference.PreferenceItem.TextPreference {
        val context = LocalContext.current
        val pickStorageLocation = storageLocationPicker(storagePreferences.baseStorageDirectory)

        return Preference.PreferenceItem.TextPreference(
            title = stringResource(MR.strings.pref_storage_location),
            subtitle = storageLocationText(storagePreferences.baseStorageDirectory),
            onClick = {
                try {
                    pickStorageLocation.launch(null)
                } catch (e: ActivityNotFoundException) {
                    context.toast(MR.strings.file_picker_error)
                }
            },
        )
    }

    @Composable
    private fun getBackupAndRestoreGroup(backupPreferences: BackupPreferences): Preference.PreferenceGroup {
        val context = LocalContext.current
        val navigator = LocalNavigator.current
        val scope = rememberCoroutineScope()

        val lastAutoBackup by backupPreferences.lastAutoBackupTimestamp.collectAsState()

        val chooseBackup = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) {
            if (it == null) {
                context.toast(MR.strings.file_null_uri_error)
                return@rememberLauncherForActivityResult
            }

            try {
                context.contentResolver.takePersistableUriPermission(
                    it,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            } catch (e: SecurityException) {
                logcat(LogPriority.ERROR, e)
            }

            navigator.push(RestoreBackupRoute(it.toString()))
        }

        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.label_backup),
            preferenceItems = listOf(
                // Manual actions
                Preference.PreferenceItem.CustomPreference(
                    title = stringResource(restorePreferenceKeyString),
                ) {
                    BasePreferenceWidget(
                        subcomponent = {
                            MultiChoiceSegmentedButtonRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(intrinsicSize = IntrinsicSize.Min)
                                    .padding(horizontal = PrefsHorizontalPadding),
                            ) {
                                SegmentedButton(
                                    modifier = Modifier.fillMaxHeight(),
                                    checked = false,
                                    onCheckedChange = { navigator.push(CreateBackupRoute) },
                                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                                ) {
                                    Text(stringResource(MR.strings.pref_create_backup))
                                }
                                SegmentedButton(
                                    modifier = Modifier.fillMaxHeight(),
                                    checked = false,
                                    onCheckedChange = {
                                        scope.launch {
                                            if (!BackupRestoreWorker.isRunning(context.workManager)) {
                                                if (DeviceUtil.isMiui && DeviceUtil.isMiuiOptimizationDisabled()) {
                                                    context.toast(MR.strings.restore_miui_warning)
                                                }
                                                chooseBackup.launch(arrayOf("*/*"))
                                            } else {
                                                context.toast(MR.strings.restore_in_progress)
                                            }
                                        }
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                                ) {
                                    Text(stringResource(MR.strings.pref_restore_backup))
                                }
                            }
                        },
                    )
                },

                // Automatic backups
                Preference.PreferenceItem.ListPreference(
                    preference = backupPreferences.backupInterval,
                    entries = mapOf(
                        0 to stringResource(MR.strings.off),
                        6 to stringResource(MR.strings.update_6hour),
                        12 to stringResource(MR.strings.update_12hour),
                        24 to stringResource(MR.strings.update_24hour),
                        48 to stringResource(MR.strings.update_48hour),
                        168 to stringResource(MR.strings.update_weekly),
                    ),
                    title = stringResource(MR.strings.pref_backup_interval),
                    onValueChanged = {
                        BackupCreateWorker.setupTask(context, it)
                        true
                    },
                ),
                Preference.PreferenceItem.InfoPreference(
                    stringResource(MR.strings.backup_info) + "\n\n" +
                        stringResource(MR.strings.last_auto_backup_info, relativeTimeSpanString(lastAutoBackup)),
                ),
            ),
        )
    }

    @Composable
    private fun getDataGroup(): Preference.PreferenceGroup {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val libraryPreferences = remember { context.appGraph.libraryPreferences }

        val chapterCache = remember { context.appGraph.chapterCache }
        var cacheReadableSizeSema by remember { mutableIntStateOf(0) }
        val cacheReadableSize by produceState("", cacheReadableSizeSema) {
            value = withContext(Dispatchers.IO) { chapterCache.readableSize() }
        }

        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.pref_storage_usage),
            preferenceItems = listOf(
                Preference.PreferenceItem.CustomPreference(
                    title = stringResource(MR.strings.pref_storage_usage),
                ) {
                    BasePreferenceWidget(
                        subcomponent = {
                            StorageInfo(
                                modifier = Modifier.padding(horizontal = PrefsHorizontalPadding),
                            )
                        },
                    )
                },

                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.pref_clear_chapter_cache),
                    subtitle = stringResource(MR.strings.used_cache, cacheReadableSize),
                    onClick = {
                        scope.launch {
                            try {
                                val deletedFiles = withContext(Dispatchers.IO) { chapterCache.clear() }
                                context.toast(context.stringResource(MR.strings.cache_deleted, deletedFiles))
                                cacheReadableSizeSema++
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                logcat(LogPriority.ERROR, e)
                                context.toast(MR.strings.cache_delete_error)
                            }
                        }
                    },
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = libraryPreferences.autoClearChapterCache,
                    title = stringResource(MR.strings.pref_auto_clear_chapter_cache),
                ),
                Preference.PreferenceItem.ListPreference(
                    preference = libraryPreferences.chapterImageCacheSize,
                    entries = mapOf(
                        0L to stringResource(MR.strings.label_auto),
                        512L * 1024 * 1024 to Formatter.formatFileSize(context, 512L * 1024 * 1024),
                        1024L * 1024 * 1024 to Formatter.formatFileSize(context, 1024L * 1024 * 1024),
                        2L * 1024 * 1024 * 1024 to Formatter.formatFileSize(context, 2L * 1024 * 1024 * 1024),
                    ),
                    title = stringResource(MR.strings.pref_chapter_image_cache_size),
                    subtitleProvider = { value, entries ->
                        if (value == 0L) {
                            stringResource(MR.strings.pref_chapter_image_cache_size_auto_summary)
                        } else {
                            entries[value] ?: Formatter.formatFileSize(context, value)
                        }
                    },
                ),
            ),
        )
    }


    // 日漫本地翻译（Boss 2026-12-12 定分法）：模型下载与译文缓存管理
    // 是管理类功能，放全局设置「数据与存储」；阅读设置只留引擎切换。
    // 按本单独删除以书籍详情页溢出菜单为主入口，此处列表删除作辅助。
    @Composable
    private fun getTranslationGroups(): List<Preference.PreferenceGroup> {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val translator = remember { context.appGraph.mangaPageTranslator }
        val getManga = remember { context.appGraph.getManga }

        var refreshKey by remember { mutableIntStateOf(0) }
        var modelState by remember {
            mutableStateOf<TranslationEngine.ModelState?>(null)
        }
        val sakuraProgress by (translator.sakuraDownloadProgress()
            ?: kotlinx.coroutines.flow.MutableStateFlow(-1f))
            .collectFlowAsState()
        // p45 神经修复模型状态/进度（设置下载，约 28MB）。
        val neuralProgress by translator.neuralDownloadProgress()
            .collectFlowAsState()
        var neuralReady by remember { mutableStateOf(false) }
        LaunchedEffect(refreshKey) {
            neuralReady = withContext(Dispatchers.IO) {
                translator.neuralInpaintReady()
            }
        }
        // p46 气泡门控模型状态/进度（设置下载，约 11MB）。
        val gateProgress by translator.bubbleGateDownloadProgress()
            .collectFlowAsState()
        var gateReady by remember { mutableStateOf(false) }
        LaunchedEffect(refreshKey) {
            gateReady = withContext(Dispatchers.IO) {
                translator.bubbleGateReady()
            }
        }
        var cacheSize by remember { mutableStateOf<Long?>(null) }
        var cacheByManga by remember {
            mutableStateOf<List<TranslationCacheItem>>(emptyList())
        }
        LaunchedEffect(refreshKey) {
            modelState = translator.modelState()
            withContext(Dispatchers.IO) {
                cacheSize = translator.translationCacheSizeBytes()
                cacheByManga = translator.translationCacheUsageByManga().map { usage ->
                    TranslationCacheItem(
                        mangaId = usage.mangaId,
                        title = getManga.await(usage.mangaId)?.title
                            ?: "已删除的漫画（id ${usage.mangaId}）",
                        bytes = usage.bytes,
                        pages = usage.pages,
                    )
                }
            }
        }

        // p17 自定义联网接口填写（Key 只存本地，不进日志）。
        var editField by remember { mutableStateOf<String?>(null) }
        var editValue by remember { mutableStateOf("") }
        if (editField != null) {
            AlertDialog(
                // p68 短弹窗统一玻璃降级面（深浅 tint+圆角28+
                // 关 tonal 防漂色），长文本才实色。
                containerColor = glassDialogContainerColor(),
                shape = RoundedCornerShape(GlassTokens.DialogCornerRadius),
                tonalElevation = 0.dp,
                onDismissRequest = { editField = null },
                title = { Text(editField.orEmpty()) },
                text = {
                    OutlinedTextField(
                        value = editValue,
                        onValueChange = { editValue = it },
                        singleLine = true,
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            when (editField) {
                                "联网接口地址" -> translator.onlineBaseUrl = editValue
                                "联网 API Key" -> translator.onlineApiKey = editValue
                                "联网模型名" -> translator.onlineModel = editValue
                            }
                            editField = null
                            refreshKey++
                        },
                    ) { Text("保存") }
                },
                dismissButton = {
                    TextButton(onClick = { editField = null }) { Text("取消") }
                },
            )
        }
        // p43 缓存上限档位选择（默认 5GB）。
        var showCacheLimit by remember { mutableStateOf(false) }
        if (showCacheLimit) {
            AlertDialog(
                // p68 短弹窗统一玻璃降级面（深浅 tint+圆角28+
                // 关 tonal 防漂色），长文本才实色。
                containerColor = glassDialogContainerColor(),
                shape = RoundedCornerShape(GlassTokens.DialogCornerRadius),
                tonalElevation = 0.dp,
                onDismissRequest = { showCacheLimit = false },
                title = { Text("译文缓存上限") },
                text = {
                    Column {
                        listOf(2, 5, 10, 20).forEach { gb ->
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            translator
                                                .setTranslationCacheLimitGb(gb)
                                        }
                                        context.toast("缓存上限已设为 ${gb}GB")
                                        showCacheLimit = false
                                        refreshKey++
                                    }
                                },
                            ) {
                                Text(
                                    "${gb}GB" + if (
                                        gb == translator
                                            .translationCacheLimitGb()
                                    ) {
                                        "（当前）"
                                    } else {
                                        ""
                                    },
                                )
                            }
                        }
                        Text(
                            "调小会立即清理最旧的译文缓存到新上限内。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showCacheLimit = false }) {
                        Text("关闭")
                    }
                },
            )
        }
        // p23 翻译操作日志：查看/复制/清空，不含 Key 与原文。
        var showLog by remember { mutableStateOf(false) }
        var logText by remember { mutableStateOf("") }
        if (showLog) {
            AlertDialog(
                onDismissRequest = { showLog = false },
                title = { Text("翻译操作日志") },
                text = {
                    Column {
                        SelectionContainer(
                            Modifier.verticalScroll(rememberScrollState()),
                        ) {
                            Text(
                                text = logText,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            )
                        }
                    }
                },
                // p38：清空收进内容区不好找（Boss 真机反馈），
                // 改回弹窗底部一排：复制 / 清空 / 关闭。
                confirmButton = {
                    Row {
                        TextButton(
                            onClick = {
                                context.getSystemService<ClipboardManager>()
                                    ?.setPrimaryClip(
                                        ClipData.newPlainText("翻译操作日志", logText),
                                    )
                                context.toast("日志已复制")
                            },
                        ) { Text("复制") }
                        TextButton(
                            onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        translator.clearOperationLog()
                                    }
                                    logText = "暂无记录"
                                    refreshKey++
                                }
                            },
                        ) { Text("清空") }
                        TextButton(onClick = { showLog = false }) { Text("关闭") }
                    }
                },
            )
        }
        // p50 清除译文缓存统一叫法+二次确认，防与章节
        // 图片缓存混淆点错（只删译图，不删章节缓存）。
        var confirmClearAllCache by remember { mutableStateOf(false) }
        var confirmClearMangaCache by remember {
            mutableStateOf<TranslationCacheItem?>(null)
        }
        if (confirmClearAllCache) {
            AlertDialog(
                // p68 短弹窗统一玻璃降级面（深浅 tint+圆角28+
                // 关 tonal 防漂色），长文本才实色。
                containerColor = glassDialogContainerColor(),
                shape = RoundedCornerShape(GlassTokens.DialogCornerRadius),
                tonalElevation = 0.dp,
                onDismissRequest = { confirmClearAllCache = false },
                title = { Text("清除全部译文缓存？") },
                text = {
                    Text(
                        "删掉所有书翻译好的图片，下次看重新翻译。" +
                            "不影响章节图片缓存和下载内容。",
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmClearAllCache = false
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    translator.clearTranslationCache()
                                }
                                context.toast("已清除全部译文缓存")
                                refreshKey++
                            }
                        },
                    ) { Text("清除") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmClearAllCache = false }) {
                        Text("取消")
                    }
                },
            )
        }
        confirmClearMangaCache?.let { item ->
            AlertDialog(
                // p68 短弹窗统一玻璃降级面（深浅 tint+圆角28+
                // 关 tonal 防漂色），长文本才实色。
                containerColor = glassDialogContainerColor(),
                shape = RoundedCornerShape(GlassTokens.DialogCornerRadius),
                tonalElevation = 0.dp,
                onDismissRequest = { confirmClearMangaCache = null },
                title = { Text("清除本书译文缓存？") },
                text = {
                    Text(
                        "删掉《${item.title}》翻译好的图片，下次看重新翻译。" +
                            "不影响章节图片缓存和下载内容。",
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmClearMangaCache = null
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    translator.clearTranslationCacheForManga(
                                        item.mangaId,
                                    )
                                }
                                context.toast("已清除《${item.title}》的译文缓存")
                                refreshKey++
                            }
                        },
                    ) { Text("清除") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmClearMangaCache = null }) {
                        Text("取消")
                    }
                },
            )
        }
        // p50 11 项按用途分组：模型 / 联网接口 / 译文缓存 / 日志，
        // 不再一长串平铺找不到。
        val modelItems = mutableListOf<Preference.PreferenceItem<out Any, out Any>>()
        val onlineItems = mutableListOf<Preference.PreferenceItem<out Any, out Any>>()
        val cacheItems = mutableListOf<Preference.PreferenceItem<out Any, out Any>>()
        val logItems = mutableListOf<Preference.PreferenceItem<out Any, out Any>>()
        modelItems += Preference.PreferenceItem.TextPreference(
            title = "Sakura 翻译模型",
            subtitle = when {
                sakuraProgress >= 0f ->
                    "下载中 ${(sakuraProgress * 100).toInt()}%（约 1.26GB，仅 Wi-Fi）"
                modelState == TranslationEngine.ModelState.Downloaded ->
                    "已下载，本地离线翻译 · ${translator.sakuraModelInfo()}"
                modelState == TranslationEngine.ModelState.Downloading -> "下载中…"
                modelState == TranslationEngine.ModelState.NeedsWifi ->
                    "未下载（需 Wi-Fi，约 1.26GB）"
                modelState == TranslationEngine.ModelState.Unavailable ->
                    "当前设备不可用"
                modelState == null -> "查询中…"
                else -> "未下载（约 1.26GB，仅 Wi-Fi）"
            },
            onClick = {
                if (modelState == TranslationEngine.ModelState.NotDownloaded ||
                    modelState == TranslationEngine.ModelState.NeedsWifi
                ) {
                    scope.launch {
                        modelState = TranslationEngine.ModelState.Downloading
                        translator.downloadModel()
                        refreshKey++
                    }
                }
            },
        )
        modelItems += Preference.PreferenceItem.TextPreference(
            title = "神经修复模型",
            subtitle = when {
                neuralProgress >= 0f ->
                    "下载中 ${(neuralProgress * 100).toInt()}%（约 28MB）"
                neuralReady ->
                    "已下载，复杂背景去字修复自动启用 · " +
                        translator.neuralModelInfo()
                else ->
                    "未下载（约 28MB，点按下载；下好后文字压" +
                        "复杂画面时自动补全背景，少退白框）"
            },
            onClick = {
                if (!neuralReady && neuralProgress < 0f) {
                    scope.launch {
                        translator.downloadNeuralModel()
                        refreshKey++
                    }
                }
            },
        )
        modelItems += Preference.PreferenceItem.TextPreference(
            title = "气泡门控模型",
            subtitle = when {
                gateProgress >= 0f ->
                    "下载中 ${(gateProgress * 100).toInt()}%（约 11MB）"
                gateReady ->
                    "已下载，只翻气泡里的字、拟声字少误翻 · " +
                        translator.bubbleGateModelInfo()
                else ->
                    "未下载（约 11MB，点按下载；下好后先认气泡" +
                        "再翻译，拟声字不容易被误翻成台词）"
            },
            onClick = {
                if (!gateReady && gateProgress < 0f) {
                    scope.launch {
                        translator.downloadBubbleGateModel()
                        refreshKey++
                    }
                }
            },
        )
        onlineItems += Preference.PreferenceItem.TextPreference(
            title = "联网接口地址",
            subtitle = translator.onlineBaseUrl.ifBlank { "未填写" } +
                "（OpenAI 兼容，如智谱 GLM）",
            onClick = {
                editValue = translator.onlineBaseUrl
                editField = "联网接口地址"
            },
        )
        onlineItems += Preference.PreferenceItem.TextPreference(
            title = "联网 API Key",
            subtitle = if (translator.onlineApiKey.isBlank()) {
                "未填写（只存本机）"
            } else {
                "已填写（只存本机，不显示）"
            },
            onClick = {
                editValue = translator.onlineApiKey
                editField = "联网 API Key"
            },
        )
        onlineItems += Preference.PreferenceItem.TextPreference(
            title = "联网模型名",
            subtitle = translator.onlineModel.ifBlank { "未填写" },
            onClick = {
                editValue = translator.onlineModel
                editField = "联网模型名"
            },
        )
        logItems += Preference.PreferenceItem.TextPreference(
            title = "翻译操作日志",
            subtitle = "点翻译/切引擎/每页结果都有记录，点按查看复制（不含 Key 与原文）",
            onClick = {
                scope.launch {
                    logText = withContext(Dispatchers.IO) {
                        translator.readOperationLog()
                    }
                    showLog = true
                }
            },
        )
        cacheItems += Preference.PreferenceItem.TextPreference(
            title = "译文缓存占用",
            subtitle = (cacheSize?.let { formatTranslationBytes(it) } ?: "统计中…") +
                "（上限 ${translator.translationCacheLimitGb()}GB，" +
                "超限自动清理最旧的）",
        )
        cacheItems += Preference.PreferenceItem.TextPreference(
            title = "译文缓存上限",
            subtitle = "当前 ${translator.translationCacheLimitGb()}GB，" +
                "可选 2/5/10/20GB（整章预译一章约百 MB）",
            onClick = { showCacheLimit = true },
        )
        cacheItems += Preference.PreferenceItem.TextPreference(
            title = "清除全部译文缓存",
            subtitle = "删掉所有书翻译好的图片，下次看重新翻译（不删章节图片缓存）",
            onClick = { confirmClearAllCache = true },
        )
        if (cacheByManga.isEmpty()) {
            cacheItems += Preference.PreferenceItem.InfoPreference(
                "暂无译文缓存，翻译过的页会自动存到这里；" +
                    "单独删某一本可在该书详情页右上角菜单「清除本书译文缓存」",
            )
        }
        cacheByManga.forEach { item ->
            cacheItems += Preference.PreferenceItem.TextPreference(
                title = item.title,
                subtitle = "${item.pages} 页 · ${formatTranslationBytes(item.bytes)}" +
                    "（点按清除本书译文缓存）",
                onClick = { confirmClearMangaCache = item },
            )
        }

        return listOf(
            Preference.PreferenceGroup(
                title = "日漫翻译 · 模型",
                preferenceItems = modelItems,
            ),
            Preference.PreferenceGroup(
                title = "日漫翻译 · 联网接口",
                preferenceItems = onlineItems,
            ),
            Preference.PreferenceGroup(
                title = "日漫翻译 · 译文缓存",
                preferenceItems = cacheItems,
            ),
            Preference.PreferenceGroup(
                title = "日漫翻译 · 日志",
                preferenceItems = logItems,
            ),
        )
    }

    private data class TranslationCacheItem(
        val mangaId: Long,
        val title: String,
        val bytes: Long,
        val pages: Int,
    )

    private fun formatTranslationBytes(bytes: Long): String =
        if (bytes >= 1024L * 1024 * 1024) {
            "%.2f GB".format(bytes / 1024.0 / 1024 / 1024)
        } else {
            "%.1f MB".format(bytes / 1024.0 / 1024)
        }

    @Composable
    private fun getExportGroup(): Preference.PreferenceGroup {
        var showDialog by remember { mutableStateOf(false) }
        var exportOptions by remember {
            mutableStateOf(
                ExportOptions(
                    includeTitle = true,
                    includeAuthor = true,
                    includeArtist = true,
                ),
            )
        }

        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val getFavorites = remember { context.appGraph.getFavorites }
        var favorites by remember { mutableStateOf<List<Manga>>(emptyList()) }
        LaunchedEffect(Unit) {
            favorites = getFavorites.await()
        }

        val saveFileLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("text/csv"),
        ) { uri ->
            uri?.let {
                scope.launch {
                    LibraryExporter.exportToCsv(
                        context = context,
                        uri = it,
                        favorites = favorites,
                        options = exportOptions,
                        onExportComplete = {
                            scope.launch(Dispatchers.Main) {
                                context.toast(MR.strings.library_exported)
                            }
                        },
                    )
                }
            }
        }

        if (showDialog) {
            ColumnSelectionDialog(
                options = exportOptions,
                onConfirm = { options ->
                    exportOptions = options
                    saveFileLauncher.launch("mihon_library.csv")
                },
                onDismissRequest = { showDialog = false },
            )
        }

        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.export),
            preferenceItems = listOf(
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.library_list),
                    onClick = { showDialog = true },
                ),
            ),
        )
    }

    @Composable
    private fun ColumnSelectionDialog(
        options: ExportOptions,
        onConfirm: (ExportOptions) -> Unit,
        onDismissRequest: () -> Unit,
    ) {
        var titleSelected by remember { mutableStateOf(options.includeTitle) }
        var authorSelected by remember { mutableStateOf(options.includeAuthor) }
        var artistSelected by remember { mutableStateOf(options.includeArtist) }

        AlertDialog(
            // p68 短弹窗统一玻璃降级面（深浅 tint+圆角28+
            // 关 tonal 防漂色），长文本才实色。
            containerColor = glassDialogContainerColor(),
            shape = RoundedCornerShape(GlassTokens.DialogCornerRadius),
            tonalElevation = 0.dp,
            onDismissRequest = onDismissRequest,
            title = {
                Text(text = stringResource(MR.strings.migration_dialog_what_to_include))
            },
            text = {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = titleSelected,
                            onCheckedChange = { checked ->
                                titleSelected = checked
                                if (!checked) {
                                    authorSelected = false
                                    artistSelected = false
                                }
                            },
                        )
                        Text(text = stringResource(MR.strings.title))
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = authorSelected,
                            onCheckedChange = { authorSelected = it },
                            enabled = titleSelected,
                        )
                        Text(text = stringResource(MR.strings.author))
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = artistSelected,
                            onCheckedChange = { artistSelected = it },
                            enabled = titleSelected,
                        )
                        Text(text = stringResource(MR.strings.artist))
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onConfirm(
                            ExportOptions(
                                includeTitle = titleSelected,
                                includeAuthor = authorSelected,
                                includeArtist = artistSelected,
                            ),
                        )
                        onDismissRequest()
                    },
                ) {
                    Text(text = stringResource(MR.strings.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissRequest) {
                    Text(text = stringResource(MR.strings.action_cancel))
                }
            },
        )
    }
}
