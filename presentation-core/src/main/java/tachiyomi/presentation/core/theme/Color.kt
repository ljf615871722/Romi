package tachiyomi.presentation.core.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * 枫漫 v3（2026-12-15 书架重做）：强调色统一到雾玫瑰。
 *
 * 旧版 V4.7 把这里写死成品牌紫（浅 #6D41C8 / 深 #C9B8F0），默认色板换雾玫瑰后
 * 这批硬编码没跟着走，书架筛选激活等地方还是紫的。现在直接取主题主色 primary，
 * 默认色板下就是雾玫瑰（浅 #9E5563 / 深 #E3B7BC），其他可选主题也自动跟随主色。
 */
val ColorScheme.active: Color
    @Composable
    get() = primary
