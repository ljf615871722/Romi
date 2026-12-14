package eu.kanade.presentation.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp

/**
 * 枫漫 V4.7：全 App 统一的形状 + 字阶（单点注入，所有页面自动生效）。
 *
 * 形状（V4.6.18 圆润弧度，取代 V4.2「墨卷」方角）：extraSmall 8dp / small 12dp /
 * medium 16dp / large 24dp / extraLarge 32dp。只有底栏胶囊在 HomeScreen 里
 * 用 RoundedCornerShape 显式覆盖。
 */
internal val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/**
 * 字阶规范（全 App 只用下面这几级，不再出现宋体/黑体混排）：
 *
 * - headlineSmall 28/34 Bold      页面大标题（书架「书架 2065」、更多页刊头）
 * - titleLarge    22/28 SemiBold  顶栏 / 页面标题
 * - titleMedium   16/22 SemiBold  条目主标题、设置项标题、分类名
 * - titleSmall    14/20 Medium    次级条目标题
 * - bodyLarge     16/22 Normal    长正文
 * - bodyMedium    14/20 Normal    正文 / 描述（默认正文级）
 * - bodySmall     12/16 Normal    辅助说明、时间戳、副标题
 * - labelLarge    14/18 Medium    按钮文字
 * - labelMedium   12/16 Medium    标签 / 底栏 tab 文字（选中时加 Bold）
 * - labelSmall    11/14 Medium    徽章数字、极小标注
 *
 * V4.7 关键改动：去掉 headlineSmall / titleLarge 上的 FontFamily.Serif。
 * 宋体刊头 + 黑体正文是「风格不统一」的元凶之一；现在全 App 统一系统无衬线，
 * 只靠字号和字重建立层级。不引入任何新字体文件。
 */
internal val AppTypography = Typography().run {
    copy(
        headlineSmall = headlineSmall.copy(
            fontSize = 28.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.Bold,
        ),
        titleLarge = titleLarge.copy(
            fontSize = 22.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        titleMedium = titleMedium.copy(
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        titleSmall = titleSmall.copy(
            fontSize = 14.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Medium,
        ),
        bodyLarge = bodyLarge.copy(
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.Normal,
        ),
        bodyMedium = bodyMedium.copy(
            fontSize = 14.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Normal,
        ),
        bodySmall = bodySmall.copy(
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Normal,
        ),
        labelLarge = labelLarge.copy(
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
        ),
        labelMedium = labelMedium.copy(
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
        ),
        labelSmall = labelSmall.copy(
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Medium,
        ),
    )
}

/**
 * 枫漫 v3 规范（2026-12-14）：液态玻璃 token + 雾玫瑰主色。
 * 第一块只落底栏用到的值；顶栏/弹窗后续分期再补，不提前散写。
 * 自然档（默认）：tint 取偏实一侧保对比度（极端纯黑/纯白封面验收 ≥4.5:1，
 * 测算见 translate-p51/NOTES.md），折射/高光保通透感。
 */
internal object GlassTokens {
    // 底栏样机缩小版尺寸（Boss 看过）：栏高 58 / 左右边距 26 / 指示器 50（p57 Dinggao 对照静止 48→50，泡/栏高比 0.86）。
    val BottomBarHeight = 58.dp
    val BottomBarHorizontalMargin = 26.dp
    val BottomBarBottomMargin = 12.dp
    val BottomBarIndicatorHeight = 50.dp

    // p52 对标 vivo 相册底栏：通透优先。饱和 1.6（深色 1.45）→ 模糊 4dp
    //（p51 的 8dp 把封面糊成奶）→ lens 折射 29dp + 边缘色散 0.18（p57 Dinggao ±12% 克制档，原 0.35 偏重） + rim 高光。
    // tint 浅 0.45 / 深 0.55（p51 为 0.65/0.75，Boss 实测偏奶、与 vivo 差距大）；
    // 可读性靠文字光晕 + 选中深玫瑰字兜底，不再靠加奶。极端纯黑/纯白封面
    // 未选中对比度低于 4.5（见 translate-p52/NOTES.md 测算），是通透的取舍。
    const val BottomBarSaturationLight = 1.6f
    const val BottomBarSaturationDark = 1.45f
    val BottomBarBlur = 4.dp
    val BottomBarRefraction = 29.dp
    const val BottomBarChromaticAberration = 0.18f
    const val BottomBarTintAlphaLight = 0.45f
    const val BottomBarTintAlphaDark = 0.55f
    // 指示器改透明玻璃泡（vivo 式）：玫瑰雾只透一层，不再是实色片。
    const val BottomBarIndicatorAlphaLight = 0.45f
    const val BottomBarIndicatorAlphaDark = 0.55f
    // 拖动时指示器鼓起倍率（静止按压 1.393，拖动再放大一档跟手）。
    const val BottomBarDragBloomScale = 1.52f

    // 雾玫瑰（偏灰高级，不艳俗；旧紫退役，底栏范围内先行）。
    val RosePrimary = Color(0xFF9E5563)
    val RosePrimaryDark = Color(0xFFE3B7BC)
    val RoseContainer = Color(0xFFF3DEE0)
    val RoseContainerDark = Color(0xFF6E3B44)
    val RoseOnContainer = Color(0xFF5C2E36)
    val RoseOnContainerDark = Color(0xFFF6E3E5)
    // 选中图标彩色（vivo 选中变彩色）：浅色用深一档玫瑰保对比，深色用浅玫瑰。
    val RoseIconLight = Color(0xFF8C4653)
    val RoseIconDark = Color(0xFFE3B7BC)
}
