package eu.kanade.presentation.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import tachiyomi.presentation.core.theme.RomiCoreTokens

/**
 * 岚漫设计系统 v2（2026-12-15）：唯一 token 入口。
 *
 * 规范文档见 TRAE-NOTES.md「岚漫设计规范 v1」。这里集中放：
 * - 间距（4 / 8 / 12 / 16 / 24 / 32）
 * - 形状（卡片 16 / 封面 12 / 弹窗 28 / 按钮芯片胶囊全圆 / 小标签 8 / 输入框 12）
 * - 尺寸（触控区 44、芯片图标 18）
 * - 动效（按压 90/140ms、Tab 淡入 200ms、轻反馈 120ms）
 * - 雾玫瑰色板与玻璃透明度、品牌/功能色
 *
 * 旧入口 [GlassTokens] / [BookshelfTokens] 的值改为引用本对象，调用方无需改；
 * 新代码只允许引用本对象或 MaterialTheme.colorScheme，禁止直接写 Color(0xFF...)。
 */
object RomiTokens {

    object Spacing {
        val ExtraSmall = RomiCoreTokens.Spacing.ExtraSmall
        val Small = RomiCoreTokens.Spacing.Small
        val Medium = RomiCoreTokens.Spacing.Medium
        val Large = RomiCoreTokens.Spacing.Large
        val ExtraLarge = RomiCoreTokens.Spacing.ExtraLarge
        val Huge = RomiCoreTokens.Spacing.Huge
    }

    object Radius {
        val Label = RomiCoreTokens.Radius.Label
        val Input = RomiCoreTokens.Radius.Input
        val Cover = RomiCoreTokens.Radius.Cover
        val Card = RomiCoreTokens.Radius.Card
        val Dialog = RomiCoreTokens.Radius.Dialog

        val CardShape = RomiCoreTokens.Radius.CardShape
        val CoverShape = RomiCoreTokens.Radius.CoverShape
        val DialogShape = RomiCoreTokens.Radius.DialogShape
        val PillShape = RomiCoreTokens.Radius.PillShape
        val CircleShape = RomiCoreTokens.Radius.CircleShape
    }

    object Sizing {
        /** 规范 §4：触控区 ≥44dp（视觉尺寸可以更小）。 */
        val TouchTargetMin = 44.dp
        val ChipIcon = 18.dp
        val ChipHeight = 32.dp
        val TopBarAction = 48.dp
        val OverlayButton = 40.dp
        val IconMedium = 22.dp
    }

    object Border {
        val Hairline = RomiCoreTokens.Border.Hairline
        val Thin = RomiCoreTokens.Border.Thin
        val OutlineAlpha = RomiCoreTokens.Border.OutlineAlpha
    }

    /**
     * 动效 token（M4，Boss 2026-12-15 21:14 定）：
     *
     * 一、三档固定时长——只给非按压的过渡用：
     * - [InstantMs] 120ms：小状态切换（开关、芯片选中、小图标态变化）。
     * - [StandardMs] 200ms：常规过渡（页签淡入淡出、列表/内容显隐）。
     * - [EmphasizedMs] 300ms：大过渡（弹窗、底部面板、列表展开）。
     *
     * 二、按压反馈是明确例外，不归入上面三档：
     * - [PressInMs] 90ms / [PressOutMs] 140ms 只由 `RosePressIndication` 使用；
     *   别把它当“即时档”或拿去套别的过渡。
     *
     * 三、底栏指示器不是固定时长：`DampedDragAnimation` / `LiquidBottomTabs`
     *    走弹簧回弹（spring），已验收，禁止为了套档位改成 tween。
     */
    object Motion {
        const val InstantMs = 120
        const val StandardMs = 200
        const val EmphasizedMs = 300

        // 4.7.75：系统明暗切换专用过渡（比常规换主题更慢更柔，覆盖整屏表面色）。
        const val SystemDarkMs = 420

        // 按压反馈专用（例外，不参与三档）
        const val PressInMs = 90
        const val PressOutMs = 140

        /**
         * 玻璃场景各自的弹簧语义。每组服务一种光学/交互角色，参数保持原值，
         * 不合并成一套“万能弹簧”，也不纳入上面的固定时长档位。
         */
        object GlassDialog {
            const val DialogEnterDamping = 0.8f
            const val DialogEnterStiffness = 380f
            const val SheetEnterDamping = 0.82f
            const val SheetEnterStiffness = 380f
            const val SheetReturnDamping = 0.82f
            const val SheetReturnStiffness = 380f
        }

        object GlassTopBar {
            const val CapsuleSelectedDamping = 0.9f
            const val CapsuleSelectedStiffness = 600f
            const val BubbleFadeDamping = 0.6f
            const val BubbleFadeStiffness = 400f
        }

        object GlassMenu {
            const val ExpandDamping = 0.82f
            const val ExpandStiffness = 350f
            const val DismissDamping = 0.92f
            const val DismissStiffness = 520f
        }

        object GlassBottomBar {
            const val IndicatorDamping = 1f
            const val IndicatorStiffness = 1000f
            const val VelocityDamping = 0.5f
            const val VelocityStiffness = 300f
            const val PressDamping = 1f
            const val PressStiffness = 1000f
            const val ScaleXDamping = 0.6f
            const val ScaleXStiffness = 250f
            const val ScaleYDamping = 0.7f
            const val ScaleYStiffness = 250f
            const val HighlightDamping = 0.5f
            const val HighlightStiffness = 300f
            const val OffsetDamping = 1f
            const val OffsetStiffness = 300f
            const val OffsetVisibilityThreshold = 0.5f

            // 方案 C 液态玻璃气泡（1.2.5）：拉伸量由「距目标的页签数 + 速度」驱动。
            const val BubbleStretchMax = 0.34f
            const val BubbleStretchPerTab = 0.11f
            const val BubbleStretchPerVelocity = 0.035f
            const val BubbleTrailOpacity = 0.55f
        }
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

    // ── 交互反馈透明度 ──
    const val PressAlpha = 0.10f

    // ── 品牌与功能色（只有 token 层允许出现固定色值） ──
    // 岚漫 Romi 品牌语言手册 05 视觉语言：雾玫瑰 / 奶白 / 深梅紫 / 墨梅紫 / 雾面浅粉。
    // 用于 LOGO、启动页、品牌头图等品牌面；正文与控件仍走上面的无障碍雾玫瑰阶梯。
    val BrandMistRose = Color(0xFFEFA9AB)
    val BrandCream = Color(0xFFFDF0DD)
    val BrandPlum = Color(0xFF884862)
    val BrandPlumDeep = Color(0xFF4A2538)
    val BrandMistPink = Color(0xFFF7DEDC)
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
