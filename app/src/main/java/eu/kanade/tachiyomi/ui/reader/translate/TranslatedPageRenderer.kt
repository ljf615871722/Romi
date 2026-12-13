package eu.kanade.tachiyomi.ui.reader.translate

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 把译文嵌回原图：白框盖字或去字修复（p19 可选）+ 中文横排居中，生成"译图"
 * （原图不改动，返回新 Bitmap；调用方负责回收旧译图）。
 *
 * 2026-12-12 Boss 真机反馈后重做盖框：P0 的框只盖识别块一小块，
 * 原文露在框外、中文像贴标签。现在框按气泡整体来：
 * - 包围盒四边外扩（原文全盖住，包括列间距里的残字边缘）；
 * - 竖排气泡（高窄）只在译文按可读字号放不下时才以中心加宽，
 *   上限页宽 34% 且不超过气泡宽 2.2 倍（2026-12-12 真机：旧版无条件
 *   加宽到 34–46% 页宽，框比气泡大一圈遮画面；收紧后本地估算
 *   框/气泡面积比约 4.6→1.3）；
 * - p42 字号一页统一基准、只缩不放大，框按译文面积收紧；
 * - 框高不够时上下对称长（不超页面），不截字。
 */
/**
 * p19 气泡渲染方式（Boss 要求自己选，阅读设置切换）：
 * - [WhiteBox] 白框盖字（现状，默认）：圆角白框盖原文写中文；
 * - [Inpaint] 去字修复：采样气泡边缘背景色渐变填充擦掉原文，
 *   无框无边、边缘羽化贴原气泡，中文直接写在修复背景上；
 *   单气泡背景太复杂（边缘采样离散）或修复异常时该气泡退白框，
 *   不整页失败、不糊成片。
 */
enum class BubbleRenderStyle { WhiteBox, Inpaint }

object TranslatedPageRenderer {

    /**
     * p26 渲染统计（入操作日志定案）：去字修复成功/退白框框数、
     * 实际处理像素、总耗时。下次 UI 超时看日志有无渲染行、
     * 退白框数即可定案卡在哪段、配额是否生效。
     */
    data class RenderStats(
        val inpainted: Int = 0,
        val whiteBoxFallback: Int = 0,
        val inpaintPixels: Long = 0L,
        val elapsedMs: Long = 0L,
        // p27 分段耗时入日志：排版/copy 在 p26 截止界外，
        // 卡住时靠这两项定案。
        val layoutMs: Long = 0L,
        val copyMs: Long = 0L,
        // p42 退白框原因汇总（如 背景复杂×3 超时×1），
        // 入日志 + 感叹号详情，Boss 能看出去字修复为何退。
        val fallbackReason: String = "",
        // p43 粉气泡叠字定位：每气泡擦除覆盖率/残留率/
        // 退白框原因，入操作日志（不含原文译文）。
        val eraseDetail: String = "",
        // p43 碰撞避让过的气泡数（收紧/缩字/微移）。
        val overlapAdjusted: Int = 0,
        // p43 贴边钳制气泡数（填充框抵页边内移）。
        val edgeClamped: Int = 0,
        // p45 神经修复（MI-GAN）：成功气泡数/总耗时/没走成
        // 的原因汇总（模型未下载/超配额/推理失败等），入日志。
        val neuralInpainted: Int = 0,
        val neuralMs: Long = 0L,
        val neuralNote: String = "",
    )

    fun render(
        source: Bitmap,
        blocks: List<TranslatedBlock>,
        style: BubbleRenderStyle = BubbleRenderStyle.WhiteBox,
        inpaintDeadlineMs: Long = Long.MAX_VALUE,
        onStage: ((String) -> Unit)? = null,
    ): Bitmap = renderWithStats(source, blocks, style, inpaintDeadlineMs, onStage).first

    /**
     * p26 去字修复黑屏转圈根治（三方讨论定案）：旧渲染无预算、
     * 无进度、不可取消，联网 4s 结束后心跳取消、文案定格，
     * 逐像素修复吞掉剩余 26s+ 直至 UI 超时。现给硬界：
     * 整页像素配额 + 单框配额 + 截止时刻（每框检查），
     * 超限/超时该框退白框，绝不整页失败、绝不无界转圈。
     * [inpaintDeadlineMs] 为 System.currentTimeMillis 墙钟截止。
     */
    fun renderWithStats(
        source: Bitmap,
        blocks: List<TranslatedBlock>,
        style: BubbleRenderStyle = BubbleRenderStyle.WhiteBox,
        inpaintDeadlineMs: Long = Long.MAX_VALUE,
        onStage: ((String) -> Unit)? = null,
        // p45 神经修复引擎（模型未下载时 isReady=false，
        // 自动不走；流式预览等快路径调用方不传）。
        neuralInpainter: NeuralInpaintEngine? = null,
    ): Pair<Bitmap, RenderStats> {
        // p29 分段心跳：渲染本体卡死（白框也卡）定位用，
        // 每段开始报一次，日志最后一段即卡点。
        val renderStartMs = System.currentTimeMillis()
        onStage?.invoke("copy")
        val result = source.copy(Bitmap.Config.ARGB_8888, true)
        onStage?.invoke("copy完成")
        val copyMs = System.currentTimeMillis() - renderStartMs
        val canvas = Canvas(result)
        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            this.style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(70, 0, 0, 0)
            this.style = Paint.Style.STROKE
            strokeWidth = max(1.5f, source.width / 900f)
        }
        // 先算全部框再避让重叠，最后大框先画、小框后画。
        // p27 排版也在截止界内：逐框查截止，超了走快速排版
        // （跳加宽试排、单次最小字号），排版不再无界拖住整页。
        val layoutStartMs = System.currentTimeMillis()
        onStage?.invoke("排版")
        val boxes = blocks
            .filter { it.translatedText.isNotBlank() }
            .mapIndexed { boxIndex, block ->
                // p30 逐框心跳：排版卡死定案到具体框。
                onStage?.invoke("排版框$boxIndex")
                layoutBox(
                    source,
                    block,
                    fastLayout = System.currentTimeMillis() >= inpaintDeadlineMs ||
                        System.currentTimeMillis() - layoutStartMs > MAX_LAYOUT_MS,
                )
            }
            .toMutableList()
        val layoutMs = System.currentTimeMillis() - layoutStartMs
        onStage?.invoke("排版完成避让")
        // p43 贴边钳制：气泡抵住页边时白填充框贴边会
        // 改掉译图边缘行列的均匀性，覆盖层裁边判定被
        // 扰动、整图被迫缩小。填充框/文字框一律内移到
        // 离页边至少 edgeInset，译图边缘与原图一致，
        // 显示尺寸只由裁边/缩放档决定，绝不因气泡贴边
        // 缩小整图。钳制数入日志。
        var edgeClamped = 0
        val edgeInset = max(6f, source.width * 0.01f)
        for (placed in boxes) {
            var clamped = false
            val fill = placed.fillBox
            if (fill.left < edgeInset) { fill.left = edgeInset; clamped = true }
            if (fill.top < edgeInset) { fill.top = edgeInset; clamped = true }
            if (fill.right > source.width - edgeInset) {
                fill.right = source.width - edgeInset; clamped = true
            }
            if (fill.bottom > source.height - edgeInset) {
                fill.bottom = source.height - edgeInset; clamped = true
            }
            val box = placed.box
            var dx = 0f
            var dy = 0f
            if (box.left < edgeInset) dx = edgeInset - box.left
            if (box.right > source.width - edgeInset) {
                dx = source.width - edgeInset - box.right
            }
            if (box.top < edgeInset) dy = edgeInset - box.top
            if (box.bottom > source.height - edgeInset) {
                dy = source.height - edgeInset - box.bottom
            }
            if (dx != 0f || dy != 0f) {
                box.offset(dx, dy)
                if (fill !== box) fill.offset(dx, dy)
                clamped = true
            }
            // 填充框不得小于文字框（钳制后回扩到文字框）。
            if (fill !== box) {
                fill.left = min(fill.left, box.left)
                fill.top = min(fill.top, box.top)
                fill.right = max(fill.right, box.right)
                fill.bottom = max(fill.bottom, box.bottom)
            }
            if (clamped) edgeClamped++
        }
        val overlapAdjusted = resolveOverlaps(boxes, source.width, source.height)
        onStage?.invoke("绘制")
        boxes.sortByDescending { it.box.width() * it.box.height() }
        var inpainted = 0
        var whiteBoxFallback = 0
        var inpaintPixels = 0L
        val fallbackReasons = mutableMapOf<String, Int>()
        val eraseDetails = mutableListOf<String>()
        val neuralStats = NeuralStats()
        for ((boxIndex, placed) in boxes.withIndex()) {
            onStage?.invoke("绘制框$boxIndex")
            val area = placed.originalRect.width().toLong() *
                placed.originalRect.height().toLong()
            // p26 硬界：超整页/单框像素配额或已过截止时刻，
            // 该框直接退白框，不进逐像素循环。
            val inpaintAllowed = style == BubbleRenderStyle.Inpaint &&
                area <= MAX_INPAINT_BOX_PIXELS &&
                inpaintPixels + area <= MAX_INPAINT_PAGE_PIXELS &&
                System.currentTimeMillis() < inpaintDeadlineMs
            if (inpaintAllowed) {
                val failReason = drawInpainted(
                    canvas, source, result, placed, inpaintDeadlineMs,
                    eraseDetails, neuralInpainter, neuralStats)
                if (failReason == null) {
                    inpainted++
                    inpaintPixels += area
                    continue
                }
                fallbackReasons[failReason] =
                    (fallbackReasons[failReason] ?: 0) + 1
            } else if (style == BubbleRenderStyle.Inpaint) {
                val reason = if (System.currentTimeMillis() >=
                    inpaintDeadlineMs) "超时" else "超配额"
                fallbackReasons[reason] =
                    (fallbackReasons[reason] ?: 0) + 1
            }
            if (style == BubbleRenderStyle.Inpaint) whiteBoxFallback++
            drawPlaced(canvas, source.width, placed, boxPaint, borderPaint)
        }
        return result to RenderStats(
            inpainted = inpainted,
            whiteBoxFallback = whiteBoxFallback,
            inpaintPixels = inpaintPixels,
            elapsedMs = System.currentTimeMillis() - renderStartMs,
            layoutMs = layoutMs,
            copyMs = copyMs,
            fallbackReason = fallbackReasons.entries
                .joinToString(" ") { "${it.key}×${it.value}" },
            eraseDetail = eraseDetails.joinToString(" "),
            overlapAdjusted = overlapAdjusted,
            edgeClamped = edgeClamped,
            neuralInpainted = neuralStats.used,
            neuralMs = neuralStats.ms,
            neuralNote = neuralStats.reasons.entries
                .joinToString(" ") { "${it.key}×${it.value}" },
        )
    }

    /** p45 神经修复整页统计（配额/耗时/跳过原因）。 */
    private class NeuralStats {
        var used = 0
        var ms = 0L
        val reasons = mutableMapOf<String, Int>()
        fun note(reason: String) {
            reasons[reason] = (reasons[reason] ?: 0) + 1
        }
    }

    private class PlacedBox(
        val box: RectF,
        var layout: android.text.StaticLayout?,
        val pad: Float,
        val text: String,
        var textSize: Float,
        // p42 填充区：检测到气泡时为气泡整体（白框贴合
        // 原气泡），否则与文字框相同。
        val fillBox: RectF,
        val bubbleDetected: Boolean,
        // p42 竖排中文（高窄气泡）：列数/每列字数。
        val vertical: Boolean = false,
        val charsPerColumn: Int = 0,
        // 原文包围盒：去字修复只擦这块里的笔画 mask。
        val originalRect: android.graphics.Rect,
    )

    /**
     * p43 碰撞避让（Boss 真机：右边上下两白框压在一起）：
     * 旧版只比文字框、重叠 <=小框 8% 还放行，但白框画的
     * 是 fillBox（整个气泡），气泡框比文字框大一圈，相邻
     * 气泡的白填充就互相压。现按实际绘制区（文字框与
     * 填充框并集）判碰撞，任意重叠都处理，顺序：
     * 1) 收紧填充框（向文字框内缩，不动字）；
     * 2) 缩小字号重排并收紧文字框；
     * 3) 沿穿透较浅轴微移小框（贴边推不动则推大框反向）。
     * 返回被避让调整过的气泡数，入操作日志。
     */
    private fun resolveOverlaps(
        boxes: MutableList<PlacedBox>,
        pageWidth: Int,
        pageHeight: Int,
    ): Int {
        fun eff(placed: PlacedBox): RectF = RectF(
            min(placed.box.left, placed.fillBox.left),
            min(placed.box.top, placed.fillBox.top),
            max(placed.box.right, placed.fillBox.right),
            max(placed.box.bottom, placed.fillBox.bottom),
        )
        val adjusted = mutableSetOf<Int>()
        repeat(6) {
            var changed = false
            for (i in boxes.indices) {
                for (j in i + 1 until boxes.size) {
                    val a = eff(boxes[i])
                    val b = eff(boxes[j])
                    val overlapW = min(a.right, b.right) - max(a.left, b.left)
                    val overlapH = min(a.bottom, b.bottom) - max(a.top, b.top)
                    if (overlapW <= 1f || overlapH <= 1f) continue
                    adjusted += i
                    adjusted += j
                    changed = true
                    val vertical = overlapH <= overlapW
                    // 1) 收紧填充框：两框各让一半，不缩进文字框。
                    for (placed in listOf(boxes[i], boxes[j])) {
                        val fill = placed.fillBox
                        if (fill === placed.box) continue
                        if (vertical) {
                            val shrink = overlapH / 2f + 2f
                            if (fill.centerY() <= placed.box.centerY()) {
                                fill.bottom = max(
                                    placed.box.bottom, fill.bottom - shrink)
                            } else {
                                fill.top = min(
                                    placed.box.top, fill.top + shrink)
                            }
                        } else {
                            val shrink = overlapW / 2f + 2f
                            if (fill.centerX() <= placed.box.centerX()) {
                                fill.right = max(
                                    placed.box.right, fill.right - shrink)
                            } else {
                                fill.left = min(
                                    placed.box.left, fill.left + shrink)
                            }
                        }
                    }
                    val a2 = eff(boxes[i])
                    val b2 = eff(boxes[j])
                    val ow2 = min(a2.right, b2.right) - max(a2.left, b2.left)
                    val oh2 = min(a2.bottom, b2.bottom) - max(a2.top, b2.top)
                    if (ow2 <= 1f || oh2 <= 1f) continue
                    // 2) 缩字号收紧文字框（下限页宽 2.1%）。
                    val minSize = (pageWidth * MIN_TEXT_RATIO)
                        .coerceIn(18f, 64f)
                    for (placed in listOf(boxes[i], boxes[j])) {
                        if (placed.textSize <= minSize + 0.5f) continue
                        val newSize = max(minSize, placed.textSize * 0.9f)
                        val ratio = newSize / placed.textSize
                        placed.textSize = newSize
                        val box = placed.box
                        val cx = box.centerX()
                        val cy = box.centerY()
                        val newW = max(
                            placed.pad * 2 + 32f,
                            (box.width() - placed.pad * 2) * ratio +
                                placed.pad * 2,
                        )
                        val newH = max(
                            placed.pad * 2 + newSize * 1.2f,
                            (box.height() - placed.pad * 2) * ratio +
                                placed.pad * 2,
                        )
                        box.set(
                            cx - newW / 2f, cy - newH / 2f,
                            cx + newW / 2f, cy + newH / 2f,
                        )
                        if (!placed.vertical) {
                            placed.layout = buildLayout(
                                placed.text,
                                (box.width() - placed.pad * 2).toInt()
                                    .coerceAtLeast(32),
                                newSize,
                            )
                            val needH = (placed.layout?.height ?: 0) +
                                placed.pad * 2
                            if (needH > box.height()) {
                                val grow = (needH - box.height()) / 2f
                                box.top -= grow
                                box.bottom += grow
                            }
                        }
                        // 填充框同步收紧到不小于文字框。
                        val fill = placed.fillBox
                        if (fill !== box) {
                            fill.left = min(fill.left, box.left)
                            fill.top = min(fill.top, box.top)
                            fill.right = max(fill.right, box.right)
                            fill.bottom = max(fill.bottom, box.bottom)
                        }
                    }
                    val a3 = eff(boxes[i])
                    val b3 = eff(boxes[j])
                    val ow3 = min(a3.right, b3.right) - max(a3.left, b3.left)
                    val oh3 = min(a3.bottom, b3.bottom) - max(a3.top, b3.top)
                    if (ow3 <= 1f || oh3 <= 1f) continue
                    // 3) 微移：小框沿浅轴远离，贴边则大框反向让。
                    val smallIdx = if (
                        a3.width() * a3.height() <= b3.width() * b3.height()
                    ) i else j
                    val bigIdx = if (smallIdx == i) j else i
                    fun move(idx: Int, dx: Float, dy: Float): Boolean {
                        val placed = boxes[idx]
                        val oldL = placed.box.left
                        val oldT = placed.box.top
                        placed.box.offset(dx, dy)
                        clampToPage(placed.box, pageWidth, pageHeight)
                        val realDx = placed.box.left - oldL
                        val realDy = placed.box.top - oldT
                        if (placed.fillBox !== placed.box) {
                            placed.fillBox.offset(realDx, realDy)
                        }
                        return kotlin.math.abs(realDx) > 0.5f ||
                            kotlin.math.abs(realDy) > 0.5f
                    }
                    val smallEff = eff(boxes[smallIdx])
                    val bigEff = eff(boxes[bigIdx])
                    if (oh3 <= ow3) {
                        val dir = if (smallEff.centerY() >= bigEff.centerY()) {
                            1f
                        } else {
                            -1f
                        }
                        if (!move(smallIdx, 0f, dir * (oh3 + 4f))) {
                            move(bigIdx, 0f, -dir * (oh3 + 4f))
                        }
                    } else {
                        val dir = if (smallEff.centerX() >= bigEff.centerX()) {
                            1f
                        } else {
                            -1f
                        }
                        if (!move(smallIdx, dir * (ow3 + 4f), 0f)) {
                            move(bigIdx, -dir * (ow3 + 4f), 0f)
                        }
                    }
                }
            }
            if (!changed) return adjusted.size
        }
        return adjusted.size
    }

    private fun clampToPage(box: RectF, pageWidth: Int, pageHeight: Int) {
        if (box.left < 0f) box.offset(-box.left, 0f)
        if (box.right > pageWidth) box.offset(pageWidth - box.right, 0f)
        if (box.top < 0f) box.offset(0f, -box.top)
        if (box.bottom > pageHeight) box.offset(0f, pageHeight - box.bottom)
        box.left = max(0f, box.left)
        box.top = max(0f, box.top)
    }

    /**
     * p42 白框盖字：白色圆角框 + 描边，视觉上明确是框；
     * 检测到气泡时框贴合气泡整体（大圆角近椭圆），
     * 没检测到时框贴合译文。与去字修复（无框、文字直
     * 接嵌进原气泡背景）样式明显不同。
     */
    private fun drawPlaced(
        canvas: Canvas,
        pageWidth: Int,
        placed: PlacedBox,
        boxPaint: Paint,
        borderPaint: Paint,
    ) {
        val fill = placed.fillBox
        val radius = if (placed.bubbleDetected) {
            min(fill.width(), fill.height()) * 0.42f
        } else {
            max(14f, pageWidth / 70f)
        }
        canvas.drawRoundRect(fill, radius, radius, boxPaint)
        canvas.drawRoundRect(fill, radius, radius, borderPaint)
        drawText(canvas, placed, Color.BLACK)
    }

    /** p42 译文绘制：横排 StaticLayout / 竖排逐字成列。 */
    private fun drawText(canvas: Canvas, placed: PlacedBox, color: Int) {
        val box = placed.box
        if (!placed.vertical) {
            val layout = placed.layout ?: return
            // 横排在文字框内居中；字色非黑时同字号重建。
            val drawLayout = if (color == Color.BLACK) {
                layout
            } else {
                buildLayout(
                    placed.text,
                    (box.width() - placed.pad * 2).toInt()
                        .coerceAtLeast(32),
                    placed.textSize, color,
                )
            }
            canvas.save()
            canvas.translate(
                box.left + placed.pad,
                box.top + (box.height() - drawLayout.height) / 2f,
            )
            drawLayout.draw(canvas)
            canvas.restore()
            return
        }
        // 竖排中文：列从右往左、字从上往下（Sumi/Ballons
        // 高窄气泡做法），不为横排把气泡撑宽。
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = placed.textSize
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val chars = placed.text.toList()
        val perColumn = max(1, placed.charsPerColumn)
        val columns = (chars.size + perColumn - 1) / perColumn
        val colWidth = placed.textSize * 1.18f
        val cellHeight = placed.textSize * 1.08f
        val textHeight = min(perColumn, chars.size) * cellHeight
        val startY = box.top + (box.height() - textHeight) / 2f
        val rightX = box.centerX() + (columns - 1) * colWidth / 2f
        val fm = paint.fontMetrics
        val baselineOffset = -(fm.ascent + fm.descent) / 2f
        chars.forEachIndexed { index, ch ->
            val col = index / perColumn
            val row = index % perColumn
            canvas.drawText(
                ch.toString(),
                rightX - col * colWidth,
                startY + row * cellHeight + cellHeight / 2f +
                    baselineOffset,
                paint,
            )
        }
    }

    /**
     * p42 去字修复重做（Boss：与白框没区别）：旧版整框
     * 渐变填充，气泡是白的填出来就是白框，只是少描边。
     * 成熟管线（BallonsTranslator/manga-image-translator）
     * 是擦除与排版分离：只擦原文笔画 mask、保留气泡轮
     * 廓与背景，译文直接嵌进原气泡，无框。现：
     * - 只在原文包围盒内找与背景反差大的笔画像素（mask），
     *   膨胀 1px 包住笔画残影，填回背景色（上下边色渐变）；
     * - 气泡轮廓、网点、画面其余像素原样保留，不画框；
     * - 背景太复杂（边缘采样离散/笔画占比异常）才退白框，
     *   返回原因字符串入日志与详情；成功返回 null。
     * 像素循环只跑原文框裁剪区，受配额+截止时刻硬界。
     */
    private fun drawInpainted(
        canvas: Canvas,
        source: Bitmap,
        result: Bitmap,
        placed: PlacedBox,
        deadlineMs: Long = Long.MAX_VALUE,
        eraseDetails: MutableList<String>? = null,
        neuralInpainter: NeuralInpaintEngine? = null,
        neuralStats: NeuralStats? = null,
    ): String? {
        return try {
            if (System.currentTimeMillis() >= deadlineMs) {
                return "超时"
            }
            val rect = placed.originalRect
            val margin = max(4, (placed.pad / 2f).toInt())
            val left = (rect.left - margin).coerceIn(0, source.width - 1)
            val top = (rect.top - margin).coerceIn(0, source.height - 1)
            val right = (rect.right + margin)
                .coerceIn(left + 1, source.width)
            val bottom = (rect.bottom + margin)
                .coerceIn(top + 1, source.height)
            val w = right - left
            val h = bottom - top
            if (w < 24 || h < 24) return "区域太小"
            val pixels = IntArray(w * h)
            source.getPixels(pixels, 0, w, left, top, w, h)
            // 背景色：四边内侧中位数（抗笔画）。p45 起边缘
            // 离散不再直接退白框：先记复杂标记，mask 还可靠
            // 时改走神经修复补全画面；mask 参考色退用整框
            // 边框环中位色。
            val inset = 3
            val topColor = edgeMedian(source, left, top + inset, right, top + inset)
            val bottomColor = edgeMedian(
                source, left, bottom - 1 - inset, right, bottom - 1 - inset)
            val edgeComplex = topColor == null || bottomColor == null
            val bg = if (topColor != null && bottomColor != null) {
                blendColor(topColor, bottomColor, 0.5f)
            } else {
                borderMedianColor(pixels, w, h)
            }
            val bgLum = luminance(bg)
            // p43 粉气泡叠字根治（Boss 真机：粉气泡原字没
            // 擦干净、中文黑字叠上去；白气泡正常）：旧判定
            // 只看亮度反差 >0.31，白底黑字成立，但粉字压
            // 浅粉底亮度差只有约 0.2，笔画整片漏检、mask
            // 近乎为空却仍报修复成功。现笔画判定 = 亮度反差
            // >0.22 或 RGB 颜色距离 >85（饱和色字与浅色底
            // 色距大），彩色气泡同样擦得掉。
            fun colorDist(color: Int): Float {
                val dr = (Color.red(color) - Color.red(bg)).toFloat()
                val dg = (Color.green(color) - Color.green(bg)).toFloat()
                val db = (Color.blue(color) - Color.blue(bg)).toFloat()
                return kotlin.math.sqrt(dr * dr + dg * dg + db * db)
            }
            val mask = BooleanArray(w * h)
            var maskCount = 0
            for (i in pixels.indices) {
                val lumDiff = kotlin.math.abs(luminance(pixels[i]) - bgLum)
                if (lumDiff > 0.22f || colorDist(pixels[i]) > 85f) {
                    mask[i] = true
                    maskCount++
                }
            }
            val coverage = maskCount.toFloat() / (w * h)
            fun detail(reason: String, residual: Float = -1f) {
                eraseDetails?.add(
                    "框${placed.originalRect.left},${placed.originalRect.top}" +
                        " 覆盖${(coverage * 100).toInt()}%" +
                        (if (residual >= 0f) {
                            " 残留${(residual * 100).toInt()}%"
                        } else {
                            ""
                        }) +
                        " $reason",
                )
            }
            // 膨胀包住抗锯齿残影：彩色底膨胀 2px（粉字
            // 边缘渐变宽），中性底 1px；其余像素不动。
            val bgSaturation = max(
                Color.red(bg), max(Color.green(bg), Color.blue(bg)),
            ) - min(
                Color.red(bg), min(Color.green(bg), Color.blue(bg)),
            )
            val dilateRadius = if (bgSaturation > 40) 2 else 1
            var dilated = mask
            repeat(dilateRadius) {
                val next = BooleanArray(w * h)
                for (y in 0 until h) {
                    for (x in 0 until w) {
                        val i = y * w + x
                        next[i] = dilated[i] ||
                            (x > 0 && dilated[i - 1]) ||
                            (x < w - 1 && dilated[i + 1]) ||
                            (y > 0 && dilated[i - w]) ||
                            (y < h - 1 && dilated[i + w])
                    }
                }
                dilated = next
            }
            // p43 残留判定：膨胀后仍有成片与背景色距 >55
            // 的像素（排除外圈 3px 气泡轮廓），说明原字
            // 没擦干净——提交像素前退白框盖字，宁可白框
            // 也不能中文叠原字。残留率入日志定位。
            var residualCount = 0
            for (y in 3 until h - 3) {
                for (x in 3 until w - 3) {
                    val i = y * w + x
                    if (!dilated[i] && colorDist(pixels[i]) > 55f) {
                        residualCount++
                    }
                }
            }
            val residualRatio = residualCount.toFloat() / (w * h)
            val hasResidual = residualRatio > 0.006f &&
                residualCount > maskCount * 0.25f

            // p45 快路径判定分档：
            // - 覆盖率 <0.8%：原字没检出来，mask 不可靠，
            //   神经修复也会漏字，宁退白框也不能叠字；
            // - 覆盖率 >65%：mask 把大半画面都圈了，神经
            //   补出来等于重画，退白框更可控；
            // - 背景复杂（边缘离散）/覆盖 45~65%/残留：
            //   mask 仍是文字形状，改走神经修复补画面，
            //   失败再退白框；
            // - 其余纯色/渐变气泡保持现有快路径，毫秒级。
            val fastFail: String? = when {
                maskCount == 0 || coverage < 0.008f -> "擦除不足"
                coverage > 0.65f -> "背景复杂"
                edgeComplex || coverage > 0.45f -> "背景复杂"
                hasResidual -> "擦除残留"
                else -> null
            }
            if (fastFail != null) {
                val neuralCandidate = fastFail != "擦除不足" &&
                    coverage <= 0.65f
                if (neuralCandidate) {
                    // 残留像素一并进 mask，神经修复连残影
                    // 一起补掉；mask 再膨胀 1px 包住边缘。
                    if (hasResidual) {
                        for (y in 3 until h - 3) {
                            for (x in 3 until w - 3) {
                                val i = y * w + x
                                if (!dilated[i] &&
                                    colorDist(pixels[i]) > 55f
                                ) {
                                    dilated[i] = true
                                }
                            }
                        }
                    }
                    val neuralOk = tryNeuralInpaint(
                        canvas, source, result, placed,
                        left, top, w, h, dilated, bgLum,
                        deadlineMs, neuralInpainter, neuralStats,
                    )
                    if (neuralOk) {
                        detail("神经修复成功", residualRatio)
                        return null
                    }
                }
                detail("${fastFail}退白框", residualRatio)
                return fastFail
            }
            if (System.currentTimeMillis() >= deadlineMs) {
                return "超时"
            }
            detail("修复成功", residualRatio)
            val fillTop = topColor ?: bg
            val fillBottom = bottomColor ?: bg
            for (y in 0 until h) {
                val rowColor = blendColor(
                    fillTop, fillBottom,
                    if (h <= 1) 0f else y.toFloat() / (h - 1),
                )
                val base = y * w
                for (x in 0 until w) {
                    if (dilated[base + x]) pixels[base + x] = rowColor
                }
            }
            result.setPixels(pixels, 0, w, left, top, w, h)
            val textColor = if (bgLum > 0.55f) Color.BLACK else Color.WHITE
            drawText(canvas, placed, textColor)
            null
        } catch (e: Exception) {
            "异常"
        }
    }

    /**
     * p45 神经修复一块气泡：裁剪区向外扩上下文（模型要看
     * 周围画面才能续网点/发丝，扩 50% 且至少 32px，夹页内），
     * mask 只含原文笔迹；模型输出只贴 mask 内像素，未遮像素
     * 逐字节不动。配额每页 [MAX_NEURAL_BOXES_PER_PAGE] 框，
     * 超配额/过截止/模型未就绪/推理失败都返回 false 退白框，
     * 原因记入 [neuralStats] 入操作日志（不记文本）。
     */
    private fun tryNeuralInpaint(
        canvas: Canvas,
        source: Bitmap,
        result: Bitmap,
        placed: PlacedBox,
        left: Int,
        top: Int,
        w: Int,
        h: Int,
        mask: BooleanArray,
        bgLum: Float,
        deadlineMs: Long,
        neuralInpainter: NeuralInpaintEngine?,
        neuralStats: NeuralStats?,
    ): Boolean {
        if (neuralInpainter == null || neuralStats == null) {
            neuralStats?.note("未启用")
            return false
        }
        if (!neuralInpainter.isReady()) {
            neuralStats.note("模型未下载")
            return false
        }
        if (neuralStats.used >= MAX_NEURAL_BOXES_PER_PAGE) {
            neuralStats.note("超配额")
            return false
        }
        if (System.currentTimeMillis() >= deadlineMs) {
            neuralStats.note("超时")
            return false
        }
        val padX = max(32, w / 2)
        val padY = max(32, h / 2)
        val cropLeft = (left - padX).coerceAtLeast(0)
        val cropTop = (top - padY).coerceAtLeast(0)
        val cropRight = (left + w + padX).coerceAtMost(source.width)
        val cropBottom = (top + h + padY).coerceAtMost(source.height)
        val cropW = cropRight - cropLeft
        val cropH = cropBottom - cropTop
        if (cropW < 16 || cropH < 16) {
            neuralStats.note("区域太小")
            return false
        }
        val cropMask = BooleanArray(cropW * cropH)
        val offsetX = left - cropLeft
        val offsetY = top - cropTop
        for (y in 0 until h) {
            for (x in 0 until w) {
                if (mask[y * w + x]) {
                    cropMask[(y + offsetY) * cropW + (x + offsetX)] = true
                }
            }
        }
        val crop = Bitmap.createBitmap(source, cropLeft, cropTop, cropW, cropH)
        val startMs = System.currentTimeMillis()
        val filled = try {
            neuralInpainter.inpaint(crop, cropMask)
        } finally {
            crop.recycle()
        }
        neuralStats.ms += System.currentTimeMillis() - startMs
        if (filled == null) {
            neuralStats.note(
                "推理失败:${neuralInpainter.lastFailureReason}")
            return false
        }
        try {
            val resultPixels = IntArray(cropW * cropH)
            result.getPixels(resultPixels, 0, cropW, cropLeft, cropTop, cropW, cropH)
            val filledPixels = IntArray(cropW * cropH)
            filled.getPixels(filledPixels, 0, cropW, 0, 0, cropW, cropH)
            var lumSum = 0f
            var lumCount = 0
            for (i in cropMask.indices) {
                if (cropMask[i]) {
                    resultPixels[i] = filledPixels[i]
                    lumSum += luminance(filledPixels[i])
                    lumCount++
                }
            }
            result.setPixels(
                resultPixels, 0, cropW, cropLeft, cropTop, cropW, cropH)
            // 译文字色按补后背景实际亮度定，复杂画面上
            // 黑白选反差大的一边；无样本退回原背景亮度。
            val fillLum = if (lumCount > 0) lumSum / lumCount else bgLum
            val textColor = if (fillLum > 0.55f) Color.BLACK else Color.WHITE
            drawText(canvas, placed, textColor)
            neuralStats.used++
            return true
        } finally {
            filled.recycle()
        }
    }

    /** 整框边框环中位色：边缘离散（复杂背景）时给 mask 判定一个参考色。 */
    private fun borderMedianColor(pixels: IntArray, w: Int, h: Int): Int {
        val samples = mutableListOf<Int>()
        for (x in 0 until w) {
            samples.add(pixels[x])
            samples.add(pixels[(h - 1) * w + x])
        }
        for (y in 0 until h) {
            samples.add(pixels[y * w])
            samples.add(pixels[y * w + w - 1])
        }
        fun median(values: List<Int>): Int =
            values.sorted()[values.size / 2]
        return Color.rgb(
            median(samples.map { Color.red(it) }),
            median(samples.map { Color.green(it) }),
            median(samples.map { Color.blue(it) }),
        )
    }
    private fun luminance(color: Int): Float =
        (0.299f * Color.red(color) + 0.587f * Color.green(color) +
            0.114f * Color.blue(color)) / 255f

    /**
     * 一条边内侧采样行的背景中位色；离中位色过远的采样占比
     * 超过 40% 说明这条边压在画面/复杂背景上，返回 null 退白框。
     * 原文笔画只占少数采样，中位数不受影响。
     */
    private fun edgeMedian(
        source: Bitmap,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
    ): Int? {
        val samples = mutableListOf<Int>()
        val steps = 24
        for (i in 0..steps) {
            val x = x0 + (x1 - x0) * i / steps
            val y = y0 + (y1 - y0) * i / steps
            samples.add(source.getPixel(
                x.coerceIn(0, source.width - 1),
                y.coerceIn(0, source.height - 1),
            ))
        }
        fun median(values: List<Int>): Int =
            values.sorted()[values.size / 2]
        val r = median(samples.map { Color.red(it) })
        val g = median(samples.map { Color.green(it) })
        val b = median(samples.map { Color.blue(it) })
        val far = samples.count {
            val dr = Color.red(it) - r
            val dg = Color.green(it) - g
            val db = Color.blue(it) - b
            dr * dr + dg * dg + db * db > 60 * 60
        }
        if (far.toFloat() / samples.size > 0.40f) return null
        return Color.rgb(r, g, b)
    }

    /** p26 两色均值位运算（两色 alpha 均为 FF）：逐像素热路径用。 */
    private fun blendHalf(a: Int, b: Int): Int =
        (((a and 0xFEFEFE) + (b and 0xFEFEFE)) ushr 1) or
            (0xFF shl 24)

    private fun blendColor(a: Int, b: Int, t: Float): Int {
        val r = (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt()
        val g = (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt()
        val bl = (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt()
        return Color.rgb(
            r.coerceIn(0, 255),
            g.coerceIn(0, 255),
            bl.coerceIn(0, 255),
        )
    }

    private fun layoutBox(
        source: Bitmap,
        block: TranslatedBlock,
        fastLayout: Boolean = false,
    ): PlacedBox {
        val pageWidth = source.width
        val pageHeight = source.height
        val rect = block.rect
        val pad = max(10f, pageWidth / 110f)
        // p42 气泡过大根治（Boss 真机：长句白框占半屏、
        // 短句框大片空白）。两个根源：
        // 1) 旧 fitLayout 把字号撑满框高（上限 56px，约
        //    20sp），框越高字越大、字越大框再长高；
        // 2) 框尺寸只按 OCR 包围盒外扩，簇合并偏宽时框
        //    跟着宽，译文短也留大片空白遮画面。
        // 对照 manga-image-translator / 专业嵌字：一页一个
        // 基准字号，不为填满气泡放大，只在放不下时缩小；
        // 字号按气泡区域/文本面积估算。现：
        // - 基准字号 = 页宽 3.2%（1128px 页约 36px），
        //   下限页宽 2.1%（约 24px）保可读，只缩不放大；
        // - 框按译文所需面积定尺寸（面积估算一次到位，
        //   无循环无试排，p30 卡死教训不变），宽高比跟
        //   原框走但夹在 0.5–1.6，贴合原气泡朝向；
        // - 框宽硬上限页宽 50%、高上限页高 35%，且不
        //   超原框宽 2.2 倍（原框本身更宽的旁白框除外，
        //   仍受 50% 页宽硬上限）；长句优先多行+缩字号，
        //   不无限放大框；
        // - 框至少盖住原框宽 78%/高 72%（原文主体不露
        //   边；簇合并偏宽时不被原框拖大），短句（≤4字）
        //   下限再降到 62%/58%，框随译文收紧不留空白；
        // - 译文面积超原框 2 倍时先缩字号（不低于下限）
        //   再长框，框面积尽量不超原框 2 倍。
        // p42 气泡区域检测（成熟方案核心：排版区=气泡区
        // 域而非文本行框，manga2eng/BallonsTranslator）。
        // 无气泡模型时用连通域估计：从原文框向外找与气泡
        // 背景同色的连通区，轮廓线/画面自然截断。检测到
        // 则文字排进安全区（内缩避椭圆角，Ballons 的
        // mask-safe inner area），白框贴合气泡整体；
        // 检测不到（文字压画面/SFX）走面积估算框兜底。
        // p46 门控瓣区域优先：相连双气泡连通域整片连通，
        // 安全区中心落在交界、译文串位（2026-12-14 真机）；
        // 门控给每簇自己的瓣框（共享合并框已拆分），排版
        // 居中回各自瓣内。没下模型/未覆盖走原连通域。
        val bubble = block.bubbleRect?.let { RectF(it) }
            ?: if (fastLayout) null else detectBubble(source, rect)
        val safe = bubble?.let {
            RectF(
                it.left + it.width() * 0.11f,
                it.top + it.height() * 0.09f,
                it.right - it.width() * 0.11f,
                it.bottom - it.height() * 0.09f,
            )
        }
        val targetSize = (pageWidth * TARGET_TEXT_RATIO)
            .coerceIn(26f, 64f)
        val minSize = (pageWidth * MIN_TEXT_RATIO)
            .coerceIn(18f, targetSize)
        val textLen = max(1, block.translatedText.length)
        // 译文在基准字号下所需面积（字宽 1.05、行高 1.2，
        // 再留 1.6 倍给行尾空白/标点/内边距）。
        var neededArea = textLen * (targetSize * 1.05f) *
            (targetSize * 1.2f) * 1.6f
        // p42 面积守卫：译文所需面积超原框 2 倍，先按
        // 面积比缩字号（下限保可读，缩到下限仍超则长框，
        // 不截字），避免小气泡长句框膨胀数倍遮画面。
        val rectArea = max(1, rect.width()) *
            max(1, rect.height()).toFloat()
        var effectiveTarget = targetSize
        if (neededArea > rectArea * MAX_BOX_AREA_RATIO) {
            effectiveTarget = max(
                minSize,
                targetSize * sqrt(
                    rectArea * MAX_BOX_AREA_RATIO / neededArea),
            )
            neededArea = textLen * (effectiveTarget * 1.05f) *
                (effectiveTarget * 1.2f) * 1.6f
        }
        val aspect = if (safe != null) {
            (safe.width() / max(1f, safe.height()))
                .coerceIn(0.5f, 1.6f)
        } else {
            (rect.width().toFloat() / max(1, rect.height()))
                .coerceIn(0.5f, 1.6f)
        }
        // p42 均衡断行（Ballons balanced line breaking）：
        // 试行数候选，按面积+宽高比贴合+末行孤字罚分选，
        // 不只从最宽行往下缩。纯算术，无试排。
        var boxWidth = sqrt(neededArea * aspect)
        var boxHeight = sqrt(neededArea / aspect)
        var bestScore = Float.MAX_VALUE
        val maxLines = min(60, max(1, (textLen + 1) / 2))
        for (lines in 1..maxLines) {
            val perLine = (textLen + lines - 1) / lines
            if (perLine < 2 && lines > 1) break
            val w = perLine * effectiveTarget * 1.05f + pad * 2
            val h = lines * effectiveTarget * 1.2f + pad * 2
            val orphan = textLen - perLine * (lines - 1)
            val orphanPenalty = if (lines > 1 && orphan <= 1) 1.25f else 1f
            val aspectPenalty = 1f + 0.25f * kotlin.math.abs(
                kotlin.math.ln((w / h) / aspect))
            val score = w * h * aspectPenalty * orphanPenalty
            if (score < bestScore) {
                bestScore = score
                boxWidth = w
                boxHeight = h
            }
        }
        val widthCap = min(
            pageWidth * MAX_BOX_WIDTH_RATIO,
            max(rect.width() * MAX_WIDEN_RATIO + pad * 2,
                pageWidth * 0.22f),
        )
        boxWidth = boxWidth.coerceIn(
            min(pageWidth * 0.13f, widthCap), widthCap)
        // 至少盖住原文主体宽（夹在上限内），防原文露边；
        // 短句下限更低，框随译文收紧。
        val coverWidthRatio = if (textLen <= 4) 0.62f else 0.78f
        boxWidth = max(boxWidth,
            min(rect.width() * coverWidthRatio, widthCap))
        val heightCap = pageHeight * MAX_BOX_HEIGHT_RATIO
        boxHeight = boxHeight.coerceIn(
            min(pageHeight * 0.06f, heightCap), heightCap)
        val coverHeightRatio = if (textLen <= 4) 0.58f else 0.72f
        boxHeight = max(boxHeight,
            min(rect.height() * coverHeightRatio, heightCap))
        // 安全区约束：文字框不超出气泡安全区（字放不下
        // 时 fitLayout 缩字号，长句多行，不撑破气泡）。
        if (safe != null) {
            boxWidth = min(boxWidth, safe.width())
            boxHeight = min(boxHeight, safe.height())
        }
        // 以安全区/原框中心定位，夹回页面内（平移保尺寸）。
        val centerX = safe?.centerX() ?: rect.centerX().toFloat()
        val centerY = safe?.centerY() ?: rect.centerY().toFloat()
        var left = centerX - boxWidth / 2f
        var right = centerX + boxWidth / 2f
        var top = centerY - boxHeight / 2f
        var bottom = centerY + boxHeight / 2f
        if (left < 0f) {
            right -= left
            left = 0f
        }
        if (right > pageWidth) {
            left -= right - pageWidth
            right = pageWidth.toFloat()
        }
        left = max(0f, left)
        if (top < 0f) {
            bottom -= top
            top = 0f
        }
        if (bottom > pageHeight) {
            top -= bottom - pageHeight
            bottom = pageHeight.toFloat()
        }
        top = max(0f, top)

        // p42 竖排中文：高窄气泡（原文竖排）译文竖排成列
        // 贴合原气泡（Sumi/Ballons Koharu），不再为横排
        // 把框撑宽遮画面。列数放得下才竖排，否则横排。
        val safeHeight = safe?.height() ?: (bottom - top)
        val charsPerColumn = max(
            4, (safeHeight / (effectiveTarget * 1.08f)).toInt())
        val columns = (textLen + charsPerColumn - 1) / charsPerColumn
        val verticalWidth = columns * effectiveTarget * 1.18f + pad * 2
        val useVertical = !fastLayout &&
            rect.height() > rect.width() * 1.45f && textLen >= 6 &&
            verticalWidth <= min(
                pageWidth * 0.34f,
                max(rect.width() * 1.6f, pageWidth * 0.20f),
            ) && verticalWidth < right - left
        if (useVertical) {
            val vHeight = min(
                safeHeight,
                max(
                    min(perColumnHeight(charsPerColumn, textLen,
                        effectiveTarget) + pad * 2, safeHeight),
                    min(rect.height() * 0.72f, safeHeight),
                ),
            )
            val vLeft = (centerX - verticalWidth / 2f)
                .coerceIn(0f, max(0f, pageWidth - verticalWidth))
            val vTop = (centerY - vHeight / 2f)
                .coerceIn(0f, max(0f, pageHeight - vHeight))
            val vBox = RectF(
                vLeft, vTop, vLeft + verticalWidth, vTop + vHeight)
            return PlacedBox(
                vBox, null, pad, block.translatedText,
                effectiveTarget, bubble ?: vBox, bubble != null,
                vertical = true, charsPerColumn = charsPerColumn,
                originalRect = rect,
            )
        }

        val textWidth = (right - left - pad * 2).toInt().coerceAtLeast(32)
        val (layout, textSize) = if (fastLayout) {
            buildLayout(block.translatedText, textWidth, minSize) to minSize
        } else {
            fitLayout(
                block.translatedText, textWidth,
                bottom - top - pad * 2, effectiveTarget, minSize,
            )
        }
        // 字缩到下限还比框高：框上下对称长（夹在页面内），
        // 不截字；下限字号下长句行数有界，不再无限长高。
        val neededHeight = layout.height + pad * 2
        if (neededHeight > bottom - top) {
            val grow = (neededHeight - (bottom - top)) / 2f
            top = max(0f, top - grow)
            bottom = min(pageHeight.toFloat(), top + neededHeight)
            top = max(0f, bottom - neededHeight)
        }

        val box = RectF(left, top, right, bottom)
        return PlacedBox(
            box, layout, pad, block.translatedText, textSize,
            bubble ?: box, bubble != null, originalRect = rect,
        )
    }

    private fun perColumnHeight(
        charsPerColumn: Int,
        textLen: Int,
        textSize: Float,
    ): Float = min(charsPerColumn, textLen) * textSize * 1.08f

    /**
     * p42 气泡区域连通域估计（无气泡检测模型时的等价物）：
     * 窗口内降采样网格，从原文框内与背景同色的像素 BFS，
     * 气泡轮廓线/画面截断连通区，包围盒即气泡区域。
     * 泄漏到页边白底（触窗边/面积过大/填充率低）判无
     * 气泡，调用方走面积框兜底。网格上限约 180 列，
     * 单框有界，排版预算内。
     */
    private fun detectBubble(
        source: Bitmap,
        rect: android.graphics.Rect,
    ): RectF? {
        return try {
            val expandX = (rect.width() * 1.2f +
                source.width * 0.08f).toInt()
            val expandY = (rect.height() * 0.5f +
                source.height * 0.04f).toInt()
            val winLeft = max(0, rect.left - expandX)
            val winTop = max(0, rect.top - expandY)
            val winRight = min(source.width, rect.right + expandX)
            val winBottom = min(source.height, rect.bottom + expandY)
            val winW = winRight - winLeft
            val winH = winBottom - winTop
            if (winW < 40 || winH < 40) return null
            val step = max(2, winW / 180)
            val gw = winW / step
            val gh = winH / step
            if (gw < 8 || gh < 8) return null
            val colors = IntArray(gw * gh)
            for (gy in 0 until gh) {
                val y = min(source.height - 1, winTop + gy * step)
                for (gx in 0 until gw) {
                    val x = min(source.width - 1, winLeft + gx * step)
                    colors[gy * gw + gx] = source.getPixel(x, y)
                }
            }
            // 气泡背景色：原文框内亮像素中位数；亮像素太少
            // 说明文字压在画面上，无气泡。
            val rectGx0 = max(0, (rect.left - winLeft) / step)
            val rectGx1 = min(gw - 1, (rect.right - winLeft) / step)
            val rectGy0 = max(0, (rect.top - winTop) / step)
            val rectGy1 = min(gh - 1, (rect.bottom - winTop) / step)
            val lightR = mutableListOf<Int>()
            val lightG = mutableListOf<Int>()
            val lightB = mutableListOf<Int>()
            var rectCells = 0
            for (gy in rectGy0..rectGy1) {
                for (gx in rectGx0..rectGx1) {
                    rectCells++
                    val c = colors[gy * gw + gx]
                    if (luminance(c) > 0.58f) {
                        lightR.add(Color.red(c))
                        lightG.add(Color.green(c))
                        lightB.add(Color.blue(c))
                    }
                }
            }
            if (rectCells == 0 ||
                lightR.size < rectCells * 0.25f) return null
            fun median(v: List<Int>) = v.sorted()[v.size / 2]
            val bgR = median(lightR)
            val bgG = median(lightG)
            val bgB = median(lightB)
            fun passable(c: Int): Boolean {
                val dr = Color.red(c) - bgR
                val dg = Color.green(c) - bgG
                val db = Color.blue(c) - bgB
                return dr * dr + dg * dg + db * db < 70 * 70
            }
            val visited = BooleanArray(gw * gh)
            val queue = IntArray(gw * gh)
            var qHead = 0
            var qTail = 0
            for (gy in rectGy0..rectGy1) {
                for (gx in rectGx0..rectGx1) {
                    val i = gy * gw + gx
                    if (!visited[i] && passable(colors[i])) {
                        visited[i] = true
                        queue[qTail++] = i
                    }
                }
            }
            if (qTail == 0) return null
            var minGx = gw
            var maxGx = 0
            var minGy = gh
            var maxGy = 0
            var visitedCount = 0
            while (qHead < qTail) {
                val i = queue[qHead++]
                visitedCount++
                val gx = i % gw
                val gy = i / gw
                if (gx < minGx) minGx = gx
                if (gx > maxGx) maxGx = gx
                if (gy < minGy) minGy = gy
                if (gy > maxGy) maxGy = gy
                val neighbors = intArrayOf(
                    if (gx > 0) i - 1 else -1,
                    if (gx < gw - 1) i + 1 else -1,
                    if (gy > 0) i - gw else -1,
                    if (gy < gh - 1) i + gw else -1,
                )
                for (n in neighbors) {
                    if (n >= 0 && !visited[n] && passable(colors[n])) {
                        visited[n] = true
                        queue[qTail++] = n
                    }
                }
            }
            val bboxCells = (maxGx - minGx + 1) * (maxGy - minGy + 1)
            val fillRatio = visitedCount.toFloat() / max(1, bboxCells)
            val bubbleLeft = winLeft + minGx * step
            val bubbleTop = winTop + minGy * step
            val bubbleRight = min(
                source.width, winLeft + (maxGx + 1) * step)
            val bubbleBottom = min(
                source.height, winTop + (maxGy + 1) * step)
            val bubbleW = bubbleRight - bubbleLeft
            val bubbleH = bubbleBottom - bubbleTop
            val rectArea = max(1, rect.width()) *
                max(1, rect.height()).toFloat()
            val areaRatio = bubbleW * bubbleH / rectArea
            // 泄漏判定：触窗口边多、面积过大、填充率低。
            val touchEdges = (if (minGx <= 0) 1 else 0) +
                (if (maxGx >= gw - 1) 1 else 0) +
                (if (minGy <= 0) 1 else 0) +
                (if (maxGy >= gh - 1) 1 else 0)
            if (touchEdges >= 2 || fillRatio < 0.45f ||
                areaRatio < 1.05f || areaRatio > 8f ||
                bubbleW > source.width * 0.62f ||
                bubbleH > source.height * 0.45f) {
                return null
            }
            RectF(
                bubbleLeft.toFloat(), bubbleTop.toFloat(),
                bubbleRight.toFloat(), bubbleBottom.toFloat(),
            )
        } catch (e: Exception) {
            null
        }
    }

    /**
     * p42 字号只缩不放大：从基准字号起，放不下才按比例
     * 缩到下限（单次估算构建，超高只缩一档重建，最多
     * 2 次，p29 有界教训不变）。旧版按框高反推字号撑满
     * （上限 56px），大框字巨大、框再被字撑高，恶性循环
     * 占半屏。基准字号一页统一，长短句同号，长句多行。
     */
    private fun fitLayout(
        text: String,
        width: Int,
        maxHeight: Float,
        targetSize: Float,
        minSize: Float,
        textColor: Int = Color.BLACK,
    ): Pair<StaticLayout, Float> {
        val charsPerLine = max(1f, width / (targetSize * 1.05f))
        val linesAtTarget = max(1f, text.length / charsPerLine)
        val heightAtTarget = linesAtTarget * targetSize * 1.2f
        var size = if (heightAtTarget <= maxHeight) {
            targetSize
        } else {
            targetSize * maxHeight / heightAtTarget
        }
        size = (size / TEXT_SIZE_STEP).toInt() * TEXT_SIZE_STEP
        size = size.coerceIn(minSize, targetSize)
        var layout = buildLayout(text, width, size, textColor)
        if (layout.height > maxHeight && size > minSize) {
            size = minSize
            layout = buildLayout(text, width, size, textColor)
        }
        return layout to size
    }

    private fun buildLayout(
        text: String,
        width: Int,
        textSize: Float,
        textColor: Int = Color.BLACK,
    ): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            this.textSize = textSize
            typeface = Typeface.DEFAULT_BOLD
        }
        // p30 异常超长译文（复读等）截断排版，StaticLayout
        // 测量成本有界，绝不整页卡死。
        val capped = if (text.length > MAX_LAYOUT_CHARS) {
            text.take(MAX_LAYOUT_CHARS) + "…"
        } else {
            text
        }
        return StaticLayout.Builder
            .obtain(capped, 0, capped.length, paint, width.coerceAtLeast(32))
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(0f, 1.2f)
            .setIncludePad(false)
            .build()
    }

    // p42 字号按页宽比例（页面图常见宽 1200–2000px，
    // 显示时整页缩放，比例字号在各分辨率下观感一致）：
    // 基准 3.2% 页宽（1128px 约 36px），下限 2.1%
    // （约 24px）保可读。只缩不放大，不撑满气泡。
    private const val TARGET_TEXT_RATIO = 0.032f
    private const val MIN_TEXT_RATIO = 0.021f
    private const val TEXT_SIZE_STEP = 2f
    // p42 框硬上限：宽不超页宽 50%、高不超页高 35%；
    // 相对原框宽不超 2.2 倍（原框更宽时受 50% 硬上限）。
    private const val MAX_BOX_WIDTH_RATIO = 0.50f
    private const val MAX_BOX_HEIGHT_RATIO = 0.35f
    private const val MAX_WIDEN_RATIO = 2.2f
    // p42 框面积软上限：超原框 2 倍先缩字号（下限保可读）。
    private const val MAX_BOX_AREA_RATIO = 2.0f

    /** p30 排版总预算：超了剩余框走快速排版。 */
    private const val MAX_LAYOUT_MS = 1_500L

    /** p30 单框排版文本上限（字）。 */
    private const val MAX_LAYOUT_CHARS = 800

    /**
     * p26 去字修复像素配额：整页最多处理 250 万像素、单框
     * 最多 60 万像素，超限退白框。正常气泡框远小于此，
     * 只有异常大框/密页才触发，保证渲染段有界。
     */
    const val MAX_INPAINT_PAGE_PIXELS = 2_500_000L
    const val MAX_INPAINT_BOX_PIXELS = 600_000L

    /**
     * p45 神经修复每页配额：MI-GAN 单框 512² 推理量级
     * 数百 ms~1s+，密页全走会拖慢整页；每页最多 4 框，
     * 超出退白框。真机测速后可调。
     */
    const val MAX_NEURAL_BOXES_PER_PAGE = 4
}
