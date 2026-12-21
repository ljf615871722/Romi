package eu.kanade.tachiyomi.ui.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metrox.viewmodel.ViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ViewModelAssistedFactoryKey
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.chapter.model.toSChapter
import eu.kanade.domain.manga.interactor.SetMangaViewerFlags
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.domain.manga.model.readerOrientation
import eu.kanade.domain.manga.model.readingMode
import eu.kanade.domain.source.interactor.GetIncognitoState
import eu.kanade.domain.track.interactor.TrackChapter
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.download.DownloadCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.saver.Image
import eu.kanade.tachiyomi.data.saver.ImageSaver
import eu.kanade.tachiyomi.data.saver.Location
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.reader.loader.ChapterLoader
import eu.kanade.tachiyomi.ui.reader.loader.DownloadPageLoader
import eu.kanade.tachiyomi.ui.reader.loader.HttpPageLoader
import eu.kanade.tachiyomi.ui.reader.model.InsertPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import eu.kanade.tachiyomi.ui.reader.setting.ReaderOrientation
import eu.kanade.tachiyomi.ui.reader.translate.MangaPageTranslator
import eu.kanade.tachiyomi.ui.reader.translate.CompositeTranslationEngine
import eu.kanade.tachiyomi.ui.reader.translate.PageTranslationResult
import eu.kanade.tachiyomi.ui.reader.translate.TranslationPriority
import eu.kanade.tachiyomi.ui.reader.translate.TranslationProgress
import eu.kanade.tachiyomi.ui.reader.translate.BubbleRenderStyle
import eu.kanade.tachiyomi.ui.reader.translate.TranslatedPageRenderer
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import eu.kanade.tachiyomi.util.chapter.filterDownloaded
import eu.kanade.tachiyomi.util.chapter.removeDuplicates
import eu.kanade.tachiyomi.util.editCover
import eu.kanade.tachiyomi.util.lang.byteSize
import eu.kanade.tachiyomi.util.storage.DiskUtil
import eu.kanade.tachiyomi.util.storage.cacheImageDir
import eu.kanade.tachiyomi.util.system.activeNetworkState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import logcat.LogPriority
import mihon.core.metro.AppCoroutineScope
import tachiyomi.core.common.preference.toggle
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.interactor.UpdateChapter
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.service.getChapterSort
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.history.interactor.GetNextChapters
import tachiyomi.domain.history.interactor.UpsertHistory
import tachiyomi.domain.history.model.HistoryUpdate
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.source.local.image.LocalCoverManager
import tachiyomi.source.local.isLocal
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * Presenter used by the activity to perform background operations.
 */
@AssistedInject
class ReaderViewModel(
    @Assisted private val savedState: SavedStateHandle,
    @AppCoroutineScope private val appScope: CoroutineScope,
    private val context: Context,
    private val sourceManager: SourceManager,
    private val downloadManager: DownloadManager,
    private val downloadProvider: DownloadProvider,
    private val imageSaver: ImageSaver,
    val readerPreferences: ReaderPreferences,
    private val basePreferences: BasePreferences,
    private val downloadPreferences: DownloadPreferences,
    private val trackPreferences: TrackPreferences,
    private val trackChapter: TrackChapter,
    private val getManga: GetManga,
    private val getChaptersByMangaId: GetChaptersByMangaId,
    private val getNextChapters: GetNextChapters,
    private val upsertHistory: UpsertHistory,
    private val updateChapter: UpdateChapter,
    private val setMangaViewerFlags: SetMangaViewerFlags,
    private val getIncognitoState: GetIncognitoState,
    private val libraryPreferences: LibraryPreferences,
    private val coverManager: LocalCoverManager,
    private val updateManga: UpdateManga,
    private val coverCache: CoverCache,
    private val chapterCache: ChapterCache,
    private val downloadCache: DownloadCache,
    private val mangaPageTranslator: MangaPageTranslator,
) : ViewModel() {

    @AssistedFactory
    @ViewModelAssistedFactoryKey(ReaderViewModel::class)
    @ContributesIntoMap(AppScope::class)
    fun interface Factory : ViewModelAssistedFactory {
        override fun create(extras: CreationExtras): ReaderViewModel {
            return create(extras.createSavedStateHandle())
        }

        fun create(@Assisted savedState: SavedStateHandle): ReaderViewModel
    }

    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()

    // 日漫本地翻译 P0：译图状态独立成流，不进 State，避免 Bitmap 参与 State 拷贝比较。
    private val mutableTranslationState = MutableStateFlow<PageTranslationState>(PageTranslationState.Idle)
    val translationState = mutableTranslationState.asStateFlow()

    // p37 智能背景：当前页边缘采样色（ARGB），仅背景档
    // 选「智能」时采样；null=未采样/采样失败，UI 退回
    // readerBackgroundColor 占位色。原图与译图共用此色，
    // 上下空档与页面同色（对照 TachiyomiSY/Komikku）。
    private val mutableSmartBackground = MutableStateFlow<Int?>(null)
    val smartBackground = mutableSmartBackground.asStateFlow()
    private var smartBackgroundJob: Job? = null
    private var lastSelectedPage: ReaderPage? = null
    private val smartBackgroundCache = mutableMapOf<String, Int>()
    private var translationJob: Job? = null

    /** p9 预翻译下一页 job（译图模式下当前页出结果后后台跑）。 */
    private var prefetchTranslationJob: Job? = null

    // p15：低质量后台重译 job 必须有句柄。旧逻辑 appScope
    // 裸 launch 无句柄，本页开始翻也取消不掉它，它与预翻译
    // 一起占 Sakura/OCR 锁饿死本页（第一页正常、后面出错
    // 链之一）；多次命中还会堆积多个重译排队。
    private var backgroundRetranslateJob: Job? = null

    // p43 整章预译（Boss 2026-12-13 批准）：后台逐页翻
    // 本章未缓存页，当前页永远优先（Background 优先级
    // 让路/被抢占后等本页翻完再重试该页）；失败页跳过
    // 不卡整章；退出阅读器即停（页面加载器会被回收，
    // 继续跑也拿不到图），已译页在缓存里，再进点预译
    // 自动跳过已译页续跑。
    data class ChapterPretranslateState(
        val done: Int = 0,
        val total: Int = 0,
        val failed: Int = 0,
        val running: Boolean = false,
        val chapterId: Long = -1L,
    ) {
        val label: String
            get() = if (running) {
                "预译中 $done/$total" +
                    if (failed > 0) "（失败 $failed）" else ""
            } else {
                "预译完成 $done/$total" +
                    if (failed > 0) "（失败 $failed）" else ""
            }
    }

    private val mutableChapterPretranslate =
        MutableStateFlow<ChapterPretranslateState?>(null)
    val chapterPretranslateState = mutableChapterPretranslate.asStateFlow()
    private var chapterPretranslateJob: Job? = null
    private var translatedPageKey: String? = null

    // p25 代次守卫：同页重试 pageKey 相同，旧 job 的 UI
    // 超时/进度/partial 回调若晚到，会覆盖新一轮已成功的
    // Showing 并弹「UI超时」对话框（真机 18:07:31 联网
    // 成功 4s 后仍弹超时实锤）。每轮 start/dismiss 递增
    // 代次，旧代次一切结果与回调一律丢弃。
    @Volatile
    private var translationGeneration: Long = 0L

    // p20：最近一次翻译进度文案，UI 超时失败原因带段
    // （卡在识别/翻译哪一步），不许只有「UI超时:30s」。
    @Volatile
    private var lastTranslationProgressLabel: String = ""

    // p27：已上屏成功的代次。UI 超时晚到时若本代次已成功
    // 上屏（或状态已是 Showing），绝不弹超时框覆盖成功态；
    // 旧代次更不许（p25 守卫 + 本标记双保险）。
    @Volatile
    private var lastShowingGeneration: Long = -1L

    // p27：当前阶段开始时刻，UI 超时日志带段耗时定案卡在哪段。
    @Volatile
    private var lastStageStartedMs: Long = 0L

    // 译图模式开关：点「翻译」开启，点「看原图」/再点「翻译」关闭。
    // 开启期间滑动翻页自动翻译新页（引擎熔断/tryLock 保证不排队卡死，
    // 上一页推理未结束时新页直接走 ML Kit 兜底）。
    private var translationModeActive = false
    // p50 原图模式暂停后台预翻（Boss 2026-12-14 确认）：
    // 切原图后翻页不再自动翻译、预翻/后台重译停、整章
    // 预译等在当前页之后；正在翻的那页翻完存缓存。切回
    // 译图从当前页恢复。长按预览（peek）不算切换。
    @Volatile
    private var originalModePaused = false

    /**
     * Ids of the manga and chapter the reader was launched with, taken from the activity intent.
     */
    val mangaId = savedState.get<Long>("manga") ?: -1L
    private val initialChapterId = savedState.get<Long>("chapter") ?: -1L

    val hasValidArgs = mangaId != -1L && initialChapterId != -1L

    private val eventChannel = Channel<Event>()
    val eventFlow = eventChannel.receiveAsFlow()

    /**
     * The manga loaded in the reader. It can be null when instantiated for a short time.
     */
    val manga: Manga?
        get() = state.value.manga

    /**
     * The source of the manga loaded in the reader. Null until it has been resolved.
     */
    val source: Source?
        get() = state.value.source

    /**
     * The chapter id of the currently loaded chapter. Used to restore from process kill.
     */
    private var chapterId = savedState.get<Long>("chapter_id") ?: -1L
        set(value) {
            savedState["chapter_id"] = value
            field = value
        }

    /**
     * V4.4: Webtoon 滚动偏移，通过 SavedStateHandle 在进程重建后恢复。
     */
    var savedScrollOffset: Int
        get() = savedState.get<Int>("scroll_offset") ?: 0
        set(value) {
            savedState["scroll_offset"] = value
        }

    /**
     * V4.4: 高清连续竖屏的滚动位置，通过 SavedStateHandle 在进程重建后恢复 - 与
     * [savedScrollOffset] 同款机制，只是连续阅读器按页内比例而不是像素偏移记：
     * fractionWithinPage 是视口顶部在当前页内的比例，current/selectedPageIndex 是量
     * 出该比例时视口顶部那页和进度上报那页（通常是相邻的两页，见
     * WebGpuViewerContinuous.captureScrollPosition）。跨章切换时由 [loadNewChapter] 清掉。
     */
    var savedContinuousScroll: SavedContinuousScroll?
        get() {
            val documentY = savedState.get<Float>("continuous_scroll_doc_y") ?: return null
            val fraction = savedState.get<Float>("continuous_scroll_fraction") ?: return null
            val currentPageIndex = savedState.get<Int>("continuous_scroll_current_page") ?: return null
            val selectedPageIndex = savedState.get<Int>("continuous_scroll_selected_page") ?: return null
            return SavedContinuousScroll(documentY, fraction, currentPageIndex, selectedPageIndex)
        }
        set(value) {
            if (value == null) {
                savedState.remove<Float>("continuous_scroll_doc_y")
                savedState.remove<Float>("continuous_scroll_fraction")
                savedState.remove<Int>("continuous_scroll_current_page")
                savedState.remove<Int>("continuous_scroll_selected_page")
            } else {
                savedState["continuous_scroll_doc_y"] = value.documentY
                savedState["continuous_scroll_fraction"] = value.fractionWithinPage
                savedState["continuous_scroll_current_page"] = value.currentPageIndex
                savedState["continuous_scroll_selected_page"] = value.selectedPageIndex
            }
        }

    /**
     * The visible page index of the currently loaded chapter. Used to restore from process kill.
     */
    private var chapterPageIndex = savedState.get<Int>("page_index") ?: -1
        set(value) {
            savedState["page_index"] = value
            field = value
        }

    /**
     * The chapter loader for the loaded manga. It'll be null until [manga] is set.
     */
    private var loader: ChapterLoader? = null

    /**
     * The chapter being read, used to tell its loader when another chapter takes the bandwidth.
     */
    private var activeChapter: ReaderChapter? = null

    /**
     * The time the chapter was started reading
     */
    private var chapterReadStartTime: Instant? = null

    // Serializes the progress writes, which outlive the reader, so they are applied in order
    private val progressWrites = Mutex()

    // Set on Main, flushed from the chapter load too
    @Volatile
    private var pendingProgressChapter: ReaderChapter? = null
    private var pendingProgressSave: Job? = null

    private var chapterToDownload: Download? = null

    private var unfilteredChapterList: List<Chapter>? = null

    private suspend fun getUnfilteredChapterList(): List<Chapter> {
        return unfilteredChapterList
            ?: getChaptersByMangaId.await(manga!!.id, applyScanlatorFilter = false)
                .also { unfilteredChapterList = it }
    }

    /**
     * Chapter list for the active manga. Loaded by [init].
     */
    private lateinit var chapterList: List<ReaderChapter>

    private suspend fun loadChapterList(): List<ReaderChapter> {
        val manga = manga!!
        val chapters = getChaptersByMangaId.await(manga.id, applyScanlatorFilter = true)
            .let { filtered ->
                if (filtered.any { it.id == chapterId }) {
                    filtered
                } else {
                    filtered + getUnfilteredChapterList().filter { it.id == chapterId }
                }
            }

        val selectedChapter = chapters.find { it.id == chapterId }
            ?: error("Requested chapter of id $chapterId not found in chapter list")

        val chaptersForReader = when {
            (readerPreferences.skipRead.get() || readerPreferences.skipFiltered.get()) -> {
                val filteredChapters = chapters.filterNot {
                    when {
                        readerPreferences.skipRead.get() && it.read -> true
                        readerPreferences.skipFiltered.get() -> {
                            (manga.unreadFilterRaw == Manga.CHAPTER_SHOW_READ && !it.read) ||
                                (manga.unreadFilterRaw == Manga.CHAPTER_SHOW_UNREAD && it.read) ||
                                (
                                    manga.downloadedFilterRaw == Manga.CHAPTER_SHOW_DOWNLOADED &&
                                        !downloadManager.isChapterDownloaded(
                                            it.name,
                                            it.scanlator,
                                            it.url,
                                            manga.title,
                                            manga.source,
                                        )
                                    ) ||
                                (
                                    manga.downloadedFilterRaw == Manga.CHAPTER_SHOW_NOT_DOWNLOADED &&
                                        downloadManager.isChapterDownloaded(
                                            it.name,
                                            it.scanlator,
                                            it.url,
                                            manga.title,
                                            manga.source,
                                        )
                                    ) ||
                                (manga.bookmarkedFilterRaw == Manga.CHAPTER_SHOW_BOOKMARKED && !it.bookmark) ||
                                (manga.bookmarkedFilterRaw == Manga.CHAPTER_SHOW_NOT_BOOKMARKED && it.bookmark)
                        }
                        else -> false
                    }
                }

                if (filteredChapters.any { it.id == chapterId }) {
                    filteredChapters
                } else {
                    filteredChapters + listOf(selectedChapter)
                }
            }
            else -> chapters
        }

        return chaptersForReader
            .sortedWith(getChapterSort(manga, sortDescending = false))
            .run {
                if (readerPreferences.skipDupe.get()) {
                    removeDuplicates(selectedChapter)
                } else {
                    this
                }
            }
            .run {
                if (basePreferences.downloadedOnly.get()) {
                    filterDownloaded(manga, downloadCache)
                } else {
                    this
                }
            }
            .map(::ReaderChapter)
    }

    private var incognitoMode: Boolean = false
    private val downloadAheadAmount = downloadPreferences.autoDownloadWhileReading.get()

    init {
        // To save state
        state.map { it.viewerChapters?.currChapter }
            .distinctUntilChanged()
            .filterNotNull()
            .onEach { currentChapter ->
                if (chapterPageIndex >= 0) {
                    // Restore from SavedState
                    currentChapter.requestedPage = chapterPageIndex
                } else if (!currentChapter.chapter.read) {
                    currentChapter.requestedPage = currentChapter.chapter.lastPageRead
                }
                chapterId = currentChapter.chapter.id
            }
            .launchIn(viewModelScope)

        if (hasValidArgs) {
            viewModelScope.launch { init() }
        }
        // p9：打开阅读器即后台预载翻译模型+OCR session，
        // 点翻译时不再现付加载/与 OCR 抢 CPU 占锁。
        mangaPageTranslator.preloadEngine()
        // p37 切到智能背景档时对当前页补采样，不等翻页。
        readerPreferences.readerTheme.changes()
            .onEach { value ->
                if (ReaderPreferences.ReaderTheme.fromValue(value) ==
                    ReaderPreferences.ReaderTheme.SMART
                ) {
                    lastSelectedPage?.let { sampleSmartBackground(it) }
                }
            }
            .launchIn(viewModelScope)
    }

    override fun onCleared() {
        // p43 退出阅读器停整章预译（加载器回收后拿不到图；
        // 已译页留缓存，再进续跑跳过）。
        if (chapterPretranslateJob?.isActive == true) {
            mangaPageTranslator.logOperation(
                "整章预译取消",
                "退出阅读器 ${mutableChapterPretranslate.value?.label.orEmpty()}",
            )
        }
        chapterPretranslateJob?.cancel()
        val currentChapters = state.value.viewerChapters
        if (currentChapters != null) {
            currentChapters.unref()
            chapterToDownload?.let {
                // viewModelScope is already cancelled here
                appScope.launch { downloadManager.addDownloadsToStartOfQueue(listOf(it)) }
            }
        }
    }

    /**
     * Called when the user pressed the back button and is going to leave the reader. Used to
     * trigger deletion of the downloaded chapters.
     */
    fun onActivityFinish() {
        deletePendingChapters()
    }

    /**
     * Initializes this presenter with the [mangaId] and [initialChapterId] the reader was launched
     * with. This method will fetch the manga from the database and initialize the initial chapter.
     * Failures are reported through [State.initError].
     */
    private suspend fun init() {
        withContext(Dispatchers.IO) {
            try {
                val manga = getManga.await(mangaId) ?: error("Requested manga of id $mangaId not found")
                val source = sourceManager.getOrStub(manga.source)
                incognitoMode = getIncognitoState.await(manga.source)
                mutableState.update { it.copy(manga = manga, source = source) }
                if (chapterId == -1L) chapterId = initialChapterId

                loader = ChapterLoader(
                    context,
                    downloadManager,
                    downloadProvider,
                    chapterCache,
                    appScope,
                    ::canLoadAhead,
                    readerPreferences.prefetchDistance::get,
                    { it === activeChapter },
                    manga,
                    source,
                )

                chapterList = loadChapterList()
                loadChapter(loader!!, chapterList.first { chapterId == it.chapter.id })

                // V4.4: 首次进入、 manga 阅读模式为 DEFAULT 时，按第一页宽高比自动识别页漫/条漫。
                // 需放在 loadChapter 之后（此时第一页 stream 才可用）；只在本函数为 DEFAULT 时设置，
                // 不覆盖用户显式选择的阅读模式；读取/落库失败均静默忽略，保持默认行为。
                if (readerPreferences.autoDetectReadingMode.get() &&
                    manga.readingMode == ReadingMode.DEFAULT.flagValue.toLong()
                ) {
                    autoDetectReadingModeFromFirstPage(manga.id)
                }
            } catch (e: Throwable) {
                if (e is CancellationException) {
                    throw e
                }
                mutableState.update { it.copy(initError = e) }
            }
        }
    }

    /**
     * V4.4: 读取第一页的宽高，判断是页漫（宽 > 高）还是条漫（高 > 宽 * 1.4），
     * 并保存到 manga。失败时不影响阅读器打开。
     */
    private suspend fun autoDetectReadingModeFromFirstPage(mangaId: Long) {
        val firstPage = state.value.viewerChapters?.currChapter?.pages?.firstOrNull() ?: return
        // 在线章节的图片可能尚未下载，此时 stream 为空，静默跳过，不影响后续正常加载
        val streamProvider = firstPage.stream ?: return
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            streamProvider().use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            }
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            return
        }
        val width = options.outWidth
        val height = options.outHeight
        if (width <= 0 || height <= 0) return

        val detected = when {
            // 宽 > 高：横幅页漫，使用垂直翻页逐页阅读
            width > height -> ReadingMode.VERTICAL
            // 高 > 宽 * 1.4：长条条漫，使用 Webtoon 连续滚动
            height > width * 1.4f -> ReadingMode.WEBTOON
            // 近似正方形，保持默认，不改动 manga
            else -> return
        }
        setMangaViewerFlags.awaitSetReadingMode(mangaId, detected.flagValue.toLong())
        getManga.await(mangaId)?.let { updated ->
            mutableState.update { it.copy(manga = updated) }
        }
    }

    /**
     * Loads the given [chapter] with this [loader] and updates the currently active chapters.
     * Callers must handle errors.
     */
    private suspend fun loadChapter(
        loader: ChapterLoader,
        chapter: ReaderChapter,
    ): ViewerChapters {
        loader.loadChapter(chapter)

        val chapterPos = chapterList.indexOf(chapter)
        val newChapters = ViewerChapters(
            chapter,
            chapterList.getOrNull(chapterPos - 1),
            chapterList.getOrNull(chapterPos + 1),
        )
        preloadNextChapterAfter(newChapters)

        withContext(Dispatchers.Main) {
            val toDownload = cancelQueuedDownloads(newChapters.currChapter)
            mutableState.update {
                // Add new references first to avoid unnecessary recycling
                newChapters.ref()
                it.viewerChapters?.unref()

                chapterToDownload = toDownload
                it.copy(
                    viewerChapters = newChapters,
                    bookmarked = newChapters.currChapter.chapter.bookmark,
                )
            }
        }
        return newChapters
    }

    /**
     * Called when the user changed to the given [chapter] when changing pages from the viewer.
     * It's used only to set this chapter as active.
     */
    private fun loadNewChapter(chapter: ReaderChapter) {
        val loader = loader ?: return

        // V4.4: 跨章切换时清掉上一章的滚动偏移，避免把它误用到新章节；
        // 首次打开 / 进程重建走的是 init 里的 loadChapter，不经过这里，恢复值不受影响。
        savedScrollOffset = 0
        savedContinuousScroll = null

        viewModelScope.launch(Dispatchers.IO) {
            logcat { "Loading ${chapter.chapter.url}" }

            updateHistory()
            restartReadTimer()

            try {
                loadChapter(loader, chapter)
            } catch (e: Throwable) {
                if (e is CancellationException) {
                    throw e
                }
                logcat(LogPriority.ERROR, e)
            }
        }
    }

    /**
     * Called when the user is going to load the prev/next chapter through the toolbar buttons.
     */
    private suspend fun loadAdjacent(chapter: ReaderChapter) {
        val loader = loader ?: return

        logcat { "Loading adjacent ${chapter.chapter.url}" }

        mutableState.update { it.copy(isLoadingAdjacentChapter = true) }
        try {
            withContext(Dispatchers.IO) {
                loadChapter(loader, chapter)
            }
        } catch (e: Throwable) {
            if (e is CancellationException) {
                throw e
            }
            logcat(LogPriority.ERROR, e)
        } finally {
            mutableState.update { it.copy(isLoadingAdjacentChapter = false) }
        }
    }

    private var nextChapterPreloadJob: Job? = null

    /**
     * Preloads the next chapter of [chapters] once the current one has loaded, so it doesn't take bandwidth from the
     * pages being read. Skipped when loading ahead isn't allowed on this network.
     */
    private fun preloadNextChapterAfter(chapters: ViewerChapters) {
        val nextChapter = chapters.nextChapter ?: return
        nextChapterPreloadJob?.cancel()
        nextChapterPreloadJob = viewModelScope.launch(Dispatchers.IO) {
            if (!canLoadAhead()) return@launch
            val current = chapters.currChapter
            // Only online pages load in the background; other loaders load a page once it's shown
            if (current.pageLoader is HttpPageLoader) {
                current.pages.orEmpty().forEach { page ->
                    page.statusFlow.first { it == Page.State.Ready || it is Page.State.Error }
                }
            }
            preload(nextChapter)
        }
    }

    /**
     * Whether online chapters may load past the pages near the one being read.
     */
    private fun canLoadAhead(): Boolean =
        !readerPreferences.loadAheadOnlyOverWifi.get() || context.activeNetworkState().isWifi

    /**
     * Called when the viewers decide it's a good time to preload a [chapter] and improve the UX so
     * that the user doesn't have to wait too long to continue reading.
     */
    suspend fun preload(chapter: ReaderChapter) {
        if (chapter.state is ReaderChapter.State.Loaded || chapter.state == ReaderChapter.State.Loading) {
            return
        }

        if (chapter.pageLoader?.isLocal == false) {
            val manga = manga ?: return
            val dbChapter = chapter.chapter
            val source = state.value.source ?: return
            val isDownloaded = downloadManager.isChapterDownloadedOnDisk(
                dbChapter.name,
                dbChapter.scanlator,
                dbChapter.url,
                manga.title,
                source,
            )
            if (isDownloaded) {
                chapter.state = ReaderChapter.State.Wait
            }
        }

        if (chapter.state != ReaderChapter.State.Wait && chapter.state !is ReaderChapter.State.Error) {
            return
        }

        val loader = loader ?: return
        try {
            logcat { "Preloading ${chapter.chapter.url}" }
            loader.loadChapter(chapter)
        } catch (e: Throwable) {
            if (e is CancellationException) {
                throw e
            }
            return
        }
        eventChannel.trySend(Event.ReloadViewerChapters)
    }

    /**
     * Called every time a page changes on the reader. Used to mark the flag of chapters being
     * read, update tracking services, enqueue downloaded chapter deletion, and updating the active chapter if this
     * [page]'s chapter is different from the currently active.
     */
    fun onPageSelected(page: ReaderPage) {
        // InsertPage doesn't change page progress
        if (page is InsertPage) {
            return
        }

        // p43 切到别的章：旧章预译停（加载器将回收），
        // 已译页留缓存。
        val pretranslate = mutableChapterPretranslate.value
        if (pretranslate?.running == true &&
            pretranslate.chapterId != page.chapter.chapter.id
        ) {
            cancelChapterPretranslate()
        }

        // 译图模式下翻页自动翻译新页；未开启则翻页退出译图
        // （同一页重复上报不算翻页）。
        if (translatedPageKey != null && translatedPageKey != pageKey(page)) {
            if (translationModeActive && originalModePaused) {
                // p50 原图模式翻页不预翻，只记页码，切回
                // 译图时从当前页翻。
                translatedPageKey = pageKey(page)
            } else if (translationModeActive) {
                startTranslation(page)
            } else {
                dismissTranslation()
            }
        }

        // p37 智能背景跟随当前页（与翻译模式无关）。
        lastSelectedPage = page
        if (ReaderPreferences.ReaderTheme.fromValue(readerPreferences.readerTheme.get()) ==
            ReaderPreferences.ReaderTheme.SMART
        ) {
            sampleSmartBackground(page)
        }

        val selectedChapter = page.chapter
        val pages = selectedChapter.pages ?: return
        activeChapter = selectedChapter
        selectedChapter.pageLoader?.onPageSelected(page)

        // Save last page read and mark as read if needed
        updateChapterProgress(selectedChapter, page)

        if (selectedChapter != getCurrentChapter()) {
            logcat { "Setting ${selectedChapter.chapter.url} as active" }
            loadNewChapter(selectedChapter)
        }

        val inDownloadRange = page.number.toDouble() / pages.size > 0.25
        if (inDownloadRange) {
            downloadNextChapters()
        }

        eventChannel.trySend(Event.PageChanged)
    }

    private fun downloadNextChapters() {
        if (downloadAheadAmount == 0) return
        val manga = manga ?: return

        // Only download ahead if current + next chapter is already downloaded too to avoid jank
        if (getCurrentChapter()?.pageLoader !is DownloadPageLoader) return
        val nextChapter = state.value.viewerChapters?.nextChapter?.chapter ?: return

        viewModelScope.launch(Dispatchers.IO) {
            val isNextChapterDownloaded = downloadManager.isChapterDownloaded(
                nextChapter.name,
                nextChapter.scanlator,
                nextChapter.url,
                manga.title,
                manga.source,
            )
            if (!isNextChapterDownloaded) return@launch

            val chaptersToDownload = getNextChapters.await(manga.id, nextChapter.id).run {
                if (readerPreferences.skipDupe.get()) {
                    removeDuplicates(nextChapter)
                } else {
                    this
                }
            }.take(downloadAheadAmount)

            downloadManager.downloadChapters(
                manga,
                chaptersToDownload,
            )
        }
    }

    /**
     * Removes [currentChapter] from download queue
     * if setting is enabled and [currentChapter] is queued for download
     */
    private suspend fun cancelQueuedDownloads(currentChapter: ReaderChapter): Download? {
        return downloadManager.getQueuedDownloadOrNull(currentChapter.chapter.id)?.also {
            downloadManager.cancelQueuedDownloads(listOf(it))
        }
    }

    /**
     * Determines if deleting option is enabled and nth to last chapter actually exists.
     * If both conditions are satisfied enqueues chapter for delete
     * @param currentChapter current chapter, which is going to be marked as read.
     */
    private suspend fun deleteChapterIfNeeded(currentChapter: ReaderChapter) {
        val removeAfterReadSlots = downloadPreferences.removeAfterReadSlots.get()
        if (removeAfterReadSlots == -1) return

        // Determine which chapter should be deleted and enqueue
        val currentChapterPosition = chapterList.indexOf(currentChapter)
        val chapterToDelete = chapterList.getOrNull(currentChapterPosition - removeAfterReadSlots)

        // If chapter is completely read, no need to download it
        chapterToDownload = null

        if (chapterToDelete == null || !chapterToDelete.chapter.read) return

        val markDuplicateAsRead = libraryPreferences.markDuplicateReadChapterAsRead.get()
            .contains(LibraryPreferences.MARK_DUPLICATE_CHAPTER_READ_EXISTING)
        val duplicateChapters = if (markDuplicateAsRead) {
            getUnfilteredChapterList()
                .filter {
                    it.id != chapterToDelete.chapter.id &&
                        it.isRecognizedNumber &&
                        it.chapterNumber == chapterToDelete.chapter.chapterNumber
                }
                // The list is loaded once, before these were marked read along with chapterToDelete
                .map { it.copy(read = true) }
        } else {
            emptyList()
        }
        enqueueDeleteChapters(listOf(chapterToDelete.chapter) + duplicateChapters)
    }

    /**
     * Saves the chapter progress (last read page and whether it's read)
     * if incognito mode isn't on.
     *
     * Completing a chapter is saved right away. Other page changes are saved once the reader settles on a page, or
     * when [saveChapterProgress] is called, so flipping through pages doesn't write to the database on every page.
     */
    private fun updateChapterProgress(readerChapter: ReaderChapter, page: Page) {
        val pageIndex = page.index

        mutableState.update {
            it.copy(currentPage = pageIndex + 1)
        }
        readerChapter.requestedPage = pageIndex
        chapterPageIndex = pageIndex

        if (incognitoMode || page.status is Page.State.Error) return

        val read = readerChapter.chapter.read || readerChapter.pages?.lastIndex == pageIndex
        // A page change in another chapter would replace that chapter's pending save
        if (pendingProgressChapter != readerChapter) saveChapterProgress()
        readerChapter.update { it.copy(lastPageRead = pageIndex, read = read) }
        pendingProgressSave?.cancel()

        if (readerChapter.pages?.lastIndex == pageIndex) {
            pendingProgressChapter = null
            writeChapterProgress(readerChapter, onComplete = true)
        } else {
            pendingProgressChapter = readerChapter
            pendingProgressSave = viewModelScope.launch {
                delay(PROGRESS_SAVE_DELAY)
                saveChapterProgress()
            }
        }
    }

    /**
     * Writes the progress of the chapter whose page change hasn't been saved yet.
     */
    private fun saveChapterProgress() {
        val readerChapter = pendingProgressChapter ?: return
        pendingProgressChapter = null
        writeChapterProgress(readerChapter, onComplete = false)
    }

    /**
     * Writes the progress of [readerChapter] on the app scope, so it's saved even when the reader is closing.
     */
    private fun writeChapterProgress(readerChapter: ReaderChapter, onComplete: Boolean) {
        // Immediate and through the mutex, which is fair, so the writes land in the order they were made
        appScope.launch(Dispatchers.Main.immediate) {
            progressWrites.withLock {
                if (onComplete) updateChapterProgressOnComplete(readerChapter)

                val chapter = readerChapter.chapter
                updateChapter.await(
                    ChapterUpdate(chapter.id) {
                        read = chapter.read
                        lastPageRead = chapter.lastPageRead
                    },
                )
            }
        }
    }

    private suspend fun updateChapterProgressOnComplete(readerChapter: ReaderChapter) {
        updateTrackChapterRead(readerChapter)
        deleteChapterIfNeeded(readerChapter)

        val markDuplicateAsRead = libraryPreferences.markDuplicateReadChapterAsRead.get()
            .contains(LibraryPreferences.MARK_DUPLICATE_CHAPTER_READ_EXISTING)
        if (!markDuplicateAsRead) return

        val duplicateUnreadChapters = getUnfilteredChapterList()
            .mapNotNull { chapter ->
                if (
                    !chapter.read &&
                    chapter.isRecognizedNumber &&
                    chapter.chapterNumber == readerChapter.chapter.chapterNumber
                ) {
                    ChapterUpdate(chapter.id) { read = true }
                } else {
                    null
                }
            }
        updateChapter.awaitAll(duplicateUnreadChapters)
    }

    fun restartReadTimer() {
        chapterReadStartTime = Clock.System.now()
    }

    /**
     * Saves the chapter last read history on the app scope, so it's written even when the reader is closing.
     */
    fun saveHistory() {
        // Immediate so the read time is taken when the reader pauses
        appScope.launch(Dispatchers.Main.immediate) { updateHistory() }
    }

    /**
     * Saves the chapter last read history if incognito mode isn't on.
     */
    private suspend fun updateHistory() {
        saveChapterProgress()
        getCurrentChapter()?.let { readerChapter ->
            if (incognitoMode) return@let

            val chapterId = readerChapter.chapter.id
            val endTime = Clock.System.now()
            val sessionReadDuration = chapterReadStartTime?.let { (endTime - it).inWholeMilliseconds } ?: 0
            chapterReadStartTime = null

            upsertHistory.await(HistoryUpdate(chapterId, endTime, sessionReadDuration))
        }
    }

    /**
     * Called from the activity to load and set the next chapter as active.
     */
    suspend fun loadNextChapter() {
        val nextChapter = state.value.viewerChapters?.nextChapter ?: return
        loadAdjacent(nextChapter)
    }

    /**
     * Called from the activity to load and set the previous chapter as active.
     */
    suspend fun loadPreviousChapter() {
        val prevChapter = state.value.viewerChapters?.prevChapter ?: return
        loadAdjacent(prevChapter)
    }

    /**
     * Returns the currently active chapter.
     */
    private fun getCurrentChapter(): ReaderChapter? {
        return state.value.currentChapter
    }

    fun getSource() = state.value.source as? HttpSource

    fun getChapterUrl(): String? {
        val sChapter = getCurrentChapter()?.chapter?.toSChapter() ?: return null
        val source = getSource() ?: return null

        return try {
            source.getChapterUrl(sChapter)
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            null
        }
    }

    /**
     * Bookmarks the currently active chapter.
     */
    fun toggleChapterBookmark() {
        val readerChapter = getCurrentChapter() ?: return
        val bookmarked = !readerChapter.chapter.bookmark
        readerChapter.update { it.copy(bookmark = bookmarked) }

        // On Main so quick toggles are saved in order
        viewModelScope.launch {
            updateChapter.await(
                ChapterUpdate(readerChapter.chapter.id) {
                    bookmark = bookmarked
                },
            )
        }

        mutableState.update {
            it.copy(
                bookmarked = bookmarked,
            )
        }
    }

    /**
     * Returns the viewer position used by this manga or the default one.
     */
    fun getMangaReadingMode(resolveDefault: Boolean = true): Int {
        val default = readerPreferences.defaultReadingMode.get()
        val readingMode = ReadingMode.fromPreference(manga?.readingMode?.toInt())
        return when {
            resolveDefault && readingMode == ReadingMode.DEFAULT -> default
            else -> manga?.readingMode?.toInt() ?: default
        }
    }

    private var readingModeJob: Job? = null

    /**
     * Updates the viewer position for the open manga.
     */
    fun setMangaReadingMode(readingMode: ReadingMode) {
        val manga = manga ?: return
        // Only the latest pick matters, and letting an older one finish last would restore its choice
        readingModeJob?.cancel()
        readingModeJob = viewModelScope.launch(Dispatchers.IO) {
            setMangaViewerFlags.awaitSetReadingMode(manga.id, readingMode.flagValue.toLong())
            val updatedManga = getManga.await(manga.id)
            val currChapters = state.value.viewerChapters
            if (currChapters != null) {
                // Save current page
                val currChapter = currChapters.currChapter
                currChapter.requestedPage = currChapter.chapter.lastPageRead

                mutableState.update { it.copy(manga = updatedManga) }
                eventChannel.send(Event.ReloadViewerChapters)
            }
        }
    }

    /**
     * Returns the orientation type used by this manga or the default one.
     */
    fun getMangaOrientation(resolveDefault: Boolean = true): Int {
        val default = readerPreferences.defaultOrientationType.get()
        val orientation = ReaderOrientation.fromPreference(manga?.readerOrientation?.toInt())
        return when {
            resolveDefault && orientation == ReaderOrientation.DEFAULT -> default
            else -> manga?.readerOrientation?.toInt() ?: default
        }
    }

    private var orientationJob: Job? = null

    /**
     * Updates the orientation type for the open manga.
     */
    fun setMangaOrientationType(orientation: ReaderOrientation) {
        val manga = manga ?: return
        // Only the latest pick matters, and letting an older one finish last would restore its choice
        orientationJob?.cancel()
        orientationJob = viewModelScope.launch(Dispatchers.IO) {
            setMangaViewerFlags.awaitSetOrientation(manga.id, orientation.flagValue.toLong())
            val updatedManga = getManga.await(manga.id)
            val currChapters = state.value.viewerChapters
            if (currChapters != null) {
                // Save current page
                val currChapter = currChapters.currChapter
                currChapter.requestedPage = currChapter.chapter.lastPageRead

                mutableState.update { it.copy(manga = updatedManga) }
                eventChannel.send(Event.SetOrientation(getMangaOrientation()))
                eventChannel.send(Event.ReloadViewerChapters)
            }
        }
    }

    fun toggleCropBorders(): Boolean {
        val isPagerType = ReadingMode.isPagerType(getMangaReadingMode())
        return if (isPagerType) {
            readerPreferences.cropBorders.toggle()
        } else {
            readerPreferences.cropBordersWebtoon.toggle()
        }
    }

    /**
     * Generate a filename for the given [manga] and [page]
     */
    private fun generateFilename(
        manga: Manga,
        page: ReaderPage,
    ): String {
        val chapter = page.chapter.chapter
        val filenameSuffix = " - ${page.number}"
        return DiskUtil.buildValidFilename(
            "${manga.title} - ${chapter.name}",
            DiskUtil.MAX_FILE_NAME_BYTES - filenameSuffix.byteSize(),
        ) + filenameSuffix
    }

    fun showMenus(visible: Boolean) {
        mutableState.update { it.copy(menuVisible = visible) }
    }

    fun openReadingModeSelectDialog() {
        mutableState.update { it.copy(dialog = Dialog.ReadingModeSelect) }
    }

    fun openOrientationModeSelectDialog() {
        mutableState.update { it.copy(dialog = Dialog.OrientationModeSelect) }
    }

    /**
     * 日漫本地翻译 P0：翻译当前页并显示译图；已在显示译图时再点则切回原图。
     * 取图走当前页的 stream（与 saveImage 同源，下载/在线/本地章节都适用），
     * 解码上限 2400px 长边，OCR 和嵌字都在 IO 线程，图片不出手机。
     */
    fun toggleTranslateCurrentPage() {
        val current = mutableTranslationState.value
        // p40 取消/退出语义理顺：显示译图（含流式部分交付）
        // 或正在翻译时点「译」=退出/取消；重翻入口在详情
        // 与失败弹窗，不占退出位。旧版流式时点「译」变重翻、
        // 翻译中点被守卫吞掉无反馈，均已去掉。
        if (current is PageTranslationState.Showing ||
            current is PageTranslationState.Translating
        ) {
            dismissTranslation()
            return
        }
        retryTranslateCurrentPage()
    }

    /** p23 失败重试：清失败态与同页去重，强制重触发管线。 */
    fun retryTranslateCurrentPage() {
        val chapter = state.value.currentChapter ?: return
        val page = chapter.pages?.getOrNull(state.value.currentPage - 1) ?: return
        translationJob?.cancel()
        translationJob = null
        translatedPageKey = null
        mutableTranslationState.value = PageTranslationState.Idle
        translationModeActive = true
        originalModePaused = false
        mangaPageTranslator.logOperation("点翻译重试", "页=${page.index + 1}")
        // p44：重试命中低质量缓存强制前台重译，不再只显示
        // 低质量版让 Boss 反复点；高质量缓存行为不变。
        startTranslation(page, forceRetranslateLowQuality = true)
    }

    private fun startTranslation(
        page: ReaderPage,
        forceRetranslateLowQuality: Boolean = false,
    ) {
        // 取消上一页未完成的翻译；native 推理停不掉时靠引擎
        // tryLock/熔断让本页走 ML Kit，不排队。
        translationJob?.cancel()
        // 预翻译/后台重译与本页抢锁/CPU，翻页时先停后台保
        // 本页。取消停不掉已在跑的 native 生成，引擎层
        // 本页抢占（缩短截止真停）+ 排队让路兜底（p15）。
        prefetchTranslationJob?.cancel()
        backgroundRetranslateJob?.cancel()
        translatedPageKey = pageKey(page)
        val generation = ++translationGeneration
        lastTranslationProgressLabel = "准备中"
        mutableTranslationState.value = PageTranslationState.Translating()
        // p13 bitmap 所有权定案：显示层 bitmap 绝不 recycle，交 GC。
        // p12 旧译图延迟 3s 回收仍崩：Compose 绘制/重组时序不可控，
        // 旧图可能仍被 Painter 持有绘制（真机 4.6.61 Canvas:
        // trying to use a recycled bitmap，BitmapPainter.onDraw）。
        // 翻页/流式替换/关翻译一律只断引用，native 内存由 GC 回收。
        val cacheKey = translationCacheKey(page)
        // p9：不在此预载（与本页 OCR/推理抢 CPU 且占锁，
        // 真机等锁超时实锤）；预载已提前到阅读器 init。
        // p7 总预算分离等待：整条管线（缓存读/解码/OCR/推理/渲染）
        // 跑在 async 里，UI 只等 45 秒（p44 联网额度上限30s+回退/渲染/OCR余量，管线截止40s）。withTimeout 直接罩阻塞
        // native 调用时取消不生效、超时也回不来（真机黑白页一直
        // 转圈实锤）；分离等待超时即放弃结果、UI 先退转圈出提示，
        // 后台 native 自生自灭，锁由引擎 finally 释放。
        translationJob = viewModelScope.launch {
            val key = translatedPageKey
            val work = async(Dispatchers.IO) {
                runTranslationPipeline(page, cacheKey, generation, forceRetranslateLowQuality)
            }
            val outcome = try {
                withTimeoutOrNull(45_000L) { work.await() }
            } catch (e: CancellationException) {
                work.cancel()
                throw e
            }
            // p25：旧代次（已被重试/翻页/关翻译取代）的超时
            // 与结果绝不覆盖当前状态，成功后不弹旧超时框。
            if (translatedPageKey != key ||
                translationGeneration != generation
            ) {
                return@launch
            }
            if (outcome == null) {
                work.cancel()
                logcat(LogPriority.WARN) { "Manga page translation UI timeout 45s" }
                val stageElapsedMs = if (lastStageStartedMs > 0L) {
                    System.currentTimeMillis() - lastStageStartedMs
                } else {
                    -1L
                }
                mangaPageTranslator.logOperation(
                    "UI超时",
                    "段=${lastTranslationProgressLabel} 代次=$generation " +
                        "段耗时=${stageElapsedMs}ms " +
                        "当前代次=$translationGeneration " +
                        "成功代次=$lastShowingGeneration " +
                        "状态=${mutableTranslationState.value.javaClass.simpleName}",
                )
                // p27：旧代次/已成功上屏/状态已 Showing 的超时
                // 晚到绝不弹框。真机 18:37:44 翻译成功、18:38:08
                // UI超时段=去字修复中代次=1 仍弹框：翻译段成功
                // 日志在渲染前，渲染/prepare 卡住时状态仍是
                // Translating，p25 的 Showing 守卫挡不住；现以
                // 成功代次+状态双判，渲染看门狗（见管线）保证
                // 成功后必切 Showing 不停在去字修复中。
                if (translationGeneration != generation ||
                    lastShowingGeneration == generation ||
                    mutableTranslationState.value is PageTranslationState.Showing &&
                    (mutableTranslationState.value as PageTranslationState.Showing)
                        .progress == null
                ) {
                    mangaPageTranslator.logOperation(
                        "UI超时忽略",
                        "代次=$generation 当前代次=$translationGeneration " +
                            "成功代次=$lastShowingGeneration",
                    )
                    return@launch
                }
                // p17：已流式上屏部分气泡时绝不整页失败——保留
                // partial 译图交付（低质量，后台重译/下次补全），
                // 只有零产出才报 UI 超时。
                val partial = mutableTranslationState.value
                    as? PageTranslationState.Showing
                if (partial != null && partial.progress == null) {
                    // p25：终版译图已上屏（管线成功日志已记），
                    // 超时计时器晚到只记日志，绝不覆盖成功态。
                    logcat(LogPriority.WARN) {
                        "Manga page translation UI timeout after success, ignored"
                    }
                } else if (partial != null) {
                    mutableTranslationState.value = partial.copy(
                        diagnostics = "部分交付（UI超时保留已译气泡）",
                        engineLabel = "Sakura 翻译(部分)",
                        progress = null,
                    )
                    backgroundRetranslateLowQuality(page, cacheKey)
                } else {
                    mutableTranslationState.value = PageTranslationState.Error(
                        TranslationError.Failed,
                        "段:${lastTranslationProgressLabel.ifEmpty { "未知" }}\n" +
                            "UI超时:45s 引擎:${mangaPageTranslator.engineChoice()}",
                    )
                }
            } else {
                if (outcome is PageTranslationState.Showing) {
                    // p27：先记成功代次再切 Showing，进度状态
                    // 随 outcome 一并清掉（终版 progress=null），
                    // 覆盖层立即切译图不停在去字修复中。
                    lastShowingGeneration = generation
                }
                mutableTranslationState.value = outcome
                if (outcome is PageTranslationState.Showing) {
                    prefetchNextPageTranslation(page)
                }
            }
        }
    }


    // p28 渲染分离等待真分离：p27 用 coroutineScope{ async(Default) }
    // + withTimeoutOrNull(4s)，结构化并发下 coroutineScope 必须等
    // 子 async 真结束才返回，withTimeout 取消的只是 await 挂起，
    // 渲染阻塞不响应取消，看门狗形同虚设（真机渲染开始后
    // 22s 无完成日志、UI 超时）。改独立 scope + 缓存线程池：
    // 每渲染一线程，超时放弃等待改白框（新线程），被放弃线程
    // 后台自生自灭结果丢弃；Default 池被僵尸占满也不排队。
    private val renderScope = CoroutineScope(
        kotlinx.coroutines.SupervisorJob() +
            Executors.newCachedThreadPool { r ->
                Thread(r, "romi-render").apply { isDaemon = true }
            }.asCoroutineDispatcher(),
    )

    private suspend fun renderBounded(
        bitmap: Bitmap,
        blocks: List<eu.kanade.tachiyomi.ui.reader.translate.TranslatedBlock>,
        style: BubbleRenderStyle,
        timeoutMs: Long,
        generation: Long,
    ): Pair<Bitmap, TranslatedPageRenderer.RenderStats>? {
        val queuedMs = System.currentTimeMillis()
        val work = renderScope.async {
            mangaPageTranslator.logOperation(
                "渲染线程开始",
                "样式=$style 线程=${Thread.currentThread().name} " +
                    "排队=${System.currentTimeMillis() - queuedMs}ms 代次=$generation",
            )
            TranslatedPageRenderer.renderWithStats(
                bitmap,
                blocks,
                style,
                // p45 神经修复就绪时截止放宽到 10s（单框推理
                // 数百 ms~1s+，每页配额 4 框）；没下模型保持
                // 原 2.5s 快路径界，不拖慢现有体验。
                inpaintDeadlineMs = System.currentTimeMillis() +
                    if (style == BubbleRenderStyle.Inpaint &&
                        mangaPageTranslator.neuralInpaintReady()
                    ) {
                        10_000L
                    } else {
                        2_500L
                    },
                neuralInpainter = mangaPageTranslator.neuralInpainter,
                // p29 渲染分段心跳入日志：卡死看最后一段定案。
                onStage = { stage ->
                    mangaPageTranslator.logOperation(
                        "渲染心跳",
                        "$stage 样式=$style 代次=$generation",
                    )
                },
            )
        }
        return withTimeoutOrNull(timeoutMs) { work.await() }
    }

    /**
     * p27 prepareToDraw 异步预上传：同步调用无界等 GPU，
     * 曾卡管线至 UI 超时且段文案定格。异步执行+耗时入日志，
     * 慢也只慢预上传，不挡切 Showing。
     */
    private fun prepareToDrawAsync(bitmap: Bitmap, where: String, generation: Long) {
        appScope.launch(Dispatchers.Default) {
            val startMs = System.currentTimeMillis()
            try {
                bitmap.prepareToDraw()
            } catch (e: Throwable) {
                logcat(LogPriority.WARN, e) { "prepareToDraw failed" }
            }
            val elapsedMs = System.currentTimeMillis() - startMs
            if (elapsedMs > 300L) {
                mangaPageTranslator.logOperation(
                    "prepareToDraw",
                    "位置=$where 耗时=${elapsedMs}ms 代次=$generation",
                )
            }
        }
    }

    /** 翻译管线本体（IO 线程）：只返回要显示的状态，不直接碰 UI 状态。 */
    private suspend fun runTranslationPipeline(
        page: ReaderPage,
        cacheKey: String,
        generation: Long,
        forceRetranslateLowQuality: Boolean = false,
    ): PageTranslationState {
        // 翻译的任何失败（包括 ORT/ML Kit 抛的 Error，如
        // UnsatisfiedLinkError、NoClassDefFoundError）都只能变成错误提示，
        // 绝不能带崩阅读器。native 层 SIGABRT 抓不住，靠 proguard keep 规则防。
        // p26 阶段进度：查缓存/解码/渲染各阶段都报进度，
        // 任一阶段慢都不再是无文案黑屏转圈；代次守卫同 p25。
        fun emitStage(stage: String) {
            if (translatedPageKey == pageKey(page) &&
                translationGeneration == generation &&
                mutableTranslationState.value !is PageTranslationState.Showing
            ) {
                lastTranslationProgressLabel = stage
                lastStageStartedMs = System.currentTimeMillis()
                // p27 全阶段入日志：超时看最后阶段+段耗时定案，
                // 不再靠界面文案猜卡在渲染还是渲染外。
                mangaPageTranslator.logOperation(
                    "阶段",
                    "$stage 代次=$generation",
                )
                mutableTranslationState.value = PageTranslationState.Translating(
                    TranslationProgress(stage),
                )
            }
        }
        return try {
            emitStage("查缓存中")
            // 持久缓存优先：下次再看同一本直接秒出译图，
            // 不跑 OCR/Sakura；原图还没加载好也能出缓存。
            val cacheStartMs = System.currentTimeMillis()
            val cachedPage = mangaPageTranslator.cachedTranslatedPageWithQuality(cacheKey)
            mangaPageTranslator.logOperation(
                "查缓存",
                "命中=${cachedPage != null} " +
                    "耗时=${System.currentTimeMillis() - cacheStartMs}ms 代次=$generation",
            )
            // p44：点重试+低质量缓存+图就绪=绕过缓存强制重译；
            // 图未就绪不绕（仍秒出低质量+后台重译，不变报错）。
            val forceBypassLowQuality = cachedPage?.lowQuality == true &&
                forceRetranslateLowQuality &&
                page.status == Page.State.Ready && page.stream != null
            if (forceBypassLowQuality) {
                mangaPageTranslator.logOperation(
                    "强制重译",
                    "原因=点重试命中低质量缓存 页=${page.index + 1} 代次=$generation",
                )
            }
            if (cachedPage != null && !forceBypassLowQuality) {
                // p27：prepareToDraw 同步 GPU 上传无界，可能
                // 卡住管线至 UI 超时（段文案定格上一阶段）。
                // 改异步预上传，不阻塞切 Showing；绘制时
                // 系统照常上传，prepare 只是提示。
                prepareToDrawAsync(cachedPage.bitmap, "缓存", generation)
                mangaPageTranslator.logOperation(
                    "缓存命中",
                    "低质量=${cachedPage.lowQuality}",
                )
                if (cachedPage.lowQuality) {
                    // p12：低质量缓存先秒出，后台重译覆盖，
                    // 下次打开是高质量（不永久钉死生硬译文）。
                    backgroundRetranslateLowQuality(page, cacheKey)
                    return PageTranslationState.Showing(
                        cachedPage.bitmap,
                        "缓存命中(低质量,后台重译中) · 秒出 · 译:缓存",
                        engineLabel = "缓存译文（低质量，后台重译中）",
                    )
                }
                return PageTranslationState.Showing(
                    cachedPage.bitmap,
                    "缓存命中 · 秒出 · 译:缓存",
                    engineLabel = "缓存译文",
                )
            }
            if (mangaPageTranslator.isNoTextCached(cacheKey)) {
                return PageTranslationState.Error(TranslationError.NoTextFound)
            }
            // p6 防抖：连翻多页时只翻停下的那页，避免每页
            // 都启动 OCR/推理抢 CPU（取消不掉 native 部分）。
            delay(250)
            if (page.status != Page.State.Ready || page.stream == null) {
                return PageTranslationState.Error(TranslationError.PageNotReady)
            }
            emitStage("解码中")
            val decodeStartMs = System.currentTimeMillis()
            val bitmap = decodePageBitmap(page)
                ?: return PageTranslationState.Error(
                    TranslationError.Failed,
                    "解码:BitmapNull",
                )
            mangaPageTranslator.logOperation(
                "解码",
                "尺寸=${bitmap.width}x${bitmap.height} " +
                    "耗时=${System.currentTimeMillis() - decodeStartMs}ms 代次=$generation",
            )
            // p9 流式逐气泡上屏：Sakura 译出一个气泡先贴一个，
            // 不整页等完。p13：中间图绝不 recycle（曾延迟 3s 批量
            // 回收，最后一张 partial 可能仍在显示/绘制中即被回收，
            // 真机 Canvas recycled bitmap 崩溃），替换时只断引用交 GC。
            // p13 实时进度：管线报阶段/气泡计数，翻页后旧页回调
            // 靠 pageKey 守卫丢弃；partial 上屏带同一计数。
            var lastProgress = TranslationProgress("识别中")
            val result = mangaPageTranslator.translatePage(
                bitmap,
                mangaId = mangaId,
                onProgress = { progress ->
                    if (translatedPageKey == pageKey(page) &&
                        translationGeneration == generation
                    ) {
                        lastProgress = progress
                        lastTranslationProgressLabel = progress.label
                        // partial 译图已上屏时不退回纯转圈状态，
                        // 进度由随后的 partial Showing 带出。
                        if (mutableTranslationState.value !is PageTranslationState.Showing) {
                            mutableTranslationState.value =
                                PageTranslationState.Translating(progress)
                        }
                    }
                },
            ) { blocks ->
                if (translatedPageKey == pageKey(page) &&
                    translationGeneration == generation &&
                    !bitmap.isRecycled
                ) {
                    // p26 流式 partial 强制白框：回调在 Sakura
                    // 生成线程上下文同步执行，去字修复逐像素
                    // 循环会卡生成/看门狗误判停滞；终版才去字。
                    val partial = TranslatedPageRenderer.render(
                        bitmap,
                        blocks,
                        BubbleRenderStyle.WhiteBox,
                    )
                    prepareToDrawAsync(partial, "partial", generation)
                    mutableTranslationState.value = PageTranslationState.Showing(
                        partial,
                        "翻译中…已译${blocks.size}气泡",
                        // 流式 partial 只来自 Sakura 逐气泡生成。
                        engineLabel = "Sakura 翻译中",
                        progress = lastProgress,
                    )
                }
            }
            // p12 bitmap 所有权定案：源图绝不 recycle，交 GC。
            // p11 延迟 20s 回收仍与超时放弃的后台 OCR 竞态
            // （native 跑超 20s 或等锁后才读图，真机 recycled
            // 实锤）；OCR 引擎已各自防御副本，源图只供渲染，
            // 渲染完无引用即被 GC，native 内存由系统回收。
            when (result) {
                is PageTranslationResult.Success -> {
                    // p26 渲染阶段进度+硬界：去字修复截止2.5s，
                    // 超限/超时退白框（渲染器配额），统计入日志
                    // 定案；旧逻辑渲染无界无进度，联网心跳停在
                    // 4s/8s 后黑屏转圈至 UI 超时30s。
                    val renderStyle = mangaPageTranslator.bubbleRenderStyle()
                    emitStage(
                        if (renderStyle == BubbleRenderStyle.Inpaint) {
                            "去字修复中"
                        } else {
                            "绘制译文中"
                        },
                    )
                    // p27 渲染看门狗：p26 的 2.5s 截止只罩逐像素
                    // 循环，排版/copy/getPixels/setPixels/prepare
                    // 都在界外，真机翻译成功后停在去字修复中
                    // 24s 至 UI 超时。现整段渲染分离等待封顶 4s，
                    // 超时放弃该线程结果改白框渲染（再封顶 2s），
                    // 成功后必切 Showing，绝不停在修复中。
                    mangaPageTranslator.logOperation(
                        "渲染开始",
                        "样式=$renderStyle 气泡=${result.blocks.size} " +
                            "尺寸=${bitmap.width}x${bitmap.height} 代次=$generation",
                    )
                    val renderOutcome = renderBounded(
                        bitmap, result.blocks, renderStyle,
                        // p45 神经修复整段渲染封顶 12s（截止 10s
                        // +排版/拷贝余量），超时仍退白框 2s；
                        // 未下模型保持原 4s。
                        if (renderStyle == BubbleRenderStyle.Inpaint &&
                            mangaPageTranslator.neuralInpaintReady()
                        ) {
                            12_000L
                        } else {
                            4_000L
                        },
                        generation,
                    )
                    val (translated, renderStats) = renderOutcome ?: run {
                        mangaPageTranslator.logOperation(
                            "渲染超时退白框",
                            "样式=$renderStyle 代次=$generation",
                        )
                        renderBounded(
                            bitmap,
                            result.blocks,
                            BubbleRenderStyle.WhiteBox,
                            2_000L,
                            generation,
                        ) ?: return PageTranslationState.Error(
                            TranslationError.Failed,
                            "段:渲染\n渲染超时(去字4s+白框2s)",
                        )
                    }
                    mangaPageTranslator.logOperation(
                        "渲染",
                        "样式=$renderStyle 耗时=${renderStats.elapsedMs}ms " +
                            "排版=${renderStats.layoutMs}ms " +
                            "拷贝=${renderStats.copyMs}ms " +
                            "修复=${renderStats.inpainted} " +
                            "退白框=${renderStats.whiteBoxFallback} " +
                            "原因=${renderStats.fallbackReason} " +
                            "神经修复=${renderStats.neuralInpainted} " +
                            "神经耗时=${renderStats.neuralMs}ms " +
                            "神经说明=${renderStats.neuralNote} " +
                            "像素=${renderStats.inpaintPixels} " +
                            "碰撞避让=${renderStats.overlapAdjusted} " +
                            "贴边钳制=${renderStats.edgeClamped} " +
                            "擦除=[${renderStats.eraseDetail}] 代次=$generation",
                    )
                    prepareToDrawAsync(translated, "终版", generation)
                    // 后台写缓存不阻塞阅读，appScope 保证退出
                    // 阅读器也写完。p26 去冗余整图 copy：译图
                    // 渲染后不可变、显示层绝不 recycle（p13），
                    // compress 只读同一 bitmap 安全，省16MB级拷贝。
                    appScope.launch(Dispatchers.IO) {
                        val cacheWriteStartMs = System.currentTimeMillis()
                        mangaPageTranslator.cacheTranslatedPage(
                            cacheKey,
                            translated,
                            result.lowQuality,
                        )
                        mangaPageTranslator.logOperation(
                            "写缓存",
                            "耗时=${System.currentTimeMillis() - cacheWriteStartMs}ms " +
                                "代次=$generation",
                        )
                    }
                    // p42 详情说明渲染样式：去字修复成功/退
                    // 白框数与原因，白框模式明说白框盖字。
                    val styleNote = if (renderStyle ==
                        BubbleRenderStyle.Inpaint) {
                        "去字修复：成功${renderStats.inpainted}框" +
                            (if (renderStats.neuralInpainted > 0) {
                                "（神经修复${renderStats.neuralInpainted}框）"
                            } else {
                                ""
                            }) +
                            if (renderStats.whiteBoxFallback > 0) {
                                "，退白框${renderStats.whiteBoxFallback}框" +
                                    "（${renderStats.fallbackReason}）"
                            } else {
                                "，无退白框"
                            }
                    } else {
                        "白框盖字"
                    }
                    PageTranslationState.Showing(
                        translated,
                        result.diagnostics.format() + "\n" + styleNote,
                        engineLabel = result.diagnostics.engineLabel
                            .ifEmpty { null },
                    )
                }
                PageTranslationResult.ModelNotReady ->
                    PageTranslationState.Error(TranslationError.ModelNotReady)
                PageTranslationResult.NoTextFound -> {
                    appScope.launch(Dispatchers.IO) {
                        mangaPageTranslator.cacheNoText(cacheKey)
                    }
                    PageTranslationState.Error(TranslationError.NoTextFound)
                }
                is PageTranslationResult.Failed ->
                    PageTranslationState.Error(TranslationError.Failed, result.detail)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logcat(LogPriority.ERROR, e) { "Manga page translation crashed" }
            PageTranslationState.Error(
                TranslationError.Failed,
                "段:管线\n${e.javaClass.name}" +
                    (e.message?.let { ": $it" } ?: ""),
            )
        }
    }

    /**
     * p12 低质量缓存后台重译：命中先秒出，本函数空闲时重跑
     * 管线覆盖缓存（高质量才覆盖，仍低质量不反复刷）。
     * 管线忙跳过；失败静默，下次命中再试。
     */
    private fun backgroundRetranslateLowQuality(page: ReaderPage, cacheKey: String) {
        // p50 原图模式不启动后台重译。
        if (originalModePaused) return
        if (page.status != Page.State.Ready || page.stream == null) return
        // p15：只保留一个后台重译，旧的先取消防排队堆积；
        // 本页开始翻/关翻译时一并取消（见 start/dismiss）。
        backgroundRetranslateJob?.cancel()
        backgroundRetranslateJob = appScope.launch(Dispatchers.IO) {
            delay(1_000)
            // p44：让路/管线忙改重排队（上限10次、间隔2s），
            // 稍后用原引擎重试；不再一次让路就放弃、更不
            // ML Kit 凑数。真失败（超时/限流等）仍低质量收尾。
            var attempts = 0
            while (true) {
                attempts++
                if (mangaPageTranslator.isPipelineBusy()) {
                    if (attempts >= 10) return@launch
                    delay(2_000)
                    continue
                }
                val bitmap = decodePageBitmap(page) ?: return@launch
                try {
                    val result = mangaPageTranslator.translatePage(
                        bitmap,
                        priority = TranslationPriority.Background,
                        mangaId = mangaId,
                    )
                    if (result is PageTranslationResult.Failed &&
                        result.cause.message?.contains("让路") == true &&
                        attempts < 10
                    ) {
                        mangaPageTranslator.logOperation(
                            "后台重译重排队",
                            "页=${page.index + 1} 第${attempts}次让路",
                        )
                        delay(2_000)
                        continue
                    }
                    if (result is PageTranslationResult.Success && !result.lowQuality) {
                        val translated = TranslatedPageRenderer.render(
                            bitmap,
                            result.blocks,
                            mangaPageTranslator.bubbleRenderStyle(),
                            // p26 后台渲染同样有界，不抢本页 CPU 无界跑。
                            inpaintDeadlineMs =
                                System.currentTimeMillis() + 2_500L,
                        )
                        mangaPageTranslator.cacheTranslatedPage(cacheKey, translated, false)
                        // p13：译图只断引用交 GC，绝不 recycle。
                        logcat(LogPriority.INFO) { "Low-quality cache retranslated: $cacheKey" }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    logcat(LogPriority.WARN, e) { "Background retranslate failed" }
                }
                break
            }
            // 源图不 recycle，交 GC（p12 所有权定案）。
        }
    }

    /**
     * p9 预翻译下一页：当前页译图显示后，空闲时后台把下一页
     * 翻好写缓存，翻过去秒出。只在译图模式、下一页已就绪且
     * 无缓存时跑；翻页/退出译图立即取消（native 残余靠引擎
     * 锁与预算兜底）。失败静默，翻到时正常实时翻。
     */
    private fun prefetchNextPageTranslation(page: ReaderPage) {
        if (!translationModeActive || originalModePaused) return
        // p43 整章预译在跑时不再叠加预翻下一页，免重复抢锁。
        if (chapterPretranslateJob?.isActive == true) return
        prefetchTranslationJob?.cancel()
        // p14优化：预翻译覆盖下两页（顺序跑，翻页/关翻译取消）。
        // Boss 连翻时只备一页常追不上；两页后停，不无限预取
        // 烧电发热。查缓存用 has 不解码（旧 get 全解码判空）。
        prefetchTranslationJob = viewModelScope.launch(Dispatchers.IO) {
            delay(800)
            // p22 联网模式预翻译只备下1页：下两页+本页三路
            // 打免费接口，连翻3页约9请求触发限流转圈；
            // 本地 Sakura 仍备两页。
            val prefetchPages = if (
                mangaPageTranslator.engineChoice() ==
                    CompositeTranslationEngine.EngineChoice.IndexTranslate ||
                mangaPageTranslator.engineChoice() ==
                    CompositeTranslationEngine.EngineChoice.CustomOnline
            ) {
                1
            } else {
                2
            }
            for (offset in 1..prefetchPages) {
                if (!translationModeActive || originalModePaused) return@launch
                if (translatedPageKey != pageKey(page)) return@launch
                val next = page.chapter.pages?.getOrNull(page.index + offset)
                    ?: return@launch
                if (next.status != Page.State.Ready || next.stream == null) continue
                val cacheKey = translationCacheKey(next)
                // p12：高质量缓存跳过；低质量缓存允许重译覆盖。
                if (mangaPageTranslator.hasCachedTranslatedPage(cacheKey) &&
                    !mangaPageTranslator.isCachedLowQuality(cacheKey)
                ) {
                    continue
                }
                if (mangaPageTranslator.isNoTextCached(cacheKey)) continue
                // p44：预翻让路改重排队（上限10次、间隔1.5s）
                // 用原引擎重试，不 ML Kit 凑数入低质量缓存；
                // 翻页/关译模式靠外层守卫与 job 取消退出。
                var prefetchAttempts = 0
                while (true) {
                    prefetchAttempts++
                    if (!translationModeActive) return@launch
                    if (translatedPageKey != pageKey(page)) return@launch
                    // p44：管线忙（本页在翻）不放弃，等待重排队。
                    if (mangaPageTranslator.isPipelineBusy()) {
                        if (prefetchAttempts >= 10) break
                        delay(1_500)
                        continue
                    }
                    val bitmap = decodePageBitmap(next) ?: break
                    try {
                        val result = mangaPageTranslator.translatePage(
                            bitmap,
                            priority = TranslationPriority.Background,
                            mangaId = mangaId,
                        )
                        if (result is PageTranslationResult.Failed &&
                            result.cause.message?.contains("让路") == true &&
                            prefetchAttempts < 10
                        ) {
                            mangaPageTranslator.logOperation(
                                "预翻重排队",
                                "页=${next.index + 1} 第${prefetchAttempts}次让路",
                            )
                            delay(1_500)
                            continue
                        }
                        when (result) {
                        is PageTranslationResult.Success -> {
                            val translated = TranslatedPageRenderer.render(
                                bitmap,
                                result.blocks,
                                mangaPageTranslator.bubbleRenderStyle(),
                                inpaintDeadlineMs =
                                    System.currentTimeMillis() + 2_500L,
                            )
                            mangaPageTranslator.cacheTranslatedPage(
                                cacheKey,
                                translated,
                                result.lowQuality,
                            )
                            // p13：译图只断引用交 GC，绝不 recycle。
                        }
                            // p10：预翻译失败/无字不写缓存，防一次忙碌
                            // 把该页永久钉成无字；翻到时实时重翻。
                            else -> Unit
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        logcat(LogPriority.WARN, e) { "Prefetch translation failed" }
                    }
                    break
                }
            }
        }
    }

    /** 译图缓存键：mangaId-chapterId-pageIndex，均为稳定数据库 id。 */
    private fun translationCacheKey(page: ReaderPage): String {
        // p19：缓存键带渲染方式后缀，切样式不拿旧样式译图冒充；
        // 白框保持原键（旧缓存继续命中），去字修复单独一份。
        val styleSuffix = if (
            mangaPageTranslator.bubbleRenderStyle() == BubbleRenderStyle.Inpaint
        ) {
            // p45 神经修复就绪后换后缀：旧去字修复缓存里
            // 退白框的页自动失效重渲染吃到神经修复，不用
            // Boss 手动清缓存；旧文件靠 LRU 上限回收。
            // 4.7.62–4.7.68 期间去字修复退化为整块填白，恢复
            // 真修复后加 2 代后缀，避免继续命中那批白块译图。
            if (mangaPageTranslator.neuralInpaintReady()) {
                "-inpaint2-n"
            } else {
                "-inpaint2"
            }
        } else {
            ""
        }
        // p46 气泡门控就绪后换后缀：旧缓存里的误翻页（大白框
        // 那类）自动失效重翻吃到门控，不用手动清缓存；两种
        // 样式都受门控影响，都加。旧文件靠 LRU 上限回收。
        // p47 未覆盖加严再换 -g2：-g 缓存里漏拦的巨型框页
        // 自动失效重翻。
        val gateSuffix = if (mangaPageTranslator.bubbleGateReady()) {
            "-g2"
        } else {
            ""
        }
        // p49 术语表版本号进缓存键：增删改术语后旧译图
        // 自动失效重翻，效果立刻可见，不再填了像没填。
        val glossaryVersion = mangaPageTranslator.glossaryVersion(mangaId)
        val glossarySuffix = if (glossaryVersion > 0) {
            "-t$glossaryVersion"
        } else {
            ""
        }
        return "$mangaId-${page.chapter.chapter.id}-${page.index}" +
            "$styleSuffix$gateSuffix$glossarySuffix"
    }

    /** p43 开始整章预译：从当前页往后翻，再补前面页。 */
    fun startChapterPretranslate() {
        if (chapterPretranslateJob?.isActive == true) return
        val chapter = state.value.currentChapter ?: return
        val pages = chapter.pages ?: return
        if (pages.isEmpty()) return
        prefetchTranslationJob?.cancel()
        val startIndex = (state.value.currentPage - 1)
            .coerceIn(0, pages.lastIndex)
        val ordered = pages.drop(startIndex) + pages.take(startIndex)
        val chapterId = chapter.chapter.id
        mutableChapterPretranslate.value = ChapterPretranslateState(
            done = 0,
            total = pages.size,
            running = true,
            chapterId = chapterId,
        )
        mangaPageTranslator.logOperation(
            "整章预译开始",
            "总页=${pages.size} 起始页=${startIndex + 1} " +
                "引擎=${mangaPageTranslator.engineChoice()}",
        )
        chapterPretranslateJob = appScope.launch(Dispatchers.IO) {
            var done = 0
            var failed = 0
            try {
                for (page in ordered) {
                    // p50 原图模式暂停整章预译：当前页翻完
                    // 后等在这里，切回译图自动继续。
                    while (originalModePaused) {
                        delay(1_000L)
                    }
                    var attempts = 0
                    while (true) {
                        attempts++
                        val cacheKey = translationCacheKey(page)
                        val cachedOk =
                            mangaPageTranslator.hasCachedTranslatedPage(cacheKey) &&
                                !mangaPageTranslator.isCachedLowQuality(cacheKey)
                        if (cachedOk ||
                            mangaPageTranslator.isNoTextCached(cacheKey)
                        ) {
                            break
                        }
                        // 等图就绪：触发加载后等状态，超时记失败跳过。
                        if (page.status != Page.State.Ready ||
                            page.stream == null
                        ) {
                            val loader = page.chapter.pageLoader
                            if (loader != null) {
                                appScope.launch {
                                    try {
                                        loader.loadPage(page)
                                    } catch (e: Throwable) {
                                        logcat(LogPriority.WARN, e) {
                                            "Pretranslate loadPage failed"
                                        }
                                    }
                                }
                            }
                            val ready = withTimeoutOrNull(60_000L) {
                                page.statusFlow.first {
                                    it == Page.State.Ready ||
                                        it is Page.State.Error
                                }
                            }
                            if (ready != Page.State.Ready ||
                                page.stream == null
                            ) {
                                failed++
                                mangaPageTranslator.logOperation(
                                    "整章预译失败页",
                                    "页=${page.index + 1} 原因=图片未就绪",
                                )
                                break
                            }
                        }
                        if (mangaPageTranslator.isPipelineBusy()) {
                            delay(1_500L)
                            continue
                        }
                        val bitmap = decodePageBitmap(page)
                        if (bitmap == null) {
                            failed++
                            mangaPageTranslator.logOperation(
                                "整章预译失败页",
                                "页=${page.index + 1} 原因=解码失败",
                            )
                            break
                        }
                        when (
                            val result = mangaPageTranslator.translatePage(
                                bitmap,
                                priority = TranslationPriority.Background,
                                mangaId = mangaId,
                            )
                        ) {
                            is PageTranslationResult.Success -> {
                                val translated =
                                    TranslatedPageRenderer.render(
                                        bitmap,
                                        result.blocks,
                                        mangaPageTranslator
                                            .bubbleRenderStyle(),
                                        inpaintDeadlineMs =
                                            System.currentTimeMillis() +
                                                2_500L,
                                    )
                                mangaPageTranslator.cacheTranslatedPage(
                                    cacheKey,
                                    translated,
                                    result.lowQuality,
                                )
                                break
                            }
                            PageTranslationResult.NoTextFound -> {
                                mangaPageTranslator.cacheNoText(cacheKey)
                                break
                            }
                            PageTranslationResult.ModelNotReady -> {
                                failed++
                                mangaPageTranslator.logOperation(
                                    "整章预译中止",
                                    "模型未就绪 已完成=$done/${pages.size}",
                                )
                                mutableChapterPretranslate.value =
                                    ChapterPretranslateState(
                                        done = done,
                                        total = pages.size,
                                        failed = failed,
                                        running = false,
                                        chapterId = chapterId,
                                    )
                                return@launch
                            }
                            is PageTranslationResult.Failed -> {
                                // 让路本页不是失败：等本页翻完重试
                                // 同一页（本页翻的正是这页时缓存
                                // 已写入，循环头直接跳过）。
                                if (result.cause.message
                                        ?.contains("让路") == true &&
                                    attempts < 40
                                ) {
                                    delay(1_500L)
                                    continue
                                }
                                failed++
                                mangaPageTranslator.logOperation(
                                    "整章预译失败页",
                                    "页=${page.index + 1} " +
                                        "段=${result.stage} " +
                                        "原因=${result.cause.message}",
                                )
                                break
                            }
                        }
                    }
                    done++
                    mutableChapterPretranslate.value =
                        ChapterPretranslateState(
                            done = done,
                            total = pages.size,
                            failed = failed,
                            running = true,
                            chapterId = chapterId,
                        )
                    if (done % 10 == 0 || done == pages.size) {
                        mangaPageTranslator.logOperation(
                            "整章预译进度",
                            "$done/${pages.size} 失败=$failed",
                        )
                    }
                }
                mutableChapterPretranslate.value =
                    ChapterPretranslateState(
                        done = done,
                        total = pages.size,
                        failed = failed,
                        running = false,
                        chapterId = chapterId,
                    )
                mangaPageTranslator.logOperation(
                    "整章预译完成",
                    "$done/${pages.size} 失败=$failed",
                )
            } catch (e: CancellationException) {
                mutableChapterPretranslate.value =
                    ChapterPretranslateState(
                        done = done,
                        total = pages.size,
                        failed = failed,
                        running = false,
                        chapterId = chapterId,
                    )
                throw e
            }
        }
    }

    fun cancelChapterPretranslate() {
        if (chapterPretranslateJob?.isActive != true) return
        mangaPageTranslator.logOperation(
            "整章预译取消",
            mutableChapterPretranslate.value?.label.orEmpty(),
        )
        chapterPretranslateJob?.cancel()
        mutableChapterPretranslate.value =
            mutableChapterPretranslate.value?.copy(running = false)
    }

    fun dismissTranslation() {
        // p32 精准定位：记点击到达时的状态/后台 job 与切换
        // 耗时。Boss 点几次才切换——若日志只有一行且耗时小，
        // 说明点击在到达 onClick 前被手势层吞/主线程堵；
        // 若多行，说明状态被后台结果反复覆盖。
        val startMs = System.currentTimeMillis()
        val stateBefore = mutableTranslationState.value.javaClass.simpleName
        val jobsBefore = "翻译=${translationJob?.isActive == true} " +
            "预翻=${prefetchTranslationJob?.isActive == true} " +
            "重译=${backgroundRetranslateJob?.isActive == true}"
        // p23 看原图卡顿：先切 UI 状态让覆盖层立即退场露出
        // 原图，再取消后台 job；旧顺序先 cancel 三个 job
        // （取消回调/锁释放排队）才切状态，点看原图要等一拍。
        // p32：日志改异步且移到切换后，主线程零文件 IO。
        translationModeActive = false
        originalModePaused = false
        translatedPageKey = null
        translationGeneration++
        mutableTranslationState.value = PageTranslationState.Idle
        prefetchTranslationJob?.cancel()
        backgroundRetranslateJob?.cancel()
        translationJob?.cancel()
        translationJob = null
        mangaPageTranslator.logOperation(
            "看原图",
            "状态=$stateBefore $jobsBefore " +
                "切换耗时=${System.currentTimeMillis() - startMs}ms",
        )
        // p13：关翻译只断引用，旧译图绝不 recycle 交 GC
        // （延迟回收与 Compose 绘制竞态，真机崩溃实锤）。
    }

    /** p36 原图/译图切换与长按预览入操作日志（不退出翻译模式）。 */
    /** p38 阅读器 UI 事件入操作日志（菜单切换/点按穿透抑制）。 */
    fun logReaderUi(event: String, detail: String) {
        mangaPageTranslator.logOperation(event, detail)
    }

    fun logOriginalToggle(original: Boolean, peek: Boolean) {
        mangaPageTranslator.logOperation(
            if (peek) "长按预览" else "原图译图切换",
            "切到=${if (original) "原图" else "译图"}" +
                if (!peek && original) " 后台预翻暂停" else "",
        )
        if (peek || !translationModeActive) return
        if (original) {
            // p50 暂停后台：预翻/后台重译停，当前页
            // translationJob 不动，翻完存缓存；整章预译
            // 在循环头等待。
            originalModePaused = true
            prefetchTranslationJob?.cancel()
            backgroundRetranslateJob?.cancel()
        } else if (originalModePaused) {
            // 切回译图：从当前页恢复翻译。
            originalModePaused = false
            val chapter = state.value.currentChapter ?: return
            val page = chapter.pages
                ?.getOrNull(state.value.currentPage - 1) ?: return
            startTranslation(page)
        }
    }

    private var lastStallLogMs = 0L

    /** p32 主线程阻塞入日志（覆盖层漂移监测回调，5s 节流）。 */
    fun logMainThreadStall(driftMs: Long) {
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastStallLogMs < 5_000L) return
        lastStallLogMs = nowMs
        mangaPageTranslator.logOperation(
            "主线程卡顿",
            "漂移=${driftMs}ms 状态=" +
                mutableTranslationState.value.javaClass.simpleName +
                " 翻译=${translationJob?.isActive == true}" +
                " 预翻=${prefetchTranslationJob?.isActive == true}" +
                " 重译=${backgroundRetranslateJob?.isActive == true}",
        )
    }

    /** UI 提示完错误后清掉，避免重组时重复弹。 */
    fun consumeTranslationError() {
        if (mutableTranslationState.value is PageTranslationState.Error) {
            mutableTranslationState.value = PageTranslationState.Idle
        }
    }

    private fun pageKey(page: ReaderPage): String =
        "${page.chapter.chapter.id}-${page.index}"

    /**
     * p37 智能背景采样：小图（最长边约 128px）边缘像素
     * 各通道中位数定底色——中位数抗气泡/文字贴边干扰。
     * 近白吸附纯白、近黑吸附纯黑（与纸面/黑页严丝合缝），
     * 中间色用采样色本身。结果按页缓存，翻回不重解；
     * 快速翻页只留最后一页的采样（取消上一 job）。
     */
    private fun sampleSmartBackground(page: ReaderPage) {
        val key = pageKey(page)
        smartBackgroundCache[key]?.let {
            mutableSmartBackground.value = it
            return
        }
        smartBackgroundJob?.cancel()
        smartBackgroundJob = viewModelScope.launch(Dispatchers.IO) {
            val bitmap = decodePageBitmapSmall(page) ?: return@launch
            // 小图不 recycle（p13 显示层零 recycle 不变量，
            // 128px 图交给 GC 即可，不冒回收竞态）。
            val color = smartBackgroundColorOf(bitmap)
            if (color != null) {
                smartBackgroundCache[key] = color
                // 采样期间已翻走就不上屏，避免底色串页。
                if (lastSelectedPage?.let { pageKey(it) } == key) {
                    mutableSmartBackground.value = color
                }
            }
        }
    }

    private fun decodePageBitmapSmall(page: ReaderPage): Bitmap? {
        val streamProvider = page.stream ?: return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            streamProvider().use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 128) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            streamProvider().use { BitmapFactory.decodeStream(it, null, options) }
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Decode page bitmap for smart background failed" }
            null
        }
    }

    private fun decodePageBitmap(page: ReaderPage): Bitmap? {
        val streamProvider = page.stream ?: return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            streamProvider().use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_TRANSLATE_DIMENSION) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            streamProvider().use { BitmapFactory.decodeStream(it, null, options) }
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Decode page bitmap for translation failed" }
            null
        }
    }

    fun openPageDialog(page: ReaderPage) {
        mutableState.update { it.copy(dialog = Dialog.PageActions(page)) }
    }

    fun openSettingsDialog() {
        mutableState.update { it.copy(dialog = Dialog.Settings) }
    }

    fun closeDialog() {
        mutableState.update { it.copy(dialog = null) }
    }

    /**
     * Saves the image of the selected page on the pictures directory and notifies the UI of the result.
     * There's also a notification to allow sharing the image somewhere else or deleting it.
     */
    fun saveImage() {
        val page = (state.value.dialog as? Dialog.PageActions)?.page
        if (page?.status != Page.State.Ready) return
        val manga = manga ?: return

        val notifier = SaveImageNotifier(context)
        notifier.onClear()

        val filename = generateFilename(manga, page)

        // Pictures directory.
        val relativePath = if (readerPreferences.folderPerManga.get()) {
            DiskUtil.buildValidFilename(
                manga.title,
            )
        } else {
            ""
        }

        // The save and its notification outlive the reader, the result event doesn't
        viewModelScope.launch {
            val result = appScope.async {
                try {
                    val uri = imageSaver.save(
                        image = Image.Page(
                            inputStream = page.stream!!,
                            name = filename,
                            location = Location.Pictures.create(relativePath),
                        ),
                    )
                    withContext(Dispatchers.Main) { notifier.onComplete(uri) }
                    SaveImageResult.Success(uri)
                } catch (e: Throwable) {
                    notifier.onError(e.message)
                    SaveImageResult.Error(e)
                }
            }.await()
            eventChannel.send(Event.SavedImage(result))
        }
    }

    /**
     * Shares the image of the selected page and notifies the UI with the path of the file to share.
     * The image must be first copied to the internal partition because there are many possible
     * formats it can come from, like a zipped chapter, in which case it's not possible to directly
     * get a path to the file and it has to be decompressed somewhere first. Only the last shared
     * image will be kept so it won't be taking lots of internal disk space.
     */
    fun shareImage(copyToClipboard: Boolean) {
        val page = (state.value.dialog as? Dialog.PageActions)?.page
        if (page?.status != Page.State.Ready) return
        val manga = manga ?: return

        val destDir = context.cacheImageDir

        val filename = generateFilename(manga, page)

        viewModelScope.launch(Dispatchers.IO) {
            try {
                destDir.deleteRecursively()
                val uri = imageSaver.save(
                    image = Image.Page(
                        inputStream = page.stream!!,
                        name = filename,
                        location = Location.Cache,
                    ),
                )
                eventChannel.send(if (copyToClipboard) Event.CopyImage(uri) else Event.ShareImage(uri, page))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                logcat(LogPriority.ERROR, e)
            }
        }
    }

    /**
     * Sets the image of the selected page as cover and notifies the UI of the result.
     */
    fun setAsCover() {
        val page = (state.value.dialog as? Dialog.PageActions)?.page
        if (page?.status != Page.State.Ready) return
        val manga = manga ?: return
        val stream = page.stream ?: return

        viewModelScope.launch {
            val result = appScope.async {
                try {
                    manga.editCover(coverManager, stream(), updateManga, coverCache)
                    if (manga.isLocal() || manga.favorite) {
                        SetAsCoverResult.Success
                    } else {
                        SetAsCoverResult.AddToLibraryFirst
                    }
                } catch (e: Exception) {
                    SetAsCoverResult.Error
                }
            }.await()
            eventChannel.send(Event.SetCoverResult(result))
        }
    }

    sealed interface PageTranslationState {
        data object Idle : PageTranslationState

        /** p13：翻译中带实时进度（阶段+气泡计数），不再只有一个转圈。 */
        data class Translating(
            val progress: TranslationProgress = TranslationProgress("准备中"),
        ) : PageTranslationState

        data class Showing(
            val bitmap: Bitmap,
            val diagnostics: String? = null,
            /** p13 常驻引擎徽标：Sakura 翻译/ML Kit 翻译（回退：…）/缓存译文。 */
            val engineLabel: String? = null,
            /** p13 流式上屏中的实时进度；终版为 null。 */
            val progress: TranslationProgress? = null,
        ) : PageTranslationState
        data class Error(
            val kind: TranslationError,
            /** 失败段+异常类名，上屏诊断（p10），截图定位。 */
            val detail: String? = null,
        ) : PageTranslationState
    }

    enum class TranslationError {
        ModelNotReady,
        NoTextFound,
        PageNotReady,
        Failed,
    }

    enum class SetAsCoverResult {
        Success,
        AddToLibraryFirst,
        Error,
    }

    sealed interface SaveImageResult {
        class Success(val uri: Uri) : SaveImageResult
        class Error(val error: Throwable) : SaveImageResult
    }

    /**
     * Starts the service that updates the last chapter read in sync services. This operation
     * will run in a background thread and errors are ignored.
     */
    private fun updateTrackChapterRead(readerChapter: ReaderChapter) {
        if (incognitoMode) return
        if (!trackPreferences.autoUpdateTrack.get()) return

        val manga = manga ?: return

        // Reading the last page and leaving right away is common, so it outlives the reader
        appScope.launch {
            trackChapter.await(context, manga.id, readerChapter.chapter.chapterNumber)
        }
    }

    /**
     * Enqueues these [chapters] to be deleted when [deletePendingChapters] is called. The download
     * manager handles persisting them across process deaths.
     */
    private suspend fun enqueueDeleteChapters(chapters: List<Chapter>) {
        val manga = manga ?: return
        downloadManager.enqueueChaptersToDelete(chapters, manga)
    }

    /**
     * Deletes all the pending chapters. This operation will run in a background thread and errors
     * are ignored.
     */
    private fun deletePendingChapters() {
        appScope.launch {
            // Progress writes started before leaving may still enqueue the chapter just finished
            progressWrites.withLock {}
            downloadManager.deletePendingChapters()
        }
    }

    @Immutable
    data class State(
        val manga: Manga? = null,
        val source: Source? = null,
        val initError: Throwable? = null,
        val viewerChapters: ViewerChapters? = null,
        val bookmarked: Boolean = false,
        val isLoadingAdjacentChapter: Boolean = false,
        val currentPage: Int = -1,
        val dialog: Dialog? = null,
        val menuVisible: Boolean = false,
    ) {
        val currentChapter: ReaderChapter?
            get() = viewerChapters?.currChapter

        val totalPages: Int
            get() = currentChapter?.pages?.size ?: -1
    }

    sealed interface Dialog {
        data object Settings : Dialog
        data object ReadingModeSelect : Dialog
        data object OrientationModeSelect : Dialog
        data class PageActions(val page: ReaderPage) : Dialog
    }

    sealed interface Event {
        data object ReloadViewerChapters : Event
        data object PageChanged : Event
        data class SetOrientation(val orientation: Int) : Event
        data class SetCoverResult(val result: SetAsCoverResult) : Event

        data class SavedImage(val result: SaveImageResult) : Event
        data class ShareImage(val uri: Uri, val page: ReaderPage) : Event
        data class CopyImage(val uri: Uri) : Event
    }
}

private val PROGRESS_SAVE_DELAY = 2.seconds

/** 日漫本地翻译取图长边上限（px）：够 OCR 用，又不至于大图吃内存。 */
private const val MAX_TRANSLATE_DIMENSION = 2400

/**
 * V4.4: 高清连续竖屏的滚动位置 - 见 [ReaderViewModel.savedContinuousScroll]。documentY 是
 * 连续阅读器文档空间里的视口顶部（仅当页索引提示解析失败时回退用）；fractionWithinPage 是
 * 视口顶部在 currentPageIndex 那页内的比例；selectedPageIndex 是进度上报的那页。
 */
data class SavedContinuousScroll(
    val documentY: Float,
    val fractionWithinPage: Float,
    val currentPageIndex: Int,
    val selectedPageIndex: Int,
)


/**
 * p37 智能背景定色（纯逻辑，verify 镜像覆盖）：取图四边
 * 像素各通道中位数；亮度 >=0.8 吸附纯白、<=0.2 吸附纯黑，
 * 其余用中位数色。无像素（空图）返回 null。
 */
internal fun smartBackgroundColorOf(bitmap: Bitmap): Int? {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return null
    val reds = ArrayList<Int>()
    val greens = ArrayList<Int>()
    val blues = ArrayList<Int>()
    fun add(pixel: Int) {
        reds.add(android.graphics.Color.red(pixel))
        greens.add(android.graphics.Color.green(pixel))
        blues.add(android.graphics.Color.blue(pixel))
    }
    for (x in 0 until w) {
        add(bitmap.getPixel(x, 0))
        if (h > 1) add(bitmap.getPixel(x, h - 1))
    }
    for (y in 1 until h - 1) {
        add(bitmap.getPixel(0, y))
        if (w > 1) add(bitmap.getPixel(w - 1, y))
    }
    if (reds.isEmpty()) return null
    fun median(values: ArrayList<Int>): Int {
        val sorted = values.sorted()
        return sorted[sorted.size / 2]
    }
    val r = median(reds)
    val g = median(greens)
    val b = median(blues)
    val luminance = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
    return when {
        luminance >= 0.8 -> android.graphics.Color.WHITE
        luminance <= 0.2 -> android.graphics.Color.BLACK
        else -> android.graphics.Color.rgb(r, g, b)
    }
}
