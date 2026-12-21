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
 * - [Inpaint] 去字修复：只擦原文笔画 mask 并回填气泡背景
 *   （简单气泡渐变回填，复杂画面走神经修复），无框无边，
 *   中文直接写在修复背景上；单气泡模型未下载/修复失败时
 *   退白框，不整页失败、不糊成片。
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
            // p60 文字框回夹安全区：贴边钳制后也不能重新落回格线。
            if (placed.safeBox != null) {
                val beforeL = box.left
                val beforeT = box.top
                clampBoxToSafe(box, placed.safeBox)
                if (box.left != beforeL || box.top != beforeT) {
                    clamped = true
                }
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
        // p60 排版安全区（已避气泡描边/贯穿格线）：后续贴边
        // 钳制与碰撞避让只能在安全区内挪文字框，不能把译文
        // 再推回格线上。
        val safeBox: RectF? = null,
    )

    /**
     * p43 碰撞避让（Boss 真机：右边上下两白框压在一起）：
     * 旧版只比文字框、重叠 <=小框 8% 还放行，但白框画的
     * 是 fillBox（整个气泡），气泡框比文字框大一圈，相邻
     * 气泡的白填充就互相压。现按实际绘制区（文字框与
     * 填充框并集）判碰撞，任意重叠都处理，顺序：
     * 1) 收紧填充框（向文字框内缩，不动字）；
     * 2) 沿穿透较浅轴微移小框（贴边推不动则推大框反向）。
     * p62 起不再缩字号（字号固定档位，碰撞只挪位置）。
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
                    // p62 禁止碰撞时缩字号（字号只由气泡框固定档位
                    // 决定），重叠直接走下一步微移。
                    val a3 = eff(boxes[i])
                    val b3 = eff(boxes[j])
                    val ow3 = min(a3.right, b3.right) - max(a3.left, b3.left)
                    val oh3 = min(a3.bottom, b3.bottom) - max(a3.top, b3.top)
                    if (ow3 <= 1f || oh3 <= 1f) continue
                    // 2) 微移：小框沿浅轴远离，贴边则大框反向让。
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
                        clampBoxToSafe(placed.box, placed.safeBox)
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

    /** p60 把文字框整体挪回安全区内（框比安全区宽时以安全区左/上对齐）。 */
    private fun clampBoxToSafe(box: RectF, safe: RectF?) {
        if (safe == null) return
        var dx = 0f
        if (box.left < safe.left) dx = safe.left - box.left
        if (box.right + dx > safe.right) {
            dx = max(safe.left - box.left, safe.right - box.right)
        }
        var dy = 0f
        if (box.top < safe.top) dy = safe.top - box.top
        if (box.bottom + dy > safe.bottom) {
            dy = max(safe.top - box.top, safe.bottom - box.bottom)
        }
        if (dx != 0f || dy != 0f) box.offset(dx, dy)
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
            // p62 禁止兜底缩小字号：字号已由气泡框固定档位决定，
            // 放不下只裁在文字框内，不再二次缩字。
            val drawW = drawLayout.width.coerceAtLeast(1).toFloat()
            val drawH = drawLayout.height.coerceAtLeast(1).toFloat()
            canvas.save()
            canvas.clipRect(box)
            canvas.translate(
                box.left + placed.pad + (availW - drawW) / 2f,
                box.top + (box.height() - drawH) / 2f,
            )
            drawLayout.draw(canvas)
            canvas.restore()
            return
        }
        // 竖排中文：列从右往左、字从上往下（Sumi/Ballons
        // 高窄气泡做法），不为横排把气泡撑宽。
        val chars = placed.text.toList()
        val perColumn = max(1, placed.charsPerColumn)
        val columns = (chars.size + perColumn - 1) / perColumn
        val textSize = placed.textSize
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
        canvas.save()
        canvas.clipRect(box)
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
        canvas.restore()
    }

    /**
     * p45 去字修复（真修复）：
     * - 工作区 = 原文包围盒按 pad/2 外扩（4–10px），检测到气泡
     *   时夹在气泡内侧保护描边；
     * - 按与所在行背景的亮度差/颜色距离提取原文笔画 mask
     *   （白底黑字、浅底彩字都能检出），膨胀 2–3px 包住抗锯齿
     *   灰边；只回填 mask 内像素，保留气泡底色与轮廓，不再
     *   整块填白；
     * - 简单气泡：按上下边背景中位色渐变回填 mask；
     * - 背景复杂（边缘离散）/覆盖率偏高/有残留：把残留像素
     *   并入 mask，走 [tryNeuralInpaint]（MI-GAN）补全画面；
     *   模型未下载/超配额/超时/失败再退白框，不叠字、不整页
     *   失败；
     * - 像素循环只在工作区内，受像素配额+截止时刻硬界。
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
            if (System.currentTimeMillis() >= deadlineMs) return "超时"
            val rect = placed.originalRect
            val margin = max(4, (placed.pad / 2f).toInt()).coerceAtMost(10)
            var lf = (rect.left - margin).toFloat()
            var tf = (rect.top - margin).toFloat()
            var rf = (rect.right + margin).toFloat()
            var bf = (rect.bottom + margin).toFloat()
            if (placed.bubbleDetected) {
                val fb = placed.fillBox
                val minBubbleDim = min(fb.width(), fb.height())
                val borderInset = max(5f, minBubbleDim * 0.06f)
                    .coerceAtMost(14f)
                    .coerceAtMost(minBubbleDim * 0.20f)
                lf = max(lf, fb.left + borderInset)
                tf = max(tf, fb.top + borderInset)
                rf = min(rf, fb.right - borderInset)
                bf = min(bf, fb.bottom - borderInset)
            }
            val left = lf.toInt().coerceIn(0, source.width)
            val top = tf.toInt().coerceIn(0, source.height)
            val right = rf.toInt().coerceIn(left, source.width)
            val bottom = bf.toInt().coerceIn(top, source.height)
            val w = right - left
            val h = bottom - top
            if (w < 8 || h < 8) {
                eraseDetails?.add(
                    "框${rect.left},${rect.top} 区域太小退白框",
                )
                return "区域太小"
            }
            val pixels = IntArray(w * h)
            source.getPixels(pixels, 0, w, left, top, w, h)

            // 背景色：上下边内侧行中位色；任一采样离散即标记
            // 复杂背景，后续改走神经修复（mask 参考色退用边环
            // 中位色）。
            val insetY = min(3, max(0, (h - 2) / 4))
            val topColor = edgeMedian(
                source, left, top + insetY, right, top + insetY,
            )
            val bottomColor = edgeMedian(
                source,
                left,
                bottom - 1 - insetY,
                right,
                bottom - 1 - insetY,
            )
            val edgeComplex = topColor == null || bottomColor == null
            val bg = if (topColor != null && bottomColor != null) {
                blendColor(topColor, bottomColor, 0.5f)
            } else {
                borderMedianColor(pixels, w, h)
            }
            val bgLum = luminance(bg)
            val fillTop = topColor ?: bg
            val fillBottom = bottomColor ?: bg

            fun colorDistTo(color: Int, ref: Int): Float {
                val dr = (Color.red(color) - Color.red(ref)).toFloat()
                val dg = (Color.green(color) - Color.green(ref)).toFloat()
                val db = (Color.blue(color) - Color.blue(ref)).toFloat()
                return kotlin.math.sqrt(dr * dr + dg * dg + db * db)
            }
            fun rowColor(y: Int): Int = blendColor(
                fillTop,
                fillBottom,
                if (h <= 1) 0f else y.toFloat() / (h - 1),
            )

            // 原文笔画 mask：与所在行背景比亮度差或颜色距离。
            // 用行渐变参考色，纵向渐变气泡不会被整片误判成残留。
            val mask = BooleanArray(w * h)
            var maskCount = 0
            for (y in 0 until h) {
                if ((y and 63) == 0 &&
                    System.currentTimeMillis() >= deadlineMs
                ) {
                    return "超时"
                }
                val rowRef = rowColor(y)
                val rowLum = luminance(rowRef)
                val base = y * w
                for (x in 0 until w) {
                    val i = base + x
                    val color = pixels[i]
                    if (kotlin.math.abs(luminance(color) - rowLum) > 0.22f ||
                        colorDistTo(color, rowRef) > 85f
                    ) {
                        mask[i] = true
                        maskCount++
                    }
                }
            }
            val coverage = maskCount.toFloat() / (w * h)
            fun detail(reason: String, residual: Float = -1f) {
                eraseDetails?.add(
                    "框${rect.left},${rect.top}" +
                        " 覆盖${(coverage * 100).toInt()}%" +
                        (if (residual >= 0f) {
                            " 残留${(residual * 100).toInt()}%"
                        } else {
                            ""
                        }) +
                        " $reason",
                )
            }

            // 膨胀包住抗锯齿灰边：中性底 2px，彩色底 3px。
            val bgSaturation = max(
                Color.red(bg),
                max(Color.green(bg), Color.blue(bg)),
            ) - min(
                Color.red(bg),
                min(Color.green(bg), Color.blue(bg)),
            )
            val dilateRadius = if (bgSaturation > 40) 3 else 2
            var dilated = mask
            repeat(dilateRadius) {
                if (System.currentTimeMillis() >= deadlineMs) return "超时"
                val next = BooleanArray(w * h)
                for (y in 0 until h) {
                    val base = y * w
                    for (x in 0 until w) {
                        val i = base + x
                        next[i] = dilated[i] ||
                            (x > 0 && dilated[i - 1]) ||
                            (x < w - 1 && dilated[i + 1]) ||
                            (y > 0 && dilated[i - w]) ||
                            (y < h - 1 && dilated[i + w])
                    }
                }
                dilated = next
            }

            // 残留判定：膨胀后、排除外圈 3px 描边，仍与所在行
            // 背景色差/亮度差超阈值的像素视为没擦干净。
            var residualCount = 0
            for (y in 3 until h - 3) {
                val rowRef = rowColor(y)
                val rowLum = luminance(rowRef)
                val base = y * w
                for (x in 3 until w - 3) {
                    val i = base + x
                    if (!dilated[i]) {
                        val color = pixels[i]
                        if (colorDistTo(color, rowRef) > 55f ||
                            kotlin.math.abs(luminance(color) - rowLum) > 0.22f
                        ) {
                            residualCount++
                        }
                    }
                }
            }
            val residualRatio = residualCount.toFloat() / (w * h)
            val hasResidual = residualCount >= 12 &&
                (residualRatio > 0.003f || residualCount > maskCount * 0.15f)

            // 失败分档：擦除不足（mask 不可靠）不送神经，宁退
            // 白框；覆盖率过高不送神经；背景复杂/覆盖偏高/残留
            // 改走神经修复，模型不可用再退白框。
            val fastFail: String? = when {
                maskCount == 0 || coverage < 0.005f -> "擦除不足"
                coverage > 0.65f -> "背景复杂"
                edgeComplex || coverage > 0.45f -> "背景复杂"
                hasResidual -> "擦除残留"
                else -> null
            }
            if (fastFail != null) {
                val neuralCandidate = fastFail != "擦除不足" &&
                    coverage <= 0.65f
                if (neuralCandidate) {
                    if (hasResidual) {
                        var added = 0
                        for (y in 3 until h - 3) {
                            val rowRef = rowColor(y)
                            val rowLum = luminance(rowRef)
                            val base = y * w
                            for (x in 3 until w - 3) {
                                val i = base + x
                                if (!dilated[i]) {
                                    val color = pixels[i]
                                    if (colorDistTo(color, rowRef) > 55f ||
                                        kotlin.math.abs(
                                            luminance(color) - rowLum,
                                        ) > 0.22f
                                    ) {
                                        dilated[i] = true
                                        added++
                                    }
                                }
                            }
                        }
                        if (added > 0) {
                            if (System.currentTimeMillis() >= deadlineMs) {
                                return "超时"
                            }
                            val next = BooleanArray(w * h)
                            for (y in 0 until h) {
                                val base = y * w
                                for (x in 0 until w) {
                                    val i = base + x
                                    next[i] = dilated[i] ||
                                        (x > 0 && dilated[i - 1]) ||
                                        (x < w - 1 && dilated[i + 1]) ||
                                        (y > 0 && dilated[i - w]) ||
                                        (y < h - 1 && dilated[i + w])
                                }
                            }
                            dilated = next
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

            if (System.currentTimeMillis() >= deadlineMs) return "超时"
            // 只改 mask 像素：未遮像素从 result 现状读回，避免覆盖
            // 相邻气泡已写好的修复结果。
            val resultPixels = IntArray(w * h)
            result.getPixels(resultPixels, 0, w, left, top, w, h)
            for (y in 0 until h) {
                val rowRef = rowColor(y)
                val base = y * w
                for (x in 0 until w) {
                    val i = base + x
                    if (dilated[i]) {
                        resultPixels[i] = rowRef
                    }
                }
            }
            result.setPixels(resultPixels, 0, w, left, top, w, h)
            val textColor = if (bgLum > 0.55f) Color.BLACK else Color.WHITE
            drawText(canvas, placed, textColor)
            detail("修复成功", residualRatio)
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

    /**
     * p62 排版根治：
     * - 气泡/安全区（避描边+格线）从原图一次算出，后续不再回扫；
     * - 字号只由气泡框（无气泡时原文框）短边乘固定比例得起点，
     *   按固定档位逐档试排，取第一个装得下的档，最低到可读下限，
     *   禁止任何迭代缩小/兜底缩字；
     * - 竖排同样走固定档位试排，装不下退回横排。
     */
    private fun layoutBox(
        source: Bitmap,
        block: TranslatedBlock,
        fastLayout: Boolean = false,
    ): PlacedBox {
        val pageWidth = source.width
        val pageHeight = source.height
        val rect = block.rect
        val basePad = max(8f, pageWidth / 130f)
        val text = block.translatedText
        val textLen = max(1, text.length)
        // p42/p46 气泡区域检测：瓣框优先，否则从原图连通域估计。
        val bubble = block.bubbleRect?.let { RectF(it) }
            ?: if (fastLayout) null else detectBubble(source, rect)
        // 无气泡（含 fastLayout 超时兜底）也按原无气泡排版公式先算出
        // 目标框，再走同一套安全区避格线；避免旁白/超时页译文直接压线。
        val fallbackFrame = if (bubble == null) {
            val expand = if (textLen <= 4) 1.15f else 1.45f
            val coverWidthRatio = if (textLen <= 4) 0.62f else 0.78f
            val coverHeightRatio = if (textLen <= 4) 0.58f else 0.72f
            val fbWidthCap = min(
                pageWidth * MAX_BOX_WIDTH_RATIO,
                max(
                    rect.width() * MAX_WIDEN_RATIO + basePad * 2,
                    pageWidth * 0.22f,
                ),
            )
            val fbHeightCap = pageHeight * MAX_BOX_HEIGHT_RATIO
            val fw = min(
                fbWidthCap,
                max(
                    pageWidth * 0.13f,
                    rect.width() * max(coverWidthRatio, expand) + basePad * 2,
                ),
            )
            val fh = min(
                fbHeightCap,
                max(
                    rect.height() * coverHeightRatio,
                    pageHeight * 0.06f,
                ),
            )
            val fl = (rect.centerX() - fw / 2f)
                .coerceIn(0f, max(0f, pageWidth - fw))
            val ft = (rect.centerY() - fh / 2f)
                .coerceIn(0f, max(0f, pageHeight - fh))
            RectF(fl, ft, fl + fw, ft + fh)
        } else {
            null
        }
        // p50/p60 安全区：气泡内接矩形，或无气泡目标框；统一避描边/
        // 贯穿格线（原图单次扫描）。
        val safe = if (bubble != null) {
            val s = RectF(
                bubble.left + bubble.width() * SAFE_INSET_RATIO,
                bubble.top + bubble.height() * SAFE_INSET_RATIO,
                bubble.right - bubble.width() * SAFE_INSET_RATIO,
                bubble.bottom - bubble.height() * SAFE_INSET_RATIO,
            )
            shrinkSafeFromFrameAndLines(source, bubble, s)
            if (s.width() < 4f || s.height() < 4f) RectF(bubble) else s
        } else {
            fallbackFrame?.let { frame ->
                val s = RectF(frame)
                shrinkSafeFromFrameAndLines(source, frame, s)
                if (s.width() < 4f || s.height() < 4f) frame else s
            }
        }
        val pad = if (bubble != null && safe != null) {
            min(
                basePad,
                min(safe.width(), safe.height()) * 0.08f,
            ).coerceAtLeast(2f)
        } else {
            basePad
        }
        // p62 字号只由气泡框大小决定：起点=框短边×比例，夹可读下限，
        // 固定档位试排取最大装得下的一档。
        val frameW = bubble?.width() ?: rect.width().toFloat()
        val frameH = bubble?.height() ?: rect.height().toFloat()
        val floorSize = (pageWidth * FIT_FLOOR_RATIO).coerceIn(14f, 32f)
        val maxSize = (min(frameW, frameH) * BUBBLE_FONT_SIZE_RATIO)
            .coerceIn(floorSize, MAX_TEXT_SIZE)
        val tiers = fontSizeTiers(maxSize, floorSize)

        val centerX = safe?.centerX() ?: rect.centerX().toFloat()
        val centerY = safe?.centerY() ?: rect.centerY().toFloat()
        val widthCap = if (safe != null) {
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
        val heightCap = if (safe != null) {
            safe.height()
        } else {
            pageHeight * MAX_BOX_HEIGHT_RATIO
        }

        // p50 竖排中文：高窄气泡译文竖排成列，固定档位试排，装不下退横排。
        if (!fastLayout && rect.height() > rect.width() * 1.45f &&
            textLen >= 6
        ) {
            val maxVerticalWidth = min(
                pageWidth * 0.34f,
                max(rect.width() * 1.6f, pageWidth * 0.20f),
            )
            val vLimitW = min(widthCap, maxVerticalWidth)
            for (vSize in tiers) {
                val usableH = max(1f, heightCap - pad * 2)
                val maxCpc = max(1, (usableH / (vSize * 1.08f)).toInt())
                val columns = (textLen + maxCpc - 1) / maxCpc
                val perColumn = (textLen + columns - 1) / columns
                val needW = columns * vSize * 1.18f + pad * 2
                val needH = perColumn * vSize * 1.08f + pad * 2
                if (needW <= vLimitW + 0.5f &&
                    needH <= heightCap + 0.5f
                ) {
                    val vLeft = if (safe != null) {
                        (safe.left + (safe.width() - needW) / 2f)
                            .coerceIn(
                                safe.left,
                                max(safe.left, safe.right - needW),
                            )
                    } else {
                        (centerX - needW / 2f).coerceIn(
                            0f, max(0f, pageWidth - needW))
                    }
                    val vTop = if (safe != null) {
                        (safe.top + (safe.height() - needH) / 2f)
                            .coerceIn(
                                safe.top,
                                max(safe.top, safe.bottom - needH),
                            )
                    } else {
                        (centerY - needH / 2f).coerceIn(
                            0f, max(0f, pageHeight - needH))
                    }
                    val vBox = RectF(
                        vLeft, vTop, vLeft + needW, vTop + needH,
                    )
                    return PlacedBox(
                        vBox, null, pad, text, vSize,
                        bubble ?: vBox, bubble != null,
                        vertical = true, charsPerColumn = perColumn,
                        originalRect = rect, safeBox = safe,
                    )
                }
            }
        }

        // 横排：文字框夹在安全区内（无气泡按原框扩展并盖住原文主体）。
        val boxWidth: Float
        val boxHeight: Float
        if (safe != null) {
            boxWidth = safe.width()
            boxHeight = safe.height()
        } else {
            val expand = if (textLen <= 4) 1.15f else 1.45f
            val coverWidthRatio = if (textLen <= 4) 0.62f else 0.78f
            val coverHeightRatio = if (textLen <= 4) 0.58f else 0.72f
            boxWidth = min(
                widthCap,
                max(
                    pageWidth * 0.13f,
                    rect.width() * max(coverWidthRatio, expand) + pad * 2,
                ),
            )
            boxHeight = min(
                heightCap,
                max(
                    rect.height() * coverHeightRatio,
                    pageHeight * 0.06f,
                ),
            )
        }
        val textWidth = (boxWidth - pad * 2).toInt().coerceAtLeast(8)
        val maxTextHeight = max(1f, heightCap - pad * 2)
        val (layout, textSize) = fitLayout(text, textWidth, maxTextHeight, tiers)
        val neededHeight = layout.height + pad * 2
        val finalW: Float
        val finalH: Float
        val left: Float
        val top: Float
        if (safe != null) {
            finalW = min(safe.width(), boxWidth)
            finalH = min(safe.height(), max(boxHeight, neededHeight))
            left = safe.left + (safe.width() - finalW) / 2f
            top = safe.top + (safe.height() - finalH) / 2f
        } else {
            finalW = boxWidth
            finalH = min(pageHeight.toFloat(), max(boxHeight, neededHeight))
            left = (centerX - finalW / 2f)
                .coerceIn(0f, max(0f, pageWidth - finalW))
            top = (centerY - finalH / 2f)
                .coerceIn(0f, max(0f, pageHeight - finalH))
        }
        val box = RectF(left, top, left + finalW, top + finalH)
        return PlacedBox(
            box, layout, pad, text, textSize,
            bubble ?: box, bubble != null, originalRect = rect,
            safeBox = safe,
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
     * p60 小步修压线（回到 p51 结构，只做三处收口）：
     * 1) 一次 getPixels 读气泡/目标框，逐列/逐行全像素扫，不再按 step
     *    跳采样（旧版 1-4px 采样会漏掉 1-3px 细格线）；
     * 2) 竖线在安全区高度内判、横线在安全区宽度内判（线只在安全区段
     *    贯穿时也能判出），按背景中位亮度自适应阈值，仍是 88% 连续
     *    偏暗 + 小白缝，防误伤竖排文字列；
     * 3) 线旁余量略加大到 5px / 5%，安全区缩到线内侧并留 gap；
     *    无气泡/快速超时页也走本函数，不再直接放过格线。
     */
    private fun shrinkSafeFromFrameAndLines(
        source: Bitmap,
        bubble: RectF,
        safe: RectF,
    ) {
        val minDim = min(safe.width(), safe.height())
        if (minDim < 8f) return
        val lineHalf = max(1.5f, minDim * 0.015f)
        val gap = max(5f, minDim * 0.05f)
        val borderGap = max(2f, min(bubble.width(), bubble.height()) * 0.02f)
        safe.left = max(safe.left, bubble.left + borderGap)
        safe.top = max(safe.top, bubble.top + borderGap)
        safe.right = min(safe.right, bubble.right - borderGap)
        safe.bottom = min(safe.bottom, bubble.bottom - borderGap)
        if (safe.width() < 4f || safe.height() < 4f) return

        if (bubble.width() < 12f || bubble.height() < 12f) return
        val bx0 = bubble.left.toInt().coerceIn(0, source.width - 1)
        val by0 = bubble.top.toInt().coerceIn(0, source.height - 1)
        val bx1 = bubble.right.toInt().coerceIn(bx0 + 1, source.width)
        val by1 = bubble.bottom.toInt().coerceIn(by0 + 1, source.height)
        val rw = bx1 - bx0
        val rh = by1 - by0
        if (rw < 8 || rh < 8) return
        val pixels = IntArray(rw * rh)
        source.getPixels(pixels, 0, rw, bx0, by0, rw, rh)
        // 背景亮度中位数自适应定线阈值：白底/浅底上的浅灰细格线
        // （亮度 0.40–0.58）也能检出；仍要求比背景明显更暗，避免
        // 深色气泡整片被当成线。
        val lumSamples = ArrayList<Float>()
        val sampleStep = max(1, min(rw, rh) / 24)
        var sy = 0
        while (sy < rh) {
            var sx = 0
            while (sx < rw) {
                lumSamples.add(luminance(pixels[sy * rw + sx]))
                sx += sampleStep
            }
            sy += sampleStep
        }
        lumSamples.sort()
        val bgLum = lumSamples[lumSamples.size / 2]
        val darkCut = (bgLum - 0.15f).coerceIn(0.12f, 0.58f)
        fun isDark(x: Int, y: Int): Boolean {
            val lum = luminance(pixels[(y - by0) * rw + (x - bx0)])
            return lum < darkCut && bgLum - lum > 0.10f
        }

        // 竖格线：安全区高度范围内贯穿且连续的深色列。
        val y0 = kotlin.math.floor(max(by0.toFloat(), safe.top)).toInt()
            .coerceIn(by0, by1 - 1)
        val y1 = kotlin.math.ceil(min(by1.toFloat(), safe.bottom)).toInt()
            .coerceIn(y0 + 1, by1)
        val ySpan = y1 - y0
        val maxColGap = max(2, (ySpan * 0.10f).toInt())
        val darkCols = mutableListOf<Int>()
        for (x in bx0 until bx1) {
            var dark = 0
            var gapRun = 0
            var maxGap = 0
            for (y in y0 until y1) {
                if (isDark(x, y)) {
                    dark++
                    gapRun = 0
                } else {
                    gapRun++
                    if (gapRun > maxGap) maxGap = gapRun
                }
            }
            if (dark >= ySpan * 0.88f && maxGap <= maxColGap) {
                darkCols.add(x)
            }
        }
        var ci = 0
        while (ci < darkCols.size) {
            var cj = ci
            while (cj + 1 < darkCols.size &&
                darkCols[cj + 1] == darkCols[cj] + 1
            ) {
                cj++
            }
            val lineL = darkCols[ci].toFloat()
            val lineR = (darkCols[cj] + 1).toFloat()
            val lineW = lineR - lineL
            ci = cj + 1
            if (lineW > max(4f, safe.width() * 0.25f)) continue
            if (lineR < safe.left - gap || lineL > safe.right + gap) continue
            if ((lineL + lineR) / 2f <= safe.centerX()) {
                val newLeft = lineR + lineHalf + gap
                if (newLeft > safe.left &&
                    safe.right - newLeft >= max(4f, safe.width() * 0.30f)
                ) {
                    safe.left = newLeft
                }
            } else {
                val newRight = lineL - lineHalf - gap
                if (newRight < safe.right &&
                    newRight - safe.left >= max(4f, safe.width() * 0.30f)
                ) {
                    safe.right = newRight
                }
            }
        }
        if (safe.width() < 4f || safe.height() < 4f) return

        // 横格线：安全区宽度范围内贯穿且连续的深色行。
        val x0 = kotlin.math.floor(max(bx0.toFloat(), safe.left)).toInt()
            .coerceIn(bx0, bx1 - 1)
        val x1 = kotlin.math.ceil(min(bx1.toFloat(), safe.right)).toInt()
            .coerceIn(x0 + 1, bx1)
        val xSpan = x1 - x0
        val maxRowGap = max(2, (xSpan * 0.10f).toInt())
        val darkRows = mutableListOf<Int>()
        for (y in by0 until by1) {
            var dark = 0
            var gapRun = 0
            var maxGap = 0
            for (x in x0 until x1) {
                if (isDark(x, y)) {
                    dark++
                    gapRun = 0
                } else {
                    gapRun++
                    if (gapRun > maxGap) maxGap = gapRun
                }
            }
            if (dark >= xSpan * 0.88f && maxGap <= maxRowGap) {
                darkRows.add(y)
            }
        }
        var ri = 0
        while (ri < darkRows.size) {
            var rj = ri
            while (rj + 1 < darkRows.size &&
                darkRows[rj + 1] == darkRows[rj] + 1
            ) {
                rj++
            }
            val lineT = darkRows[ri].toFloat()
            val lineB = (darkRows[rj] + 1).toFloat()
            val lineH = lineB - lineT
            ri = rj + 1
            if (lineH > max(4f, safe.height() * 0.25f)) continue
            if (lineB < safe.top - gap || lineT > safe.bottom + gap) continue
            if ((lineT + lineB) / 2f <= safe.centerY()) {
                val newTop = lineB + lineHalf + gap
                if (newTop > safe.top &&
                    safe.bottom - newTop >= max(4f, safe.height() * 0.30f)
                ) {
                    safe.top = newTop
                }
            } else {
                val newBottom = lineT - lineHalf - gap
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
     * p62 固定档位试排：按 [tiers] 从大到小逐个构建 StaticLayout，
     * 第一个高度装得下即取；全装不下用最后一档（下限），
     * 不再循环缩字号（禁止迭代缩小）。
     */
    private fun fitLayout(
        text: String,
        width: Int,
        maxHeight: Float,
        tiers: List<Float>,
    ): Pair<StaticLayout, Float> {
        val safeMaxHeight = max(1f, maxHeight)
        var layout: StaticLayout? = null
        var size = tiers.last()
        for (candidate in tiers) {
            val built = buildLayout(text, width, candidate)
            layout = built
            size = candidate
            if (built.height <= safeMaxHeight + 0.5f) break
        }
        return (layout ?: buildLayout(text, width, size)) to size
    }

    /**
     * p62 固定字号档位：起点档 × 固定比例逐档下降，末档为可读下限；
     * 档数固定（≤ [FONT_TIER_SCALES].size + 1），试排次数有界。
     */
    private fun fontSizeTiers(maxSize: Float, floorSize: Float): List<Float> {
        val tiers = ArrayList<Float>(FONT_TIER_SCALES.size + 1)
        for (scale in FONT_TIER_SCALES) {
            val size = max(floorSize, maxSize * scale)
            if (tiers.isEmpty() || size < tiers.last() - 0.5f) {
                tiers.add(size)
            }
        }
        if (tiers.isEmpty() || tiers.last() > floorSize + 0.5f) {
            tiers.add(floorSize)
        }
        return tiers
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

    // p61 安全区退回 20%（p60 的 23% 把可用区挤小、字被迫缩小）：
    // 译文离气泡边/格线留一点余量即可。
    private const val SAFE_INSET_RATIO = 0.20f
    // p62 字号只由气泡框大小决定：起点 = 框短边 × 16%（夹 48px），
    // 固定档位逐档试排，末档为页宽 1.6%（夹 14–32px）可读下限。
    private const val BUBBLE_FONT_SIZE_RATIO = 0.16f
    private const val MAX_TEXT_SIZE = 48f
    private val FONT_TIER_SCALES = floatArrayOf(1.00f, 0.85f, 0.72f, 0.61f)
    private const val FIT_FLOOR_RATIO = 0.016f
    // p42 框硬上限：宽不超页宽 50%、高不超页高 35%；
    // 相对原框宽不超 2.2 倍（原框更宽时受 50% 硬上限）。
    private const val MAX_BOX_WIDTH_RATIO = 0.50f
    private const val MAX_BOX_HEIGHT_RATIO = 0.35f
    private const val MAX_WIDEN_RATIO = 2.2f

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
