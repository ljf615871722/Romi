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
    extraSmall = RoundedCornerShape(FengmanTokens.Radius.Label),
    small = RoundedCornerShape(FengmanTokens.Radius.Input),
    medium = RoundedCornerShape(FengmanTokens.Radius.Card),
    large = RoundedCornerShape(FengmanTokens.Spacing.ExtraLarge),
    extraLarge = RoundedCornerShape(FengmanTokens.Spacing.Huge),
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
 * p59 起底栏玻璃配方在 Kyant 官方组件内；p72 把配方抽成
 * LiquidGlass* token，底栏 / 顶栏胶囊 / 溢出菜单共用。
 */
internal object GlassTokens {
    // p59（B 方案）：底栏 = Kyant 官方 LiquidBottomTabs 移植，
    // 栏高 58 / 指示器 50（官方 64/56 等比）/ 左右边距 26；
    // 玻璃配方（vibrancy/blur/lens/高光）p72 起抽到下面
    // LiquidGlass* 单点维护，旧形变参数（饱和/折射/色散/tint/
    // 指示器 alpha/bloom）随三引擎接线一并删除。
    val BottomBarHeight = 58.dp
    val BottomBarHorizontalMargin = 26.dp
    val BottomBarBottomMargin = 12.dp
    val BottomBarIndicatorHeight = 50.dp

    // p60（整站改版第二块）：玻璃顶栏，Kyant 单引擎，与底栏
    // 共用 HomeScreen 一份内容采样。磨砂主导保标题可读
    // （规范 §4.2：模糊 20-24 / 折射 8-16 / tint 0.55 起点；
    // 深色 tint 提到 0.70，纯白封面下文字对比度才过 4.5）。
    val TopBarBlur = 20.dp
    val TopBarLens = 12.dp
    val TopBarTintAlphaLight = 0.55f
    val TopBarTintAlphaDark = 0.70f
    // p72d：顶栏底边雾玫瑰发丝线已按 Boss 要求删除，
    // 顶栏只留玻璃自身中性高光。
    // p71（Boss：右上按钮改 vivo 相册式玻璃胶囊组，尺寸
    // 适合枫漫不照搬相册大胶囊）：胶囊高 48 与 IconButton
    // 触摸区同高、图标 24 不放大。
    // p72 验收修正：胶囊高 48，lens 24 等于半高折射夸张，
    // 收到 10dp（8-12 区间）；blur 仍与底栏同 8dp。
    val TopBarCapsuleHeight = 48.dp
    val TopBarCapsuleBlur = 8.dp
    val TopBarCapsuleLens = 10.dp
    // 4.7.22：LiquidGlassTintAlpha 调给底栏（0.6），顶栏胶囊显式保留 0.4 不受影响。
    val TopBarCapsuleTintAlpha = 0.4f

    // p72（Boss：胶囊/菜单质感要跟底栏一致）：玻璃配方抽成
    // 一份 token，三处共用同一 tint 色（FAFAFA/121212）；
    // 胶囊用 Kyant 默认高光，菜单因 overscan 在裁剪形上画
    // 同款顶部高光 + 雾玫瑰描边。tint alpha 按场景分档：
    // 底栏 0.6（4.7.22 磨砂调参，顶栏胶囊另用 TopBarCapsuleTintAlpha 0.4）；
    // 菜单小字密，另给 0.82/0.86 保对比度。
    val LiquidGlassTintLight = Color(0xFFFAFAFA)
    val LiquidGlassTintDark = Color(0xFF121212)
    // 4.7.22 底栏磨砂调参（spec 20261216 第一步）：blur 8->18dp、
    // tint alpha 0.4->0.6，让底栏后面的密集文字糊成色块不抢字；
    // 顶栏胶囊/书架胶囊各自传显式 TopBarCapsuleBlur，不受本组影响。
    val LiquidGlassTintAlpha = 0.6f
    val LiquidGlassBlur = 18.dp
    val LiquidGlassLens = 24.dp

    fun liquidGlassContainerColor(isLightTheme: Boolean): Color =
        (if (isLightTheme) LiquidGlassTintLight else LiquidGlassTintDark)
            .copy(alpha = LiquidGlassTintAlpha)

    fun liquidGlassTintColor(isLightTheme: Boolean): Color =
        if (isLightTheme) LiquidGlassTintLight else LiquidGlassTintDark

    // p63（整站改版第三块）：玻璃弹窗/菜单。规范 §4.2 弹窗
    // 模糊 16-24 / 折射 12-20 / tint 0.55-0.70 指同窗采样面；
    // Dialog/Popup 是独立窗口，跨窗采 contentBackdrop 坐标
    // 不成立（localPositionOf 跨根抛错，对照实现需 try/catch
    // 兜底），强采有闪退风险。故弹窗窗内走 §4.6 降级面：
    // tint 0.68/0.78 压在窗口模糊上（透色不透形）（无模糊采样时低
    // alpha 会透出锐利内容吃字），rim 高光 + 顶部高光 +
    // 雾玫瑰发丝线给玻璃感（vivo 相册菜单参考：大圆角
    // 强透白、发丝分隔线、字清晰，Boss 2026-12-15 图）；
    // 同窗浮层走 glassDialogSurface
    // Kyant 真采样（blur/lens 下值）。长文本/阅读设置实色，
    // 不读本组（Boss 2026-12-14 定）。
    val DialogBlur = 18.dp
    val DialogLens = 8.dp
    val DialogTintAlphaLight = 0.85f
    val DialogTintAlphaDark = 0.88f
    // 菜单面积小、压锐利内容，tint 再实一档保字。
    val MenuTintAlpha = 0.88f
    // p65 菜单 overlay 化同窗 Kyant 真采样（透色不透形）：
    // 有真模糊压形；无 host 的屏仍走上面 0.88 降级面。
    // p72 验收修正：菜单 tint 色与底栏/胶囊相同（FAFAFA/121212），
    // 但 alpha 单独回 0.82/0.86 保字（小字密，规范 4.5:1）；
    // blur 18dp；lens 关（24dp 折射环会在菜单边缘再描一圈）；
    // overscan 28dp 把 blur 衰减带推出裁剪外，采样形与裁剪形
    // 同心（外圆角 = 内圆角 + overscan），底弧完整。
    // 尺寸收紧贴合内容：宽 188、行高 44（触摸下限）、圆角 22。
    val MenuGlassTintAlphaLight = 0.82f
    val MenuGlassTintAlphaDark = 0.86f
    val MenuBlur = 18.dp
    val MenuWidth = 188.dp
    val MenuRowHeight = 44.dp
    val MenuCornerRadius = 22.dp
    val MenuOverscan = 28.dp
    val DialogCornerRadius = 28.dp
    // p64：窗口跨窗模糊已删。FLAG_BLUR_BEHIND 是窗口级，
    // Boss 机（vivo）菜单打开整屏糊、菜单双层（4.7 截图），
    // 裁不到菜单形状。无模糊时 tint 提到 0.85-0.88 透色
    // 不透形、字压得住；真局部模糊须菜单 overlay 化进
    // 同窗采 Kyant backdrop（glassDialogSurface 已备）。
    val DialogRimAlphaLight = 0.45f
    val DialogRimAlphaDark = 0.22f
    val DialogRoseHairlineAlpha = 0.35f
    // p70/p72c：菜单只留克制玫瑰面雾；全周雾玫瑰描边已按
    // Boss 4.7.5 反馈删除，边缘改中性玻璃高光细边（底栏同款）。
    val MenuRoseMistAlphaLight = 0.10f
    val MenuRoseMistAlphaDark = 0.12f

    // 雾玫瑰（偏灰高级，不艳俗；旧紫退役）。色值唯一出处：FengmanTokens。
    val RosePrimary = FengmanTokens.RosePrimary
    val RosePrimaryDark = FengmanTokens.RosePrimaryDark
    // 4.7.26：底栏选中实心玫瑰块（浅色雾玫瑰 / 深色深玫瑰）+ 白图标。
    val TabSolidRoseLight = FengmanTokens.TabSolidRoseLight
    val TabSolidRoseDark = FengmanTokens.TabSolidRoseDark
    val TabOnSolidRose = FengmanTokens.TabOnSolidRose
    val RoseContainer = FengmanTokens.RoseContainer
    val RoseContainerDark = FengmanTokens.RoseContainerDark
    val RoseOnContainer = FengmanTokens.RoseOnContainer
    val RoseOnContainerDark = FengmanTokens.RoseOnContainerDark
    // 选中图标彩色（vivo 选中变彩色）：浅色用深一档玫瑰保对比，深色用浅玫瑰。
    val RoseIconLight = FengmanTokens.RoseIconLight
    val RoseIconDark = FengmanTokens.RoseIconDark

    // 4.7.19 Step 2：指示器边缘棱镜带（物理色散色，与主题无关；
    // 只画在指示器玻璃最外一圈细边上，中心透明，不参与内容/折射）。
    // 顺序 青→蓝→紫→暖橙→薄荷→青（首尾同色，sweep 渐变闭合无接缝）。
    val PrismBandCyan = Color(0xFF5FE1FF)
    val PrismBandBlue = Color(0xFF6E9BFF)
    val PrismBandViolet = Color(0xFFB58CFF)
    val PrismBandWarm = Color(0xFFFFB86B)
    val PrismBandMint = Color(0xFF7DF0C4)
    val PrismBandColors = listOf(
        PrismBandCyan,
        PrismBandBlue,
        PrismBandViolet,
        PrismBandWarm,
        PrismBandMint,
        PrismBandCyan,
    )
    val PrismBandWidth = 1.25.dp
    val PrismBandAlphaLight = 0.72f
    val PrismBandAlphaDark = 0.64f

    // 4.7.23 底栏指示器玻璃气泡（spec 20261216 第二步路线 A）：
    // 静止态常驻微小折射 + 边缘 7-tap 光谱色散（真折射，不再是描边平替）；
    // 按压/拖动时折射与色散加强，静止高光保留一点顶部亮边。
    val BubbleRestRefractionHeight = 3.dp
    val BubbleRestRefractionAmount = 2.5.dp
    // 4.7.26：按住气泡放大后，按压折射/色散同步略增一点。
    val BubblePressRefractionHeight = 12.dp
    val BubblePressRefractionAmount = 16.dp
    val BubbleChromaticRest = 0.55f
    val BubbleChromaticPress = 0.85f
    val BubbleHighlightRestAlpha = 0.45f
}

/**
 * 书架块（2026-12-15，整站改版第四块）：卡片实色，不做玻璃
 * （Boss 定；逐卡采样烧帧率且平面上折射不可见）。
 * 数字出处 v3 规范：封面圆角 12、卡片圆角 16、间距只许
 * 4/8/12/16/24/32、书名 14sp（titleSmall）≤2 行、手机 3 列封面 2:3。
 * 网格 spacer 4 + 卡内 padding 4，视觉 gutter = 12，合规范。
 */
internal object BookshelfTokens {
    val CoverRadius = FengmanTokens.Radius.Cover
    val CardRadius = FengmanTokens.Radius.Card
    val CardInnerPadding = FengmanTokens.Spacing.ExtraSmall
    val GridSpacer = FengmanTokens.Spacing.ExtraSmall
    val CardShadow = 2.dp
}
