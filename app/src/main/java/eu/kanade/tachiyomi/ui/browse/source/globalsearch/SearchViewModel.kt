package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.produceState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.ui.browse.source.browse.KeywordBlockState
import eu.kanade.tachiyomi.ui.browse.source.browse.KeywordDeepFilter
import eu.kanade.tachiyomi.ui.browse.source.browse.KeywordRule
import eu.kanade.tachiyomi.source.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.domain.manga.model.toDomainManga
import tachiyomi.core.common.preference.toggle
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.source.local.isLocal

/**
 * V4.5 全局搜索优化：跨源合并视图里的一本书。
 * manga 取第一个源的条目做封面/标题；sources 是拥有这本书的源列表。
 * V4.6.21：inLibrary 表示同组任一源的条目已在书架（各条目都经过 networkToLocalManga，
 * favorite 已是本地真实值）；只覆盖组内源，不做跨源书名查重。
 */
data class MergedResult(
    val manga: Manga,
    val sources: List<Source>,
    val totalCount: Int,
    val inLibrary: Boolean = false,
)

/** 标题归一化：仅去空格/标点 + 小写，不做模糊，避免误合不同作品。 */
private fun normalizeMangaTitle(title: String): String =
    title.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")

/** 从各源成功结果里按标题聚合出合并列表。 */
private fun buildMergedResults(items: Map<Source, SearchItemResult>): List<MergedResult> {
    val groups = LinkedHashMap<String, MutableList<Pair<Source, Manga>>>()
    items.forEach { (source, result) ->
        if (result !is SearchItemResult.Success) return@forEach
        result.result.forEach { manga ->
            val key = normalizeMangaTitle(manga.title)
            groups.getOrPut(key) { mutableListOf() }.add(source to manga)
        }
    }
    return groups.values.map { entries ->
        MergedResult(
            manga = entries.first().second,
            sources = entries.map { it.first }.distinctBy { it.id },
            totalCount = entries.size,
            // V4.6.21：组内任一源的条目在书架即算在书架（merged.manga 只取第一个源的条目，
            // 它的 favorite 会漏掉书架副本在其它源名下的情况）
            inLibrary = entries.any { it.second.favorite },
        )
    }.sortedByDescending { it.totalCount }
}

abstract class SearchViewModel(
    initialState: State = State(),
    sourcePreferences: SourcePreferences,
    private val sourceManager: SourceManager,
    private val extensionManager: ExtensionManager,
    private val networkToLocalManga: NetworkToLocalManga,
    private val getManga: GetManga,
    private val preferences: SourcePreferences,
    // 4.7.14：深度标签屏蔽检查器（单例，多源共用同一并发限流）。
    private val keywordDeepFilter: KeywordDeepFilter,
    // 4.7.14 修订一：迁移搜索豁免全部关键词屏蔽（候选不应被屏蔽词藏掉）。
    private val keywordBlockExempt: Boolean = false,
) : ViewModel() {

    val state: StateFlow<State>
        field = MutableStateFlow<State>(initialState)

    // Subclasses can't touch the backing field (Kotlin forbids a visibility modifier on one),
    // so state writes from them go through here.
    protected fun updateState(function: (State) -> State) {
        state.update(function)
    }

    private val coroutineDispatcher = Dispatchers.IO.limitedParallelism(5)
    private var searchJob: Job? = null
    /** V4.5：正在加载更多的源，防止重复点击。 */
    private val loadingMoreSources = mutableSetOf<Long>()

    private val enabledLanguages = sourcePreferences.enabledLanguages.get()
    private val disabledSources = sourcePreferences.disabledSources.get()
    protected val pinnedSources = sourcePreferences.pinnedSources.get()

    private var lastQuery: String? = null

    protected var extensionFilter: String? = null

    /** V4.5：按 sortMode 生成来源排序比较器；迁移页子类仍可覆盖。 */
    private fun sortItems(mode: Int, map: Map<Source, SearchItemResult>): Comparator<Source> =
        when (mode) {
            1 -> compareByDescending<Source> { (map[it] as? SearchItemResult.Success)?.result?.size ?: -1 }
            2 -> compareBy<Source> { "${it.name.lowercase()} (${it.lang})" }
            else -> compareBy<Source>(
                { (map[it] as? SearchItemResult.Success)?.isEmpty ?: true },
                { "${it.id}" !in pinnedSources },
                { "${it.name.lowercase()} (${it.lang})" },
            )
        }

    open val sortComparator: (Map<Source, SearchItemResult>) -> Comparator<Source> = { map ->
        sortItems(state.value.sortMode, map)
    }

    init {
        // 4.7.14 修订一：豁免标记写进 State，供 filteredItems / keywordBlockedCount 使用。
        state.update { it.copy(keywordBlockExempt = keywordBlockExempt) }
        viewModelScope.launch {
            preferences.globalSearchFilterState.changes().collectLatest { onlyShowHasResults ->
                state.update { it.copy(onlyShowHasResults = onlyShowHasResults) }
            }
        }
        // V4.5：新增偏好收集，改动即时反映到 State
        viewModelScope.launch {
            preferences.globalSearchHistory.changes().collectLatest { raw ->
                state.update { it.copy(history = parseHistory(raw)) }
            }
        }
        viewModelScope.launch {
            preferences.globalSearchSortMode.changes().collectLatest { mode ->
                state.update { current ->
                    current.copy(
                        sortMode = mode,
                        items = current.items.toSortedMap(sortItems(mode, current.items)),
                    )
                }
            }
        }
        viewModelScope.launch {
            preferences.globalSearchGroupByTitle.changes().collectLatest { enabled ->
                state.update { it.copy(groupByTitle = enabled) }
            }
        }
        // V4.6.21：取源范围偏好收集，改动即时反映到 State（重搜由 toggleOnlySearchPinned 触发）
        viewModelScope.launch {
            preferences.globalSearchOnlyPinned.changes().collectLatest { onlyPinned ->
                state.update { it.copy(onlySearchPinned = onlyPinned) }
            }
        }
        // p48 关键词屏蔽：偏好改动即时反映到全局搜索结果。
        viewModelScope.launch {
            preferences.keywordBlockEnabled.changes().collectLatest { enabled ->
                state.update { it.copy(keywordBlock = it.keywordBlock.copy(enabled = enabled)) }
            }
        }
        viewModelScope.launch {
            preferences.keywordBlockRules.changes().collectLatest { records ->
                state.update {
                    it.copy(
                        keywordBlock = it.keywordBlock.copy(
                            rules = records.mapNotNull { r -> KeywordRule.decode(r) },
                        ),
                    )
                }
            }
        }
        // 4.7.14 修订二：深度开关即时反映；由关到开时对现有 items 里还没查过标签
        // （genre == null）的条目补跑一次 enrich，当场生效、不必重搜；由开到关不用做事，
        // State 一变 filteredItems 按 isBlocked（深度关时标签不参与匹配）自动放行。
        var deepEnabledLast = preferences.keywordBlockDeepEnabled.get()
        viewModelScope.launch {
            preferences.keywordBlockDeepEnabled.changes().collectLatest { enabled ->
                val turnedOn = enabled && !deepEnabledLast
                deepEnabledLast = enabled
                state.update { it.copy(keywordBlock = it.keywordBlock.copy(deepEnabled = enabled)) }
                if (turnedOn) {
                    enrichCurrentItems()
                }
            }
        }
        // 同步初始值（changes() 不保证立即发射）
        state.update {
            it.copy(
                history = parseHistory(preferences.globalSearchHistory.get()),
                sortMode = preferences.globalSearchSortMode.get(),
                groupByTitle = preferences.globalSearchGroupByTitle.get(),
                onlySearchPinned = preferences.globalSearchOnlyPinned.get(),
                pinnedSourceIds = pinnedSources,
                keywordBlock = KeywordBlockState(
                    enabled = preferences.keywordBlockEnabled.get(),
                    rules = preferences.keywordBlockRules.get()
                        .mapNotNull { KeywordRule.decode(it) },
                    deepEnabled = preferences.keywordBlockDeepEnabled.get(),
                ),
            )
        }
    }

    private fun parseHistory(raw: String): List<String> =
        raw.split('|').map { it.trim() }.filter { it.isNotEmpty() }.take(20)

    /**
     * 4.7.14 修订一/二：全局搜索深度过滤只补标签不删条目；迁移搜索直接豁免（零额外请求）。
     * 删除只由 State.filteredItems 的 isBlocked 统一做（非破坏性，可随开关即时恢复）。
     */
    private suspend fun deepEnrich(mangas: List<Manga>): List<Manga> {
        if (keywordBlockExempt) return mangas
        return keywordDeepFilter.enrich(mangas, state.value.keywordBlock)
    }

    /** 4.7.14 修订二：深度开关由关到开时，对现有结果补跑 enrich 并逐个源回写。 */
    private suspend fun enrichCurrentItems() {
        if (keywordBlockExempt) return
        val block = state.value.keywordBlock
        if (!block.enabled || block.rules.isEmpty() || !block.deepEnabled) return
        val snapshot = state.value.items.toList()
        coroutineScope {
            snapshot.forEach { (source, result) ->
                if (result !is SearchItemResult.Success) return@forEach
                launch {
                    val enriched = keywordDeepFilter.enrich(result.result, block)
                    if (enriched === result.result) return@launch
                    state.update { current ->
                        // 期间被新搜索结果替换过就不再覆盖
                        if (current.items[source] != result) return@update current
                        val newResult = result.copy(result = enriched)
                        val newItems = current.items + (source to newResult)
                        current.copy(items = newItems.toSortedMap(sortComparator(newItems)))
                    }
                }
            }
        }
    }

    /** 搜索词写入历史：去重、移到最前、最多 20 条。 */
    private fun recordHistory(query: String) {
        val current = parseHistory(preferences.globalSearchHistory.get()).toMutableList()
        current.remove(query)
        current.add(0, query)
        preferences.globalSearchHistory.set(current.take(20).joinToString("|"))
    }

    @Composable
    fun getManga(initialManga: Manga): androidx.compose.runtime.State<Manga> {
        return produceState(initialValue = initialManga) {
            getManga.subscribe(initialManga.url, initialManga.source)
                .filterNotNull()
                .collectLatest { manga ->
                    value = manga
                }
        }
    }

    open suspend fun getEnabledSources(): List<Source> {
        return sourceManager.getAll()
            .filter { (it.lang in enabledLanguages || it.isLocal()) && "${it.id}" !in disabledSources }
            .sortedWith(
                compareBy(
                    { "${it.id}" !in pinnedSources },
                    { "${it.name.lowercase()} (${it.lang})" },
                ),
            )
    }

    private suspend fun getSelectedSources(): List<Source> {
        val enabledSources = getEnabledSources()

        // V4.6.21：取源范围（J2K onlySearchPinned）：开时只取置顶源去搜；关时取全部启用源。
        // 注意这和 SourceFilter（显示过滤）是两回事：这里决定搜哪些源，那里只决定显示哪些已搜结果。
        // 用 state.pinnedSourceIds，和显示过滤读同一集合（目前两者都是 init 时的快照，行为一致）。
        val scopedSources = if (state.value.onlySearchPinned) {
            enabledSources.filter { "${it.id}" in state.value.pinnedSourceIds }
        } else {
            enabledSources
        }

        val filter = extensionFilter
        if (filter.isNullOrEmpty()) {
            return scopedSources
        }

        return extensionManager.getLoadedExtensions()
            .filter { it.pkgName == filter }
            .flatMap { it.sources }
            .filter { it in scopedSources }
    }

    fun updateSearchQuery(query: String?) {
        state.update { it.copy(searchQuery = query) }
    }

    /** V4.5：切换来源范围只改 State，由 filteredItems 即时过滤，不再重搜。 */
    fun setSourceFilter(filter: SourceFilter) {
        state.update { it.copy(sourceFilter = filter) }
    }

    /** V4.5：单独重搜失败源，其它源结果不动。 */
    private fun retrySource(source: Source, query: String) {
        if (!loadingMoreSources.add(source.id)) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val page = withContext(coroutineDispatcher) {
                    source.getSearchManga(1, query, source.getFilterList())
                }
                val titles = page.mangas
                    .map { it.toDomainManga(source.id) }
                    .distinctBy { it.url }
                    .let { networkToLocalManga(it) }
                    .let { deepEnrich(it) }
                updateItem(
                    source,
                    SearchItemResult.Success(
                        result = titles,
                        hasNextPage = page.hasNextPage,
                        loadedPage = 1,
                    ),
                )
            } catch (e: Exception) {
                updateItem(source, SearchItemResult.Error(e))
            } finally {
                loadingMoreSources.remove(source.id)
            }
        }
    }

    /** V4.5：有结果开关走偏好 changes() 即时生效，不再重搜。 */
    fun toggleFilterResults() {
        preferences.globalSearchFilterState.toggle()
    }

    /** V4.5：排序循环切换（默认 → 结果数 → 源名），偏好变更即时重排。 */
    fun cycleSortMode() {
        updateSortMode((state.value.sortMode + 1) % 3)
    }

    fun updateSortMode(mode: Int) {
        state.update { current ->
            current.copy(
                sortMode = mode,
                items = current.items.toSortedMap(sortItems(mode, current.items)),
            )
        }
        preferences.globalSearchSortMode.set(mode)
    }

    /** V4.6.21：取源范围开关（真·只搜置顶源）：切换后按当前关键词立即重搜。
     * 先同步写 State 再调 search()，避免等偏好 changes() 回流的竞态；lastQuery 清空以绕过同词去重。 */
    fun toggleOnlySearchPinned() {
        val newValue = !state.value.onlySearchPinned
        preferences.globalSearchOnlyPinned.set(newValue)
        state.update { it.copy(onlySearchPinned = newValue) }
        lastQuery = null
        search()
    }

    /** V4.5：跨源合并去重开关。 */
    fun toggleGroupByTitle() {
        preferences.globalSearchGroupByTitle.toggle()
    }

    /** V4.5：清空搜索历史。 */
    fun clearHistory() {
        preferences.globalSearchHistory.set("")
        state.update { it.copy(history = emptyList()) }
    }

    fun search() {
        val query = state.value.searchQuery
        if (query.isNullOrBlank()) return

        // V4.5：同一关键词不重复搜索；来源筛选切换不再触发 search()
        // V4.6.21：取源范围切换会先清空 lastQuery 再调 search()，所以这里仍能重搜
        if (this.lastQuery == query) return
        this.lastQuery = query

        searchJob?.cancel()
        recordHistory(query)

        searchJob = viewModelScope.launch(Dispatchers.IO) {
            val sources = getSelectedSources()
            // V4.5：始终搜全部启用源，结果全量缓存；PinnedOnly/All 只影响显示过滤
            // V4.6.21：上面这句只在取源范围关时成立；开时 getSelectedSources() 只返回置顶源
            updateItems(sources.associateWith { SearchItemResult.Loading })

            sources.map { source ->
                async {
                    try {
                        val page = withContext(coroutineDispatcher) {
                            source.getSearchManga(1, query, source.getFilterList())
                        }

                        val titles = page.mangas
                            .map { it.toDomainManga(source.id) }
                            .distinctBy { it.url }
                            .let { networkToLocalManga(it) }
                            .let { deepEnrich(it) }

                        if (isActive) {
                            updateItem(
                                source,
                                SearchItemResult.Success(
                                    result = titles,
                                    hasNextPage = page.hasNextPage,
                                    loadedPage = 1,
                                ),
                            )
                        }
                    } catch (e: Exception) {
                        if (isActive) {
                            updateItem(source, SearchItemResult.Error(e))
                        }
                    }
                }
            }
                .awaitAll()
        }
    }

    /** V4.5：单个源加载下一页；失败保留已有结果，不覆盖成 Error。 */
    fun loadMore(source: Source) {
        val query = state.value.searchQuery ?: return
        val current = state.value.items[source]
        // V4.5：失败源的「重试」也走这里，只重搜该源，不影响其它源
        if (current is SearchItemResult.Error) {
            retrySource(source, query)
            return
        }
        if (current !is SearchItemResult.Success || !current.hasNextPage) return
        if (!loadingMoreSources.add(source.id)) return

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val nextPage = current.loadedPage + 1
                val page = withContext(coroutineDispatcher) {
                    source.getSearchManga(nextPage, query, source.getFilterList())
                }
                val merged = (current.result + page.mangas.map { it.toDomainManga(source.id) })
                    .distinctBy { it.url }
                    .let { networkToLocalManga(it) }
                    .let { deepEnrich(it) }
                updateItem(
                    source,
                    SearchItemResult.Success(
                        result = merged,
                        hasNextPage = page.hasNextPage,
                        loadedPage = nextPage,
                    ),
                )
            } catch (_: Exception) {
                // 加载更多失败：保留已有结果，用户仍可看到已加载的内容
            } finally {
                loadingMoreSources.remove(source.id)
            }
        }
    }

    private fun updateItems(items: Map<Source, SearchItemResult>) {
        state.update {
            it.copy(items = items.toSortedMap(sortComparator(items)))
        }
    }

    private fun updateItem(source: Source, result: SearchItemResult) {
        state.update { currentState ->
            val newItems = currentState.items + (source to result)
            currentState.copy(
                items = newItems.toSortedMap(sortComparator(newItems)),
            )
        }
    }

    fun setMigrateDialog(currentId: Long, target: Manga) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = getManga.await(currentId) ?: return@launch
            state.update { it.copy(dialog = Dialog.Migrate(target, current)) }
        }
    }

    fun clearDialog() {
        state.update { it.copy(dialog = null) }
    }

    @Immutable
    data class State(
        val from: Manga? = null,
        val searchQuery: String? = null,
        val sourceFilter: SourceFilter = SourceFilter.PinnedOnly,
        val onlyShowHasResults: Boolean = false,
        val items: Map<Source, SearchItemResult> = mapOf(),
        val dialog: Dialog? = null,
        // V4.5 全局搜索优化新增字段
        val history: List<String> = emptyList(),
        val sortMode: Int = 0,
        val groupByTitle: Boolean = false,
        // V4.6.21：取源范围（J2K onlySearchPinned）：true 只搜置顶源，false 搜全部启用源
        val onlySearchPinned: Boolean = false,
        val pinnedSourceIds: Set<String> = emptySet(),
        val keywordBlock: KeywordBlockState = KeywordBlockState(),
        // 4.7.14 修订一：迁移搜索豁免全部关键词屏蔽（深度补全、基础过滤、屏蔽计数都不生效）。
        val keywordBlockExempt: Boolean = false,
    ) {
        // p50 屏蔽状态可见：本次搜索被关键词屏蔽过滤掉的条数。
        val keywordBlockedCount: Int = if (
            !keywordBlockExempt && keywordBlock.enabled && keywordBlock.rules.isNotEmpty()
        ) {
            items.values.filterIsInstance<SearchItemResult.Success>()
                .sumOf { result -> result.result.count { keywordBlock.isBlocked(it) } }
        } else {
            0
        }
        val progress: Int = items.count { it.value !is SearchItemResult.Loading }
        val total: Int = items.size

        /** V4.5：来源范围 + 有结果筛选即时生效，不再重搜。 */
        val filteredItems: Map<Source, SearchItemResult> = items
            .mapValues { (_, result) ->
                // p48 关键词屏蔽作用于全局搜索结果条目；迁移搜索豁免。
                if (!keywordBlockExempt && result is SearchItemResult.Success) {
                    result.copy(result = result.result.filterNot { keywordBlock.isBlocked(it) })
                } else {
                    result
                }
            }
            .filter { (source, result) ->
                (sourceFilter != SourceFilter.PinnedOnly || "${source.id}" in pinnedSourceIds) &&
                    result.isVisible(onlyShowHasResults)
            }

        /** V4.5：跨源合并去重结果，基于已过滤来源，切置顶/全部/有结果即时生效。 */
        val mergedResults: List<MergedResult>
            get() = buildMergedResults(filteredItems)
    }

    sealed interface Dialog {
        data class Migrate(val target: Manga, val current: Manga) : Dialog
    }
}

enum class SourceFilter {
    All,
    PinnedOnly,
}

sealed interface SearchItemResult {
    data object Loading : SearchItemResult

    data class Error(
        val throwable: Throwable,
    ) : SearchItemResult

    data class Success(
        val result: List<Manga>,
        /** V4.5：该源是否还有下一页。 */
        val hasNextPage: Boolean = false,
        /** V4.5：已加载到的页码。 */
        val loadedPage: Int = 1,
    ) : SearchItemResult {
        val isEmpty: Boolean
            get() = result.isEmpty()
    }

    fun isVisible(onlyShowHasResults: Boolean): Boolean {
        return !onlyShowHasResults || (this is Success && !this.isEmpty)
    }
}
