package eu.kanade.domain.ui

import android.text.format.DateFormat
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.domain.ui.model.AppTheme
import eu.kanade.domain.ui.model.TabletUiMode
import eu.kanade.domain.ui.model.ThemeMode
import eu.kanade.domain.ui.model.TimeFormat
import logcat.LogPriority
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getEnum
import tachiyomi.core.common.util.system.logcat
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale

@Inject
@SingleIn(AppScope::class)
class UiPreferences(
    preferenceStore: PreferenceStore,
) {

    val themeMode: Preference<ThemeMode> = preferenceStore.getEnum("pref_theme_mode_key", ThemeMode.SYSTEM)

    // 岚漫 v3（2026-12-15）：雾玫瑰是岚漫配色，默认主题固定为 DEFAULT（雾玫瑰色板）。
    // 之前 Android 12+ 默认给 MONET（跟壁纸取色），Boss 手机壁纸取出来是紫色，
    // 导致默认色板换了雾玫瑰但手机上完全没生效（书架/详情仍是紫）。
    val appTheme: Preference<AppTheme> = preferenceStore.getEnum(
        "pref_app_theme",
        AppTheme.DEFAULT,
    )

    // 老用户（含 Boss）手机里可能已经存了旧的默认 MONET：一次性迁回 DEFAULT（雾玫瑰）。
    // 之后用户在设置里主动选 Monet 不会被反复覆盖。
    private val themeRoseMigrated: Preference<Boolean> =
        preferenceStore.getBoolean("pref_theme_rose_migrated_v1", false)

    // 旧紫/蓝紫/热粉主题已退役（titleRes=null）：已存过这些主题的老用户
    // 一次性迁回 DEFAULT 雾玫瑰，避免升级后仍停在旧色板。
    private val themeLegacyRetiredMigrated: Preference<Boolean> =
        preferenceStore.getBoolean("pref_theme_legacy_retired_v1", false)

    init {
        if (!themeRoseMigrated.get()) {
            if (appTheme.get() == AppTheme.MONET) {
                appTheme.set(AppTheme.DEFAULT)
            }
            themeRoseMigrated.set(true)
        }
        if (!themeLegacyRetiredMigrated.get()) {
            if (appTheme.get().titleRes == null) {
                appTheme.set(AppTheme.DEFAULT)
            }
            themeLegacyRetiredMigrated.set(true)
        }
    }

    val themeDarkAmoled: Preference<Boolean> = preferenceStore.getBoolean("pref_theme_dark_amoled_key", false)

    // 4.7.73：性能开关——关闭实时玻璃模糊/折射，改用静态磨砂面，降低 GPU 占用。
    val reduceGlassEffects: Preference<Boolean> = preferenceStore.getBoolean("pref_reduce_glass_effects_key", false)

    val relativeTime: Preference<Boolean> = preferenceStore.getBoolean("relative_time_v2", true)

    val dateFormat: Preference<String> = preferenceStore.getString("app_date_format", "")

    val timeFormat: Preference<TimeFormat> = preferenceStore.getEnum("app_time_format", TimeFormat.FOLLOW_LANGUAGE)

    val tabletUiMode: Preference<TabletUiMode> = preferenceStore.getEnum("tablet_ui_mode", TabletUiMode.AUTOMATIC)

    val imagesInDescription: Preference<Boolean> = preferenceStore.getBoolean("pref_render_images_description", true)

    companion object {
        fun dateFormat(format: String, locale: Locale): DateTimeFormatter = when (format) {
            "" -> DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale)
            else -> DateTimeFormatter.ofPattern(format, locale)
        }

        fun timeFormat(timeFormat: TimeFormat, locale: Locale, is24HourSystem: Boolean): DateTimeFormatter {
            val use24Hours = when (timeFormat) {
                TimeFormat.FOLLOW_LANGUAGE -> {
                    return DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
                }

                TimeFormat.FOLLOW_SYSTEM -> is24HourSystem
                TimeFormat.HOURS_24 -> true
                TimeFormat.HOURS_12 -> false
            }

            val skeleton = if (use24Hours) "Hm" else "hm"
            val pattern = DateFormat.getBestDateTimePattern(locale, skeleton)
            return try {
                DateTimeFormatter.ofPattern(pattern, locale)
            } catch (e: IllegalArgumentException) {
                val fallbackPattern = if (use24Hours) "HH:mm" else "h:mm a"
                logcat(LogPriority.ERROR, e) {
                    "Failed to apply best pattern ('$pattern'), falling back to '$fallbackPattern'"
                }
                DateTimeFormatter.ofPattern(fallbackPattern, locale)
            }
        }

        fun dateTimeFormat(
            dateFormat: String,
            timeFormat: TimeFormat,
            locale: Locale,
            is24HourSystem: Boolean,
        ): DateTimeFormatter {
            return DateTimeFormatterBuilder()
                .append(dateFormat(dateFormat, locale))
                .appendLiteral(' ')
                .append(timeFormat(timeFormat, locale, is24HourSystem))
                .toFormatter(locale)
        }
    }
}
