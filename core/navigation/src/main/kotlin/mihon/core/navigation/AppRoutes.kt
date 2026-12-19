package mihon.core.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute : NavKey

@Serializable
data class DeepLinkRoute(val query: String) : NavKey

@Serializable
data class WebViewRoute(
    val url: String,
    val initialTitle: String? = null,
    val sourceId: Long? = null,
) : NavKey

@Serializable
data class MangaNotesRoute(val mangaId: Long) : NavKey

@Serializable
data class MangaRoute(
    val mangaId: Long,
    val fromSource: Boolean = false,
) : NavKey

// Fork 专属路由：作者页是 P1 新增的 fork 页，上游没有对应路由。
@Serializable
data class AuthorRoute(val author: String) : NavKey

@Serializable
data class TrackInfoDialogRoute(
    val mangaId: Long,
    val mangaTitle: String,
    val sourceId: Long,
) : NavKey

@Serializable
data class GlobalSearchRoute(
    val searchQuery: String = "",
    val extensionFilter: String? = null,
) : NavKey

@Serializable
data object UpcomingRoute : NavKey

@Serializable
data class BrowseSourceRoute(
    val sourceId: Long,
    val listingQuery: String?,
    // 岚漫 4.7.13：书架“返回《xxx》”重建图源列表页时按内存快照还原原页签/筛选/滚动位置。
    val restoreFromSnapshot: Boolean = false,
) : NavKey

@Serializable
data class ExtensionDetailsRoute(val pkgName: String) : NavKey

@Serializable
data object ExtensionFilterRoute : NavKey

@Serializable
data class MigrateMangaRoute(val sourceId: Long) : NavKey

@Serializable
data class MigrateSearchRoute(val mangaId: Long) : NavKey

@Serializable
data class MigrateSourceSearchRoute(
    val currentMangaId: Long,
    val sourceId: Long,
    val query: String?,
) : NavKey

@Serializable
data class MigrationConfigRoute(val mangaIds: List<Long>) : NavKey {
    constructor(mangaId: Long) : this(listOf(mangaId))
}

@Serializable
data class MigrationListRoute(
    val mangaIds: List<Long>,
    val extraSearchQuery: String?,
) : NavKey

@Serializable
data object SourcesFilterRoute : NavKey

@Serializable
data class SourcePreferencesRoute(val sourceId: Long) : NavKey

@Serializable
data object CategoryRoute : NavKey

@Serializable
data object DownloadQueueRoute : NavKey

// 岚漫 4.7.12：「更多」原本是 HomeScreen 的顶层 Tab（TopLevelRoute.More），
// 但底栏只有 4 格，进入 More 时 selectedTabIndex 找不到会兜底成 0（误点亮书架）。
// 现在拆成普通二级页，由根导航 push 进来，返回键/返回箭头直接 pop 回书架。
@Serializable
data object MoreRoute : NavKey

@Serializable
data class NewUpdateRoute(
    val versionName: String,
    val changelogInfo: String,
    val releaseLink: String,
    val downloadLink: String,
    // Fork 专属字段：About 页“下载完成后自动安装”开关的值，上游路由没有它；
    // 由 AboutScreen 检查更新时传入，默认 false。
    val autoInstallOnDownload: Boolean = false,
) : NavKey

@Serializable
data object OnboardingRoute : NavKey

@Serializable
data object StatsRoute : NavKey

@Serializable
data object SupportUsRoute : NavKey

@Serializable
data object AboutRoute : NavKey

@Serializable
data object AppLanguageRoute : NavKey

@Serializable
data object BackupSchemaRoute : NavKey {
    const val TITLE = "Backup file schema"
}

@Serializable
data object ClearDatabaseRoute : NavKey

@Serializable
data object CreateBackupRoute : NavKey

@Serializable
data object DebugInfoRoute : NavKey

@Serializable
data object ExtensionStoresRoute : NavKey

@Serializable
data object OpenSourceLicensesRoute : NavKey

@Serializable
data class RestoreBackupRoute(val uri: String) : NavKey

@Serializable
data object SettingsSearchRoute : NavKey

@Serializable
data object WorkerInfoRoute : NavKey {
    const val TITLE = "Worker info"
}
