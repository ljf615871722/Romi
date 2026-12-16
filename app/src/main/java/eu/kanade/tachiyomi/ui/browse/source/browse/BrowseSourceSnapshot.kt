package eu.kanade.tachiyomi.ui.browse.source.browse

import eu.kanade.tachiyomi.source.model.FilterList

/**
 * 枫漫 4.7.13：图源列表页浏览状态的内存快照。
 *
 * 背景（搜索返回记忆 bug）：
 * 浏览 → 图源“最近更新” → 点开一本漫画 → 详情页标签菜单“搜索书架”时，
 * [eu.kanade.tachiyomi.ui.manga.MangaScreen] 的 popDoubleIfFromSource 会把漫画详情页和
 * 图源列表页一起弹掉，书架才回到栈顶；书架顶部“返回《xxx》”再把图源列表页推回来时，
 * 拿到的是全新路由（listingQuery = null）和全新 ViewModel，只能落成
 * Listing.Search(query = null)（看着就是“筛选”页），滚动位置也丢了。
 *
 * 这里在点漫画那一刻把图源列表页的页签（热门/最近更新/搜索）、搜索词、筛选器状态、
 * 输入框文本和滚动位置存一份进程内快照；“返回《xxx》”重建页面时按快照还原。
 * 只存内存，不落盘，App 重启自然清空；每次正常从浏览页进图源（非还原）会清掉旧快照。
 */
data class BrowseSourceSnapshot(
    val listingKind: ListingKind,
    val query: String?,
    val filters: FilterList,
    val toolbarQuery: String?,
    val scrollIndex: Int,
    val scrollOffset: Int,
) {
    enum class ListingKind {
        POPULAR,
        LATEST,
        SEARCH,
    }
}

/** 还原时交给 Compose 的一次性滚动定位目标。 */
data class BrowseScrollRestore(
    val index: Int,
    val offset: Int,
)

object BrowseSourceSnapshotStore {
    private val snapshots = HashMap<Long, BrowseSourceSnapshot>()

    @Synchronized
    fun save(sourceId: Long, snapshot: BrowseSourceSnapshot) {
        snapshots[sourceId] = snapshot
    }

    @Synchronized
    fun get(sourceId: Long): BrowseSourceSnapshot? = snapshots[sourceId]

    @Synchronized
    fun clear(sourceId: Long) {
        snapshots.remove(sourceId)
    }
}
