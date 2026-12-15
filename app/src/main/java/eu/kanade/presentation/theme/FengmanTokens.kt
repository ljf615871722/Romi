package eu.kanade.presentation.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * 枫漫设计系统 v2（2026-12-15）：唯一 token 入口。
 *
 * 规范文档见 TRAE-NOTES.md「枫漫设计规范 v1」。这里集中放：
 * - 间距（4 / 8 / 12 / 16 / 24 / 32）
 * - 形状（卡片 16 / 封面 12 / 弹窗 28 / 按钮芯片胶囊全圆 / 小标签 8 / 输入框 12）
 * - 尺寸（触控区 44、芯片图标 18）
 * - 动效（按压 90/140ms、Tab 淡入 200ms、轻反馈 120ms）
 * - 雾玫瑰色板与玻璃透明度、品牌/功能色
 *
 * 旧入口 [GlassTokens] / [BookshelfTokens] 的值改为引用本对象，调用方无需改；
 * 新代码只允许引用本对象或 MaterialTheme.colorScheme，禁止直接写 Color(0xFF...)。
 */
object FengmanTokens {

    object Spacing {
        val ExtraSmall = 4.dp
        val Small = 8.dp
        val Medium = 12.dp
        val Large = 16.dp
        val ExtraLarge = 24.dp
        val Huge = 32.dp
    }

    object Radius {
        val Label = 8.dp
        val Input = 12.dp
        val Cover = 12.dp
        val Card = 16.dp
        val Dialog = 28.dp

        val CardShape = RoundedCornerShape(Card)
        val CoverShape = RoundedCornerShape(Cover)
        val DialogShape = RoundedCornerShape(Dialog)
        val PillShape = RoundedCornerShape(percent = 50)
        val CircleShape = CircleShape
    }

    object Sizing {
        /** 规范 §4：触控区 ≥44dp（视觉尺寸可以更小）。 */
        val TouchTargetMin = 44.dp
        val ChipIcon = 18.dp
        val ChipHeight = 32.dp
        val TopBarAction = 48.dp
    }

    object Border {
        val Hairline = 0.5.dp
        val Thin = 1.dp
        const val OutlineAlpha = 0.5f
    }

    object Motion {
        const val PressInMs = 90
        const val PressOutMs = 140
        const val FeedbackMs = 120
        const val TabFadeMs = 200
        const val StandardMs = 200
    }

    // ── 雾玫瑰色板（默认主题 TachiyomiColorScheme 同源） ──
    val RosePrimary = Color(0xFF9E5563)
    val RoseOnPrimary = Color(0xFFFFFFFF)
    val RosePrimaryDark = Color(0xFFE3B7BC)
    val RoseOnPrimaryDark = Color(0xFF4A2129)
    val RoseContainer = Color(0xFFF3DEE0)
    val RoseContainerDark = Color(0xFF6E3B44)
    val RoseOnContainer = Color(0xFF5C2E36)
    val RoseOnContainerDark = Color(0xFFF6E3E5)
    val RoseIconLight = Color(0xFF8C4653)
    val RoseIconDark = Color(0xFFE3B7BC)

    // ── 玻璃配方透明度 ──
    const val RoseGlassAlphaLight = 0.85f
    const val RoseGlassAlphaDark = 0.88f
    const val RoseGlassHighlightAlphaLight = 0.38f
    const val RoseGlassHighlightAlphaDark = 0.22f
    const val RoseGlassMistAlpha = 0.18f
    const val PressAlpha = 0.10f

    // ── 品牌与功能色（只有 token 层允许出现固定色值） ──
    val BrandInk = Color(0xFF14131A)
    val CoverPlaceholder = Color(0x1F888888)
    val CoverScrim = Color(0xAA000000)
    val StatusSuccess = Color(0xFF4CAF50)

    // 阅读器点击区域示意色（半透明覆盖，非主题色）
    val ReaderZoneMenu = Color(0xCC95818D)
    val ReaderZonePrev = Color(0xCCFF7733)
    val ReaderZoneNext = Color(0xCC84E296)
    val ReaderZoneLeft = Color(0xCC7D1128)
    val ReaderZoneRight = Color(0xCCA6CFD5)
}
