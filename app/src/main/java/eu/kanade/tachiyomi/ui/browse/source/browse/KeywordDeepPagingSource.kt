package eu.kanade.tachiyomi.ui.browse.source.browse

import androidx.paging.PagingSource
import androidx.paging.PagingState
import tachiyomi.domain.manga.model.Manga

/**
 * 4.7.14：图源分页源的深度屏蔽包装器。
 * 委托真实分页源拉取，拿到 Page 后先过 [KeywordDeepFilter] 再交给 Paging；
 * prevKey/nextKey/itemsBefore/itemsAfter 原样保留（过滤后条数变少由 Paging 自动续拉补齐）。
 */
class KeywordDeepPagingSource(
    private val delegate: PagingSource<Long, Manga>,
    private val keywordBlock: KeywordBlockState,
    private val deepFilter: KeywordDeepFilter,
) : PagingSource<Long, Manga>() {

    init {
        // delegate 失效时同步失效包装器。
        delegate.registerInvalidatedCallback { invalidate() }
    }

    override suspend fun load(params: LoadParams<Long>): LoadResult<Long, Manga> {
        val result = delegate.load(params)
        if (result !is LoadResult.Page) return result
        val filtered = deepFilter.filter(result.data, keywordBlock)
        if (filtered === result.data) return result
        return LoadResult.Page(
            data = filtered,
            prevKey = result.prevKey,
            nextKey = result.nextKey,
            itemsBefore = result.itemsBefore,
            itemsAfter = result.itemsAfter,
        )
    }

    override fun getRefreshKey(state: PagingState<Long, Manga>): Long? {
        return delegate.getRefreshKey(state)
    }
}
