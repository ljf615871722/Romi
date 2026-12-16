package eu.kanade.domain.source.service

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.domain.source.interactor.SetMigrateSorting
import eu.kanade.tachiyomi.util.system.LocaleHelper
import mihon.domain.extension.model.ContentWarning
import mihon.domain.migration.models.MigrationFlag
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getEnum
import tachiyomi.core.common.preference.getEnumSet
import tachiyomi.core.common.preference.getLongArray
import tachiyomi.domain.library.model.LibraryDisplayMode

@Inject
@SingleIn(AppScope::class)
class SourcePreferences(
    preferenceStore: PreferenceStore,
) {
    // 保存引用供成员函数使用：Kotlin 的无 val 构造参数只能在属性初始化器/init 中访问，
    // savedSearches() 是成员函数，不能直接引用 preferenceStore。
    private val store = preferenceStore

    val sourceDisplayMode: Preference<LibraryDisplayMode> = preferenceStore.getObjectFromString(
        "pref_display_mode_catalogue",
        LibraryDisplayMode.default,
        LibraryDisplayMode.Serializer::serialize,
        LibraryDisplayMode.Serializer::deserialize,
    )

    val enabledLanguages: Preference<Set<String>> = preferenceStore.getStringSet(
        "source_languages",
        LocaleHelper.getDefaultEnabledLanguages(),
    )

    val disabledSources: Preference<Set<String>> = preferenceStore.getStringSet("hidden_catalogues", emptySet())

    val incognitoExtensions: Preference<Set<String>> = preferenceStore.getStringSet("incognito_extensions", emptySet())

    val pinnedSources: Preference<Set<String>> = preferenceStore.getStringSet("pinned_catalogues", emptySet())

    // 新增：已保存搜索，按「来源 ID」隔离存储。每条内容为「名称 + 分隔符 + 查询词 + 分隔符 + 编码后的筛选条件」。
    // \u001F 已在 SavedSearchCodec 中用作字段分隔符，这里沿用；Preference<StringSet> 只存字符串，
    // 因此查询词与筛选条件都做 URL 编码，避免分隔符和中文被误解析。
    fun savedSearchesKey(sourceId: Long): String = "pref_saved_searches_$sourceId"

    fun savedSearches(sourceId: Long): Preference<Set<String>> = store.getStringSet(
        savedSearchesKey(sourceId),
        emptySet<String>(),
    )

    // p48 关键词屏蔽：全局一份（不按来源隔离），重启保留。
    // 规则每条编码为「模式 + 分隔符 + 词」，见 KeywordRule。
    val keywordBlockEnabled: Preference<Boolean> = preferenceStore.getBoolean(
        "browse_keyword_block_enabled",
        true,
    )

    val keywordBlockRules: Preference<Set<String>> = preferenceStore.getStringSet(
        "browse_keyword_block_rules",
        emptySet(),
    )

    // 4.7.14 深度标签屏蔽：列表分页层先查详情标签再判断，默认开。
    val keywordBlockDeepEnabled: Preference<Boolean> = preferenceStore.getBoolean(
        "browse_keyword_block_deep_enabled",
        true,
    )

    val lastUsedSource: Preference<Long> = preferenceStore.getLong(
        Preference.appStateKey("last_catalogue_source"),
        -1,
    )

    val enabledContentWarnings: Preference<Set<ContentWarning>> = preferenceStore.getEnumSet(
        "enabled_content_warnings",
        setOf(ContentWarning.SAFE, ContentWarning.MIXED, ContentWarning.NSFW),
    )

    val applyContentWarningsToInstalled: Preference<Boolean> = preferenceStore.getBoolean(
        "apply_content_warnings_to_installed",
        true,
    )

    val migrationSortingMode: Preference<SetMigrateSorting.Mode> = preferenceStore.getEnum(
        "pref_migration_sorting",
        SetMigrateSorting.Mode.ALPHABETICAL,
    )

    val migrationSortingDirection: Preference<SetMigrateSorting.Direction> = preferenceStore.getEnum(
        "pref_migration_direction",
        SetMigrateSorting.Direction.ASCENDING,
    )

    val hideInLibraryItems: Preference<Boolean> = preferenceStore.getBoolean("browse_hide_in_library_items", false)

    val extensionRepos: Preference<Set<String>> = preferenceStore.getStringSet("extension_repos", emptySet())

    val extensionUpdatesCount: Preference<Int> = preferenceStore.getInt("ext_updates_count", 0)

    val trustedExtensions: Preference<Set<String>> = preferenceStore.getStringSet(
        Preference.appStateKey("trusted_extensions"),
        emptySet(),
    )

    val globalSearchFilterState: Preference<Boolean> = preferenceStore.getBoolean(
        Preference.appStateKey("has_filters_toggle_state"),
        false,
    )

    // V4.5 全局搜索优化：最近搜索词（新→旧，'|' 分隔，最多 20 条）
    val globalSearchHistory: Preference<String> = preferenceStore.getString(
        Preference.appStateKey("global_search_history"),
        "",
    )

    // V4.5 全局搜索优化：排序 0=默认 1=结果数 2=源名
    val globalSearchSortMode: Preference<Int> = preferenceStore.getInt(
        Preference.appStateKey("global_search_sort_mode"),
        0,
    )

    // V4.5 全局搜索优化：按标题跨源合并去重
    val globalSearchGroupByTitle: Preference<Boolean> = preferenceStore.getBoolean(
        Preference.appStateKey("global_search_group_by_title"),
        false,
    )

    // V4.6.21：全局搜索取源范围（J2K onlySearchPinned 的同款行为）：true 只搜置顶源，false 搜全部启用源（默认）
    val globalSearchOnlyPinned: Preference<Boolean> = preferenceStore.getBoolean(
        Preference.appStateKey("global_search_only_pinned"),
        false,
    )

    val migrationSources: Preference<List<Long>> = preferenceStore.getLongArray("migration_sources", emptyList())

    val migrationFlags: Preference<Set<MigrationFlag>> = preferenceStore.getObjectFromInt(
        key = "migration_flags",
        defaultValue = MigrationFlag.entries.toSet(),
        serializer = { MigrationFlag.toBit(it) },
        deserializer = { value: Int -> MigrationFlag.fromBit(value) },
    )

    val migrationDeepSearchMode: Preference<Boolean> = preferenceStore.getBoolean("migration_deep_search", false)

    val migrationPrioritizeByChapters: Preference<Boolean> = preferenceStore.getBoolean(
        "migration_prioritize_by_chapters",
        false,
    )

    val migrationHideUnmatched: Preference<Boolean> = preferenceStore.getBoolean("migration_hide_unmatched", false)

    val migrationHideWithoutUpdates: Preference<Boolean> = preferenceStore.getBoolean(
        "migration_hide_without_updates",
        false,
    )
}
