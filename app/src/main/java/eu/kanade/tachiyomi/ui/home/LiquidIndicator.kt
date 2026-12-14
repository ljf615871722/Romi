package eu.kanade.tachiyomi.ui.home

// V4.6.16：液态指示器——单个共享底衬，在 tab 之间弹簧滑动，落点带果冻回弹。
// 按行为重写自 BiliPai（GPLv3，这些文件没有 Apache-2.0 header，不能直接抄），
// 依据见 v4616/BILIPAI-CODE.md（本地 checkout d41c9c4，v0.11.6；上游 v0.11.7
// 拖动文件未变）。机制与参数照 BiliPai 首页底栏实际用的那套（miuix 引擎），
// 代码全部自己写：
//   几何 MatchedLiquidIndicatorGeometry.kt：壳 64dp / 指示器 56dp / 按压 78dp（比 1.393）
//   弹簧 LiquidIndicatorMotion.kt：定位 spring(1, 1000)、速度 spring(0.5, 300)、
//     scaleX spring(0.6, 250)、scaleY spring(0.7, 250)、press spring(1, 1000)
//   回弹 LiquidIndicatorWobble.kt：松手回落 spring(damping 0.65, stiffness 300)，
//     初速 -(1.8 + 0.5*(1 - 2/(exp(2*speed/3)+1)))，拉伸限幅 ±0.18，
//     scaleX = base*(1+stretch)、scaleY = base*(1-1.4*stretch)
//   贴边位移 liquidWobbleEdgeTranslationPx：端点附近按拉伸/鼓起把指示器往壳内挪。
// V4.6.16 相对 V4.6.15 的改动（每条都有 BiliPai 代码依据）：
//   1. 拖动跟随改弹簧（miuix DampedDragAnimation.updateValue）：拖动时不再
//      snapTo 手指，改成 animateTo(手指, spring(1,1000), 速度携带)——
//      指示器追着手指走，落后一点，拖起来有“被拽着”的液态感。LaunchedEffect
//      重启会取消旧 animateTo（BiliPai 注释：取消会把 Animatable.velocity
//      清零），所以每帧把速度存到 velocityCarry，下一次 retarget 时带过去。
//      拖动从任意位置起拖时也不再瞬移，改成弹簧追过去。
//   2. 速度来源改位置弹簧（miuix updateVelocity）：不再用父级 VelocityTracker
//      采手指速度，改读 positionAnim.velocity（位置弹簧的解析速度），除以
//      range（itemCount - 1 = 3）归一化——和 BiliPai 的
//      normalizeFloatingDockDragVelocity 同标尺。dragVelocity 参数删掉，
//      HomeScreen.kt 的 VelocityTracker 一并删掉。
//   3. 速度拉伸改有符号公式（LiquidIndicatorMotion.scaleX/Y）：往右滑 X 拉长、
//      Y 压扁，往左滑 X 收短、Y 拉高；最大值 X 1.25 / Y 0.8。V4.6.15 用 abs()
//      双向都拉长，是对 BiliPai 的偏离，这次对齐（Boss 在视频里看到的
//      BiliPai 就是这个行为）。
//   4. 释放回缩改等 2.5%（miuix release() 玻璃路）：松手后先等一帧、再等位置
//      进目标 2.5%（range × 0.025），然后才开始缩——鼓起保持到指示器快落位，
//      和回弹重叠。回缩弹簧点按/拖动都是 0.6/250、0.7/250：BiliPai 的
//      dragReleaseScaleSpec spring(1, 250) 只在 singleDragRecoil 时用，首页
//      底栏该值为 false（默认 false，只有视频评论排序条才提供 true），
//      所以首页实际不走那条——不要照抄。
//   5. 回弹触发改 2.5%（Wobble canStartLiquidIndicatorRecoil）：位置进目标
//      2.5% 即触发，和回缩重叠，不再等完全落位后才触发；上膛阈值对齐 0.02
//     （V4.6.15 是 0.05）。速度仍按移动距离估算（distance × 10，上限 30）：
//      BiliPai 测真实峰值速度，但初速只在 -1.8~-2.3 之间，估算的误差不影响。
//   6. 加贴边位移（Wobble liquidWobbleEdgeTranslationPx，按行为重写）：
//      指示器在端点 tab 附近（< 0.35 或 > 末槽 - 0.35）且有回弹拉伸/鼓起时，
//      往壳内挪，抵消 squash/bloom 造成的外溢。纯按压鼓起时 stretch = 0，
//      函数返回 0——鼓起顶出壳是 BiliPai 的设计（clip = false，允许溢出），
//      只补偿回弹那部分。
//   7. 指示器表面加简版玻璃（FloatingDockChrome floatingDockIndicatorOptics /
//      drawHomeIndicatorSurface，按行为简化）：静止时仍是平板一片
//      primaryContainer @ 0.55（Boss 定下的颜色，不动）；按压/运动时光学进度
//      上升，叠加中心辉光 + 纵向高光/阴影 + 1dp 亮边（纯渐变绘制，不接
//      backdrop 折射——壳的透镜已在工作，指示器再接一层 backdrop 有循环采样
//      风险；BiliPai 指示器透镜本身也只有 10dp 高 / 14dp 量，小头）。
//      光学进度 = max(鼓起进度, 选中运动进度)，后者用
//      (距离 - 0.015) / 0.235（FloatingBottomBarGeometry）。
// 简化（枫漫只有点按 + 横拖切 tab，没有 pager）：
//   - 回弹速度用距离估算，不测真实峰值速度（见第 5 条）。
//   - 指示器不接 backdrop 折射（见第 7 条）；颜色保持主题紫，不改成
//     BiliPai 的 0.1 中性淡色（那是 BiliPai 的配色，不是机制）。
//   - 系统减少动效（animator duration scale = 0）时直接定位、拉伸恒为 0。
//   - 新选中时先把上一次没跑完的回弹 snapTo(0f) 清零，避免它冻在半路、
//     下一程全程带着变形滑，也避免 distance≈0 提前返回时拉伸永久卡在非零值。
//   - 速度/拉伸都在 graphicsLayer 阶段读和算，不触发重组——positionAnim.value
//     变化会让图层每帧失效重算，velocity 也就每帧重读（不管它本身是不是 State）。
// 快速连切：LaunchedEffect 按 selectedIndex 重启，旧动画（位置 + 回弹）取消，
// 新动画从当前位置接管，不叠加。

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import eu.kanade.presentation.theme.GlassTokens
// p53：Kyant 真折射（指示器采样 combined backdrop）。
import androidx.compose.foundation.shape.RoundedCornerShape
import com.kyant.backdrop.Backdrop as KyantBackdrop
import com.kyant.backdrop.drawBackdrop as kyantDrawBackdrop
import com.kyant.backdrop.effects.lens as kyantLens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.exp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 指示器高度：BiliPai 几何，壳 64dp → 指示器 56dp。 */
private val LiquidIndicatorHeight = GlassTokens.BottomBarIndicatorHeight

/**
 * p56：指示器布局框高度（溢出框）。此前框高 = 静止泡高 48dp，
 * Kyant drawBackdrop 按元素框裁剪折射层，拖动鼓起 1.52x 本该
 * 73dp、上下各溢出壳（58dp）约 7.5dp，溢出部分被框吃掉，
 * 泡看着被限制在栏框内（Boss 4.6.93 录屏「为什么只是限制在框内」；
 * vivo 相册泡拖动时鼓起超出栏高、像露珠浮在栏上）。
 * 修法：布局框放大到 76dp 并 requiredHeight 绕过父级 58dp 约束、
 * 居中溢出；静止视觉高仍 48dp，靠 baseScaleY=48/76 把 scaleY
 * 整体压回，鼓起时才真正超出栏高。占位高度不变（仍按壳高预留），
 * 指示器无手势处理，溢出区不挡内容点击。
 */
private val LiquidIndicatorOverflowHeight = 88.dp

/** 指示器宽度占一个 tab 槽位的比例（Bilibili 的选中底衬约占槽位 0.92）。 */
private const val LiquidIndicatorWidthRatio = 0.92f

/** 回弹拉伸限幅（BiliPai Wobble：±0.18）。 */
private const val LiquidWobbleStretchLimit = 0.18f

/** 按压鼓起倍率：BiliPai 几何，按压 78dp / 静止 56dp = 1.393。 */
private const val LiquidPressedScale = 78f / 56f

/** 回弹上膛阈值（BiliPai Wobble：滑动距离 ≥ 0.02 槽才回弹）。 */
private const val LiquidWobbleArmDistance = 0.02f

/** “快落位了”的线（BiliPai LiquidIndicatorMotion.ReleaseDistanceFraction = 0.025）： */
/** 位置距目标 ≤ range × 0.025 时，回缩开始、回弹触发。 */
private const val LiquidLandingFraction = 0.025f

/** 选中运动光学进度（BiliPai FloatingBottomBarGeometry）： */
/** (距离 - 0.015) / 0.235，0.25 槽拉满。 */
private const val LiquidMotionProgressStart = 0.015f
private const val LiquidMotionProgressSpan = 0.235f

/**
 * 贴边位移（BiliPai LiquidIndicatorWobble.liquidWobbleEdgeTranslationPx，
 * 按行为重写）：指示器在端点 tab 附近且有回弹拉伸时，把它往壳内挪，抵消
 * squash/bloom 造成的外溢；中间 tab 返回 0。
 *
 * @param stretch 回弹拉伸（±0.18，0 时返回 0——纯按压鼓起不补偿，见文件头第 6 条）。
 * @param position 指示器当前位置（可分数，单位槽）。
 * @param lastIndex 末槽索引（itemCount - 1）。
 * @param extentPx 指示器宽度（px）。
 * @param edgeInsetPx 指示器静止时离壳边的距离（px）：枫漫 = 行边距 + (槽宽 - 指示器宽)/2。
 * @param baseScale 指示器当前的基础缩放（按压鼓起 X，不含速度拉伸和回弹）。
 */
private fun edgeTranslationPx(
    stretch: Float,
    position: Float,
    lastIndex: Int,
    extentPx: Float,
    edgeInsetPx: Float,
    baseScale: Float,
): Float {
    if (lastIndex <= 0 || !position.isFinite() || !stretch.isFinite() || extentPx <= 0f || stretch == 0f) {
        return 0f
    }
    val edgeDistance: Float
    val edge = when {
        position < 0.35f -> {
            edgeDistance = abs(position)
            -1f
        }
        position > lastIndex - 0.35f -> {
            edgeDistance = abs(position - lastIndex)
            1f
        }
        else -> return 0f
    }
    val proximity = (1f - edgeDistance / 0.35f).coerceIn(0f, 1f)
    val edgeWeight = proximity * proximity * (3f - 2f * proximity)
    val inset = edgeInsetPx.coerceAtLeast(0f)
    val contact = if (stretch < 0f) {
        (-stretch / 0.02f).coerceAtMost(1f)
    } else {
        (stretch / 0.04f).coerceAtMost(1f)
    }
    val magnificationProgress = (abs(stretch) / 0.1f).coerceIn(0f, 1f)
    val magnificationContact = magnificationProgress * magnificationProgress *
        (3f - 2f * magnificationProgress)
    val magnificationCorrection = extentPx * (1f - baseScale) * (1f + stretch) / 2f *
        magnificationContact
    val shift = -stretch * extentPx / 2f + magnificationCorrection +
        (if (stretch < 0f) contact else -contact) * inset
    return edge * shift * edgeWeight
}

/**
 * 共享液态指示器：一个底衬，画在玻璃上面、tab 图标下面。
 *
 * @param selectedIndex 当前选中 tab 的索引。
 * @param itemCount tab 总数。
 * @param barWidthPx 胶囊宽度（px，父级 onSizeChanged 量到；0 表示还没量到，不画）。
 * @param rowHorizontalPaddingPx tab 行两侧内边距（px，和 GlassBottomBar 的 Row 共用 6dp）。
 * @param dragPosition V4.6.15：拖动时手指所在的 tab 位置（可分数），null = 没在拖；
 *   非 null 时指示器用弹簧追手指（V4.6.16：不再 snapTo），松手后 effect 把它
 *   弹到选中 tab。
 * @param pressed V4.6.15 补：手指是否正按在底栏上（点按按压 或 拖动中），
 *   true 时底衬鼓起 1.393×；松手后等位置进 2.5% 再缩回（V4.6.16）。
 */
@Composable
fun LiquidIndicator(
    // p53：非 null 时指示器接 Kyant 真折射（SDK≥33 由父级保证），
    // 采样内容层+隐形 tab 层的 combined backdrop，泡下图标真放大。
    kyantBackdrop: KyantBackdrop? = null,
    selectedIndex: Int,
    itemCount: Int,
    barWidthPx: Float,
    rowHorizontalPaddingPx: Float,
    dragPosition: Float? = null,
    pressed: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    // 系统减少动效：animator duration scale = 0 时直接定位，不做弹簧/回弹。
    val reduceMotion = remember {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) == 0f
    }
    val isLightBar = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val pillColor = if (isLightBar) {
        GlassTokens.RoseContainer
    } else {
        GlassTokens.RoseContainerDark
    }

    // 位置：tab 索引（可分数），弹簧驱动。
    val positionAnim = remember { Animatable(selectedIndex.toFloat()) }
    // 回弹拉伸：-0.18..0.18。
    val stretchAnim = remember { Animatable(0f) }
    // V4.6.15 补：按压鼓起——X / Y 各一个 Animatable，BiliPai 的两个 scale 弹簧
    //（scaleX spring(0.6, 250)、scaleY spring(0.7, 250)）；读值在图层阶段，
    // 只失效图层、不触发重组。
    val bloomXAnim = remember { Animatable(1f) }
    val bloomYAnim = remember { Animatable(1f) }
    // V4.6.16：速度携带——effect 重启取消旧 animateTo 会把 Animatable.velocity
    // 清零（BiliPai miuix updateValue 的注释），所以每帧把速度存到这里，
    // 下一次 retarget 时当 initialVelocity 带过去。不是 State，不触发重组。
    val velocityCarry = remember { floatArrayOf(0f) }
    // p55: 拖动目标用 UpdatedState 供帧循环读最新值,effect 不按
    // dragPosition 数值重启(此前每移动一帧重启并取消 animateTo,
    // 弹簧攒不起速度,泡滞后于高亮/lens,看着分离)。
    val dragPositionState = rememberUpdatedState(dragPosition)
    // p57: bloom effect 不以 selectedIndex 为 key(切页重启取消鼓起动画,
    // 泡鼓不起来看着被限制在框内),目标改读 UpdatedState。
    val selectedIndexState = rememberUpdatedState(selectedIndex)
    // 位置弹簧：BiliPai positionSpec，临界阻尼（不过冲）+ 高刚度（快）。
    val positionSpring = spring<Float>(dampingRatio = 1f, stiffness = 1000f, visibilityThreshold = 0.001f)
    // 归一化 range：slots/sec ÷ range，和 BiliPai 的
    // normalizeFloatingDockDragVelocity 同标尺。
    val range = (itemCount - 1).coerceAtLeast(1).toFloat()

    // V4.6.16：一个 effect 同时管点按和拖动，避免两个 effect 抢同一个 Animatable。
    // 选中变化 → 滑动 + 落点回弹；拖动时弹簧追手指（不再 snapTo）。
    // 快速连切时 LaunchedEffect 重启，旧动画取消，不叠加。
    LaunchedEffect(selectedIndex, dragPosition != null, reduceMotion) {
        val drag = dragPosition
        if (drag != null) {
            // 拖动中：指示器用弹簧追手指目标（BiliPai miuix updateValue），
            // 速度跨 retarget 携带；回弹清零，避免松手后带着变形滑。
            // 手指停住时 animateTo 跑完、effect 返回，手指再动时 key 变化重启。
            if (reduceMotion) {
                positionAnim.snapTo(drag)
                stretchAnim.snapTo(0f)
                velocityCarry[0] = 0f
                return@LaunchedEffect
            }
            stretchAnim.snapTo(0f)
            // p55: 帧循环跟手——每帧向最新拖动目标靠拢 30%（p57 Dinggao 对照：k=16 约23%/帧，取30%更液态又不滞后）,泡与
            // lens/高亮同帧同位,不再弹簧 retarget 滞后分离;
            // 速度按帧位移估算供拉伸形变与松手携带。
            var lastFrameNs = 0L
            while (true) {
                val target = dragPositionState.value ?: break
                withFrameNanos { frameNs ->
                    val dt = if (lastFrameNs == 0L) 0.016f
                        else ((frameNs - lastFrameNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    lastFrameNs = frameNs
                    val current = positionAnim.value
                    val next = current + (target - current) * 0.30f
                    velocityCarry[0] = (next - current) / dt
                }
                val targetNow = dragPositionState.value ?: break
                val current = positionAnim.value
                positionAnim.snapTo(current + (targetNow - current) * 0.30f)
            }
            return@LaunchedEffect
        }
        val target = selectedIndex.toFloat()
        val start = positionAnim.value
        val distance = abs(target - start)
        if (reduceMotion) {
            positionAnim.snapTo(target)
            stretchAnim.snapTo(0f)
            velocityCarry[0] = 0f
            return@LaunchedEffect
        }
        // 新选中：先把上一次没跑完的回弹清零，避免它冻在半路、下一程全程带着变形滑，
        // 也避免 distance≈0 时提前返回、拉伸永久卡在非零值。
        stretchAnim.snapTo(0f)
        if (distance < 0.001f) {
            velocityCarry[0] = 0f
            return@LaunchedEffect
        }
        // 落点回弹（BiliPai Wobble）：位置进目标 2.5% 即触发，和回缩重叠，
        // 不等完全落位。子协程和位置弹簧并行跑；effect 等它跑完才算完。
        // 上膛阈值 0.02 槽（V4.6.15 是 0.05）；初速按移动距离估算
        //（distance × 10，上限 30）——真实峰值速度只让初速在 -1.8~-2.3 之间浮动。
        val wobbleJob = if (distance >= LiquidWobbleArmDistance) {
            launch {
                snapshotFlow { abs(positionAnim.value - target) }
                    .first { it <= range * LiquidLandingFraction }
                val speed = (distance * 10f).coerceAtMost(30f)
                val initialVelocity = -(1.8f + 0.5f * (1f - 2f / (exp(2f * speed / 3f) + 1f)))
                stretchAnim.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.65f, stiffness = 300f, visibilityThreshold = 0.001f),
                    initialVelocity = initialVelocity,
                )
            }
        } else {
            null
        }
        positionAnim.animateTo(
            target,
            positionSpring,
            initialVelocity = velocityCarry[0],
        ) {
            velocityCarry[0] = velocity
        }
        // 正常跑完：指示器静止，携带的速度清零（回弹不读它）。
        velocityCarry[0] = 0f
        wobbleJob?.join()
    }

    // V4.6.16：鼓起跟 pressed 走（点按按压 或 拖动中），和位置 effect 独立、
    // 各管各的 Animatable，不抢。松手后不再立刻缩：等一帧、等位置进目标 2.5%
    // 再回缩（BiliPai miuix release() 玻璃路），鼓起保持到指示器快落位，
    // 和回弹重叠。回缩弹簧点按/拖动都是 0.6/250、0.7/250（见文件头第 4 条）。
    // reduceMotion 时直接 snap 到 1f，不鼓起。
    // V4.6.16 修（Gemini hydrogen review）：selectedIndex 也是 key——
    // 选中被别处（返回键/搜索跳转）改掉时 effect 重启，等待改到新目标，
    // 否则位置弹簧已奔向新 tab，bloom 还在等旧目标，first 永远等不到、
    // 鼓起卡在 1.393× 直到下次按压。
    LaunchedEffect(pressed, dragPosition != null, reduceMotion) {
        if (reduceMotion) {
            bloomXAnim.snapTo(1f)
            bloomYAnim.snapTo(1f)
            return@LaunchedEffect
        }
        if (pressed) {
            // p52：拖动中鼓得更大（1.52，vivo 拖动放大），纯按压 1.393。
            val bloomTarget = if (dragPosition != null) {
                GlassTokens.BottomBarDragBloomScale
            } else {
                LiquidPressedScale
            }
            // p56：纵向拖动鼓起再加一档（1.68），泡高约 71dp、上下
            // 各溢出壳约 6.5dp，像 vivo 露珠浮在栏上；横向不变，
            // 慢拖时 scaleY 上限 1.60 兜底（76.8dp）防过高。
            val bloomTargetY = if (dragPosition != null) 1.78f else bloomTarget
            launch {
                bloomXAnim.animateTo(
                    bloomTarget,
                    spring(dampingRatio = 0.6f, stiffness = 250f, visibilityThreshold = 0.001f),
                )
            }
            launch {
                bloomYAnim.animateTo(
                    bloomTargetY,
                    spring(dampingRatio = 0.7f, stiffness = 250f, visibilityThreshold = 0.001f),
                )
            }
        } else {
            // 等一帧再读 selectedIndex（BiliPai miuix release() 的 withFrameNanos）：
            // 点按松手的那一帧，onClick 的选中更新可能还没落下，直接读会拿到旧 tab、
            // 位置又正好在旧 tab 上（距离 0 ≤ 2.5%），鼓起会提前缩掉。
            // selectedIndex 已是 effect 的 key，更新时 effect 会重启重读。
            withFrameNanos { }
            // 位置已在目标 2.5% 内时 first 立即返回；位置弹簧被新点按取消时，
            // pressed 会再次变 true、effect 重启，这里的等待随之取消，不会卡死。
            val target = selectedIndexState.value.toFloat()
            snapshotFlow { abs(positionAnim.value - target) }
                .first { it <= range * LiquidLandingFraction }
            launch {
                bloomXAnim.animateTo(
                    1f,
                    spring(dampingRatio = 0.6f, stiffness = 250f, visibilityThreshold = 0.001f),
                )
            }
            launch {
                bloomYAnim.animateTo(
                    1f,
                    spring(dampingRatio = 0.7f, stiffness = 250f, visibilityThreshold = 0.001f),
                )
            }
        }
    }

    // p56：溢出框的纵向基准缩放，静止 76*base=48dp 与此前一致。
    val baseScaleY = LiquidIndicatorHeight / LiquidIndicatorOverflowHeight

    // 槽位宽：barWidthPx 没量到（首帧）时为 0，不画指示器；量到后画。
    val slotWidthPx = if (barWidthPx > 0f && itemCount > 0) {
        (barWidthPx - rowHorizontalPaddingPx * 2f) / itemCount
    } else {
        0f
    }
    val indicatorWidthPx = slotWidthPx * LiquidIndicatorWidthRatio

    // 胶囊宽没量到（首帧）时不画；量到后画。if 包裹，不用提前 return，
    // 保证每次组合调用的 composable 顺序一致。
    if (slotWidthPx > 0f) {
        Box(
            modifier = modifier
                .width(with(density) { indicatorWidthPx.toDp() })
                // p56：requiredHeight 绕过壳高 58dp 约束，框上下溢出壳外；
                // align(CenterStart) 居中，泡心与栏心仍重合。
                .requiredHeight(LiquidIndicatorOverflowHeight)
                .graphicsLayer {
                    // p56：明确不裁剪，鼓起溢出栏高不被图层框切掉。
                    clip = false
                    // 中心对准选中 tab 的槽位中心。
                    val centerX = rowHorizontalPaddingPx + (positionAnim.value + 0.5f) * slotWidthPx
                    // 回弹拉伸（BiliPai Wobble）：X 拉长时 Y 压扁，限幅 ±0.18。
                    val stretch = stretchAnim.value.coerceIn(-LiquidWobbleStretchLimit, LiquidWobbleStretchLimit)
                    // 速度形变（BiliPai LiquidIndicatorMotion.scaleX/Y，有符号）：
                    // 位置弹簧的解析速度 ÷ range 归一化；往右滑 X 拉长、Y 压扁，
                    // 往左滑 X 收短、Y 拉高；X 最多 1.25，Y 最少 0.8。
                    // 速度只在图层阶段读，不触发重组（positionAnim.value 变化会
                    // 让图层每帧失效重算，velocity 也就每帧重读）。
                    val speed = (if (dragPosition != null) velocityCarry[0] else positionAnim.velocity) / range
                    val velScaleX = 1f / (1f - (speed / 10f * 0.75f).coerceIn(-0.2f, 0.2f))
                    val velScaleY = 1f - (speed / 10f * 0.07f).coerceIn(-0.07f, 0.07f) // p57 Dinggao: 纵压上限-7%
                    // 贴边位移（BiliPai liquidWobbleEdgeTranslationPx）：端点附近
                    // 按回弹拉伸 + 按压鼓起把指示器往壳内挪；stretch = 0 时返回 0。
                    val edgeShift = edgeTranslationPx(
                        stretch = stretch,
                        position = positionAnim.value,
                        lastIndex = itemCount - 1,
                        extentPx = indicatorWidthPx,
                        edgeInsetPx = rowHorizontalPaddingPx + (slotWidthPx - indicatorWidthPx) / 2f,
                        baseScale = bloomXAnim.value,
                    )
                    translationX = centerX - indicatorWidthPx / 2f + edgeShift
                    // p54: Kyant 路缩放不放外层 graphicsLayer——外层缩放时
                    // drawBackdrop 采样用的坐标/尺寸是未缩放的,泡内放大内容
                    // 向右下错位且双重放大(Boss 4.6.91 录屏双泡/残影)。
                    // 官方 LiquidBottomTabs 把缩放放 drawBackdrop 的 layerBlock,
                    // 采样随层一起变换才对齐。非 Kyant 路保持外层缩放。
                    // 总缩放限幅:拖动鼓起1.52×速度拉伸1.25=1.9 跨槽分裂感,
                    // 限到 1.65/1.60。
                    if (kyantBackdrop == null) {
                        this.scaleX = (bloomXAnim.value * (velScaleX * (1f + stretch)).coerceAtMost(1.22f))
                        this.scaleY = (bloomYAnim.value * velScaleY * (1f - stretch * 0.7f))
                            .coerceAtMost(1.72f) * baseScaleY
                    }
                }
                .then(
                    if (kyantBackdrop != null) {
                        Modifier.kyantDrawBackdrop(
                            backdrop = kyantBackdrop,
                            shape = { RoundedCornerShape(percent = 50) },
                            effects = {
                                // 光学进度与下面 drawBehind 同口径（静止保底 0.5）。
                                val progress = maxOf(
                                    0.35f,
                                    ((bloomXAnim.value - 1f) / (LiquidPressedScale - 1f))
                                        .coerceIn(0f, 1f),
                                )
                                kyantLens(
                                    10.dp.toPx() * progress,
                                    14.dp.toPx() * progress,
                                    chromaticAberration = true,
                                )
                            },
                            highlight = {
                                val progress = maxOf(
                                    0.35f,
                                    ((bloomXAnim.value - 1f) / (LiquidPressedScale - 1f))
                                        .coerceIn(0f, 1f),
                                )
                                Highlight.Default.copy(alpha = progress)
                            },
                            shadow = {
                                val progress = maxOf(
                                    0.35f,
                                    ((bloomXAnim.value - 1f) / (LiquidPressedScale - 1f))
                                        .coerceIn(0f, 1f),
                                )
                                Shadow(alpha = progress)
                            },
                            innerShadow = {
                                val progress = maxOf(
                                    0.35f,
                                    ((bloomXAnim.value - 1f) / (LiquidPressedScale - 1f))
                                        .coerceIn(0f, 1f),
                                )
                                InnerShadow(radius = 8.dp * progress, alpha = progress)
                            },
                            // p54: 缩放进 layerBlock(官方同款),采样坐标随层变换,
                            // 泡内放大图标与真图标中心对齐;总缩放限幅防跨槽分裂。
                            layerBlock = {
                                val stretch = stretchAnim.value
                                    .coerceIn(-LiquidWobbleStretchLimit, LiquidWobbleStretchLimit)
                                val speed = (if (dragPosition != null) velocityCarry[0] else positionAnim.velocity) / range
                                val velScaleX = 1f / (1f - (speed / 10f * 0.75f).coerceIn(-0.2f, 0.2f))
                                val velScaleY = 1f - (speed / 10f * 0.07f).coerceIn(-0.07f, 0.07f) // p57 Dinggao: 纵压上限-7%
                                scaleX = (bloomXAnim.value * (velScaleX * (1f + stretch)).coerceAtMost(1.22f))
                                scaleY = (bloomYAnim.value * velScaleY * (1f - stretch * 0.7f))
                                    .coerceAtMost(1.72f) * baseScaleY
                            },
                            onDrawSurface = {
                                // 玫瑰雾底随按压变透，真折射内容透出来。
                                val progress = ((bloomXAnim.value - 1f) / (LiquidPressedScale - 1f))
                                    .coerceIn(0f, 1f)
                                drawRect(
                                    pillColor.copy(
                                        // p54: 指示器在图标层之上(官方层序),
                                        // 表面只留 40% 玫瑰雾,不糊放大图标。
                                        alpha = (if (isLightBar) {
                                            GlassTokens.BottomBarIndicatorAlphaLight
                                        } else {
                                            GlassTokens.BottomBarIndicatorAlphaDark
                                        }) * 1.0f * (1f - 0.25f * progress),
                                    ),
                                )
                            },
                        )
                    } else {
                        Modifier
                    },
                )
                .drawBehind {
                    // p54: Kyant 路缩放已移入 layerBlock,drawBehind 不在该层内,
                    // 底衬/辉光/亮边须同口径缩放,否则与泡体大小不一致露边。
                    // 非 Kyant 路外层 graphicsLayer 已缩放,这里恒 1 防双重。
                    val kyantScaleX: Float
                    val kyantScaleY: Float
                    if (kyantBackdrop != null) {
                        val stretch = stretchAnim.value
                            .coerceIn(-LiquidWobbleStretchLimit, LiquidWobbleStretchLimit)
                        val speed = (if (dragPosition != null) velocityCarry[0] else positionAnim.velocity) / range
                        val velScaleX = 1f / (1f - (speed / 10f * 0.75f).coerceIn(-0.2f, 0.2f))
                        val velScaleY = 1f - (speed / 10f * 0.07f).coerceIn(-0.07f, 0.07f) // p57 Dinggao: 纵压上限-7%
                        kyantScaleX = (bloomXAnim.value * (velScaleX * (1f + stretch)).coerceAtMost(1.22f))
                        kyantScaleY = (bloomYAnim.value * velScaleY * (1f - stretch * 0.7f))
                            .coerceAtMost(1.72f) * baseScaleY
                    } else {
                        kyantScaleX = 1f
                        kyantScaleY = 1f
                    }
                    withTransform({ scale(kyantScaleX, kyantScaleY, pivot = center) }) {
                    // 底衬：V4.6.13 的 primaryContainer @ 0.55 不动。
                    drawRoundRect(
                        color = pillColor.copy(
                            // p53：Kyant 路底面已由 onDrawSurface 提供，这里只留
                            // 35% 补色防双层叠奶；非 Kyant 路保持原值。
                            alpha = (if (isLightBar) {
                                GlassTokens.BottomBarIndicatorAlphaLight
                            } else {
                                GlassTokens.BottomBarIndicatorAlphaDark
                            }) * if (kyantBackdrop != null) 0.55f else 1f,
                        ),
                        size = size,
                        cornerRadius = CornerRadius(size.height / 2),
                    )
                    // 简版玻璃表面（BiliPai drawHomeIndicatorSurface，按行为简化）：
                    // 光学进度 = max(鼓起进度, 选中运动进度)；静止时为 0，表面
                    // 各层 alpha 都是 0，指示器和 V4.6.15 一样是平板一片；按压/
                    // 运动时辉光、高光、亮边淡入。纯渐变绘制，不接 backdrop 折射。
                    val targetPos = dragPosition ?: selectedIndex.toFloat()
                    val bloomProgress = ((bloomXAnim.value - 1f) / (LiquidPressedScale - 1f))
                        .coerceIn(0f, 1f)
                    val motionProgress = ((abs(positionAnim.value - targetPos) - LiquidMotionProgressStart) / LiquidMotionProgressSpan)
                        .coerceIn(0f, 1f)
                    // p52：静止也保留 0.5 光学进度，玻璃泡边缘高光常亮
                    //（vivo 静止指示器也有明显折射边），不再是平板一片。
                    val opticalProgress = maxOf(0.5f, bloomProgress, motionProgress)
                    if (opticalProgress > 0f) {
                        // 中心辉光：径向渐变，中心略偏上。
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.20f * opticalProgress),
                                    Color.Transparent,
                                ),
                                center = Offset(size.width / 2f, size.height * 0.38f),
                                radius = size.height * 0.85f,
                            ),
                            radius = size.height * 0.85f,
                            center = Offset(size.width / 2f, size.height * 0.38f),
                        )
                        // 纵向高光/阴影：上亮下暗。
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.22f * opticalProgress),
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.11f * opticalProgress),
                                ),
                            ),
                            size = size,
                            cornerRadius = CornerRadius(size.height / 2),
                        )
                        // 亮边：1dp，上亮下暗的渐变描边（BiliPai 简版高光边是亮边，
                        // 不是深色描边——V4.6.15 拿掉的深紫描边不要加回来）。
                        // p57: 浅栏白亮边压白内容看不见,改玫瑰深边;
                        // 泡浮出栏外时轮廓必须一眼可见。
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = if (isLightBar) {
                                    listOf(
                                        GlassTokens.RoseIconLight.copy(alpha = 0.55f * opticalProgress),
                                        GlassTokens.RoseIconLight.copy(alpha = 0.18f * opticalProgress),
                                        GlassTokens.RoseIconLight.copy(alpha = 0.40f * opticalProgress),
                                    )
                                } else {
                                    listOf(
                                        Color.White.copy(alpha = 0.65f * opticalProgress),
                                        Color.White.copy(alpha = 0.06f * opticalProgress),
                                        Color.White.copy(alpha = 0.14f * opticalProgress),
                                    )
                                },
                            ),
                            size = size,
                            cornerRadius = CornerRadius(size.height / 2),
                            style = Stroke(width = 1.5.dp.toPx()),
                        )
                    }
                    }
                },
        ) {
            // 底衬本身就是背景，没有子内容。
        }
    }
}
