package eu.kanade.presentation.theme.colorscheme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Colors for Default theme — 岚漫 v3「雾玫瑰」版（2026-12-15 书架块同步）
 *
 * 旧品牌紫（浅 #6D41C8 / 深 #C9B8F0）按 v3 规范全面退役，默认色板
 * 全角色换雾玫瑰（偏灰高级、不艳俗），与 GlassTokens.Rose* 同源；
 * 中性奶油/深灰阶梯不变。Lavender 可选主题与 Monet 不动。
 * 默认色板变更会让其他页面点缀色一并变玫瑰，布局不重构。
 *
 * Key colors（浅色，对比度实测）
 * Primary   #9E5563  雾玫瑰，白字 5.34:1，奶油底 #F4F1EA 上 4.73:1
 * Container #F3DEE0 + #5C2E36，8.60:1
 * Secondary #8A6D6B  玫瑰灰褐，白字 4.69:1（未读/次要）
 * Tertiary  #8C4653  深一档玫瑰，白字 6.74:1（已下载徽章）
 * Background #F4F1EA 奶油米，不变
 *
 * Key colors（深色）
 * Primary   #E3B7BC  雾粉，深底上 10.21:1，onPrimary #4A2129 7.64:1
 * Container #6E3B44 + #F6E3E5，7.18:1
 * Secondary #C9A9A4 / Tertiary #D8A7AD
 * Background #171512 不变
 */
internal object TachiyomiColorScheme : BaseColorScheme() {

    override val darkScheme = darkColorScheme(
        primary = Color(0xFFE3B7BC),
        onPrimary = Color(0xFF4A2129),
        primaryContainer = Color(0xFF6E3B44),
        onPrimaryContainer = Color(0xFFF6E3E5),
        inversePrimary = Color(0xFF9E5563),
        secondary = Color(0xFFC9A9A4), // Unread badge
        onSecondary = Color(0xFF3A2624), // Unread badge text
        secondaryContainer = Color(0xFF4E3733), // Navigation bar selector pill & pro
        onSecondaryContainer = Color(0xFFF0DDD9), // Navigation bar selector icon
        tertiary = Color(0xFFD8A7AD), // Downloaded badge
        onTertiary = Color(0xFF402228), // Downloaded badge text
        tertiaryContainer = Color(0xFF5C323A),
        onTertiaryContainer = Color(0xFFF6E3E5),
        background = Color(0xFF171512),
        onBackground = Color(0xFFEDE9E1),
        surface = Color(0xFF171512),
        onSurface = Color(0xFFEDE9E1),
        surfaceVariant = Color(0xFF2E2A25), // Navigation bar background (ThemePrefWidget)
        onSurfaceVariant = Color(0xFFBFB9AC),
        surfaceTint = Color(0xFFE3B7BC),
        inverseSurface = Color(0xFFE9E3DA),
        inverseOnSurface = Color(0xFF2A2722),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        outline = Color(0xFFBFB9AC),
        outlineVariant = Color(0xFF6B655B),
        surfaceContainerLowest = Color(0xFF1B1916),
        surfaceContainerLow = Color(0xFF24211D),
        surfaceContainer = Color(0xFF2E2A25), // Navigation bar background
        surfaceContainerHigh = Color(0xFF34302A),
        surfaceContainerHighest = Color(0xFF3A352F),
    )

    override val lightScheme = lightColorScheme(
        primary = Color(0xFF9E5563),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFF3DEE0),
        onPrimaryContainer = Color(0xFF5C2E36),
        inversePrimary = Color(0xFFE3B7BC),
        secondary = Color(0xFF8A6D6B), // Unread badge
        onSecondary = Color(0xFFFFFFFF), // Unread badge text
        secondaryContainer = Color(0xFFEFE0DC), // Navigation bar selector pill & progress indicator (remaining)
        onSecondaryContainer = Color(0xFF4A3532), // Navigation bar selector icon
        tertiary = Color(0xFF8C4653), // Downloaded badge
        onTertiary = Color(0xFFFFFFFF), // Downloaded badge text
        tertiaryContainer = Color(0xFFF3DEE0),
        onTertiaryContainer = Color(0xFF5C2E36),
        background = Color(0xFFF4F1EA),
        onBackground = Color(0xFF111111),
        surface = Color(0xFFF4F1EA),
        onSurface = Color(0xFF111111),
        surfaceVariant = Color(0xFFE8E3D8), // Navigation bar background (ThemePrefWidget)
        onSurfaceVariant = Color(0xFF59544B),
        surfaceTint = Color(0xFF9E5563),
        inverseSurface = Color(0xFF302D29),
        inverseOnSurface = Color(0xFFF4F1EA),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
        outline = Color(0xFF59544B),
        outlineVariant = Color(0xFFCFCAC0),
        surfaceContainerLowest = Color(0xFFFAF7F0),
        surfaceContainerLow = Color(0xFFF8F5EE),
        surfaceContainer = Color(0xFFF0ECE2), // Navigation bar background
        surfaceContainerHigh = Color(0xFFE8E3D8),
        surfaceContainerHighest = Color(0xFFE0DBCF),
    )
}
