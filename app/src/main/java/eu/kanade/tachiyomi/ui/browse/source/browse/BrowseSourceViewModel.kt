package eu.kanade.tachiyomi.ui.browse.source.browse

import android.content.res.Configuration
import androidx.compose.runtime.Immutable
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.cachedIn
import androidx.paging.filter
import androidx.paging.map
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactoryKey
import eu.kanade.core.preference.asState
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.domain.source.interactor.GetIncognitoState
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.interactor.AddTracks
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.source.Source
import tachiyomi.domain.manga.util.SavedSearchCodec
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.ui.reader.translate.TranslationOperationLog
import eu.kanade.tachiyomi.util.removeCovers
import java.net.URLEncoder
import java.net.URLDecoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mihon.core.metro.AppCoroutineScope
import tachiyomi.core.common.preference.CheckboxState
import tachiyomi.core.common.preference.mapAsCheckboxState
import tachiyomi.core.common.preference.Preference
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.chapter.interactor.SetMangaDefaultChapterFlags
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.interactor.GetDuplicateLibraryManga
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.model.MangaWithChapterCount
import tachiyomi.domain.source.interactor.GetRemoteManga
import tachiyomi.domain.source.service.SourceManager
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import eu.kanade.tachiyomi.source.model.Filter as SourceModelFilter

@AssistedInject
class BrowseSourceViewModel(
    @Assisted private val sourceId: Long,
    @Assisted listingQuery: String?,
    // 枫漫 4.7.13：从书架“返回《xxx》”重建本页时为 true，按点漫画前存的快照还原状态。
    @Assisted private val restoreFromSnapshot: Boolean,
    @AppCoroutineScope private val appScope: CoroutineScope,
    private val sourceManager: SourceManager,
    private val sourcePreferences: SourcePreferences,
    private val libraryPreferences: LibraryPreferences,
    private val coverCache: CoverCache,
    private val getRemoteManga: GetRemoteManga,
    private val getDuplicateLibraryManga: GetDuplicateLibraryManga,
    private val getCategories: GetCategories,
    private val setMangaCategories: SetMangaCategories,
    private val setMangaDefaultChapterFlags: SetMangaDefaultChapterFlags,
    private val getManga: GetManga,
    private val updateManga: UpdateManga,
    private val addTracks: AddTracks,
    getIncognitoState: GetIncognitoState,
    private val operationLog: TranslationOperationLog,
    private val keywordDeepFilter: KeywordDeepFilter,
) : ViewModel() {

    /**
     * 4.7.13：还原模式下取出点漫画前存的图源浏览快照；正常进入图源页则清掉该图源的旧快照，
     * 避免下次从书架返回时还原到过期的浏览位置。属性在构造期（主线程）取值，供 init 协程使用。
     */
    private val restoredSnapshot: BrowseSourceSnapshot? = if (restoreFromSnapshot) {
        BrowseSourceSnapshotStore.get(sourceId)
    } else {
        BrowseSourceSnapshotStore.clear(sourceId)
        null
    }

    val state: StateFlow<BrowseSourceViewModel.State>
        field = MutableStateFlow<BrowseSourceViewModel.State>(
            State(
                listing = restoredSnapshot?.toInitialListing() ?: Listing.valueOf(listingQuery),
                keywordBlock = KeywordBlockState(
                    enabled = sourcePreferences.keywordBlockEnabled.get(),
                    rules = sourcePreferences.keywordBlockRules.get()
                        .mapNotNull { KeywordRule.decode(it) }
                        .sortedBy { it.text.lowercase() },
                    deepEnabled = sourcePreferences.keywordBlockDeepEnabled.get(),
                ),
                toolbarQuery = restoredSnapshot?.toolbarQuery,
                scrollRestore = restoredSnapshot?.let {
                    BrowseScrollRestore(index = it.scrollIndex, offset = it.scrollOffset)
                },
            ),
        )

    @AssistedFactory
    @ManualViewModelAssistedFactoryKey
    @ContributesIntoMap(AppScope::class)
    interface Factory : ManualViewModelAssistedFactory {
        fun create(
            sourceId: Long,
            listingQuery: String?,
            restoreFromSnapshot: Boolean,
        ): BrowseSourceViewModel
    }

    var displayMode by sourcePreferences.sourceDisplayMode.asState(viewModelScope)

    private val source: Source? get() = state.value.source

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val source = sourceManager.getOrStub(sourceId)
            val snapshot = restoredSnapshot

            state.update {
                val freshFilters = source.getFilterList()

                if (snapshot != null) {
                    // 4.7.13：按快照还原页签（热门/最近更新/搜索）、搜索词、筛选状态与输入框文本。
                    val restoredFilters = snapshot.filters
                    val listing = when (snapshot.listingKind) {
                        BrowseSourceSnapshot.ListingKind.POPULAR -> Listing.Popular
                        BrowseSourceSnapshot.ListingKind.LATEST -> Listing.Latest
                        BrowseSourceSnapshot.ListingKind.SEARCH -> Listing.Search(snapshot.query, restoredFilters)
                    }
                    return@update it.copy(
                        source = source,
                        listing = listing,
                        filters = restoredFilters,
                        toolbarQuery = snapshot.toolbarQuery,
                    )
                }

                var query: String? = null
                var listing = it.listing

                if (listing is Listing.Search) {
                    query = listing.query
                    listing = Listing.Search(query, freshFilters)
                }

                // 4.7.13：“返回《xxx》”没有快照（比如漫画是从书架/全局搜索打开的）时，
                // 兜底落到图源默认列表，不再落成 Listing.Search(query = null) 的“筛选”页。
                if (restoreFromSnapshot) {
                    listing = if (source.supportsLatest) Listing.Latest else Listing.Popular
                }

                it.copy(
                    source = source,
                    listing = listing,
                    filters = freshFilters,
                    toolbarQuery = query,
                )
            }

            // 4.7.14：source 就绪；若加载期间有标签搜索请求（来自书架/全局搜索进详情点标签），
            // 在这里补执行一次，不覆盖快照还原（标签搜索晚于还原执行，以用户刚点的意图为准）。
            drainPendingGenreSearch()

            if (!getIncognitoState.await(source.id)) {
                sourcePreferences.lastUsedSource.set(source.id)
            }
        }
    }

    private fun BrowseSourceSnapshot.toInitialListing(): Listing = when (listingKind) {
        BrowseSourceSnapshot.ListingKind.POPULAR -> Listing.Popular
        BrowseSourceSnapshot.ListingKind.LATEST -> Listing.Latest
        BrowseSourceSnapshot.ListingKind.SEARCH -> Listing.Search(query, filters)
    }

    /**
     * 4.7.13：点开漫画前调一次，把当前列表页状态和滚动位置记进内存快照；
     * 书架“返回《xxx》”重建本页时按它还原。
     */
    fun saveBrowseSnapshot(scrollIndex: Int, scrollOffset: Int) {
        val current = state.value
        if (current.source == null) return
        val listing = current.listing
        val kind = when (listing) {
            is Listing.Popular -> BrowseSourceSnapshot.ListingKind.POPULAR
            is Listing.Latest -> BrowseSourceSnapshot.ListingKind.LATEST
            is Listing.Search -> BrowseSourceSnapshot.ListingKind.SEARCH
        }
        BrowseSourceSnapshotStore.save(
            sourceId,
            BrowseSourceSnapshot(
                listingKind = kind,
                query = (listing as? Listing.Search)?.query,
                filters = current.filters,
                toolbarQuery = current.toolbarQuery,
                scrollIndex = scrollIndex,
                scrollOffset = scrollOffset,
            ),
        )
    }

    /** 4.7.13：滚动定位完成后清掉一次性还原标记，避免重组/配置变更时重复定位。 */
    fun consumeScrollRestore() {
        state.update { it.copy(scrollRestore = null) }
    }

    /**
     * Flow of Pager flow tied to [State.listing]
     */
    private val hideInLibraryItems = sourcePreferences.hideInLibraryItems.get()
    // p48 已过滤条目 id 集（去重计数，日志只记条数不记标题）。
    private val keywordBlockedIds = mutableSetOf<Long>()

    val mangaPagerFlowFlow = state.map { Triple(it.source, it.listing, it.keywordBlock) }
        .filter { (source, _, _) -> source != null }
        .map { (_, listing, keywordBlock) -> listing to keywordBlock }
        .distinctUntilChanged()
        .map { (listing, keywordBlock) ->
            Pager(PagingConfig(pageSize = 25)) {
                // 4.7.14：分页层深度预检——拿到一页后先按标签（查详情/缓存）过滤再交给 Paging。
                KeywordDeepPagingSource(
                    delegate = getRemoteManga(sourceId, listing.query ?: "", listing.filters),
                    keywordBlock = keywordBlock,
                    deepFilter = keywordDeepFilter,
                )
            }.flow.map { pagingData ->
                pagingData.map { manga ->
                    getManga.subscribe(manga.url, manga.source)
                        .map { it ?: manga }
                        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5.seconds), manga)
                }
                    .filter { !hideInLibraryItems || !it.value.favorite }
                    .filter { item ->
                        val blocked = keywordBlock.isBlocked(item.value)
                        if (blocked && keywordBlockedIds.add(item.value.id)) {
                            if (keywordBlockedIds.size % 10 == 0) {
                                operationLog.log(
                                    "关键词屏蔽过滤",
                                    "累计过滤=${keywordBlockedIds.size} 词数=${keywordBlock.rules.size}",
                                )
                            }
                        }
                        !blocked
                    }
            }
                .cachedIn(viewModelScope)
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyFlow())

    fun getColumnsPreference(orientation: Int): GridCells {
        val isLandscape = orientation == Configuration.ORIENTATION_LANDSCAPE
        val columns = if (isLandscape) {
            libraryPreferences.landscapeColumns
        } else {
            libraryPreferences.portraitColumns
        }.get()
        return if (columns == 0) GridCells.Adaptive(128.dp) else GridCells.Fixed(columns)
    }

    fun resetFilters() {
        val source = source ?: return
        state.update { it.copy(filters = source.getFilterList()) }
    }

    fun setListing(listing: Listing) {
        state.update { it.copy(listing = listing, toolbarQuery = null) }
    }

    fun setFilters(filters: FilterList) {
        state.update {
            it.copy(
                filters = filters,
            )
        }
    }

    fun search(query: String? = null, filters: FilterList? = null) {
        val input = state.value.listing as? Listing.Search
            ?: Listing.Search(query = null, filters = source?.getFilterList() ?: FilterList())

        state.update {
            it.copy(
                listing = input.copy(
                    query = query ?: input.query,
                    filters = filters ?: input.filters,
                ),
                toolbarQuery = query ?: input.query,
            )
        }
    }

    // 4.7.14：标签搜索竞态修复——source 异步加载期间收到的标签搜索请求先存这里，
    // init 里 source 就绪后补执行一次。锁保证「存/取并清空」原子，只执行一次。
    private val genreSearchLock = Any()
    private var pendingGenreSearch: String? = null

    fun searchGenre(genreName: String) {
        synchronized(genreSearchLock) { pendingGenreSearch = genreName }
        drainPendingGenreSearch()
    }

    private fun drainPendingGenreSearch() {
        val request = synchronized(genreSearchLock) {
            val genre = pendingGenreSearch ?: return
            val readySource = source ?: return
            pendingGenreSearch = null
            readySource to genre
        }
        applyGenreSearch(request.first, request.second)
    }

    private fun applyGenreSearch(source: Source, genreName: String) {
        val defaultFilters = source.getFilterList()
        var genreExists = false

        filter@ for (sourceFilter in defaultFilters) {
            if (sourceFilter is SourceModelFilter.Group<*>) {
                for (filter in sourceFilter.state) {
                    if (filter is SourceModelFilter<*> && filter.name.equals(genreName, true)) {
                        when (filter) {
                            is SourceModelFilter.TriState -> filter.state = 1
                            is SourceModelFilter.CheckBox -> filter.state = true
                            else -> {}
                        }
                        genreExists = true
                        break@filter
                    }
                }
            } else if (sourceFilter is SourceModelFilter.Select<*>) {
                val index = sourceFilter.values.filterIsInstance<String>()
                    .indexOfFirst { it.equals(genreName, true) }

                if (index != -1) {
                    sourceFilter.state = index
                    genreExists = true
                    break
                }
            }
        }

        state.update {
            val listing = if (genreExists) {
                Listing.Search(query = null, filters = defaultFilters)
            } else {
                Listing.Search(query = genreName, filters = defaultFilters)
            }
            it.copy(
                filters = defaultFilters,
                listing = listing,
                toolbarQuery = listing.query,
            )
        }
    }

    /**
     * Adds or removes a manga from the library.
     *
     * @param manga the manga to update.
     */
    fun changeMangaFavorite(manga: Manga) {
        appScope.launch {
            val update = if (manga.favorite) {
                manga.removeCovers(coverCache)
                MangaUpdate(manga.id) { favoriteAt = null }
            } else {
                setMangaDefaultChapterFlags.await(manga)
                addTracks.bindEnhancedTrackers(manga, sourceManager.getOrStub(manga.source))
                MangaUpdate(manga.id) { favoriteAt = Clock.System.now() }
            }

            updateManga.await(update)
        }
    }

    fun addFavorite(manga: Manga) {
        viewModelScope.launch {
            val categories = getCategories()
            val defaultCategoryId = libraryPreferences.defaultCategory.get()
            val defaultCategory = categories.find { it.id == defaultCategoryId.toLong() }

            when {
                // Default category set
                defaultCategory != null -> {
                    moveMangaToCategories(manga, defaultCategory)

                    changeMangaFavorite(manga)
                }

                // Automatic 'Default' or no categories
                defaultCategoryId == 0 || categories.isEmpty() -> {
                    moveMangaToCategories(manga)

                    changeMangaFavorite(manga)
                }

                // Choose a category
                else -> {
                    val preselectedIds = getCategories.await(manga.id).map { it.id }
                    setDialog(
                        Dialog.ChangeMangaCategory(
                            manga,
                            categories.mapAsCheckboxState { it.id in preselectedIds },
                        ),
                    )
                }
            }
        }
    }

    /**
     * Get user categories.
     *
     * @return List of categories, not including the default category
     */
    suspend fun getCategories(): List<Category> {
        return getCategories.subscribe()
            .firstOrNull()
            ?.filterNot { it.isSystemCategory }
            .orEmpty()
    }

    suspend fun getDuplicateLibraryManga(manga: Manga): List<MangaWithChapterCount> {
        return getDuplicateLibraryManga.invoke(manga)
    }

    private fun moveMangaToCategories(manga: Manga, vararg categories: Category) {
        moveMangaToCategories(manga, categories.filter { it.id != 0L }.map { it.id })
    }

    fun moveMangaToCategories(manga: Manga, categoryIds: List<Long>) {
        viewModelScope.launch(Dispatchers.IO) {
            setMangaCategories.await(
                mangaId = manga.id,
                categoryIds = categoryIds.toList(),
            )
        }
    }

    fun openFilterSheet() {
        setDialog(Dialog.Filter)
    }

    fun setDialog(dialog: Dialog?) {
        state.update { it.copy(dialog = dialog) }
    }

    fun showMigrateDialog(currentMangaId: Long, target: Manga) {
        viewModelScope.launch {
            val current = getManga.await(currentMangaId) ?: return@launch
            setDialog(Dialog.Migrate(target = target, current = current))
        }
    }

    fun setToolbarQuery(query: String?) {
        state.update { it.copy(toolbarQuery = query) }
    }

    // ===== 新增：已保存搜索（按来源隔离，持久化在 SourcePreferences） =====

    companion object {
        private const val SAVED_SEARCH_DELIMITER = "\u001F"
    }

    /** 当前保存搜索的偏好入口，按来源 ID 隔离。 */
    private val savedSearchesPreference: Preference<Set<String>>
        get() = sourcePreferences.savedSearches(sourceId)

    /**
     * 保存当前搜索：名称取当前查询词（无查询词时用「当前筛选」），
     * 查询词与筛选条件都编码进持久化字符串，同名覆盖。
     */
    fun saveCurrentSearch() {
        val current = state.value
        val listing = current.listing as? Listing.Search ?: return
        val rawName = listing.query?.takeIf { it.isNotBlank() } ?: "当前筛选"
        saveSearch(rawName, listing.query, current.filters)
    }

    /** 用指定名称保存当前条件；供 UI 在需要自定义名称时调用。 */
    fun saveCurrentSearch(name: String) {
        val current = state.value
        val listing = current.listing as? Listing.Search ?: return
        saveSearch(name.ifBlank { "当前筛选" }, listing.query, current.filters)
    }

    private fun saveSearch(name: String, query: String?, filters: FilterList) {
        if (name.contains(SAVED_SEARCH_DELIMITER)) return
        val encodedQuery = URLEncoder.encode(query.orEmpty(), "UTF-8")
        val encodedFilters = URLEncoder.encode(SavedSearchCodec.encode(filters), "UTF-8")
        val record = listOf(name, encodedQuery, encodedFilters).joinToString(SAVED_SEARCH_DELIMITER)
        savedSearchesPreference.set(
            savedSearchesPreference.get()
                .filterNot { it.startsWith("$name$SAVED_SEARCH_DELIMITER") }
                .toSet() + record,
        )
    }

    /** 已保存搜索的名称列表；持久化字符串被外部改坏时跳过损坏项。 */
    fun getSavedSearches(): List<String> {
        return savedSearchesPreference.get()
            .mapNotNull { it.split(SAVED_SEARCH_DELIMITER, limit = 3).getOrNull(0) }
            .filter { it.isNotEmpty() }
            .sorted()
    }

    /** 删除指定名称的已保存搜索。 */
    fun deleteSavedSearch(name: String) {
        savedSearchesPreference.set(
            savedSearchesPreference.get()
                .filterNot { it.startsWith("$name$SAVED_SEARCH_DELIMITER") }
                .toSet(),
        )
    }

    /** 应用已保存搜索：还原查询词与筛选条件并重新发起搜索。 */
    fun applySavedSearch(name: String) {
        val record = savedSearchesPreference.get()
            .firstOrNull { it.split(SAVED_SEARCH_DELIMITER, limit = 3).getOrNull(0) == name }
            ?: return
        val parts = record.split(SAVED_SEARCH_DELIMITER, limit = 3)
        val query = runCatching { URLDecoder.decode(parts.getOrNull(1).orEmpty(), "UTF-8") }.getOrDefault("")
        val encodedFilters = runCatching { URLDecoder.decode(parts.getOrNull(2).orEmpty(), "UTF-8") }.getOrDefault("")
        val restoredFilters = SavedSearchCodec.decode(encodedFilters, source?.getFilterList() ?: FilterList())
        search(query = query.ifEmpty { null }, filters = restoredFilters)
    }

    // ===== p48 关键词屏蔽 =====

    private fun updateKeywordBlock(transform: (KeywordBlockState) -> KeywordBlockState) {
        val next = transform(state.value.keywordBlock)
        val deduped = next.copy(
            rules = next.rules
                .distinctBy { it.text.lowercase() }
                .sortedBy { it.text.lowercase() },
        )
        sourcePreferences.keywordBlockEnabled.set(deduped.enabled)
        sourcePreferences.keywordBlockRules.set(deduped.rules.map { it.encode() }.toSet())
        sourcePreferences.keywordBlockDeepEnabled.set(deduped.deepEnabled)
        state.update { it.copy(keywordBlock = deduped) }
        operationLog.log(
            "关键词屏蔽",
            "开关=${deduped.enabled} 深度屏蔽=${deduped.deepEnabled} AI屏蔽=${deduped.aiBlockEnabled} " +
                "词数=${deduped.rules.size} 累计过滤=${keywordBlockedIds.size}",
        )
    }

    fun setKeywordBlockEnabled(enabled: Boolean) =
        updateKeywordBlock { it.copy(enabled = enabled) }

    fun setKeywordBlockDeepEnabled(enabled: Boolean) =
        updateKeywordBlock { it.copy(deepEnabled = enabled) }

    fun addKeyword(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        updateKeywordBlock {
            it.copy(rules = it.rules + KeywordRule(text, exact = KeywordRule.defaultExact(text)))
        }
    }

    fun removeKeyword(rule: KeywordRule) =
        updateKeywordBlock {
            it.copy(rules = it.rules.filterNot { r -> r.text.equals(rule.text, ignoreCase = true) })
        }

    fun toggleKeywordExact(rule: KeywordRule) =
        updateKeywordBlock {
            it.copy(
                rules = it.rules.map { r ->
                    if (r.text.equals(rule.text, ignoreCase = true)) {
                        r.copy(exact = !r.exact)
                    } else {
                        r
                    }
                },
            )
        }

    fun toggleKeywordPresetGroup(group: KeywordPresetGroup) =
        updateKeywordBlock { current ->
            if (current.isGroupActive(group)) {
                current.copy(
                    rules = current.rules.filterNot { r ->
                        group.rules.any { it.text.equals(r.text, ignoreCase = true) }
                    },
                )
            } else {
                current.copy(rules = current.rules + group.rules)
            }
        }

    fun setAiKeywordBlockEnabled(enabled: Boolean) =
        updateKeywordBlock { current ->
            if (enabled) {
                current.copy(rules = current.rules + KeywordPresets.aiGroup.rules)
            } else {
                current.copy(
                    rules = current.rules.filterNot { r ->
                        KeywordPresets.aiGroup.rules.any {
                            it.text.equals(r.text, ignoreCase = true)
                        }
                    },
                )
            }
        }

    sealed class Listing(open val query: String?, open val filters: FilterList) {
        data object Popular : Listing(query = GetRemoteManga.QUERY_POPULAR, filters = FilterList())
        data object Latest : Listing(query = GetRemoteManga.QUERY_LATEST, filters = FilterList())
        data class Search(
            override val query: String?,
            override val filters: FilterList,
        ) : Listing(query = query, filters = filters)

        companion object {
            fun valueOf(query: String?): Listing {
                return when (query) {
                    GetRemoteManga.QUERY_POPULAR -> Popular
                    GetRemoteManga.QUERY_LATEST -> Latest
                    else -> Search(query = query, filters = FilterList()) // filters are filled in later
                }
            }
        }
    }

    sealed interface Dialog {
        data object Filter : Dialog
        data class RemoveManga(val manga: Manga) : Dialog
        data class AddDuplicateManga(val manga: Manga, val duplicates: List<MangaWithChapterCount>) : Dialog
        data class ChangeMangaCategory(
            val manga: Manga,
            val initialSelection: List<CheckboxState.State<Category>>,
        ) : Dialog
        data class Migrate(val target: Manga, val current: Manga) : Dialog
    }

    @Immutable
    data class State(
        val listing: Listing,
        val source: Source? = null,
        val filters: FilterList = FilterList(),
        val toolbarQuery: String? = null,
        val dialog: Dialog? = null,
        val keywordBlock: KeywordBlockState = KeywordBlockState(),
        // 4.7.13：从快照还原页面时的一次性滚动定位目标（Compose 定位完调 consumeScrollRestore 清空）。
        val scrollRestore: BrowseScrollRestore? = null,
    ) {
        val isUserQuery get() = listing is Listing.Search && !listing.query.isNullOrEmpty()
    }
}
