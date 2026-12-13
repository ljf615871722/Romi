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
 * - 字号从大到小试，选能塞进框的最大号，垂直居中；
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
                    source.width,
                    source.height,
                    block,
                    fastLayout = System.currentTimeMillis() >= inpaintDeadlineMs ||
                        System.currentTimeMillis() - layoutStartMs > MAX_LAYOUT_MS,
                )
            }
            .toMutableList()
        val layoutMs = System.currentTimeMillis() - layoutStartMs
        onStage?.invoke("排版完成避让")
        resolveOverlaps(boxes, source.width, source.height)
        onStage?.invoke("绘制")
        boxes.sortByDescending { it.box.width() * it.box.height() }
        var inpainted = 0
        var whiteBoxFallback = 0
        var inpaintPixels = 0L
        for ((boxIndex, placed) in boxes.withIndex()) {
            onStage?.invoke("绘制框$boxIndex")
            val area = placed.box.width().toLong() *
                placed.box.height().toLong()
            // p26 硬界：超整页/单框像素配额或已过截止时刻，
            // 该框直接退白框，不进逐像素循环。
            val inpaintAllowed = style == BubbleRenderStyle.Inpaint &&
                area <= MAX_INPAINT_BOX_PIXELS &&
                inpaintPixels + area <= MAX_INPAINT_PAGE_PIXELS &&
                System.currentTimeMillis() < inpaintDeadlineMs
            if (inpaintAllowed &&
                drawInpainted(canvas, source, result, placed, inpaintDeadlineMs)
            ) {
                inpainted++
                inpaintPixels += area
                continue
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
        )
    }

    private class PlacedBox(
        val box: RectF,
        val layout: android.text.StaticLayout,
        val pad: Float,
        val text: String,
    )

    /**
     * 框重叠避让（p7，真机底部两框叠字）：相交超过小框面积 8%
     * 时把小框沿穿透较浅的轴推开（远离大框中心），夹回页面内；
     * 迭代 4 轮。推不开（贴边）则接受轻微重叠，小框后画保译文可见。
     */
    private fun resolveOverlaps(boxes: MutableList<PlacedBox>, pageWidth: Int, pageHeight: Int) {
        repeat(4) {
            var moved = false
            for (i in boxes.indices) {
                for (j in i + 1 until boxes.size) {
                    val a = boxes[i].box
                    val b = boxes[j].box
                    val overlapW = min(a.right, b.right) - max(a.left, b.left)
                    val overlapH = min(a.bottom, b.bottom) - max(a.top, b.top)
                    if (overlapW <= 0 || overlapH <= 0) continue
                    val small = if (a.width() * a.height() <= b.width() * b.height()) a else b
                    val big = if (small === a) b else a
                    if (overlapW * overlapH <= small.width() * small.height() * 0.08f) continue
                    if (overlapW <= overlapH) {
                        val dir = if (small.centerX() >= big.centerX()) 1f else -1f
                        small.offset(dir * (overlapW + 4f), 0f)
                    } else {
                        val dir = if (small.centerY() >= big.centerY()) 1f else -1f
                        small.offset(0f, dir * (overlapH + 4f))
                    }
                    clampToPage(small, pageWidth, pageHeight)
                    moved = true
                }
            }
            if (!moved) return
        }
    }

    private fun clampToPage(box: RectF, pageWidth: Int, pageHeight: Int) {
        if (box.left < 0f) box.offset(-box.left, 0f)
        if (box.right > pageWidth) box.offset(pageWidth - box.right, 0f)
        if (box.top < 0f) box.offset(0f, -box.top)
        if (box.bottom > pageHeight) box.offset(0f, pageHeight - box.bottom)
        box.left = max(0f, box.left)
        box.top = max(0f, box.top)
    }

    private fun drawPlaced(
        canvas: Canvas,
        pageWidth: Int,
        placed: PlacedBox,
        boxPaint: Paint,
        borderPaint: Paint,
    ) {
        val box = placed.box
        val radius = max(14f, pageWidth / 70f)
        canvas.drawRoundRect(box, radius, radius, boxPaint)
        canvas.drawRoundRect(box, radius, radius, borderPaint)
        canvas.save()
        canvas.translate(
            box.left + placed.pad,
            box.top + (box.height() - placed.layout.height) / 2f,
        )
        placed.layout.draw(canvas)
        canvas.restore()
    }


    /**
     * p19 去字修复单气泡：四边内侧采样背景色（中位数抗原文笔画），
     * 边缘离散度过高（背景是画面/网点太杂）返回 false 退白框；
     * 填充为四边色双线性渐变（彩色/渐变气泡不糊成纯色块），
     * 边缘 8px 羽化与原图融合，无框无描边。字色按背景亮度选
     * 黑/白。任何异常返回 false，调用方退白框，绝不整页失败。
     */
    private fun drawInpainted(
        canvas: Canvas,
        source: Bitmap,
        result: Bitmap,
        placed: PlacedBox,
        deadlineMs: Long = Long.MAX_VALUE,
    ): Boolean {
        // p29 去字修复改 Canvas 渐变填充：旧逐像素 getPixels/
        // setPixels + 大 IntArray 是渲染卡死嫌疑段（白框也卡
        // 说明共用段另有问题，心跳定位）。现只稀疏采样四边
        // getPixel 判背景，LinearGradient 圆角填充擦原文，
        // 无逐像素循环、无大数组、天然有界。
        return try {
            val box = placed.box
            val left = box.left.toInt().coerceIn(0, source.width - 1)
            val top = box.top.toInt().coerceIn(0, source.height - 1)
            val right = box.right.toInt().coerceIn(left + 1, source.width)
            val bottom = box.bottom.toInt().coerceIn(top + 1, source.height)
            if (right - left < 24 || bottom - top < 24) return false
            if (System.currentTimeMillis() >= deadlineMs) return false
            val inset = 3
            val topColor = edgeMedian(source, left, top + inset, right, top + inset)
                ?: return false
            val bottomColor = edgeMedian(source, left, bottom - 1 - inset, right, bottom - 1 - inset)
                ?: return false
            val leftColor = edgeMedian(source, left + inset, top, left + inset, bottom)
                ?: return false
            val rightColor = edgeMedian(source, right - 1 - inset, top, right - 1 - inset, bottom)
                ?: return false
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = android.graphics.LinearGradient(
                    box.left, box.top, box.right, box.bottom,
                    intArrayOf(topColor, blendColor(leftColor, rightColor, 0.5f), bottomColor),
                    floatArrayOf(0f, 0.5f, 1f),
                    android.graphics.Shader.TileMode.CLAMP,
                )
                this.style = Paint.Style.FILL
            }
            val radius = max(14f, source.width / 70f)
            canvas.drawRoundRect(box, radius, radius, fillPaint)
            val bg = blendColor(topColor, bottomColor, 0.5f)
            val luminance = (0.299f * Color.red(bg) +
                0.587f * Color.green(bg) +
                0.114f * Color.blue(bg)) / 255f
            val textColor = if (luminance > 0.55f) Color.BLACK else Color.WHITE
            val layout = if (textColor == Color.BLACK) {
                placed.layout
            } else {
                fitLayout(
                    placed.text,
                    (box.width() - placed.pad * 2).toInt().coerceAtLeast(32),
                    box.height() - placed.pad * 2,
                    textColor,
                )
            }
            canvas.save()
            canvas.translate(
                box.left + placed.pad,
                box.top + (box.height() - layout.height) / 2f,
            )
            layout.draw(canvas)
            canvas.restore()
            true
        } catch (e: Exception) {
            false
        }
    }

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
        pageWidth: Int,
        pageHeight: Int,
        block: TranslatedBlock,
        fastLayout: Boolean = false,
    ): PlacedBox {
        val rect = block.rect
        val pad = max(10f, pageWidth / 110f)
        // p7 外扩加大：OCR 框只包文字，气泡比文字宽一圈，旧 pad
        // 盖不满露原文（真机粉气泡）。按气泡朝向比例外扩：
        // 竖排横向多扩、横排纵向多扩，上限防遮画面。
        val vertical = rect.height() > rect.width()
        val expandX = if (vertical) {
            min(max(pad, rect.width() * 0.45f), pageWidth * 0.07f)
        } else {
            min(max(pad, rect.width() * 0.10f), pageWidth * 0.05f)
        }
        val expandY = if (vertical) {
            min(max(pad, rect.height() * 0.08f), pageHeight * 0.04f)
        } else {
            min(max(pad, rect.height() * 0.45f), pageHeight * 0.05f)
        }
        var left = rect.left - expandX
        var right = rect.right + expandX
        var top = rect.top - expandY
        var bottom = rect.bottom + expandY

        // p30 高窄竖排气泡加宽改面积估算一次到位（对照
        // manga-image-translator 按气泡区域/面积估字号）：
        // 旧 while 逐步加宽+每步试排，浮点宽度逼近上限时
        // grow 小于 float 精度、left/right 不再变化而条件
        // 恒真，试排死循环（真机排版心跳后卡死定案）。
        // 现按可读字号估所需行数/宽度，一次加宽封顶，
        // 无循环、无试排。
        if (!fastLayout && rect.height() > rect.width()) {
            val maxBoxWidth = min(
                pageWidth * MAX_BOX_WIDTH_RATIO,
                rect.width() * MAX_WIDEN_RATIO + pad * 2,
            )
            val boxHeight = (bottom - top - pad * 2).coerceAtLeast(READABLE_TEXT_SIZE * 1.2f)
            val maxLines = max(1f, boxHeight / (READABLE_TEXT_SIZE * 1.2f))
            val charsPerLineNeeded = block.translatedText.length / maxLines
            val neededTextWidth = charsPerLineNeeded * READABLE_TEXT_SIZE * 1.05f
            val targetWidth = min(maxBoxWidth, neededTextWidth + pad * 2)
            if (targetWidth > right - left) {
                val grow = (targetWidth - (right - left)) / 2f
                left -= grow
                right += grow
            }
        }
        // 夹回页面内（加宽后可能出界，整体平移回来，保宽度）
        if (left < 0f) {
            right -= left
            left = 0f
        }
        if (right > pageWidth) {
            left -= right - pageWidth
            right = pageWidth.toFloat()
        }
        left = max(0f, left)
        top = max(0f, top)
        bottom = min(pageHeight.toFloat(), bottom)

        val textWidth = (right - left - pad * 2).toInt().coerceAtLeast(32)
        val layout = if (fastLayout) {
            buildLayout(block.translatedText, textWidth, MIN_TEXT_SIZE)
        } else {
            fitLayout(block.translatedText, textWidth, bottom - top - pad * 2)
        }
        // 字缩到下限还比框高：框上下对称长（夹在页面内），不截字
        val neededHeight = layout.height + pad * 2
        if (neededHeight > bottom - top) {
            val grow = (neededHeight - (bottom - top)) / 2f
            top = max(0f, top - grow)
            bottom = min(pageHeight.toFloat(), top + neededHeight)
            top = max(0f, bottom - neededHeight)
        }

        return PlacedBox(RectF(left, top, right, bottom), layout, pad, block.translatedText)
    }

    /**
     * p29 单次构建排版：旧 fitLayout 从 56 到 24 逐档建
     * StaticLayout（每框最多 8 次、加宽试排再叠加），字体
     * 测量/fallback 是渲染卡死嫌疑段。现按文本长度估字号
     * 一次构建，超高只缩一档重建，最多 2 次。
     */
    private fun fitLayout(
        text: String,
        width: Int,
        maxHeight: Float,
        textColor: Int = Color.BLACK,
    ): StaticLayout {
        val charsPerLine = max(1f, width / (MIN_TEXT_SIZE * 1.05f))
        val linesAtMin = max(1f, text.length / charsPerLine)
        val heightAtMin = linesAtMin * MIN_TEXT_SIZE * 1.2f
        var size = if (heightAtMin >= maxHeight) {
            MIN_TEXT_SIZE
        } else {
            min(MAX_TEXT_SIZE, MIN_TEXT_SIZE * maxHeight / heightAtMin)
        }
        size = (size / TEXT_SIZE_STEP).toInt() * TEXT_SIZE_STEP
        size = size.coerceIn(MIN_TEXT_SIZE, MAX_TEXT_SIZE)
        var layout = buildLayout(text, width, size, textColor)
        if (layout.height > maxHeight && size > MIN_TEXT_SIZE) {
            layout = buildLayout(text, width, MIN_TEXT_SIZE, textColor)
        }
        return layout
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

    // 字号是原图像素单位（页面图常见宽 1200–2000px）
    private const val MAX_TEXT_SIZE = 56f
    private const val MIN_TEXT_SIZE = 24f
    private const val TEXT_SIZE_STEP = 4f
    private const val MAX_BOX_WIDTH_RATIO = 0.34f
    private const val MAX_WIDEN_RATIO = 2.2f

    /** p30 排版总预算：超了剩余框走快速排版。 */
    private const val MAX_LAYOUT_MS = 1_500L

    /** p30 单框排版文本上限（字）。 */
    private const val MAX_LAYOUT_CHARS = 800

    /** 试排字号低于此值才加宽（原图像素单位）。 */
    private const val READABLE_TEXT_SIZE = 30f

    /**
     * p26 去字修复像素配额：整页最多处理 250 万像素、单框
     * 最多 60 万像素，超限退白框。正常气泡框远小于此，
     * 只有异常大框/密页才触发，保证渲染段有界。
     */
    const val MAX_INPAINT_PAGE_PIXELS = 2_500_000L
    const val MAX_INPAINT_BOX_PIXELS = 600_000L
}
