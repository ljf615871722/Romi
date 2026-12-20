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
        val availW = (box.width() - placed.pad * 2).coerceAtLeast(1f)
        val availH = (box.height() - placed.pad * 2).coerceAtLeast(1f)
        if (!placed.vertical) {
            val layout = placed.layout ?: return
            // 横排在文字框内居中；字色非黑时同字号重建。
            val drawLayout = if (color == Color.BLACK) {
                layout
            } else {
                buildLayout(
                    placed.text,
                    (box.width() - placed.pad * 2).toInt()
                        .coerceAtLeast(8),
                    placed.textSize, color,
                )
            }
            // 兜底缩放：排版后若字仍比框高/宽（极小气泡/碰撞
            // 避让缩框），按比例缩到框内画，绝不越出气泡。
            val layoutW = drawLayout.width.coerceAtLeast(1).toFloat()
            val layoutH = drawLayout.height.coerceAtLeast(1).toFloat()
            val scale = min(
                1f,
                min(availW / layoutW, availH / layoutH),
            )
            val drawW = layoutW * scale
            val drawH = layoutH * scale
            canvas.save()
            canvas.translate(
                box.left + placed.pad + (availW - drawW) / 2f,
                box.top + (box.height() - drawH) / 2f,
            )
            if (scale < 1f) canvas.scale(scale, scale)
            drawLayout.draw(canvas)
            canvas.restore()
            return
        }
        // 竖排中文：列从右往左、字从上往下（Sumi/Ballons
        // 高窄气泡做法），不为横排把气泡撑宽。
        val chars = placed.text.toList()
        val perColumn = max(1, placed.charsPerColumn)
        val columns = (chars.size + perColumn - 1) / perColumn
        val rawColWidth = placed.textSize * 1.18f
        val rawCellHeight = placed.textSize * 1.08f
        val rawWidth = columns * rawColWidth
        val rawHeight = min(perColumn, chars.size) * rawCellHeight
        val scale = min(
            1f,
            min(
                availW / max(1f, rawWidth),
                availH / max(1f, rawHeight),
            ),
        )
        val textSize = placed.textSize * scale
        val colWidth = textSize * 1.18f
        val cellHeight = textSize * 1.08f
        val textHeight = min(perColumn, chars.size) * cellHeight
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            this.textSize = textSize
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val startY = box.centerY() - textHeight / 2f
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
     * - p50 网格局部背景（约 8x8 格 RGB 中位色 + 双线性）：
     *   强阈值笔画做种子，弱阈值只向与种子连通的抗锯齿边
     *   生长（连通域贴字掩膜），背景网点/渐变/阴影不进 mask；
     * - 只回填 mask 内像素为局部背景色，气泡渐变/彩底保留，
     *   不整框填白，不画框；
     * - 只有覆盖率异常（没检出字/几乎整片）或确有未擦
     *   强笔画残留才退白框；复杂背景优先神经修复，
     *   返回原因字符串入日志与详情；成功返回 null。
     * 像素循环只跑原文框裁剪区，受配额+截止时刻硬界，
     * 循环内分段查截止避免整页超时退白框。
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
            val margin = max(5, (placed.pad * 0.75f).toInt())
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
            if (System.currentTimeMillis() >= deadlineMs) return "超时"

            // p50 局部背景估计：把裁剪区切成约 8x8 网格，每格按
            // RGB 通道直方图中位色作背景（文字笔画在格内是少数，
            // 中位色抗笔画），格间双线性插值。旧版全框只取上下
            // 两条采样线一个中位色，气泡渐变/彩底/阴影会被判成
            // “背景复杂/擦除残留”整框退白框；网格中位色能跟住
            // 局部底色，掩膜只对真正比局部底更“突兀”的笔画起反应。
            val tile = max(16, kotlin.math.ceil(sqrt(w * h / 64.0)).toInt())
            val gw = max(1, (w + tile - 1) / tile)
            val gh = max(1, (h + tile - 1) / tile)
            val gridR = IntArray(gw * gh)
            val gridG = IntArray(gw * gh)
            val gridB = IntArray(gw * gh)
            val histR = IntArray(256)
            val histG = IntArray(256)
            val histB = IntArray(256)
            for (gy in 0 until gh) {
                val y0 = gy * tile
                val y1 = min(h, y0 + tile)
                for (gx in 0 until gw) {
                    val x0 = gx * tile
                    val x1 = min(w, x0 + tile)
                    java.util.Arrays.fill(histR, 0)
                    java.util.Arrays.fill(histG, 0)
                    java.util.Arrays.fill(histB, 0)
                    var count = 0
                    for (y in y0 until y1) {
                        val base = y * w
                        for (x in x0 until x1) {
                            val c = pixels[base + x]
                            histR[Color.red(c)]++
                            histG[Color.green(c)]++
                            histB[Color.blue(c)]++
                            count++
                        }
                    }
                    val gi = gy * gw + gx
                    if (count == 0) {
                        gridR[gi] = 255
                        gridG[gi] = 255
                        gridB[gi] = 255
                    } else {
                        fun median(hist: IntArray): Int {
                            var acc = 0
                            val half = (count + 1) / 2
                            for (v in 0..255) {
                                acc += hist[v]
                                if (acc >= half) return v
                            }
                            return 255
                        }
                        gridR[gi] = median(histR)
                        gridG[gi] = median(histG)
                        gridB[gi] = median(histB)
                    }
                }
                if (System.currentTimeMillis() >= deadlineMs) return "超时"
            }
            fun bgColorAt(x: Int, y: Int): Int {
                if (gw == 1 && gh == 1) {
                    return Color.rgb(gridR[0], gridG[0], gridB[0])
                }
                val fx = ((x + 0.5f) / tile - 0.5f)
                    .coerceIn(0f, (gw - 1).toFloat())
                val fy = ((y + 0.5f) / tile - 0.5f)
                    .coerceIn(0f, (gh - 1).toFloat())
                val x0 = fx.toInt()
                val y0 = fy.toInt()
                val x1 = min(gw - 1, x0 + 1)
                val y1 = min(gh - 1, y0 + 1)
                val tx = fx - x0
                val ty = fy - y0
                val i00 = y0 * gw + x0
                val i10 = y0 * gw + x1
                val i01 = y1 * gw + x0
                val i11 = y1 * gw + x1
                val rTop = gridR[i00] * (1f - tx) + gridR[i10] * tx
                val rBot = gridR[i01] * (1f - tx) + gridR[i11] * tx
                val gTop = gridG[i00] * (1f - tx) + gridG[i10] * tx
                val gBot = gridG[i01] * (1f - tx) + gridG[i11] * tx
                val bTop = gridB[i00] * (1f - tx) + gridB[i10] * tx
                val bBot = gridB[i01] * (1f - tx) + gridB[i11] * tx
                return Color.rgb(
                    (rTop * (1f - ty) + rBot * ty).toInt().coerceIn(0, 255),
                    (gTop * (1f - ty) + gBot * ty).toInt().coerceIn(0, 255),
                    (bTop * (1f - ty) + bBot * ty).toInt().coerceIn(0, 255),
                )
            }
            var avgR = 0f
            var avgG = 0f
            var avgB = 0f
            val gridCount = gw * gh
            for (i in 0 until gridCount) {
                avgR += gridR[i]
                avgG += gridG[i]
                avgB += gridB[i]
            }
            avgR /= gridCount
            avgG /= gridCount
            avgB /= gridCount
            var complexCells = 0
            for (i in 0 until gridCount) {
                val dr = gridR[i] - avgR
                val dg = gridG[i] - avgG
                val db = gridB[i] - avgB
                if (dr * dr + dg * dg + db * db > 100f * 100f) {
                    complexCells++
                }
            }
            val edgeComplex =
                complexCells.toFloat() / gridCount > 0.45f
            val bgLum = (0.299f * avgR + 0.587f * avgG +
                0.114f * avgB) / 255f
            val bgSaturation = max(avgR, max(avgG, avgB)) -
                min(avgR, min(avgG, avgB))

            fun colorDist(color: Int, ref: Int): Float {
                val dr = (Color.red(color) - Color.red(ref)).toFloat()
                val dg = (Color.green(color) - Color.green(ref)).toFloat()
                val db = (Color.blue(color) - Color.blue(ref)).toFloat()
                return kotlin.math.sqrt(dr * dr + dg * dg + db * db)
            }
            // p50 双阈值+连通域贴字掩膜（不再整片阈值）：
            // - 强笔画（与局部背景反差大）做种子；
            // - 弱阈值把抗锯齿边缘/浅色笔画一并纳入，但只保留
            //   与强种子连通的弱像素——背景网点、气泡阴影、纸纹
            //   即使超过弱阈值，因没有强种子也不会进 mask；
            // - 掩膜只贴字形，不再把大片背景算成笔画，也不再因
            //   上下采样线离散/全局色距残留整框退白框。
            val flags = ByteArray(w * h)
            var strongCount = 0
            for (y in 0 until h) {
                val base = y * w
                for (x in 0 until w) {
                    val i = base + x
                    val p = pixels[i]
                    val bg = bgColorAt(x, y)
                    val lumDiff =
                        kotlin.math.abs(luminance(p) - luminance(bg))
                    val dist = colorDist(p, bg)
                    // p52 弱阈值下调（0.06/24 → 0.025/10）：把原文
                    // 浅色抗锯齿灰边也纳入弱像素，靠强种子连通
                    // 生长只吃贴字边缘，不碰离字的背景/网点。
                    if (lumDiff <= 0.025f && dist <= 10f) continue
                    val strong = lumDiff > 0.18f || dist > 64f
                    flags[i] = (if (strong) 3 else 1).toByte()
                    if (strong) strongCount++
                }
                if ((y and 31) == 31 &&
                    System.currentTimeMillis() >= deadlineMs
                ) {
                    return "超时"
                }
            }
            if (strongCount == 0) {
                eraseDetails?.add(
                    "框${placed.originalRect.left},${placed.originalRect.top}" +
                        " 覆盖0% 擦除不足退白框",
                )
                return "擦除不足"
            }
            val mask = BooleanArray(w * h)
            val queue = IntArray(w * h)
            var maskCount = 0
            for (start in flags.indices) {
                val f = flags[start].toInt()
                if ((f and 3) == 0 || (f and 4) != 0) continue
                var head = 0
                var tail = 0
                flags[start] = (f or 4).toByte()
                queue[tail++] = start
                var compStrong = 0
                var popped = 0
                while (head < tail) {
                    if ((popped++ and 0x3FFF) == 0 &&
                        System.currentTimeMillis() >= deadlineMs
                    ) {
                        return "超时"
                    }
                    val idx = queue[head++]
                    if ((flags[idx].toInt() and 2) != 0) compStrong++
                    val x = idx % w
                    val y = idx / w
                    val x0 = if (x > 0) x - 1 else 0
                    val x1 = if (x < w - 1) x + 1 else w - 1
                    val y0 = if (y > 0) y - 1 else 0
                    val y1 = if (y < h - 1) y + 1 else h - 1
                    // 8 邻接：斜向笔画（撇/捺）与抗锯齿边不断裂。
                    for (ny in y0..y1) {
                        val rowBase = ny * w
                        for (nx in x0..x1) {
                            if (nx == x && ny == y) continue
                            val n = rowBase + nx
                            val nf = flags[n].toInt()
                            if ((nf and 3) != 0 && (nf and 4) == 0) {
                                flags[n] = (nf or 4).toByte()
                                queue[tail++] = n
                            }
                        }
                    }
                }
                if (compStrong > 0) {
                    for (k in 0 until tail) mask[queue[k]] = true
                    maskCount += tail
                }
                if ((start and 0x3FFF) == 0 &&
                    System.currentTimeMillis() >= deadlineMs
                ) {
                    return "超时"
                }
            }
            // 气泡框硬裁剪范围（bubbleDetected 时）：像素中心落在
            // fillBox 内才允许进掩膜/膨胀；越界直接剔除，避免擦到
            // 气泡描边或框外画面。
            val clipL: Int
            val clipT: Int
            val clipR: Int
            val clipB: Int
            if (placed.bubbleDetected) {
                clipL = kotlin.math.ceil(
                    placed.fillBox.left - left - 0.5f,
                ).toInt().coerceIn(0, w)
                clipT = kotlin.math.ceil(
                    placed.fillBox.top - top - 0.5f,
                ).toInt().coerceIn(0, h)
                clipR = kotlin.math.ceil(
                    placed.fillBox.right - left - 0.5f,
                ).toInt().coerceIn(0, w)
                clipB = kotlin.math.ceil(
                    placed.fillBox.bottom - top - 0.5f,
                ).toInt().coerceIn(0, h)
            } else {
                clipL = 0
                clipT = 0
                clipR = w
                clipB = h
            }
            fun insideClip(x: Int, y: Int): Boolean =
                x >= clipL && x < clipR && y >= clipT && y < clipB
            fun isStrong(x: Int, y: Int): Boolean {
                val p = pixels[y * w + x]
                val bg = bgColorAt(x, y)
                val lumDiff =
                    kotlin.math.abs(luminance(p) - luminance(bg))
                return lumDiff > 0.18f || colorDist(p, bg) > 64f
            }
            // 掩膜先按气泡框硬裁剪，后续补漏/膨胀都在框内。
            var clippedMaskCount = 0
            for (y in 0 until h) {
                val base = y * w
                for (x in 0 until w) {
                    val i = base + x
                    if (!insideClip(x, y)) {
                        mask[i] = false
                    } else if (mask[i]) {
                        clippedMaskCount++
                    }
                }
            }
            maskCount = clippedMaskCount

            // p54 残差补漏：未进掩膜的强笔画像素按 8 邻接连通域
            // 整体加回掩膜一起重填，避免漏擦一个字/半笔；只在
            // fillBox 裁剪区内补，不把框外背景细节算进来。
            val residualSeen = BooleanArray(w * h)
            var residualFilled = 0
            for (start in 0 until w * h) {
                if (mask[start] || residualSeen[start]) continue
                val sx = start % w
                val sy = start / w
                if (!insideClip(sx, sy) || !isStrong(sx, sy)) continue
                var head = 0
                var tail = 0
                residualSeen[start] = true
                queue[tail++] = start
                while (head < tail) {
                    if ((head and 0x3FFF) == 0 &&
                        System.currentTimeMillis() >= deadlineMs
                    ) {
                        return "超时"
                    }
                    val idx = queue[head++]
                    val x = idx % w
                    val y = idx / w
                    val x0 = max(clipL, x - 1)
                    val x1 = min(clipR - 1, x + 1)
                    val y0 = max(clipT, y - 1)
                    val y1 = min(clipB - 1, y + 1)
                    for (ny in y0..y1) {
                        val rowBase = ny * w
                        for (nx in x0..x1) {
                            val n = rowBase + nx
                            if (mask[n] || residualSeen[n]) continue
                            if (!isStrong(nx, ny)) continue
                            residualSeen[n] = true
                            queue[tail++] = n
                        }
                    }
                }
                if (tail > 0) {
                    for (k in 0 until tail) mask[queue[k]] = true
                    maskCount += tail
                    residualFilled += tail
                }
                if ((start and 0x3FFF) == 0 &&
                    System.currentTimeMillis() >= deadlineMs
                ) {
                    return "超时"
                }
            }
            val maskCoverage = maskCount.toFloat() / (w * h)
            val residualRatio = residualFilled.toFloat() / (w * h)

            // p54 距离变换自适应膨胀：
            // - depth：掩膜内到最近背景边缘的 chamfer 距离变换，
            //   笔画越粗（离背景边缘越远）允许外扩越多，细笔画
            //   少扩，替代固定 3/4px；
            // - toMask：背景到最近掩膜像素的距离变换，决定外扩
            //   距离；候选像素再按“到背景区域（fillBox/裁剪区）
            //   边缘的距离”限膨胀上限，贴边处不外扩，避免吃气泡边；
            // - 保护非掩膜内的高反差像素（气泡描边/未连通深色
            //   笔画），膨胀不越过它们。
            val dInf = 1_000_000
            val depth = IntArray(w * h)
            val toMask = IntArray(w * h)
            for (i in 0 until w * h) {
                if (mask[i]) {
                    depth[i] = dInf
                    toMask[i] = 0
                } else {
                    depth[i] = 0
                    toMask[i] = dInf
                }
            }
            for (y in 0 until h) {
                val base = y * w
                for (x in 0 until w) {
                    val i = base + x
                    if (depth[i] != 0) {
                        var d = depth[i]
                        if (x > 0) d = min(d, depth[i - 1] + 3)
                        if (y > 0) {
                            d = min(d, depth[i - w] + 3)
                            if (x > 0) d = min(d, depth[i - w - 1] + 4)
                            if (x < w - 1) d = min(d, depth[i - w + 1] + 4)
                        }
                        depth[i] = d
                    }
                    if (toMask[i] != 0) {
                        var d = toMask[i]
                        if (x > 0) d = min(d, toMask[i - 1] + 3)
                        if (y > 0) {
                            d = min(d, toMask[i - w] + 3)
                            if (x > 0) d = min(d, toMask[i - w - 1] + 4)
                            if (x < w - 1) d = min(d, toMask[i - w + 1] + 4)
                        }
                        toMask[i] = d
                    }
                }
                if ((y and 31) == 31 &&
                    System.currentTimeMillis() >= deadlineMs
                ) {
                    return "超时"
                }
            }
            for (y in h - 1 downTo 0) {
                val base = y * w
                for (x in w - 1 downTo 0) {
                    val i = base + x
                    if (depth[i] != 0) {
                        var d = depth[i]
                        if (x < w - 1) d = min(d, depth[i + 1] + 3)
                        if (y < h - 1) {
                            d = min(d, depth[i + w] + 3)
                            if (x < w - 1) d = min(d, depth[i + w + 1] + 4)
                            if (x > 0) d = min(d, depth[i + w - 1] + 4)
                        }
                        depth[i] = d
                    }
                    if (toMask[i] != 0) {
                        var d = toMask[i]
                        if (x < w - 1) d = min(d, toMask[i + 1] + 3)
                        if (y < h - 1) {
                            d = min(d, toMask[i + w] + 3)
                            if (x < w - 1) d = min(d, toMask[i + w + 1] + 4)
                            if (x > 0) d = min(d, toMask[i + w - 1] + 4)
                        }
                        toMask[i] = d
                    }
                }
                if ((y and 31) == 31 &&
                    System.currentTimeMillis() >= deadlineMs
                ) {
                    return "超时"
                }
            }
            val protect = BooleanArray(w * h)
            for (y in 0 until h) {
                val base = y * w
                for (x in 0 until w) {
                    val i = base + x
                    if (mask[i] || !insideClip(x, y)) continue
                    if (isStrong(x, y)) protect[i] = true
                }
            }
            val maxDilate = 4.0f
            val reach = FloatArray(w * h) { -1f }
            for (i in 0 until w * h) {
                if (!mask[i]) continue
                val thickness = depth[i] / 3f
                // 细笔画约 1.5-2px，粗笔画最多 4px。
                reach[i] = (1.5f + thickness * 0.6f)
                    .coerceIn(1.5f, maxDilate)
            }
            var dilated = mask.copyOf()
            val maxSteps = kotlin.math.ceil(maxDilate).toInt()
            repeat(maxSteps) {
                val nextDilated = dilated.copyOf()
                val nextReach = reach.copyOf()
                for (y in clipT until clipB) {
                    val base = y * w
                    for (x in clipL until clipR) {
                        val i = base + x
                        if (dilated[i] || protect[i]) continue
                        var best = -1f
                        for (dy in -1..1) {
                            val ny = y + dy
                            if (ny < clipT || ny >= clipB) continue
                            val nBase = ny * w
                            for (dx in -1..1) {
                                if (dx == 0 && dy == 0) continue
                                val nx = x + dx
                                if (nx < clipL || nx >= clipR) continue
                                val nr = reach[nBase + nx]
                                if (nr <= 0f) continue
                                val step =
                                    if (dx != 0 && dy != 0) 1.414f else 1f
                                val cand = nr - step
                                if (cand > best) best = cand
                            }
                        }
                        if (best <= 0f) continue
                        val distToMask = toMask[i] / 3f
                        val edgeDist = min(
                            x - clipL,
                            min(
                                clipR - 1 - x,
                                min(y - clipT, clipB - 1 - y),
                            ),
                        ).toFloat()
                        if (distToMask <= edgeDist) {
                            nextDilated[i] = true
                            nextReach[i] = best
                        }
                    }
                    if ((y and 31) == 31 &&
                        System.currentTimeMillis() >= deadlineMs
                    ) {
                        return "超时"
                    }
                }
                dilated = nextDilated
                for (i in reach.indices) {
                    if (nextReach[i] > reach[i]) reach[i] = nextReach[i]
                }
            }
            // 最终再硬裁剪一次，确保膨胀结果不越出气泡框。
            if (placed.bubbleDetected) {
                for (y in 0 until h) {
                    val base = y * w
                    for (x in 0 until w) {
                        if (!insideClip(x, y)) dilated[base + x] = false
                    }
                }
            }
            // 快路径判定：覆盖率极低=没识别出笔画；覆盖率过高
            // = 格中位色失效/整片复杂画面；真有残留才退。背景
            // 网格有起伏（彩底/渐变）不再单独判退。
            val fastFail: String? = when {
                maskCount == 0 || maskCoverage < 0.002f -> "擦除不足"
                maskCoverage > 0.72f -> "背景复杂"
                else -> null
            }
            if (fastFail == null && edgeComplex &&
                neuralInpainter?.isReady() == true
            ) {
                val neuralOk = tryNeuralInpaint(
                    canvas, source, result, placed,
                    left, top, w, h, dilated, bgLum,
                    deadlineMs, neuralInpainter, neuralStats,
                )
                if (neuralOk) {
                    eraseDetails?.add(
                        "框${placed.originalRect.left},${placed.originalRect.top}" +
                            " 覆盖${(maskCoverage * 100).toInt()}% " +
                            "神经修复成功",
                    )
                    return null
                }
            }
            if (fastFail != null) {
                val neuralCandidate = fastFail != "擦除不足" &&
                    maskCoverage <= 0.72f
                if (neuralCandidate) {
                    val neuralOk = tryNeuralInpaint(
                        canvas, source, result, placed,
                        left, top, w, h, dilated, bgLum,
                        deadlineMs, neuralInpainter, neuralStats,
                    )
                    if (neuralOk) {
                        eraseDetails?.add(
                            "框${placed.originalRect.left},${placed.originalRect.top}" +
                                " 覆盖${(maskCoverage * 100).toInt()}% " +
                                "神经修复成功",
                        )
                        return null
                    }
                }
                eraseDetails?.add(
                    "框${placed.originalRect.left},${placed.originalRect.top}" +
                        " 覆盖${(maskCoverage * 100).toInt()}%" +
                        " 残留${(residualRatio * 100).toInt()}% " +
                        "${fastFail}退白框",
                )
                return fastFail
            }
            if (System.currentTimeMillis() >= deadlineMs) {
                return "超时"
            }
            eraseDetails?.add(
                "框${placed.originalRect.left},${placed.originalRect.top}" +
                    " 覆盖${(maskCoverage * 100).toInt()}%" +
                    " 残留${(residualRatio * 100).toInt()}% 修复成功",
            )
            // 用局部背景（格中位色双线性插值）回填 mask，保留
            // 气泡渐变/彩底，只擦笔画，不整框填白。
            for (y in 0 until h) {
                val base = y * w
                for (x in 0 until w) {
                    if (dilated[base + x]) {
                        pixels[base + x] = bgColorAt(x, y)
                    }
                }
                if ((y and 31) == 31 &&
                    System.currentTimeMillis() >= deadlineMs
                ) {
                    return "超时"
                }
            }
            if (System.currentTimeMillis() >= deadlineMs) {
                return "超时"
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
        val basePad = max(8f, pageWidth / 130f)
        // p42 气泡区域检测（成熟方案核心：排版区=气泡区
        // 域而非文本行框，manga2eng/BallonsTranslator）。
        // 无气泡模型时用连通域估计；检测到则文字排进
        // 安全区（内缩避椭圆角），白框贴合气泡整体；
        // 检测不到（文字压画面/SFX）走面积估算框兜底。
        // p46 门控瓣区域优先：相连双气泡各自瓣框，避免
        // 安全区中心落在交界、译文串位。
        val bubble = block.bubbleRect?.let { RectF(it) }
            ?: if (fastLayout) null else detectBubble(source, rect)
        // p50 气泡安全区取内接矩形：椭圆气泡内接矩形边长
        // 约 70%（四边各内缩 15%），文字框/文字都在安全区内，
        // 不再从椭圆角/气泡边缘探出去。
        val safe = bubble?.let {
            val s = RectF(
                it.left + it.width() * SAFE_INSET_RATIO,
                it.top + it.height() * SAFE_INSET_RATIO,
                it.right - it.width() * SAFE_INSET_RATIO,
                it.bottom - it.height() * SAFE_INSET_RATIO,
            )
            // p51 真机：左下气泡译文压到黑色竖格线。安全区
            // 再避开气泡描边，并扫掉贯穿气泡的深色格线，
            // 让文字离格线和气泡框边都有余量。
            shrinkSafeFromFrameAndLines(source, it, s)
            s
        }
        val pad = if (safe != null) {
            min(
                basePad,
                min(safe.width(), safe.height()) * 0.08f,
            ).coerceAtLeast(2f)
        } else {
            basePad
        }
        // p42 字号基准：一页统一基准、只缩不放大；下限保
        // 可读，气泡过小时允许继续缩到 fitFloor 不越泡。
        val targetSize = (pageWidth * TARGET_TEXT_RATIO)
            .coerceIn(26f, 64f)
        val fitFloor = (pageWidth * FIT_FLOOR_RATIO)
            .coerceIn(6f, targetSize)
        val textLen = max(1, block.translatedText.length)
        val rectArea = max(1, rect.width()) *
            max(1, rect.height()).toFloat()
        var effectiveTarget = targetSize
        if (safe != null) {
            // p50 按气泡可用面积定字号：安全区面积 ÷ 字数，
            // 开方得字宽。气泡大字号可到页基准，气泡小/译文
            // 长则先缩字号，多行/竖排分列装进去，不撑大框。
            val safeArea =
                max(1f, safe.width()) * max(1f, safe.height())
            val areaTarget = sqrt(
                safeArea * BUBBLE_TEXT_FILL_RATIO /
                    (textLen * GLYPH_CELL_AREA_RATIO),
            )
            effectiveTarget = min(effectiveTarget, areaTarget)
            val maxByHeight = max(
                1f,
                (safe.height() - pad * 2) / 1.2f,
            )
            effectiveTarget = min(effectiveTarget, maxByHeight)
        } else {
            // 无气泡兜底：译文所需面积超原框 2 倍先按面积比
            // 缩字号，避免小框长句框膨胀数倍遮画面。
            val neededAtTarget = textLen * (targetSize * 1.05f) *
                (targetSize * 1.2f) * 1.6f
            if (neededAtTarget > rectArea * MAX_BOX_AREA_RATIO) {
                effectiveTarget = max(
                    fitFloor,
                    targetSize * sqrt(
                        rectArea * MAX_BOX_AREA_RATIO / neededAtTarget),
                )
            }
        }
        effectiveTarget = effectiveTarget.coerceIn(fitFloor, targetSize)
        val aspect = if (safe != null) {
            (safe.width() / max(1f, safe.height()))
                .coerceIn(0.5f, 1.6f)
        } else {
            (rect.width().toFloat() / max(1, rect.height()))
                .coerceIn(0.5f, 1.6f)
        }
        val maxWidthLimit = if (safe != null) {
            safe.width()
        } else {
            min(
                pageWidth * MAX_BOX_WIDTH_RATIO,
                max(
                    rect.width() * MAX_WIDEN_RATIO + pad * 2,
                    pageWidth * 0.22f,
                ),
            )
        }
        val maxHeightLimit = if (safe != null) {
            safe.height()
        } else {
            pageHeight * MAX_BOX_HEIGHT_RATIO
        }
        // p42 均衡断行（Ballons balanced line breaking）：
        // 试行数候选，按面积+宽高比贴合+末行孤字罚分选，
        // 另加安全区溢出罚分，优先选整块装进气泡的行数。
        // 纯算术，无试排。
        val neededArea = textLen * (effectiveTarget * 1.05f) *
            (effectiveTarget * 1.2f) * 1.6f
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
            val overflowPenalty = if (
                w > maxWidthLimit + 0.5f ||
                h > maxHeightLimit + 0.5f
            ) 4f else 1f
            val score = w * h * aspectPenalty * orphanPenalty *
                overflowPenalty
            if (score < bestScore) {
                bestScore = score
                boxWidth = w
                boxHeight = h
            }
        }
        val widthCap = maxWidthLimit
        val minBoxW = min(
            if (safe != null) {
                max(1f, effectiveTarget * 1.05f + pad * 2)
            } else {
                pageWidth * 0.13f
            },
            widthCap,
        )
        boxWidth = boxWidth.coerceIn(minBoxW, widthCap)
        if (safe == null) {
            // 白框兜底：至少盖住原文主体宽，防原文露边；
            // 短句下限更低，框随译文收紧。
            val coverWidthRatio = if (textLen <= 4) 0.62f else 0.78f
            boxWidth = max(
                boxWidth,
                min(rect.width() * coverWidthRatio, widthCap),
            )
        }
        val heightCap = maxHeightLimit
        val minBoxH = min(
            if (safe != null) {
                max(1f, effectiveTarget * 1.2f + pad * 2)
            } else {
                pageHeight * 0.06f
            },
            heightCap,
        )
        boxHeight = boxHeight.coerceIn(minBoxH, heightCap)
        if (safe == null) {
            val coverHeightRatio = if (textLen <= 4) 0.58f else 0.72f
            boxHeight = max(
                boxHeight,
                min(rect.height() * coverHeightRatio, heightCap),
            )
        }
        // 以安全区/原框中心定位；气泡内框严格夹在安全区，
        // 无气泡时才做页面夹取。
        val centerX = safe?.centerX() ?: rect.centerX().toFloat()
        val centerY = safe?.centerY() ?: rect.centerY().toFloat()
        var left = centerX - boxWidth / 2f
        var right = centerX + boxWidth / 2f
        var top = centerY - boxHeight / 2f
        var bottom = centerY + boxHeight / 2f
        if (safe != null) {
            left = left.coerceIn(
                safe.left, max(safe.left, safe.right - boxWidth))
            right = left + boxWidth
            top = top.coerceIn(
                safe.top, max(safe.top, safe.bottom - boxHeight))
            bottom = top + boxHeight
        } else {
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
        }

        // p50 竖排中文：高窄气泡（原文竖排）译文竖排成列，
        // 列数/每列字数按安全区面积与字号共同求解，宽度高度
        // 都夹在安全区内，字不出泡。放不下才横排。
        if (!fastLayout && rect.height() > rect.width() * 1.45f &&
            textLen >= 6
        ) {
            val safeWidth = safe?.width() ?: max(1f, right - left)
            val safeHeight = safe?.height() ?: max(1f, bottom - top)
            val maxVerticalWidth = min(
                pageWidth * 0.34f,
                max(rect.width() * 1.6f, pageWidth * 0.20f),
            )
            val vLimitW = min(safeWidth, maxVerticalWidth)
            if (vLimitW >= effectiveTarget * 1.18f + pad * 2) {
                var vSize = effectiveTarget
                var columns = 1
                var perColumn = textLen
                var fits = false
                for (attempt in 0 until 6) {
                    val usableH = max(1f, safeHeight - pad * 2)
                    val maxCpc = max(
                        1,
                        (usableH / (vSize * 1.08f)).toInt(),
                    )
                    columns = (textLen + maxCpc - 1) / maxCpc
                    perColumn = (textLen + columns - 1) / columns
                    val needW = columns * vSize * 1.18f + pad * 2
                    val needH = perColumn * vSize * 1.08f + pad * 2
                    if (needW <= vLimitW + 0.5f &&
                        needH <= safeHeight + 0.5f
                    ) {
                        fits = true
                        break
                    }
                    val ratio = min(
                        vLimitW / max(1f, needW),
                        safeHeight / max(1f, needH),
                    ) * 0.96f
                    val next = max(fitFloor, vSize * ratio)
                    if (next >= vSize - 0.01f) break
                    vSize = next
                }
                if (fits) {
                    val verticalWidth =
                        columns * vSize * 1.18f + pad * 2
                    val verticalHeight =
                        perColumn * vSize * 1.08f + pad * 2
                    val vLeft = if (safe != null) {
                        (safe.left + (safe.width() - verticalWidth) / 2f)
                            .coerceIn(
                                safe.left,
                                max(safe.left, safe.right - verticalWidth),
                            )
                    } else {
                        (centerX - verticalWidth / 2f).coerceIn(
                            0f, max(0f, pageWidth - verticalWidth))
                    }
                    val vTop = if (safe != null) {
                        (safe.top + (safe.height() - verticalHeight) / 2f)
                            .coerceIn(
                                safe.top,
                                max(safe.top, safe.bottom - verticalHeight),
                            )
                    } else {
                        (centerY - verticalHeight / 2f).coerceIn(
                            0f, max(0f, pageHeight - verticalHeight))
                    }
                    val vBox = RectF(
                        vLeft, vTop,
                        vLeft + verticalWidth, vTop + verticalHeight,
                    )
                    return PlacedBox(
                        vBox, null, pad, block.translatedText,
                        vSize, bubble ?: vBox, bubble != null,
                        vertical = true, charsPerColumn = perColumn,
                        originalRect = rect,
                    )
                }
            }
        }

        val textWidth = (right - left - pad * 2).toInt()
            .coerceAtLeast(8)
        val maxTextHeight = max(1f, bottom - top - pad * 2)
        val (layout, textSize) = fitLayout(
            block.translatedText, textWidth, maxTextHeight,
            effectiveTarget, fitFloor,
            maxAttempts = if (fastLayout) 2 else 5,
        )
        // 字缩到下限还比框高：气泡内保持框在安全区不向外长
        // （drawText 最后兜底缩放保证不出泡）；无气泡时框
        // 上下对称长，夹在页面内不截字。
        val neededHeight = layout.height + pad * 2
        if (safe != null) {
            val finalH = min(safe.height(), max(boxHeight, neededHeight))
            top = safe.top + (safe.height() - finalH) / 2f
            bottom = top + finalH
            val finalW = min(safe.width(), right - left)
            left = safe.left + (safe.width() - finalW) / 2f
            right = left + finalW
        } else if (neededHeight > bottom - top) {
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
    /**
     * p51 气泡安全区再收边：先离气泡框边留描边/圆角余量，
     * 再扫描气泡范围内贯穿整个气泡高度的深色竖线、贯穿
     * 整个气泡宽度的深色横线（漫画格线/分镜框），安全区
     * 缩到线的内侧并留 gap。真实文字列/笔画不会整条贯穿
     * 气泡，只有格线/分镜框达到高占比，避免误伤。
     */
    private fun shrinkSafeFromFrameAndLines(
        source: Bitmap,
        bubble: RectF,
        safe: RectF,
    ) {
        val minDim = min(safe.width(), safe.height())
        if (minDim < 8f) return
        val lineHalf = max(1.5f, minDim * 0.015f)
        val gap = max(3f, minDim * 0.04f)
        // 气泡描边在 fill 边缘描，文字至少再让 borderGap。
        val borderGap = max(2f, min(bubble.width(), bubble.height()) * 0.02f)
        safe.left = max(safe.left, bubble.left + borderGap)
        safe.top = max(safe.top, bubble.top + borderGap)
        safe.right = min(safe.right, bubble.right - borderGap)
        safe.bottom = min(safe.bottom, bubble.bottom - borderGap)
        if (safe.width() < 4f || safe.height() < 4f) return

        val bw = bubble.width()
        val bh = bubble.height()
        if (bw < 12f || bh < 12f) return
        val bx0 = bubble.left.toInt().coerceIn(0, source.width - 1)
        val by0 = bubble.top.toInt().coerceIn(0, source.height - 1)
        val bx1 = bubble.right.toInt().coerceIn(bx0 + 1, source.width)
        val by1 = bubble.bottom.toInt().coerceIn(by0 + 1, source.height)
        val stepX = ((bw / 96f) + 0.999f).toInt().coerceAtLeast(1)
        val stepY = ((bh / 96f) + 0.999f).toInt().coerceAtLeast(1)

        fun isDark(x: Int, y: Int): Boolean =
            luminance(source.getPixel(x, y)) < 0.34f

        // 竖格线：整列深色占比高。
        val darkCols = mutableListOf<Int>()
        var x = bx0
        while (x < bx1) {
            var dark = 0
            var total = 0
            var y = by0
            while (y < by1) {
                if (isDark(x, y)) dark++
                total++
                y += stepY
            }
            if (total > 0 && dark >= total * 0.70f) darkCols.add(x)
            x += stepX
        }
        for (lx in darkCols) {
            if (lx < safe.left - gap || lx > safe.right + gap) continue
            if (lx <= safe.centerX()) {
                val newLeft = lx + lineHalf + gap
                if (newLeft > safe.left &&
                    safe.right - newLeft >= max(4f, safe.width() * 0.30f)
                ) {
                    safe.left = newLeft
                }
            } else {
                val newRight = lx - lineHalf - gap
                if (newRight < safe.right &&
                    newRight - safe.left >= max(4f, safe.width() * 0.30f)
                ) {
                    safe.right = newRight
                }
            }
        }
        if (safe.width() < 4f || safe.height() < 4f) return

        // 横格线：整行深色占比高。
        val darkRows = mutableListOf<Int>()
        var y = by0
        while (y < by1) {
            var dark = 0
            var total = 0
            var sx = bx0
            while (sx < bx1) {
                if (isDark(sx, y)) dark++
                total++
                sx += stepX
            }
            if (total > 0 && dark >= total * 0.70f) darkRows.add(y)
            y += stepY
        }
        for (ly in darkRows) {
            if (ly < safe.top - gap || ly > safe.bottom + gap) continue
            if (ly <= safe.centerY()) {
                val newTop = ly + lineHalf + gap
                if (newTop > safe.top &&
                    safe.bottom - newTop >= max(4f, safe.height() * 0.30f)
                ) {
                    safe.top = newTop
                }
            } else {
                val newBottom = ly - lineHalf - gap
                if (newBottom < safe.bottom &&
                    newBottom - safe.top >= max(4f, safe.height() * 0.30f)
                ) {
                    safe.bottom = newBottom
                }
            }
        }
    }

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
        maxAttempts: Int = 5,
    ): Pair<StaticLayout, Float> {
        val safeMaxHeight = max(1f, maxHeight)
        val charsPerLine = max(1f, width / (targetSize * 1.05f))
        val linesAtTarget = max(1f, text.length / charsPerLine)
        val heightAtTarget = linesAtTarget * targetSize * 1.2f
        var size = if (heightAtTarget <= safeMaxHeight) {
            targetSize
        } else {
            targetSize * safeMaxHeight / heightAtTarget
        }
        size = (size / TEXT_SIZE_STEP).toInt() * TEXT_SIZE_STEP
        size = size.coerceIn(minSize, targetSize)
        var layout = buildLayout(text, width, size, textColor)
        var attempts = 1
        while (layout.height > safeMaxHeight &&
            size > minSize + 0.01f && attempts < maxAttempts
        ) {
            val ratio = safeMaxHeight / max(1f, layout.height.toFloat())
            val stepped = ((size * ratio * 0.98f) / 0.5f).toInt() * 0.5f
            val newSize = max(minSize, min(size - 0.5f, stepped))
            if (newSize >= size) break
            size = newSize
            layout = buildLayout(text, width, size, textColor)
            attempts++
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
    // p51 气泡内安全区再内缩（原 15% → 20%）：真机左下气泡
    // 译文压到竖格线/气泡边，留更大余量。
    private const val SAFE_INSET_RATIO = 0.20f
    // p50 极小气泡/长译文允许缩到的下限（页宽 1%，夹 6px）。
    private const val FIT_FLOOR_RATIO = 0.010f
    // p50 按气泡面积定字号：可用安全区 62% 给字面，
    // 单字占格 = 字宽 1.05 × 行高 1.2 ≈ 1.26。
    private const val BUBBLE_TEXT_FILL_RATIO = 0.62f
    private const val GLYPH_CELL_AREA_RATIO = 1.26f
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
