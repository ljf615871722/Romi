package eu.kanade.tachiyomi.ui.reader.translate

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.util.Collections
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 漫画专用 OCR：PP-OCRv6_manga（Kellenok，Apache-2.0，见 assets/manga-ocr/NOTICE.txt），
 * ONNX FP16 检测（0.92MB）+ 识别（10.71MB）+ 19,053 字字典，打包在
 * assets/manga-ocr/，ONNX Runtime 端侧推理，图片不出手机。
 *
 * 管线照模型卡与官方示例（examples/onnx_openvino.py）复刻：
 * - 检测：上下分半重叠 15%、每半长边 1280（长条图按 3:4 页像素预算），边长取 32 倍数，
 *   BGR 通道序 + ImageNet mean/std 归一化（官方示例用 cv2 读图不转 RGB，
 *   这里照抄，不自作主张改通道序）；
 * - DB 后处理：thresh=0.15、box_thresh=0.25、unclip_ratio=1.5（模型卡推荐值；
 *   示例代码里 unclip 是 1.4，以模型卡为准）。无 OpenCV/pyclipper，
 *   用连通域 + 包围盒外扩近似轮廓与多边形 unclip——日漫文字行基本轴对齐，
 *   近似误差由渲染时盖框外扩兜底；
 * - 识别：按检测框裁剪，竖排（高>宽）逆时针转 90°，缩到高 48、
 *   宽按比例，(x/255-0.5)/0.5 归一化，CTC 贪心解码，
 *   词表 = [blank] + 字典 + [空格]。
 *
 * 模型已整图转 FP32（权重 upcast、内部 Cast 改 FP32，文件约翻倍：
 * det 1.82MB + rec 21.33MB）。原因：4.6.48–4.6.50 真机漫画 OCR 恒
 * 检出 0（FP32 IO 边界 Cast 没救回来），而电脑 Python 同管线正常，
 * Kotlin 预处理逐值复刻亦正常——嫌疑集中在 Android ARM 上 ORT 的
 * FP16 内部计算（CPU EP 对 FP16 算子支持不全）。整图 FP32 后
 * FloatBuffer FLOAT 张量全程无 FP16。识别模型输出已是 softmax 概率
 * （每行和为 1，本地实测），置信度直接取发射字符的最大概率均值，
 * 不要再套一层 softmax。
 *
 * 本地已用 Python + onnxruntime 跑通同一管线验证识别质量（叙事/对话列
 * 基本全对，粉色字/浅粉/网点/JPEG 合成页均可检出）；Android 端 ORT
 * 性能未真机验证。
 */
@Inject
@SingleIn(AppScope::class)
class PpOcrMangaEngine(
    private val context: Context,
) : OcrEngine {

    private val env: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }

    private val detHolder = SessionHolder(DET_MODEL, xnnpackThreads = 4)
    private val recHolder = SessionHolder(REC_MODEL, xnnpackThreads = 2)

    @Volatile
    private var preloaded = false

    /**
     * 后台预载 det/rec session + 字典（p9）：lazy session 首次
     * createSession 含读 23MB assets + ALL_OPT 图优化，旧逻辑在
     * 首翻 OCR 预算内现付，是 OCR 4.2s 超时嫌疑之一。阅读器
     * 打开即调，与看图并行，不占翻译预算。重复调用无成本。
     */
    fun preload() {
        if (preloaded) return
        preloaded = true
        Thread {
            try {
                detHolder.session().hashCode()
                recHolder.session().hashCode()
                vocab.size
                logcat(LogPriority.INFO) { "Manga OCR sessions preloaded" }
            } catch (e: Throwable) {
                preloaded = false
                logcat(LogPriority.WARN, e) { "Manga OCR preload failed" }
            }
        }.apply { isDaemon = true; name = "manga-ocr-preload" }.start()
    }

    private val vocab: List<String> by lazy {
        val dict = context.assets.open(DICT_FILE).bufferedReader(Charsets.UTF_8)
            .readLines()
            .map { it.trimEnd('\r') }
        listOf("blank") + dict + listOf(" ")
    }

    private fun createSession(assetPath: String, xnnpackThreads: Int): Pair<OrtSession, Boolean> {
        val bytes = context.assets.open(assetPath).use { it.readBytes() }
        val expected = EXPECTED_MODEL_BYTES[assetPath]
        check(expected == null || bytes.size == expected) {
            "模型文件大小不符 $assetPath: ${bytes.size} != $expected"
        }
        // p9 XNNPACK EP（官方 AAR 内含，实查 research-ocr.md）：
        // Conv/MatMul 计算大头走 XNNPACK，其余回落 CPU EP。
        // 官方线程建议：XNNPACK 自带线程池，ORT intra 设 1
        // 并关 spinning 防两池争抢。创建失败回落纯 CPU EP，
        // 不整页失败。det 整图单跑给 4 线程，rec 并发给 2。
        if (xnnpackThreads > 0) try {
            val options = OrtSession.SessionOptions().apply {
                addXnnpack(mapOf("intra_op_num_threads" to xnnpackThreads.toString()))
                addConfigEntry("session.intra_op.allow_spinning", "0")
                setIntraOpNumThreads(1)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            return env.createSession(bytes, options) to true
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) { "XNNPACK session failed, CPU EP fallback: $assetPath" }
        }
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        return env.createSession(bytes, options) to false
    }

    /**
     * p10：XNNPACK session 创建成功不等于 run 能跑（算子分区/
     * 动态形状可能运行期抛错），旧代码 lazy 一次定终身，run
     * 失败整页回退。holder 在 run 抛错时重建纯 CPU session
     * 重试一次并记住，以后直走 CPU。
     */
    // p11：Entry 不能声明在 inner class SessionHolder 内部
    // （Kotlin 禁止 inner class 含嵌套类，CI 报
    // 'Class' is prohibited here），上移到外层类。
    private class SessionEntry(val session: OrtSession, val xnnpack: Boolean) {
        var inFlight = 0
        var retired = false
    }

    private inner class SessionHolder(
        private val assetPath: String,
        private val xnnpackThreads: Int,
    ) {
        // p11 引用计数生命周期：ORT session 并发 run 本身安全，
        // IllegalState 多为已关闭 session 被复用。旧 holder 重建
        // CPU session 时旧 XNNPACK session 不关闭（泄漏）且无
        // 世代标记，并发线程可能拿旧引用反复失败。现在：
        // acquire/release 计数，退役 session 等在途 run 全部
        // 结束才 close，close 后绝不再发给新 run。
        private var current: SessionEntry? = null

        // p12 ORT 真取消：每次 run 建 OrtSession.RunOptions 并登记，
        // 超时/翻页时 terminateActiveRuns() 从另一线程 setTerminate(true)，
        // native Run 真停、锁秒释放（旧分离等待 native 照跑占锁，
        // 是连锁 busy/超时失败治本点，大肥鱼 p12 头号）。
        // 签名实查 ORT 1.32.0 AAR classes.jar：RunOptions() 无参构造、
        // setTerminate(Z)V、close()、session.run(Map, RunOptions)。
        private val activeOptions: MutableSet<OrtSession.RunOptions> =
            Collections.newSetFromMap(
                java.util.concurrent.ConcurrentHashMap<OrtSession.RunOptions, Boolean>(),
            )
        private val terminatedOptions: MutableSet<OrtSession.RunOptions> =
            Collections.newSetFromMap(
                java.util.concurrent.ConcurrentHashMap<OrtSession.RunOptions, Boolean>(),
            )

        fun terminateActiveRuns() {
            for (options in activeOptions) {
                terminatedOptions += options
                runCatching { options.setTerminate(true) }
            }
        }

        fun session(): OrtSession = synchronized(this) {
            (current ?: createEntry(xnnpackThreads).also { current = it }).session
        }

        private fun createEntry(threads: Int): SessionEntry {
            val (session, xnnpack) = createSession(assetPath, threads)
            return SessionEntry(session, xnnpack)
        }

        private fun acquireLocked(): SessionEntry = synchronized(this) {
            val entry = current ?: createEntry(xnnpackThreads).also { current = it }
            entry.inFlight++
            entry
        }

        private fun release(entry: SessionEntry) {
            val toClose = synchronized(this) {
                entry.inFlight--
                if (entry.retired && entry.inFlight == 0) entry.session else null
            }
            toClose?.let { runCatching { it.close() } }
        }

        fun run(input: FloatArray, shape: LongArray): FloatArray {
            val entry = acquireLocked()
            val options = OrtSession.RunOptions()
            activeOptions += options
            try {
                return runModel(entry.session, input, shape, options)
            } catch (e: Throwable) {
                // 被真取消的 run 不许 XNNPACK 回落重跑一遍（那等于
                // 取消了个寂寞，还继续占锁）；直接抛给上层走回退。
                if (options in terminatedOptions) {
                    throw IllegalStateException("OCR terminated", e)
                }
                if (!entry.xnnpack) throw e
                logcat(LogPriority.WARN, e) {
                    "XNNPACK run failed, rebuild CPU session: $assetPath"
                }
                val cpu = synchronized(this) {
                    val latest = current
                    if (latest != null && !latest.xnnpack) {
                        latest
                    } else {
                        entry.retired = true
                        createEntry(threads = 0).also { current = it }
                    }
                }
                cpu.let { synchronized(this) { it.inFlight++ } }
                try {
                    return runModel(cpu.session, input, shape, options)
                } finally {
                    release(cpu)
                }
            } finally {
                activeOptions -= options
                terminatedOptions -= options
                runCatching { options.close() }
                release(entry)
            }
        }
    }

    /**
     * 上次运行的可见诊断（临时，2026-12-12 真机检出 0 深挖）：
     * det 框数、概率图 max/mean、输入张量 mean、bitmap 尺寸/config。
     * pmax≈0 → 输入或模型在真机跑偏；pmax 正常但框 0 → 后处理问题；
     * 框正常但行 0 → rec 问题。MangaPageTranslator 拼进诊断小字。
     */
    /** 真取消正在跑的 det/rec Run（OCR 超时/翻页时上层调用）。 */
    fun terminateActiveRuns() {
        detHolder.terminateActiveRuns()
        recHolder.terminateActiveRuns()
    }

    @Volatile
    var lastRunInfo: String = "未运行"
        private set

    override suspend fun recognize(bitmap: Bitmap): List<OcrLine> = withContext(Dispatchers.Default) {
        // p12 bitmap 所有权：入口防御副本归本引擎所有、用完才回收，
        // 源图绝不回收。真机实锤 cannot use a recycled source in
        // createBitmap——整页 det 的 tile 与源图同一对象被 recycle
        // （见 detect），或调用方延迟回收与后台 OCR 竞态。副本在
        // recognize 真结束（native 跑完）才回收，调用方超时放弃
        // 等待也不影响（本函数在 ocrScope async 里，不被取消）。
        check(!bitmap.isRecycled) { "bitmap recycled before manga OCR" }
        val owned = bitmap.copy(Bitmap.Config.ARGB_8888, false)
            ?: throw IllegalStateException(
                "bitmap copy failed before manga OCR config=${bitmap.config}",
            )
        try {
            recognizeOwned(owned)
        } finally {
            if (owned !== bitmap) owned.recycle()
        }
    }

    private suspend fun recognizeOwned(bitmap: Bitmap): List<OcrLine> {
        check(!bitmap.isRecycled) { "bitmap recycled before manga OCR" }
        val detStart = System.currentTimeMillis()
        val boxes = detect(bitmap)
        val detMs = System.currentTimeMillis() - detStart
        val recStart = System.currentTimeMillis()
        // p9：rec 批量推理优先（按宽度分组、pad 到组内最大宽，
        // 一次 run 出多行，省逐行 run 开销与权重重复读）；
        // 模型若不支持动态 batch，首跑抛错即记住并回退逐行
        // 三路并发（p8 路径），不整页失败。
        val lines = recognizeBatch(bitmap, boxes) ?: run {
            val semaphore = Semaphore(REC_PARALLELISM)
            coroutineScope {
                boxes.map { box ->
                    async { semaphore.withPermit { recognizeLine(bitmap, box.rect) } }
                }.awaitAll().filterNotNull()
            }
        }
        val recMs = System.currentTimeMillis() - recStart
        lastRunInfo = "det框${boxes.size} det${detMs / 100 / 10.0}s rec${recMs / 100 / 10.0}s " +
            "pmax${"%.3f".format(detProbMax)} " +
            "pmean${"%.4f".format(detProbMean)} imean${"%.2f".format(detInputMean)} " +
            "${bitmap.width}x${bitmap.height} ${bitmap.config}"
        logcat(LogPriority.INFO) {
            "Manga OCR: $lastRunInfo, ${lines.size} rec lines"
        }
        return lines
    }

    // detectTile 回填的诊断统计（单线程顺序跑，无并发写）
    private var detProbMax = 0f
    private var detProbMean = 0f
    private var detInputMean = 0f
    private var detTileCount = 0

    // ---------- 检测 ----------

    /** 检测框 + 域内平均概率（分块合并去重、限框数时按它排序）。 */
    private data class DetBox(val rect: Rect, val score: Float)

    /**
     * 分块检测：整页上下两半、重叠 15%，每半长边 1280 分别检测再合并去重。
     * 2026-12-12 本地合成整页实测（1500×2250 与 2000×3000、多气泡/小字/
     * 日历数字）：整页 960 出 30–45 框（数字行碎成一片），分半 1280 出
     * 21–23 框最干净、GT 全命中；代价本地总耗时约 1.0s→2.3s。
     * 有效分辨率约整页 960 的 1.9 倍，治小字漏检。长条图同样分半，
     * 每半仍走像素预算缩放。
     */
    private suspend fun detect(bitmap: Bitmap): List<DetBox> {
        detProbMax = 0f
        detProbMean = 0f
        detInputMean = 0f
        detTileCount = 0
        val pageW = bitmap.width
        val pageH = bitmap.height
        // p9 像素账（真机 OCR 4.2s 超时主因）：旧分半每半长边
        // 1280 对 1128x1600 页是上采样（tile 1128x920 -> 1280x1044），
        // 两块共 2.68M 像素，是整页原图 1.80M 的 1.5 倍，上采样
        // 不产生新信息只烧算力。改自适应：
        // - 常规页（高宽比 <=1.75）整页一次检测，长边上限 1600
        //   且绝不上采样：1128x1600 原尺寸 1.80M 像素（-33%），
        //   文字尺度为旧分半的 88%，小字风险靠真机诊断校准；
        // - 长条页分半，每半长边上限 1024 且不上采样。
        val tiles: List<Pair<Int, Int>>
        val longSide: Int
        if (pageH.toFloat() / pageW <= WHOLE_PAGE_MAX_ASPECT) {
            tiles = listOf(0 to pageH)
            longSide = WHOLE_PAGE_LONG_SIDE
        } else {
            val overlap = (pageH * TILE_OVERLAP_RATIO).toInt()
            val mid = pageH / 2
            tiles = listOf(
                0 to min(pageH, mid + overlap / 2),
                max(0, mid - overlap / 2) to pageH,
            )
            longSide = TILE_LONG_SIDE
        }
        val all = coroutineScope {
            tiles.map { (top, bottom) ->
                async {
                    check(!bitmap.isRecycled) { "bitmap recycled before det tile" }
                    // p12 根因实锤：整页 tile 时 createBitmap(源,0,0,宽,高)
                    // 返回源图本身（Android 同尺寸子集不复制），旧代码
                    // finally tile.recycle() 把源图回收了，rec 再
                    // createBitmap 即 cannot use a recycled source，
                    // ML Kit 也报 recycled——4.6.58 起整页 det 后
                    // 新页全失败、只有缓存页成功，正是这条。
                    val wholePage = top == 0 && bottom == bitmap.height
                    val tile = if (wholePage) {
                        bitmap
                    } else {
                        Bitmap.createBitmap(bitmap, 0, top, bitmap.width, bottom - top)
                    }
                    try {
                        detectTile(tile, longSide).map { box ->
                            DetBox(Rect(box.rect).apply { offset(0, top) }, box.score)
                        }
                    } finally {
                        if (tile !== bitmap) tile.recycle()
                    }
                }
            }.awaitAll().flatten()
        }
        // 重叠区同一行会被检两次：IoU>0.5 留分数高的。
        val deduped = mutableListOf<DetBox>()
        for (box in all.sortedByDescending { it.score }) {
            if (deduped.none { iou(it.rect, box.rect) > 0.5f }) deduped += box
        }
        // 框数上限保护：rec 逐行跑，框爆了真机耗时失控；按分数截断。
        // p8 另滤原图坐标下过小的噪声框（边 <8px 不可能是字），省 rec。
        return deduped
            .filter { it.rect.width() >= MIN_BOX_PX && it.rect.height() >= MIN_BOX_PX }
            .take(MAX_DET_BOXES)
    }

    private fun iou(a: Rect, b: Rect): Float {
        val inter = Rect(a)
        if (!inter.intersect(b)) return 0f
        val interArea = inter.width().toFloat() * inter.height()
        val unionArea = a.width().toFloat() * a.height() + b.width().toFloat() * b.height() - interArea
        return if (unionArea > 0) interArea / unionArea else 0f
    }

    /** 单块检测，返回块坐标系下的文字行矩形（已 unclip 外扩）。 */
    private fun detectTile(bitmap: Bitmap, longSide: Int): List<DetBox> {
        check(!bitmap.isRecycled) { "bitmap recycled before det tile" }
        val pageW = bitmap.width
        val pageH = bitmap.height
        // p9：绝不上采样（ratio<=1），像素预算封顶防长条图爆算力。
        val ratio = min(
            1f,
            min(
                longSide.toFloat() / max(pageW, pageH),
                sqrt(MAX_DET_PIXELS.toFloat() / (pageW.toFloat() * pageH)),
            ),
        )
        val rw = max((pageW * ratio / 32).roundToInt() * 32, 32)
        val rh = max((pageH * ratio / 32).roundToInt() * 32, 32)

        val resized = Bitmap.createScaledBitmap(bitmap, rw, rh, true)
        val pixels = IntArray(rw * rh)
        resized.getPixels(pixels, 0, rw, 0, 0, rw, rh)
        if (resized !== bitmap) resized.recycle()

        // BGR + ImageNet mean/std（照官方示例，cv2 读图即 BGR 不转换）
        // p9 查表归一化：旧逐像素 3 次浮点除法，1.8M 像素约
        // 540 万次除法；256 项 LUT 后只剩查表+赋值。
        val input = FloatArray(3 * rw * rh)
        val plane = rw * rh
        for (i in pixels.indices) {
            val p = pixels[i]
            input[i] = DET_LUT_B[p and 0xFF]
            input[plane + i] = DET_LUT_G[(p shr 8) and 0xFF]
            input[2 * plane + i] = DET_LUT_R[(p shr 16) and 0xFF]
        }

        val pred = detHolder.run(input, longArrayOf(1, 3, rh.toLong(), rw.toLong()))
        // 诊断统计：两 tile 取 pmax 最大、pmean/imean 平均（p8 并发写加锁）
        // p14优化：诊断统计抽样（每16取1）。旧逻辑全扫 pred
        // 1.8M + input 5.4M 浮点，只为小字 pmean/imean。
        var pMax = 0f
        var pSum = 0.0
        var pCount = 0
        var pi = 0
        while (pi < pred.size) {
            val v = pred[pi]
            if (v > pMax) pMax = v
            pSum += v
            pCount++
            pi += 16
        }
        var iSum = 0.0
        var iCount = 0
        var ii = 0
        while (ii < input.size) {
            iSum += input[ii]
            iCount++
            ii += 16
        }
        synchronized(this) {
            if (pMax > detProbMax) detProbMax = pMax
            detTileCount++
            detProbMean += ((pSum / max(pCount, 1)).toFloat() - detProbMean) / detTileCount
            detInputMean += ((iSum / max(iCount, 1)).toFloat() - detInputMean) / detTileCount
        }
        // pred: [1, 1, rh, rw] 概率图
        return dbPostProcess(pred, rw, rh, pageW, pageH)
    }

    /**
     * DB 后处理（无 OpenCV 版）：二值化 → 连通域 → 域内平均概率过滤 →
     * 包围盒按 unclip 距离外扩 → 缩回原图坐标。
     */
    private fun dbPostProcess(pred: FloatArray, rw: Int, rh: Int, pageW: Int, pageH: Int): List<DetBox> {
        val mask = BooleanArray(rw * rh) { pred[it] > THRESH }
        val visited = BooleanArray(rw * rh)
        val boxes = mutableListOf<DetBox>()
        // p9：IntArray 手写栈替代 ArrayDeque<Int>（装箱）+
        // NEIGHBORS Pair 解构，百万像素 BFS 的分配大头。
        val stack = IntArray(rw * rh)

        for (start in mask.indices) {
            if (!mask[start] || visited[start]) continue
            // BFS 一个连通域，同时统计包围盒、像素数、概率和、边界像素数
            var count = 0
            var scoreSum = 0f
            var boundary = 0
            var minX = rw
            var maxX = -1
            var minY = rh
            var maxY = -1
            var stackSize = 0
            stack[stackSize++] = start
            visited[start] = true
            while (stackSize > 0) {
                val idx = stack[--stackSize]
                val x = idx % rw
                val y = idx / rw
                count++
                scoreSum += pred[idx]
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                var isBoundary = false
                // 四邻域手写展开，避免 Pair 分配与解构。
                if (x + 1 >= rw) {
                    isBoundary = true
                } else {
                    val nIdx = idx + 1
                    if (!mask[nIdx]) isBoundary = true
                    else if (!visited[nIdx]) { visited[nIdx] = true; stack[stackSize++] = nIdx }
                }
                if (x == 0) {
                    isBoundary = true
                } else {
                    val nIdx = idx - 1
                    if (!mask[nIdx]) isBoundary = true
                    else if (!visited[nIdx]) { visited[nIdx] = true; stack[stackSize++] = nIdx }
                }
                if (y + 1 >= rh) {
                    isBoundary = true
                } else {
                    val nIdx = idx + rw
                    if (!mask[nIdx]) isBoundary = true
                    else if (!visited[nIdx]) { visited[nIdx] = true; stack[stackSize++] = nIdx }
                }
                if (y == 0) {
                    isBoundary = true
                } else {
                    val nIdx = idx - rw
                    if (!mask[nIdx]) isBoundary = true
                    else if (!visited[nIdx]) { visited[nIdx] = true; stack[stackSize++] = nIdx }
                }
                if (isBoundary) boundary++
            }
            if (count < MIN_COMPONENT_PIXELS) continue
            if (scoreSum / count < BOX_THRESH) continue
            val boxW = maxX - minX + 1
            val boxH = maxY - minY + 1
            if (min(boxW, boxH) < MIN_BOX_SIDE) continue

            // unclip：外扩距离 = 面积 * ratio / 周长（面积用像素数、
            // 周长用边界像素数近似，官方是轮廓多边形的面积/周长）
            val expand = (count.toFloat() * UNCLIP_RATIO / max(boundary, 1))
                .coerceIn(1f, MAX_EXPAND_PX)
            val left = floor((minX - expand) / rw * pageW).toInt().coerceIn(0, pageW)
            val top = floor((minY - expand) / rh * pageH).toInt().coerceIn(0, pageH)
            val right = ceil((maxX + 1 + expand) / rw * pageW).toInt().coerceIn(0, pageW)
            val bottom = ceil((maxY + 1 + expand) / rh * pageH).toInt().coerceIn(0, pageH)
            if (right - left >= 4 && bottom - top >= 4) {
                boxes += DetBox(Rect(left, top, right, bottom), scoreSum / count)
            }
        }
        return boxes
    }

    // ---------- 识别 ----------

    /** 裁剪+旋转+缩放+归一化后的一行 rec 输入。 */
    private class RecInput(
        val box: Rect,
        val vertical: Boolean,
        val targetW: Int,
        val input: FloatArray,
    )

    private fun prepareRecInput(bitmap: Bitmap, box: Rect): RecInput? {
        if (bitmap.isRecycled) return null
        // 框夹回图内：越界 createBitmap 抛 IllegalArgument，
        // 旧代码无防护，一框越界整批 rec 失败回退逐行再抛。
        val left = box.left.coerceIn(0, bitmap.width - 1)
        val top = box.top.coerceIn(0, bitmap.height - 1)
        val cropW = min(box.width(), bitmap.width - left)
        val cropH = min(box.height(), bitmap.height - top)
        if (cropW <= 0 || cropH <= 0) return null
        var crop = Bitmap.createBitmap(bitmap, left, top, cropW, cropH)
        val vertical = cropH > cropW
        if (vertical) {
            // 竖排逆时针转 90° 成横排（官方示例 ROTATE_90_COUNTERCLOCKWISE）
            val rotated = Bitmap.createBitmap(
                crop, 0, 0, cropW, cropH,
                Matrix().apply { postRotate(-90f) }, true,
            )
            // p12：crop 可能与源图同一对象（整页框），绝不回收源图；
            // rotated 与 crop 同一对象时也不回收。
            if (crop !== bitmap && rotated !== crop) crop.recycle()
            crop = rotated
        }
        // p9 宽度护栏：异常大框 w 无上限会单行吃数百 ms。
        val targetW = max(16, (REC_HEIGHT.toFloat() * crop.width / max(1, crop.height)).roundToInt())
            .coerceAtMost(MAX_REC_WIDTH)
        if (crop.isRecycled) return null
        val resized = Bitmap.createScaledBitmap(crop, targetW, REC_HEIGHT, true)
        val pixels = IntArray(targetW * REC_HEIGHT)
        resized.getPixels(pixels, 0, targetW, 0, 0, targetW, REC_HEIGHT)
        // p13：别名守卫补全，resized 与源图同一对象时绝不回收。
        if (resized !== crop && resized !== bitmap) resized.recycle()
        if (crop !== bitmap) crop.recycle()

        // BGR + (x/255 - 0.5) / 0.5（照官方示例，p9 查表）
        val input = FloatArray(3 * targetW * REC_HEIGHT)
        val plane = targetW * REC_HEIGHT
        for (i in pixels.indices) {
            val px = pixels[i]
            input[i] = REC_LUT[px and 0xFF]
            input[plane + i] = REC_LUT[(px shr 8) and 0xFF]
            input[2 * plane + i] = REC_LUT[(px shr 16) and 0xFF]
        }
        return RecInput(box, vertical, targetW, input)
    }

    /** CTC 贪心解码一段概率 [steps, vocab]，probs 起始偏移 offset。 */
    private fun decodeCtc(probs: FloatArray, offset: Int, steps: Int): Pair<String, Float> {
        val vocabSize = vocab.size
        val text = StringBuilder()
        var prevIndex = -1
        var probSum = 0f
        var emitted = 0
        for (t in 0 until steps) {
            val base = offset + t * vocabSize
            var bestIndex = 0
            var bestValue = probs[base]
            for (v in 1 until vocabSize) {
                val value = probs[base + v]
                if (value > bestValue) {
                    bestValue = value
                    bestIndex = v
                }
            }
            if (bestIndex != 0 && bestIndex != prevIndex) {
                text.append(vocab[bestIndex])
                probSum += bestValue
                emitted++
            }
            prevIndex = bestIndex
        }
        return text.toString().trim() to if (emitted > 0) probSum / emitted else 0f
    }

    private fun recognizeLine(bitmap: Bitmap, box: Rect): OcrLine? {
        val prepared = prepareRecInput(bitmap, box) ?: return null
        val probs = recHolder.run(
            prepared.input,
            longArrayOf(1, 3, REC_HEIGHT.toLong(), prepared.targetW.toLong()),
        )
        val steps = probs.size / vocab.size
        if (steps <= 0) return null
        val (text, confidence) = decodeCtc(probs, 0, steps)
        if (text.isEmpty()) return null
        return OcrLine(text, Rect(box), confidence, prepared.vertical)
    }

    // p15：批量失败不再永久禁用（跨页污染：一次 buffer 形状
    // 错误/真取消就把 recBatchSupported 钉死 false，后面每页
    // 都退逐行）。改冷却重试：失败后 60s 内逐行，过期再试
    // 批量；模型真不支持动态 batch 也只是每分钟多付一次
    // 失败尝试，不整会话降级。
    @Volatile
    private var recBatchDisabledUntilMs = 0L

    /**
     * rec 批量：按 targetW 排序分组（每组 ≤REC_BATCH_SIZE），
     * pad 白边（归一化后 1f）到组内最大宽，一次 run。
     * 返回 null = 不支持/失败，调用方回退逐行。
     */
    private suspend fun recognizeBatch(bitmap: Bitmap, boxes: List<DetBox>): List<OcrLine>? {
        if (System.currentTimeMillis() < recBatchDisabledUntilMs || boxes.size < 2) return null
        return try {
            // p14优化：裁剪/旋转/缩放/归一化逐行预处理旧逻辑
            // 串行（25 行在 rec 计时内顺序跑），改并行；
            // createBitmap 并发读同一源图安全。
            val prepared = coroutineScope {
                boxes.map { box -> async { prepareRecInput(bitmap, box.rect) } }
                    .awaitAll().filterNotNull()
            }.sortedBy { it.targetW }
            // 组间两路并发（单 session intra 2 线程，2x2=4 核）。
            val semaphore = Semaphore(2)
            val groupLines = coroutineScope {
                prepared.chunked(REC_BATCH_SIZE).map { group ->
                    async {
                        semaphore.withPermit {
                            recognizeRecGroup(group)
                        }
                    }
                }.awaitAll()
            }
            groupLines.flatten()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            recBatchDisabledUntilMs = System.currentTimeMillis() + REC_BATCH_RETRY_MS
            logcat(LogPriority.WARN, e) { "Manga OCR rec batch unsupported, per-line fallback" }
            null
        }
    }

    private fun recognizeRecGroup(group: List<RecInput>): List<OcrLine> {
        val maxW = group.maxOf { it.targetW }
        val plane = maxW * REC_HEIGHT
        // pad 填 1f（白），与气泡底色一致，CTC 应判 blank。
        val batch = FloatArray(group.size * 3 * plane) { 1f }
        group.forEachIndexed { b, item ->
            val srcPlane = item.targetW * REC_HEIGHT
            for (c in 0 until 3) {
                for (y in 0 until REC_HEIGHT) {
                    System.arraycopy(
                        item.input, c * srcPlane + y * item.targetW,
                        batch, b * 3 * plane + c * plane + y * maxW,
                        item.targetW,
                    )
                }
            }
        }
        val probs = recHolder.run(
            batch,
            longArrayOf(group.size.toLong(), 3, REC_HEIGHT.toLong(), maxW.toLong()),
        )
        val steps = probs.size / (group.size * vocab.size)
        if (steps <= 0) return emptyList()
        val lines = mutableListOf<OcrLine>()
        group.forEachIndexed { b, item ->
            val (text, confidence) = decodeCtc(probs, b * steps * vocab.size, steps)
            if (text.isNotEmpty()) {
                lines += OcrLine(text, Rect(item.box), confidence, item.vertical)
            }
        }
        return lines
    }

    // ---------- ORT 基础 ----------

    /** 跑一次模型：FP32 输入张量（模型图边界有 Cast 转 FP16），输出读回 FloatArray。 */
    private fun runModel(
        session: OrtSession,
        input: FloatArray,
        shape: LongArray,
        options: OrtSession.RunOptions,
    ): FloatArray {
        // p14优化：direct buffer 线程内复用（det 单次 21MB，
        // 每页 allocateDirect+清零是纯浪费）；并发 run 各线程
        // 一份，grow-only。
        // p15 真机实锤跨页污染：第一页 det 大 buffer（5376000
        // 元素）被第二页 rec 小 shape（[1,3,48,101]=14544）
        // 复用，旧代码 put 后 rewind 只归零 position、limit 仍
        // 是大容量，OnnxTensor.createTensor 要求 buffer 剩余
        // 元素数与 shape 精确一致，直接 OrtException——正是
        // 「第一张正常、后面出错」。修法：put 后 flip 把 limit
        // 精确切到 input.size（position=0、remaining=shape
        // 元素数），大 buffer 只复用内存、绝不把多余容量暴露
        // 给 tensor。det/rec/批量全走本函数，唯一 createTensor
        // 调用点在此，一处修全覆盖。
        val shapeElements = shape.fold(1L) { acc, dim -> acc * dim }
        require(shapeElements == input.size.toLong()) {
            "OCR tensor shape ${shape.toList()}=$shapeElements != input ${input.size}"
        }
        val needed = input.size * 4
        var raw = directBufferCache.get()
        if (raw == null || raw.capacity() < needed) {
            raw = ByteBuffer.allocateDirect(needed).order(ByteOrder.nativeOrder())
            directBufferCache.set(raw)
        }
        raw.clear()
        val buffer = raw.asFloatBuffer()
        buffer.put(input)
        buffer.flip()
        check(buffer.remaining() == input.size) {
            "OCR tensor buffer remaining ${buffer.remaining()} != ${input.size}"
        }
        OnnxTensor.createTensor(env, buffer, shape).use { tensor ->
            session.run(mapOf(INPUT_NAME to tensor), options).use { result ->
                val output = result[0] as OnnxTensor
                val floatBuffer = output.floatBuffer
                val out = FloatArray(floatBuffer.remaining())
                floatBuffer.get(out)
                return out
            }
        }
    }

    private companion object {
        /** runModel direct buffer 线程内缓存（p14优化）。 */
        val directBufferCache = ThreadLocal<ByteBuffer>()

        const val DET_MODEL = "manga-ocr/manga_det_fp32.onnx"
        const val REC_MODEL = "manga-ocr/manga_rec_fp32.onnx"
        const val DICT_FILE = "manga-ocr/ppocrv6_dict.txt"
        const val INPUT_NAME = "x"

        /** assets 模型期望字节数，防打包/读取损坏时静默跑偏。 */
        val EXPECTED_MODEL_BYTES = mapOf(
            DET_MODEL to 1_819_019,
            REC_MODEL to 21_334_819,
        )

        // p9 自适应检测（见 detect 像素账）。
        const val WHOLE_PAGE_MAX_ASPECT = 1.75f
        const val WHOLE_PAGE_LONG_SIDE = 1600
        const val TILE_LONG_SIDE = 1024
        const val MAX_DET_PIXELS = 1_900_000
        const val TILE_OVERLAP_RATIO = 0.15f

        /** det 归一化查表（B/G/R 各一份，ImageNet mean/std）。 */
        val DET_LUT_B = FloatArray(256) { (it / 255f - 0.485f) / 0.229f }
        val DET_LUT_G = FloatArray(256) { (it / 255f - 0.456f) / 0.224f }
        val DET_LUT_R = FloatArray(256) { (it / 255f - 0.406f) / 0.225f }

        /** rec 归一化查表 (x/255-0.5)/0.5。 */
        val REC_LUT = FloatArray(256) { (it / 255f - 0.5f) / 0.5f }
        // p8：80→56。真机整页检出约 19-25 框，56 已留足余量；
        // 黑白密线条页噪声框多，截断保 rec 耗时有界。
        const val MAX_DET_BOXES = 56
        const val REC_PARALLELISM = 3
        const val REC_BATCH_SIZE = 4
        const val REC_BATCH_RETRY_MS = 60_000L
        const val MIN_BOX_PX = 8
        const val THRESH = 0.15f
        const val BOX_THRESH = 0.25f
        const val UNCLIP_RATIO = 1.5f
        const val MIN_COMPONENT_PIXELS = 12
        const val MIN_BOX_SIDE = 3
        const val MAX_EXPAND_PX = 24f
        const val REC_HEIGHT = 48
        const val MAX_REC_WIDTH = 640

    }
}
