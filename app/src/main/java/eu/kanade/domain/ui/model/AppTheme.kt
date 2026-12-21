package eu.kanade.domain.ui.model

import dev.icerock.moko.resources.StringResource
import tachiyomi.i18n.MR

enum class AppTheme(val titleRes: StringResource?) {
    DEFAULT(MR.strings.label_default),
    MONET(MR.strings.theme_monet),
    GREEN_APPLE(MR.strings.theme_greenapple),
    STRAWBERRY_DAIQUIRI(MR.strings.theme_strawberrydaiquiri),
    TEALTURQUOISE(MR.strings.theme_tealturquoise),
    TIDAL_WAVE(MR.strings.theme_tidalwave),
    YINYANG(MR.strings.theme_yinyang),
    YOTSUBA(MR.strings.theme_yotsuba),
    MONOCHROME(MR.strings.theme_monochrome),

    // Deprecated：旧紫/蓝紫/热粉主题已从品牌系统退役，titleRes=null
    // 不再出现在主题选择器里，老偏好由 UiPreferences 迁回 DEFAULT。
    CATPPUCCIN(null),
    LAVENDER(null),
    MIDNIGHT_DUSK(null),
    NORD(null),
    TAKO(null),
    TOKYONIGHT(null),
    DARK_BLUE(null),
    HOT_PINK(null),
    BLUE(null),
}
