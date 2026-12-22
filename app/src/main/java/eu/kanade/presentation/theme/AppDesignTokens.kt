package eu.kanade.presentation.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.R

/**
 * 岚漫 V4.7：全 App 统一的形状 + 字阶（单点注入，所有页面自动生效）。
 *
 * 形状按岚漫设计规范 v1 四档收口：小标签/输入 8–12dp、封面 12dp、
 * 卡片 16dp、弹窗/底弹 28dp、按钮/芯片/胶囊全圆。Material 的
 * large / extraLarge 统一归到弹窗档 28dp，卡片一律显式用 RomiTokens.Radius.CardShape。
 */
internal val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(RomiTokens.Radius.Label),
    small = RoundedCornerShape(RomiTokens.Radius.Input),
    medium = RoundedCornerShape(RomiTokens.Radius.Card),
    large = RoundedCornerShape(RomiTokens.Radius.Dialog),
    extraLarge = RoundedCornerShape(RomiTokens.Radius.Dialog),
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
 * V4.7.72 字体：全 App 统一打包「Romi Rounded」品牌圆体。
 * 来源：Resource Han Rounded CN（基于思源黑体的圆体，SIL OFL 1.1，允许商用、
 * 修改与子集化）。4.7.75 字集扩到 GB2312 全量 6763 字 + Big5 常用繁体一级
 * + 项目全部文案字符（共 9763 字）；新增 Light 真字重与独立 SemiBold 档
 * （RHR 上游无 SemiBold 母版，用 Medium 轮廓派生并写回 600 字重元数据），
 * 五档 Light/Regular/Medium/SemiBold/Bold 共约 21MB；授权文件随包放在
 * app/src/main/assets/licenses/ResourceHanRounded-OFL.txt。
 * 说明：jf 粉圆为台湾繁体字型缺简体常用字；普惠体/方圆体授权不允许修改与拆分，
 * 因此选择同样免费商用且可合法子集化的 OFL 圆体。
 */
internal val RomiRoundedFontFamily = FontFamily(
    Font(R.font.romi_rounded_light, FontWeight.Light),
    Font(R.font.romi_rounded_regular, FontWeight.Normal),
    Font(R.font.romi_rounded_medium, FontWeight.Medium),
    Font(R.font.romi_rounded_semibold, FontWeight.SemiBold),
    Font(R.font.romi_rounded_bold, FontWeight.Bold),
)

internal val AppTypography = Typography().run {
    copy(
        displayLarge = displayLarge.copy(fontFamily = RomiRoundedFontFamily),
        displayMedium = displayMedium.copy(fontFamily = RomiRoundedFontFamily),
        displaySmall = displaySmall.copy(fontFamily = RomiRoundedFontFamily),
        headlineLarge = headlineLarge.copy(fontFamily = RomiRoundedFontFamily),
        headlineMedium = headlineMedium.copy(fontFamily = RomiRoundedFontFamily),
        headlineSmall = headlineSmall.copy(
            fontFamily = RomiRoundedFontFamily,
            fontSize = 28.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.Bold,
        ),
        titleLarge = titleLarge.copy(
            fontFamily = RomiRoundedFontFamily,
            fontSize = 22.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        titleMedium = titleMedium.copy(
            fontFamily = RomiRoundedFontFamily,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        titleSmall = titleSmall.copy(
            fontFamily = RomiRoundedFontFamily,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Medium,
        ),
        bodyLarge = bodyLarge.copy(
            fontFamily = RomiRoundedFontFamily,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.Normal,
        ),
        bodyMedium = bodyMedium.copy(
            fontFamily = RomiRoundedFontFamily,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Normal,
        ),
        bodySmall = bodySmall.copy(
            fontFamily = RomiRoundedFontFamily,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Normal,
        ),
        labelLarge = labelLarge.copy(
            fontFamily = RomiRoundedFontFamily,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
        ),
        labelMedium = labelMedium.copy(
            fontFamily = RomiRoundedFontFamily,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
        ),
        labelSmall = labelSmall.copy(
            fontFamily = RomiRoundedFontFamily,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Medium,
        ),
    )
}

/**
 * 岚漫 v3 规范（2026-12-14）：液态玻璃 token + 雾玫瑰主色。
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
    val BottomBarContentHeight = 50.dp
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
    // 适合岚漫不照搬相册大胶囊）：胶囊高 48 与 IconButton
    // 触摸区同高、图标 24 不放大。
    // p72 验收修正：胶囊高 48，lens 24 等于半高折射夸张，
    // 收到 10dp（8-12 区间）；blur 仍与底栏同 8dp。
    val TopBarCapsuleHeight = 48.dp
    val TopBarCapsuleBlur = 8.dp
    val TopBarCapsuleLens = 10.dp
    // 顶栏胶囊显式保留 0.4，不跟随底栏 tint 变化。
    val TopBarCapsuleTintAlpha = 0.4f

    // 书架标题总数胶囊的雾玫瑰玻璃透明度（浅/深）。
    val CountPillTintAlphaLight = 0.55f
    val CountPillTintAlphaDark = 0.65f

    // p72：玻璃配方抽成一份 token，三处共用同一 tint 色
    // （FAFAFA/121212）；胶囊用 Kyant 默认高光，菜单在裁剪形上
    // 画同款中性高光细边。tint alpha 按场景分档：
    // 底栏 LiquidGlassTintAlpha（4.7.71 定为 0.60）保可读；
    // 顶栏胶囊用 TopBarCapsuleTintAlpha 0.4；菜单用独立 0.82/0.86，
    // 菜单 blur 单独 18dp。
    val LiquidGlassTintLight = Color(0xFFFAFAFA)
    val LiquidGlassTintDark = Color(0xFF121212)
    // 4.7.71：底栏 tint alpha 0.45 -> 0.60。实测最坏封面下 0.45
    // 会让底栏文字对比度跌破 4.5:1；0.60 兼顾通透与可读，blur 保持 14dp。
    val LiquidGlassTintAlpha = 0.60f
    val LiquidGlassBlur = 14.dp
    val LiquidGlassLens = 24.dp
    // SDK<33 或无采样源时液体玻璃降级面统一不透明度，
    // 与弹窗/菜单 0.96 对齐防透字（4.7.28 起口径）。
    val LiquidGlassFallbackAlpha = 0.96f

    fun liquidGlassContainerColor(isLightTheme: Boolean): Color =
        (if (isLightTheme) LiquidGlassTintLight else LiquidGlassTintDark)
            .copy(alpha = LiquidGlassTintAlpha)

    fun liquidGlassTintColor(isLightTheme: Boolean): Color =
        if (isLightTheme) LiquidGlassTintLight else LiquidGlassTintDark

    // p63（整站改版第三块）：玻璃弹窗/菜单。规范 §4.2 弹窗
    // 模糊 16-24 / 折射 12-20 / tint 0.55-0.70 指同窗采样面；
    // Dialog/Popup 是独立窗口，跨窗采 contentBackdrop 坐标
    // 不成立（localPositionOf 跨根抛错，对照实现需 try/catch
    // 兜底），强采有闪退风险。故弹窗/底弹窗内走 §4.6 降级面：
    // 4.7.28 起 tint 统一 0.96 压锐利内容防透字；rim 高光 +
    // 顶部高光给玻璃感，不再画雾玫瑰发丝线（与 RomiDialog /
    // AdaptiveSheet 一致）。同窗浮层走 glassDialogSurface
    // Kyant 真采样（blur/lens 下值）。长文本/阅读设置实色，
    // 不读本组（Boss 2026-12-14 定）。
    val DialogBlur = 18.dp
    val DialogLens = 8.dp
    val DialogTintAlphaLight = 0.96f
    val DialogTintAlphaDark = 0.96f
    // 菜单面积小、压锐利内容，tint 再实一档保字。
    val MenuTintAlpha = 0.96f
    // p65 菜单 overlay 化同窗 Kyant 真采样（透色不透形）：
    // 有真模糊压形；无 host 的屏仍走 0.96 降级面。
    // 4.7.71：菜单恢复独立可读档 0.82/0.86（tint 色仍与底栏一致），
    // 因为菜单是小字密集浮层，沿用底栏 0.45 在纯黑/高对比封面上
    // 最坏对比度约 2.8:1，不达 4.5:1。blur 18dp；lens 关；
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
    // 裁不到菜单形状。无模糊时 tint 统一 0.96 透色不透形、
    // 字压得住；真局部模糊须菜单 overlay 化进同窗采 Kyant
    // backdrop（glassDialogSurface 已备）。
    val DialogRimAlphaLight = 0.45f
    val DialogRimAlphaDark = 0.22f
    // p70/p72c：菜单只留克制玫瑰面雾；全周雾玫瑰描边已按
    // Boss 4.7.5 反馈删除，边缘改中性玻璃高光细边（底栏同款）。
    val MenuRoseMistAlphaLight = 0.10f
    val MenuRoseMistAlphaDark = 0.12f

    // 雾玫瑰（偏灰高级，不艳俗；旧紫退役）。色值唯一出处：RomiTokens。
    val RosePrimary = RomiTokens.RosePrimary
    val RosePrimaryDark = RomiTokens.RosePrimaryDark
    val RoseContainer = RomiTokens.RoseContainer
    val RoseContainerDark = RomiTokens.RoseContainerDark
    val RoseOnContainer = RomiTokens.RoseOnContainer
    val RoseOnContainerDark = RomiTokens.RoseOnContainerDark
    // 选中图标彩色（vivo 选中变彩色）：浅色用深一档玫瑰保对比，深色用浅玫瑰。
    val RoseIconLight = RomiTokens.RoseIconLight
    val RoseIconDark = RomiTokens.RoseIconDark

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
    val BubblePressRefractionHeight = 10.dp
    val BubblePressRefractionAmount = 14.dp
    val BubbleChromaticRest = 0.55f
    val BubbleChromaticPress = 0.85f
    val BubbleHighlightRestAlpha = 0.45f

    // 方案 C 液态玻璃底栏（1.2.5）：静止柔光圆盘 + 移动时上层透镜气泡。
    val BottomBarSelectionDiscSize = 46.dp
    val BottomBarBubbleSize = 72.dp
    val BottomBarBubbleTrailSize = 14.dp
    val BottomBarBubbleTrailSecondarySize = 9.dp
}

/**
 * 书架块（2026-12-15，整站改版第四块）：卡片实色，不做玻璃
 * （Boss 定；逐卡采样烧帧率且平面上折射不可见）。
 * 数字出处 v3 规范：封面圆角 12、卡片圆角 16、间距只许
 * 4/8/12/16/24/32、书名 14sp（titleSmall）≤2 行、手机 3 列封面 2:3。
 * 网格 spacer 4 + 卡内 padding 4，视觉 gutter = 12，合规范。
 */
internal object BookshelfTokens {
    val CoverRadius = RomiTokens.Radius.Cover
    val CardRadius = RomiTokens.Radius.Card
    val CardInnerPadding = RomiTokens.Spacing.ExtraSmall
    val GridSpacer = RomiTokens.Spacing.ExtraSmall
}
