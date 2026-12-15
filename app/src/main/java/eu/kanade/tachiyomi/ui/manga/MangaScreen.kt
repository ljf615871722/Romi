package eu.kanade.tachiyomi.ui.manga

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.result.LocalResultEventBus
import androidx.navigation3.runtime.result.ResultEventBus
import dev.zacsweers.metrox.viewmodel.assistedMetroViewModel
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.domain.manga.model.hasCustomCover
import eu.kanade.domain.manga.model.toSManga
import eu.kanade.presentation.browse.components.RemoveMangaDialog
import eu.kanade.presentation.category.components.ChangeCategoryDialog
import eu.kanade.presentation.manga.ChapterSettingsDialog
import eu.kanade.presentation.manga.DuplicateMangaDialog
import eu.kanade.presentation.manga.EditCoverAction
import eu.kanade.presentation.manga.MangaScreen
import eu.kanade.presentation.manga.components.DeleteChaptersDialog
import eu.kanade.presentation.manga.components.MangaCoverDialog
import eu.kanade.presentation.manga.components.ScanlatorFilterDialog
import eu.kanade.presentation.manga.components.SetIntervalDialog
import eu.kanade.presentation.more.settings.screen.SettingsTrackingScreen
import eu.kanade.presentation.more.settings.screen.openSettings
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.isLocalOrStub
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.browse.source.browse.BrowseSearchEvent
import eu.kanade.tachiyomi.ui.home.TabEvent
import eu.kanade.tachiyomi.ui.library.splitAuthorNames
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.reader.translate.GlossaryEntry
import eu.kanade.tachiyomi.util.system.copyToClipboard
import eu.kanade.tachiyomi.util.system.toShareIntent
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.app.di.appGraph
import mihon.core.navigation.AuthorRoute
import mihon.core.navigation.BrowseSourceRoute
import mihon.core.navigation.CategoryRoute
import mihon.core.navigation.GlobalSearchRoute
import mihon.core.navigation.HomeRoute
import mihon.core.navigation.LocalAssistUrl
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.MangaNotesRoute
import mihon.core.navigation.MangaRoute
import mihon.core.navigation.MigrationConfigRoute
import mihon.core.navigation.Navigator
import mihon.core.navigation.TrackInfoDialogRoute
import mihon.core.navigation.WebViewRoute
import mihon.feature.migration.dialog.MigrateMangaDialog
import eu.kanade.presentation.theme.rememberFengmanTwoPane
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.screens.LoadingScreen
import androidx.compose.foundation.shape.RoundedCornerShape
import eu.kanade.presentation.theme.GlassTokens
import eu.kanade.tachiyomi.ui.home.glassDialogContainerColor

@Composable
fun MangaScreen(
    mangaId: Long,
    fromSource: Boolean,
) {
    val navigator = LocalNavigator.current
    val resultEventBus = LocalResultEventBus.current
    val setAssistUrl = LocalAssistUrl.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val isTabletUi = rememberFengmanTwoPane()
    val scope = rememberCoroutineScope()
    val viewModel =
        assistedMetroViewModel<MangaViewModel, MangaViewModel.Factory> {
            create(mangaId = mangaId, isFromSource = fromSource)
        }

    val state by viewModel.state.collectAsStateWithLifecycle()

    if (state is MangaViewModel.State.Loading) {
        LoadingScreen()
        return
    }

    val successState = state as MangaViewModel.State.Success
    val isHttpSource = remember { successState.source is HttpSource }

    // P2: 本地翻译（ML Kit 离线模型）——详情页的翻译状态机；只在用户点了“翻译”才翻。
    val translationViewModel = metroViewModel<MangaTranslationViewModel>()
    val translationState by translationViewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(successState.manga, viewModel.source) {
        if (isHttpSource) {
            try {
                withContext(Dispatchers.IO) {
                    setAssistUrl(getMangaUrl(viewModel.manga, viewModel.source))
                }
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to get manga URL" }
            }
        }
    }

    // 日漫翻译：本的译文缓存信息（已译页数/占用），有缓存才在详情页
    // 溢出菜单显示「清除翻译版本」主入口（Boss 2026-12-12）。
    var translationCacheInfo by remember { mutableStateOf<String?>(null) }
    var translationCacheRefresh by remember { mutableStateOf(0) }
    LaunchedEffect(successState.manga.id, translationCacheRefresh) {
        translationCacheInfo = withContext(Dispatchers.IO) {
            context.appGraph.mangaPageTranslator.translationCacheUsageByManga()
                .firstOrNull { it.mangaId == successState.manga.id }
                ?.let { usage ->
                    val size = if (usage.bytes >= 1024L * 1024 * 1024) {
                        "%.2f GB".format(usage.bytes / 1024.0 / 1024 / 1024)
                    } else {
                        "%.1f MB".format(usage.bytes / 1024.0 / 1024)
                    }
                    "已译 ${usage.pages} 页 · $size"
                }
        }
    }

    // p43 本书术语表：溢出菜单「术语表」打开，增删改按书保存；
    // 变更不自动清缓存，已译页保持旧译名、新翻页生效。
    var showGlossary by remember { mutableStateOf(false) }
    var glossaryEntries by remember {
        mutableStateOf<List<GlossaryEntry>>(emptyList())
    }
    var glossarySource by remember { mutableStateOf("") }
    var glossaryTarget by remember { mutableStateOf("") }
    // p49 自动生成建议（高频专名候选，确认后一键入库）。
    var glossarySuggestions by remember {
        mutableStateOf<List<GlossaryEntry>>(emptyList())
    }
    var glossaryGenerating by remember { mutableStateOf(false) }
    if (showGlossary) {
        AlertDialog(
            onDismissRequest = { showGlossary = false },
            title = { Text("术语表") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 480.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        "人名/称呼按表翻译，全书叫法一致。" +
                            "改完旧译图自动失效重翻，立刻生效。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (glossaryEntries.isEmpty()) {
                        Text(
                            "还没填，术语表是空的，所以翻译不会按表走。" +
                                "可点下方「自动生成」从已译页面提取人名，确认后入库。",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                    TextButton(
                        onClick = {
                            if (!glossaryGenerating) {
                                glossaryGenerating = true
                                scope.launch {
                                    glossarySuggestions = withContext(
                                        Dispatchers.IO,
                                    ) {
                                        context.appGraph.mangaPageTranslator
                                            .suggestGlossaryEntries(
                                                successState.manga.id,
                                            )
                                    }
                                    glossaryGenerating = false
                                    if (glossarySuggestions.isEmpty()) {
                                        context.toast(
                                            "暂无候选，先翻几页再来生成",
                                        )
                                    }
                                }
                            }
                        },
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        Text(
                            if (glossaryGenerating) {
                                "生成中…"
                            } else {
                                "自动生成建议术语"
                            },
                        )
                    }
                    if (glossarySuggestions.isNotEmpty()) {
                        Text(
                            "建议条目（点一条入库，或一键全部入库）：",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        glossarySuggestions.forEach { entry ->
                            Text(
                                "${entry.source} → ${entry.target}",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        scope.launch {
                                            glossaryEntries = withContext(
                                                Dispatchers.IO,
                                            ) {
                                                context.appGraph
                                                    .mangaPageTranslator
                                                    .importGlossaryEntries(
                                                        successState.manga.id,
                                                        listOf(entry),
                                                    )
                                            }
                                            glossarySuggestions =
                                                glossarySuggestions - entry
                                        }
                                    }
                                    .padding(top = 6.dp),
                            )
                        }
                        TextButton(
                            onClick = {
                                scope.launch {
                                    glossaryEntries = withContext(
                                        Dispatchers.IO,
                                    ) {
                                        context.appGraph.mangaPageTranslator
                                            .importGlossaryEntries(
                                                successState.manga.id,
                                                glossarySuggestions,
                                            )
                                    }
                                    glossarySuggestions = emptyList()
                                    context.toast("建议术语已入库")
                                }
                            },
                        ) { Text("一键全部入库") }
                    }
                    glossaryEntries.forEach { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                        ) {
                            Text(
                                "${entry.source} → ${entry.target}",
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        glossarySource = entry.source
                                        glossaryTarget = entry.target
                                    },
                            )
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        glossaryEntries = withContext(
                                            Dispatchers.IO,
                                        ) {
                                            context.appGraph
                                                .mangaPageTranslator
                                                .removeGlossaryEntry(
                                                    successState.manga.id,
                                                    entry.source,
                                                )
                                        }
                                    }
                                },
                            ) { Text("删除") }
                        }
                    }
                    OutlinedTextField(
                        value = glossarySource,
                        onValueChange = { glossarySource = it },
                        label = { Text("原文（日文人名/称呼）") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 16.dp),
                    )
                    OutlinedTextField(
                        value = glossaryTarget,
                        onValueChange = { glossaryTarget = it },
                        label = { Text("译名（中文）") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    )
                    Text(
                        "点已有条目可修改，保存同原文会覆盖旧译名。",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val source = glossarySource.trim()
                        val target = glossaryTarget.trim()
                        if (source.isEmpty() || target.isEmpty()) {
                            context.toast("原文和译名都要填")
                        } else {
                            scope.launch {
                                glossaryEntries = withContext(
                                    Dispatchers.IO,
                                ) {
                                    context.appGraph.mangaPageTranslator
                                        .upsertGlossaryEntry(
                                            successState.manga.id,
                                            GlossaryEntry(source, target),
                                        )
                                }
                                glossarySource = ""
                                glossaryTarget = ""
                                context.toast("术语已保存")
                            }
                        }
                    },
                ) { Text("添加/保存") }
            },
            dismissButton = {
                TextButton(onClick = { showGlossary = false }) {
                    Text("关闭")
                }
            },
        )
    }

    // P0: 从书跳作者分组——按作者名找到多个分组时，弹出候选让用户选。
    // 注意：这两个 state 必须声明在下面的 MangaScreen(...) 调用之前，
    // 它的 onViewAuthorBooks / onAuthorClick 回调里会给它们赋值；
    // Kotlin 的 lambda 在定义处解析变量，声明在后会编不过（Unresolved reference）。
    var authorCategoryCandidates by remember { mutableStateOf<List<Category>?>(null) }

    // P1: 详情页作者行合写多个人时，弹出候选让用户选一个作者再进作者页。
    var authorNameCandidates by remember { mutableStateOf<List<String>?>(null) }

    MangaScreen(
        state = successState,
        snackbarHostState = viewModel.snackbarHostState,
        nextUpdate = successState.manga.expectedNextUpdate,
        isTabletUi = isTabletUi,
        chapterSwipeStartAction = viewModel.chapterSwipeStartAction,
        chapterSwipeEndAction = viewModel.chapterSwipeEndAction,
        navigateUp = navigator::pop,
        onChapterClicked = { openChapter(context, it) },
        onDownloadChapter = viewModel::runChapterDownloadActions.takeIf { !successState.source.isLocalOrStub() },
        downloadProgressProvider = viewModel::getDownloadProgress,
        onAddToLibraryClicked = {
            if (successState.manga.favorite) {
                viewModel.showRemoveFromLibraryDialog()
            } else {
                viewModel.toggleFavorite()
            }
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        },
        onWebViewClicked = {
            openMangaInWebView(
                navigator,
                viewModel.manga,
                viewModel.source,
            )
        }.takeIf { isHttpSource },
        onWebViewLongClicked = {
            copyMangaUrl(
                context,
                viewModel.manga,
                viewModel.source,
            )
        }.takeIf { isHttpSource },
        onTrackingClicked = {
            if (!successState.hasLoggedInTrackers) {
                navigator.openSettings(SettingsTrackingScreen, isTabletUi)
            } else {
                navigator.push(
                    TrackInfoDialogRoute(
                        mangaId = successState.manga.id,
                        mangaTitle = successState.manga.title,
                        sourceId = successState.source.id,
                    ),
                )
            }
        },
        onTagSearch = { performGenreSearch(navigator, resultEventBus, it, viewModel.source!!) },
        // J2K 同款：标签菜单"搜索书架"回到书架，按该标签精确过滤（仍按用户自建分类分组）。
        // 从图源列表进详情时栈是 [书架 → 图源列表 → 详情]，只 pop 一次图源页仍盖在书架上，
        // 因此若上一屏是图源列表需再 pop 一次（见 popDoubleIfFromSource）。
        // 事件改走 ResultEventBus：先 pop 到书架在栈顶，再 send，HomeScreen 的收集器才会收到。
        onLibraryTagSearch = { tag ->
            scope.launch {
                navigator.popDoubleIfFromSource()
                // V4.6.19：带上这本书的 id + 标题，书架顶部显示“返回《xxx》”。
                // V4.6.27：再带上图源 id——“返回《xxx》”要把图源列表页也推回来，
                // 否则详情页的上一级是书架，再点返回到不了图源。
                resultEventBus.sendResult<TabEvent>(
                    TabEvent.LibraryTagGroup(
                        tag = tag,
                        mangaId = viewModel.manga?.id,
                        mangaTitle = viewModel.manga?.title,
                        sourceId = viewModel.source?.id,
                    ),
                )
            }
        },
        // V4.4: 长按标签走全局搜索；同样先 pop 再 push，避免详情页还盖在栈顶时推搜索页
        onGlobalTagSearch = { tag ->
            scope.launch {
                navigator.pop()
                navigator.push(GlobalSearchRoute(tag))
            }
        },
        // V4.3: 长按"在书架"按钮——已在书架时跳到所在分类
        // V4.6.22: 先拿目标分类再 pop 详情页、再发事件——HomeScreen 的收集器只在
        // 书架在栈顶时运行；多分类时弹框已出，不 pop，等用户在框里选完再 pop + 跳。
        onJumpToCategory = {
            if (!successState.manga.favorite) {
                context.toast(MR.strings.action_add_to_library_first)
            } else {
                scope.launch {
                    val target = viewModel.jumpToMangaCategory()
                    if (target != null) {
                        // V4.6.27：从图源进详情时下面还有一层图源列表页，只弹一次
                        // 事件发不出去（收集器只在书架在栈顶时运行），跳分类会拖到
                        // 再按一次返回才触发；是图源页就再弹一次（同“搜索书架”）。
                        navigator.popDoubleIfFromSource()
                        resultEventBus.sendResult<TabEvent>(TabEvent.LibraryOpenCategory(target))
                    }
                }
            }
        },
        // P0: 看这个作者的全部书——按作者名找所属分组；0 个 toast，1 个直接跳，
        // 多个弹候选；跨屏跳转先 pop 再发事件（4.6.22 的教训）。作者为空时不显示入口。
        onViewAuthorBooks = if (successState.manga.author.isNullOrBlank()) {
            null
        } else {
            {
                scope.launch {
                    val author = viewModel.manga?.author?.trim().orEmpty()
                    if (author.isBlank()) return@launch
                    val matches = viewModel.getAuthorCategories(author)
                    when {
                        matches.isEmpty() -> {
                            context.toast(
                                context.stringResource(MR.strings.author_category_not_found, author),
                            )
                        }
                        matches.size == 1 -> {
                            // V4.6.27：同上，图源进详情时下面一层图源列表页也要弹掉，
                            // 否则跳分类的事件发不出去。
                            navigator.popDoubleIfFromSource()
                            resultEventBus.sendResult<TabEvent>(TabEvent.LibraryOpenCategory(matches.first().id))
                        }
                        else -> authorCategoryCandidates = matches
                    }
                }
            }
        },
        onFilterButtonClicked = viewModel::showSettingsDialog,
        onRefresh = viewModel::fetchAllFromSource,
        onContinueReading = { continueReading(context, viewModel.getNextUnreadChapter()) },
        onSearch = { query, global -> performSearch(navigator, resultEventBus, query, global) },
        // P1: 点详情页作者行进作者页（直接 push，详情页本身就是栈顶，不走事件通道）。
        // 作者栏合写多个人时（“作者A, 作者B”）先弹候选让用户选一个再进。
        onAuthorClick = { author ->
            val names = splitAuthorNames(author)
            when {
                names.size > 1 -> authorNameCandidates = names.toList()
                names.size == 1 -> navigator.push(AuthorRoute(names.first()))
                else -> Unit
            }
        },
        onCoverClicked = viewModel::showCoverDialog,
        onShareClicked = { shareManga(context, viewModel.manga, viewModel.source) }.takeIf { isHttpSource },
        onDownloadActionClicked = viewModel::runDownloadAction.takeIf { !successState.source.isLocalOrStub() },
        onEditCategoryClicked = viewModel::showChangeCategoryDialog.takeIf { successState.manga.favorite },
        onEditFetchIntervalClicked = viewModel::showSetFetchIntervalDialog.takeIf {
            successState.manga.favorite
        },
        onMigrateClicked = {
            navigator.push(MigrationConfigRoute(successState.manga.id))
        }.takeIf { successState.manga.favorite },
        onEditNotesClicked = { navigator.push(MangaNotesRoute(mangaId = successState.manga.id)) },
        onClearTranslationClicked = if (translationCacheInfo == null) {
            null
        } else {
            {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        context.appGraph.mangaPageTranslator
                            .clearTranslationCacheForManga(successState.manga.id)
                    }
                    context.toast("已清除本书译文缓存")
                    translationCacheRefresh++
                }
            }
        },
        translationCacheInfo = translationCacheInfo,
        onGlossaryClicked = {
            scope.launch {
                glossaryEntries = withContext(Dispatchers.IO) {
                    context.appGraph.mangaPageTranslator
                        .glossaryEntries(successState.manga.id)
                }
                showGlossary = true
            }
        },
        onMultiBookmarkClicked = viewModel::bookmarkChapters,
        onMultiMarkAsReadClicked = viewModel::markChaptersRead,
        onMarkPreviousAsReadClicked = viewModel::markPreviousChapterRead,
        onMultiDeleteClicked = viewModel::showDeleteChapterDialog,
        onChapterSwipe = viewModel::chapterSwipe,
        onChapterSelected = viewModel::toggleSelection,
        onAllChapterSelected = viewModel::toggleAllSelection,
        onInvertSelection = viewModel::invertSelection,
        // V4.4 源站推荐：在章节列表上方显示相关推荐卡片行；点击后先关页再搜索
        showRelated = true,
        onRelatedClick = { related ->
            scope.launch {
                // V4.6.27：同上，图源进详情时下面一层图源列表页也要弹掉，
                // 否则搜书架的事件发不出去。
                navigator.popDoubleIfFromSource()
                resultEventBus.sendResult<TabEvent>(TabEvent.Library(query = related.title))
            }
        },
        // P2: 本地翻译（ML Kit 离线）——标题/简介/标签的译文与切换。
        translationState = translationState,
        onTranslateClick = { translationViewModel.translate(successState.manga) },
        onToggleTranslated = translationViewModel::toggleShowTranslated,
    )

    var showScanlatorsDialog by remember { mutableStateOf(false) }

    val onDismissRequest = { viewModel.dismissDialog() }
    when (val dialog = successState.dialog) {
        null -> {}
        MangaViewModel.Dialog.RemoveFromLibrary -> {
            RemoveMangaDialog(
                onDismissRequest = onDismissRequest,
                onConfirm = {
                    if (successState.manga.favorite) viewModel.toggleFavorite()
                },
                mangaToRemove = successState.manga,
            )
        }
        is MangaViewModel.Dialog.ChangeCategory -> {
            ChangeCategoryDialog(
                initialSelection = dialog.initialSelection,
                onDismissRequest = onDismissRequest,
                onEditCategories = { navigator.push(CategoryRoute) },
                // Fork: 非跳转模式下右上角 + 直接新建分组；跳转模式只选已有分组，不新建。
                onCreateCategory = if (dialog.jumpOnly) {
                    null
                } else {
                    { name -> viewModel.createCategoryAndAssign(dialog.manga, name) }
                },
                // V4.3: 跳转模式下确认后只切到目标分类，不修改书的分类归属
                // V4.6.22: 先 pop 详情页再发事件，理由同 onJumpToCategory。
                onConfirm = { include, _ ->
                    if (dialog.jumpOnly) {
                        val target = include.firstOrNull()
                        scope.launch {
                            // V4.6.27：同上，图源进详情时下面一层图源列表页也要弹掉，
                            // 否则跳分类的事件发不出去。
                            navigator.popDoubleIfFromSource()
                            resultEventBus.sendResult<TabEvent>(TabEvent.LibraryOpenCategory(target ?: 0))
                        }
                    } else {
                        // V4.3: 记住本次勾选，下一本新书加入时自动预选
                        viewModel.rememberLastAddedCategories(include)
                        viewModel.moveMangaToCategoriesAndAddToLibrary(dialog.manga, include)
                    }
                },
            )
        }
        is MangaViewModel.Dialog.DeleteChapters -> {
            DeleteChaptersDialog(
                onDismissRequest = onDismissRequest,
                onConfirm = {
                    viewModel.toggleAllSelection(false)
                    viewModel.deleteChapters(dialog.chapters)
                },
            )
        }

        is MangaViewModel.Dialog.DuplicateManga -> {
            DuplicateMangaDialog(
                duplicates = dialog.duplicates,
                onDismissRequest = onDismissRequest,
                onConfirm = { viewModel.toggleFavorite(onRemoved = {}, checkDuplicate = false) },
                onOpenManga = { navigator.push(MangaRoute(it.id)) },
                onMigrate = { viewModel.showMigrateDialog(it) },
            )
        }

        is MangaViewModel.Dialog.Migrate -> {
            MigrateMangaDialog(
                current = dialog.current,
                target = dialog.target,
                // Initiated from the context of [dialog.target] so we show [dialog.current].
                onClickTitle = { navigator.push(MangaRoute(dialog.current.id)) },
                onDismissRequest = onDismissRequest,
            )
        }
        MangaViewModel.Dialog.SettingsSheet -> ChapterSettingsDialog(
            onDismissRequest = onDismissRequest,
            manga = successState.manga,
            onDownloadFilterChanged = viewModel::setDownloadedFilter,
            onUnreadFilterChanged = viewModel::setUnreadFilter,
            onBookmarkedFilterChanged = viewModel::setBookmarkedFilter,
            onSortModeChanged = viewModel::setSorting,
            onDisplayModeChanged = viewModel::setDisplayMode,
            onSetAsDefault = viewModel::setCurrentSettingsAsDefault,
            onResetToDefault = viewModel::resetToDefaultSettings,
            scanlatorFilterActive = successState.scanlatorFilterActive,
            onScanlatorFilterClicked = { showScanlatorsDialog = true },
        )
        MangaViewModel.Dialog.FullCover -> {
            val vm =
                assistedMetroViewModel<MangaCoverViewModel, MangaCoverViewModel.Factory> {
                    create(mangaId = mangaId)
                }
            val manga by vm.state.collectAsStateWithLifecycle()
            if (manga != null) {
                val getContent = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
                    if (it == null) return@rememberLauncherForActivityResult
                    vm.editCover(context, it)
                }
                MangaCoverDialog(
                    manga = manga!!,
                    snackbarHostState = vm.snackbarHostState,
                    isCustomCover = remember(manga) { manga!!.hasCustomCover() },
                    onShareClick = { vm.shareCover(context) },
                    onSaveClick = { vm.saveCover(context) },
                    onEditClick = {
                        when (it) {
                            EditCoverAction.EDIT -> getContent.launch("image/*")
                            EditCoverAction.DELETE -> vm.deleteCustomCover(context)
                            EditCoverAction.ADD_TO_LIBRARY -> vm.addToLibraryWarning(context)
                        }
                    },
                    onDismissRequest = onDismissRequest,
                )
            } else {
                LoadingScreen(Modifier.systemBarsPadding())
            }
        }
        is MangaViewModel.Dialog.SetFetchInterval -> {
            SetIntervalDialog(
                interval = dialog.manga.fetchInterval,
                nextUpdate = dialog.manga.expectedNextUpdate,
                onDismissRequest = onDismissRequest,
                onValueChanged = { interval: Int -> viewModel.setFetchInterval(dialog.manga, interval) }
                    .takeIf { viewModel.isUpdateIntervalEnabled },
            )
        }
    }

    if (showScanlatorsDialog) {
        ScanlatorFilterDialog(
            availableScanlators = successState.availableScanlators,
            excludedScanlators = successState.excludedScanlators,
            onDismissRequest = { showScanlatorsDialog = false },
            onConfirm = viewModel::setExcludedScanlators,
        )
    }

    // P0: 作者名对应多个分组时，弹出候选让用户选；点一个先 pop 再发事件。
    authorCategoryCandidates?.let { candidates ->
        AlertDialog(
            // p68 短弹窗统一玻璃降级面（深浅 tint+圆角28+
            // 关 tonal 防漂色），长文本才实色。
            containerColor = glassDialogContainerColor(),
            shape = RoundedCornerShape(GlassTokens.DialogCornerRadius),
            tonalElevation = 0.dp,
            onDismissRequest = { authorCategoryCandidates = null },
            title = { Text(text = "选择分组") },
            text = {
                LazyColumn {
                    items(candidates, key = { it.id }) { category ->
                        Text(
                            text = category.name,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    authorCategoryCandidates = null
                                    scope.launch {
                                        // V4.6.27：同上，图源进详情时下面一层图源列表页也要弹掉，
                                        // 否则跳分类的事件发不出去。
                                        navigator.popDoubleIfFromSource()
                                        resultEventBus.sendResult<TabEvent>(TabEvent.LibraryOpenCategory(category.id))
                                    }
                                }
                                .padding(vertical = 12.dp, horizontal = 4.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { authorCategoryCandidates = null }) {
                    Text(text = "取消")
                }
            },
        )
    }

    // P1: 详情页作者行合写多个人时，弹出候选让用户选一个作者再进作者页。
    authorNameCandidates?.let { candidates ->
        AlertDialog(
            // p68 短弹窗统一玻璃降级面（深浅 tint+圆角28+
            // 关 tonal 防漂色），长文本才实色。
            containerColor = glassDialogContainerColor(),
            shape = RoundedCornerShape(GlassTokens.DialogCornerRadius),
            tonalElevation = 0.dp,
            onDismissRequest = { authorNameCandidates = null },
            title = { Text(text = "选择作者") },
            text = {
                LazyColumn {
                    items(candidates, key = { it }) { name ->
                        Text(
                            text = name,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    authorNameCandidates = null
                                    navigator.push(AuthorRoute(name))
                                }
                                .padding(vertical = 12.dp, horizontal = 4.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { authorNameCandidates = null }) {
                    Text(text = "取消")
                }
            },
        )
    }
}

private fun continueReading(context: Context, unreadChapter: Chapter?) {
    if (unreadChapter != null) openChapter(context, unreadChapter)
}

private fun openChapter(context: Context, chapter: Chapter) {
    context.startActivity(ReaderActivity.newIntent(context, chapter.mangaId, chapter.id))
}

private fun getMangaUrl(manga_: Manga?, source_: Source?): String? {
    val manga = manga_ ?: return null
    val source = source_ as? HttpSource ?: return null

    return try {
        source.getMangaUrl(manga.toSManga())
    } catch (e: Exception) {
        null
    }
}

private fun openMangaInWebView(navigator: Navigator, manga_: Manga?, source_: Source?) {
    getMangaUrl(manga_, source_)?.let { url ->
        navigator.push(
            WebViewRoute(
                url = url,
                initialTitle = manga_?.title,
                sourceId = source_?.id,
            ),
        )
    }
}

private fun shareManga(context: Context, manga_: Manga?, source_: Source?) {
    try {
        getMangaUrl(manga_, source_)?.let { url ->
            val intent = url.toUri().toShareIntent(context, type = "text/plain")
            context.startActivity(intent)
        }
    } catch (e: Exception) {
        context.toast(e.message)
    }
}

/**
 * 4.6.27 双弹的 Nav3 等价写法：先读 [Navigator.previous]（即旧版的
 * `navigator.items[navigator.size - 2]`），pop 一次；若上一屏是图源列表
 *（[BrowseSourceRoute]）再 pop 一次，让书架回到栈顶，事件才能被收集器收到。
 * 不用 `popTo { it is HomeRoute }`：上一屏是全局搜索等非图源页时它会多弹一层，
 * 语义不对；pop() 两次则精确对应“弹详情页 + 有条件弹图源页”。
 * 与上游补丁一致：上游只用 `navigator.pop()`，这里只是按需再 pop 一次。
 */
private fun Navigator.popDoubleIfFromSource() {
    val previous = previous
    pop()
    if (previous is BrowseSourceRoute) {
        pop()
    }
}

/**
 * Perform a search using the provided query.
 *
 * @param query the search query to the parent controller
 */
private fun performSearch(
    navigator: Navigator,
    resultEventBus: ResultEventBus,
    query: String,
    global: Boolean,
) {
    if (global) {
        navigator.push(GlobalSearchRoute(query))
        return
    }

    when (navigator.previous) {
        is HomeRoute -> {
            navigator.pop()
            resultEventBus.sendResult<TabEvent>(TabEvent.Library(query = query))
        }
        is BrowseSourceRoute -> {
            navigator.pop()
            resultEventBus.sendResult(BrowseSearchEvent(query))
        }
        // V4.3: 从搜索结果进详情时，保留搜索页并一步步返回
        is GlobalSearchRoute -> {
            navigator.pop()
            navigator.push(GlobalSearchRoute(query))
        }
    }
}

/**
 * Performs a genre search using the provided genre name.
 *
 * @param genreName the search genre to the parent controller
 */
private fun performGenreSearch(
    navigator: Navigator,
    resultEventBus: ResultEventBus,
    genreName: String,
    source: Source,
) {
    if (source is HttpSource) {
        val previous = navigator.previous
        if (previous is BrowseSourceRoute && previous.sourceId == source.id) {
            navigator.pop()
            resultEventBus.sendResult(BrowseSearchEvent(genreName, genre = true))
        } else {
            // V4.6.21: 从书架/全局搜索等页面进详情时，之前退化成搜书架；
            // 现在直接打开该图源的浏览页并按标签搜。
            navigator.push(BrowseSourceRoute(source.id, null))
            resultEventBus.sendResult(BrowseSearchEvent(genreName, genre = true))
        }
    } else {
        performSearch(navigator, resultEventBus, genreName, global = false)
    }
}

/**
 * Copy Manga URL to Clipboard
 */
private fun copyMangaUrl(context: Context, manga_: Manga?, source_: Source?) {
    val manga = manga_ ?: return
    val source = source_ as? HttpSource ?: return
    val url = source.getMangaUrl(manga.toSManga())
    context.copyToClipboard(url, url)
}

// Fork 专属跨屏事件：详情页 6 处双弹后发往书架的跳转事件，走 TabEvent 变体
//（TabEvent.LibraryTagGroup / TabEvent.LibraryOpenCategory），HomeScreen 的
// ResultEffect<TabEvent> 切到书架 Tab 后转发为 LibraryTagGroupEvent /
// LibraryOpenCategoryEvent（接收端在 LibraryTab.kt，与 LibrarySearchEvent 并列：
// ResultEffect<LibraryTagGroupEvent> → viewModel.jumpToTagGroup(...)，
// ResultEffect<LibraryOpenCategoryEvent> → viewModel.openCategory(...)）。
// 不直接发那两个事件：当前 Tab 是浏览时 LibraryTab 未组合，事件会缓存在 Channel 里、
// 等用户下次点书架 Tab 才过期触发，且这次切不到书架；也不能让 HomeScreen 直接订阅
// 同 key（ResultEventBus 每 key 一个 BUFFERED Channel，两个 ResultEffect 会竞争消费）。
// 每跳只有一个订阅者，不竞争、不丢、不过期。

