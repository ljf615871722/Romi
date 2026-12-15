package eu.kanade.presentation.library.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.TachiyomiPreviewTheme
import eu.kanade.presentation.util.relativeTimeSpanString
import eu.kanade.tachiyomi.ui.home.roseLiquidGlass
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Folder

/**
 * p75（Boss 红框）：书架徽章改雾玫瑰液态玻璃 pill。
 * 徽章在 content 记录层内不能真采样（4.6.98 教训），走
 * roseLiquidGlass 静态玻璃面；文字 onPrimaryContainer
 * （默认色板雾玫瑰深字/浅字），纯白/纯黑封面上可读。
 */
@Composable
private fun RoseGlassBadge(text: String) {
    Text(
        text = text,
        modifier = Modifier
            .padding(end = 2.dp)
            .roseLiquidGlass(RoundedCornerShape(percent = 50))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun RoseGlassBadge(imageVector: ImageVector) {
    Icon(
        imageVector = imageVector,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier
            .padding(end = 2.dp)
            .roseLiquidGlass(RoundedCornerShape(percent = 50))
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .size(MaterialTheme.typography.bodySmall.fontSize.value.dp),
    )
}

@Composable
internal fun DownloadsBadge(count: Int) {
    if (count > 0) {
        RoseGlassBadge(text = "$count")
    }
}

@Composable
internal fun UnreadBadge(count: Long) {
    if (count > 0) {
        RoseGlassBadge(text = "$count")
    }
}

@Composable
internal fun LanguageBadge(
    isLocal: Boolean,
    sourceLanguage: String,
) {
    if (isLocal) {
        RoseGlassBadge(imageVector = MaterialSymbols.Rounded.Folder)
    } else if (sourceLanguage.isNotEmpty()) {
        RoseGlassBadge(text = sourceLanguage.uppercase())
    }
}

@Composable
internal fun LastUpdatedBadge(epochMillis: Long?) {
    if (epochMillis == null || epochMillis <= 0L) return
    // 相对时间文案（如“3小时前/昨天/日期”等），同款雾玫瑰玻璃 pill。
    RoseGlassBadge(text = relativeTimeSpanString(epochMillis))
}

/** 自己汉化过的书（有译文缓存）角标，Boss 2026-12-12。 */
@Composable
internal fun TranslatedBadge(hasTranslation: Boolean) {
    if (hasTranslation) {
        RoseGlassBadge(text = "译")
    }
}

@PreviewLightDark
@Composable
private fun BadgePreview() {
    TachiyomiPreviewTheme {
        Column {
            DownloadsBadge(count = 10)
            UnreadBadge(count = 10)
            LanguageBadge(isLocal = true, sourceLanguage = "EN")
            LanguageBadge(isLocal = false, sourceLanguage = "EN")
        }
    }
}
