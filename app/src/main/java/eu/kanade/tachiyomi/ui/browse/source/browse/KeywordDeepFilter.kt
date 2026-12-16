package eu.kanade.tachiyomi.ui.browse.source.browse

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.domain.manga.model.toSManga
import eu.kanade.tachiyomi.ui.reader.translate.TranslationOperationLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.service.SourceManager

/**
 * 4.7.14 深度标签屏蔽：图源列表接口基本不返回标签，只藏在详情里。
 * 在数据进列表之前，对标题/作者/画师/已有标签都没命中的漫画并发拉一次详情取标签，
 * 命中屏蔽词的整条去掉，拿到的标签写回 manga.remote_genre 当缓存。
 *
 * 缓存语义（remote_genre 列区分「没查过」和「查过但没标签」）：
 * - genre == null：没查过，需要查详情；
 * - genre == emptyList()：查过且图源详情确实没标签，不再重查；
 * - genre 非空：查过（或列表本身给了），直接用标签判断。
 *
 * 单本超时/失败一律放行且不写缓存，不拖垮整页；全部并发共用同一个 Semaphore，
 * 全局搜索多源同时跑也不会把单个图源打爆。
 */
@Inject
@SingleIn(AppScope::class)
class KeywordDeepFilter(
    private val sourceManager: SourceManager,
    private val mangaRepository: MangaRepository,
    private val operationLog: TranslationOperationLog,
) {
    private val semaphore = Semaphore(MAX_CONCURRENCY)

    /**
     * 输入一页漫画和当前屏蔽状态，返回过滤后的列表（保持原顺序）。
     * 总开关关、无规则或深度开关关时原样返回，零额外请求。
     */
    suspend fun filter(mangas: List<Manga>, block: KeywordBlockState): List<Manga> {
        if (mangas.isEmpty()) return mangas
        if (!block.enabled || block.rules.isEmpty() || !block.deepEnabled) return mangas

        var basicBlocked = 0
        val outcomes: Array<Manga?> = arrayOfNulls(mangas.size)
        val pending = ArrayList<Pair<Int, Manga>>()

        mangas.forEachIndexed { index, manga ->
            if (block.isBlocked(manga)) {
                // 标题/作者/画师/已有标签命中：直接去掉，不发请求。
                basicBlocked++
            } else if (manga.genre == null) {
                pending += index to manga
            } else {
                // 已有标签（缓存命中或列表自带）：上一步已判过，直接放行。
                outcomes[index] = manga
            }
        }

        var inspected = 0
        var tagsBlocked = 0
        var failed = 0

        if (pending.isNotEmpty()) {
            val fetched = coroutineScope {
                pending.map { (index, manga) ->
                    async { index to fetchTags(manga) }
                }.awaitAll()
            }
            fetched.forEach { (index, genres) ->
                val manga = mangas[index]
                if (genres == null) {
                    // 单本超时/失败：放行，不缓存失败结果（下次还会再查）。
                    failed++
                    outcomes[index] = manga
                } else {
                    inspected++
                    val withTags = if (genres.isEmpty()) {
                        manga.copy(genre = emptyList())
                    } else {
                        manga.copy(genre = genres)
                    }
                    if (block.isBlocked(withTags)) {
                        tagsBlocked++
                    } else {
                        outcomes[index] = withTags
                    }
                }
            }
        }

        if (inspected > 0 || tagsBlocked > 0 || basicBlocked > 0 || failed > 0) {
            // 只记条数，不记标题/关键词（沿用 p48 日志口径）。
            operationLog.log(
                "深度标签屏蔽",
                "本页=${mangas.size} 查详情=$inspected 标签命中=$tagsBlocked " +
                    "基础命中=$basicBlocked 失败=$failed",
            )
        }
        return outcomes.filterNotNull()
    }

    /**
     * 4.7.14 修订二（全局搜索用）：非破坏性补全——只并发查详情、写缓存、把标签填回条目，
     * 全部原样返回；删除只由调用方 filteredItems 的 isBlocked 做（与基础屏蔽同一条路径）。
     * 基础已命中或已有标签的条目不查详情（省请求）。
     * 返回同一实例表示没有条目被补全（调用方可据此跳过更新）。
     */
    suspend fun enrich(mangas: List<Manga>, block: KeywordBlockState): List<Manga> {
        if (mangas.isEmpty()) return mangas
        if (!block.enabled || block.rules.isEmpty() || !block.deepEnabled) return mangas

        val pending = ArrayList<Pair<Int, Manga>>()
        mangas.forEachIndexed { index, manga ->
            // 基础已命中（标题/作者/画师/已有标签）不用查详情，原样返回交给 filteredItems 删；
            // genre 非空（缓存命中或列表自带）也不再查。
            if (!block.isBlocked(manga) && manga.genre == null) {
                pending += index to manga
            }
        }
        if (pending.isEmpty()) return mangas

        val fetched = coroutineScope {
            pending.map { (index, manga) ->
                async { index to fetchTags(manga) }
            }.awaitAll()
        }

        var inspected = 0
        var failed = 0
        var changed = false
        val enriched = mangas.toMutableList()
        fetched.forEach { (index, genres) ->
            if (genres == null) {
                // 单本超时/失败：原样放行，不缓存失败结果（下次还会再查）。
                failed++
            } else {
                inspected++
                enriched[index] = mangas[index].copy(genre = genres)
                changed = true
            }
        }

        if (inspected > 0 || failed > 0) {
            val basicBlocked = mangas.count { block.isBlocked(it) }
            operationLog.log(
                "深度标签屏蔽(补全)",
                "本页=${mangas.size} 查详情=$inspected 基础命中=$basicBlocked 失败=$failed",
            )
        }
        return if (changed) enriched else mangas
    }

    /**
     * 拉一本漫画详情的标签。返回 null 表示失败/超时（调用方放行且不缓存）；
     * 返回空表表示详情确实没标签（调用方缓存为空表，避免重复请求）。
     */
    private suspend fun fetchTags(manga: Manga): List<String>? {
        return semaphore.withPermit {
            withTimeoutOrNull(FETCH_TIMEOUT_MS) {
                try {
                    val source = sourceManager.getOrStub(manga.source)
                    val update = withContext(Dispatchers.IO) {
                        source.getMangaUpdate(
                            manga = manga.toSManga(),
                            chapters = emptyList(),
                            fetchDetails = true,
                            fetchChapters = false,
                        )
                    }
                    val genres = update.manga.getGenres().orEmpty()
                    // 只写 remote_genre 一列，不设 initialized、不动其它列/收藏书。
                    if (manga.id > 0) {
                        mangaRepository.updateGenre(manga.id, genres)
                    }
                    genres
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    companion object {
        private const val MAX_CONCURRENCY = 4
        private const val FETCH_TIMEOUT_MS = 10_000L
    }
}
