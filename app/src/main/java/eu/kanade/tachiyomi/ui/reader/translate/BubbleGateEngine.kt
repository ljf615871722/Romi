package eu.kanade.tachiyomi.ui.reader.translate

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import logcat.LogPriority
import okhttp3.OkHttpClient
import okhttp3.Request
import tachiyomi.core.common.util.system.logcat

/**
 * p46 气泡门控（Boss 2026-12-14 批准「下一版按这个做」）：
 * 现气泡判定靠规则猜，拟声字密集页 OCR 把一片拟声字误认
 * 成大气泡、联网引擎硬翻出不存在的台词成大白框（真机实锤）。
 * 专门训练的检测模型先认出气泡/气泡内文字/气泡外文字，
 * 管线据此软门控：气泡内簇放行免 SFX 规则误杀，气泡外簇
 * 走现有规则加严（面积异常/低置信丢弃），旁白等气泡外
 * 真台词不一刀切。模型没下/失败完全回退现状。
 *
 * 选型（bubble-segmentation-research.md）：ogkalu/
 * comic-text-and-bubble-detector 的 detector-v4-s_int8.onnx，
 * 11.1MB、Apache-2.0、官方 ONNX。Koharu YOLO26s 语义
 * 最好（拟声独立成类）但许可证 other+第三方导出+42MB，
 * 列二选；CTD 不区分拟声不治本。注意本模型没有独立
 * 拟声类：拟声/旁白/招牌全在 text_free，这正是门控
 * 不能一刀切的原因。零出错做不到，SFX 规则与面积上限
 * 仍保留兜底。
 *
 * 接口（2026-12-14 本地实测钉死）：images float
 * [1,3,640,640] RGB/255 双线性拉伸（不保比、不归一化，
 * preprocessor do_normalize=false）、orig_target_sizes
 * int64 [1,2]=[原图宽,原图高]；输出 labels int64 [1,300]、
 * boxes float [1,300,4] 原图像素 XYXY、scores float
 * [1,300]。类别 0=bubble 1=text_bubble 2=text_free。
 * Hearth 已在 Android 集成同一文件（SHA 一致）。
 */
@Inject
@SingleIn(AppScope::class)
class BubbleGateEngine(
    private val context: Context,
) {

    /** 一个检测框：原图像素坐标 + 类别 + 置信度。 */
    data class GateBox(
        val rect: Rect,
        val label: Int,
        val score: Float,
    )

    /** 一页门控检测结果（已过滤低分+同类去重）。 */
    data class GateResult(
        val boxes: List<GateBox>,
        val ms: Long,
    ) {
        val bubbleCount: Int get() = boxes.count { it.label == LABEL_BUBBLE }
        val textBubbleCount: Int
            get() = boxes.count { it.label == LABEL_TEXT_BUBBLE }
        val textFreeCount: Int
            get() = boxes.count { it.label == LABEL_TEXT_FREE }
    }

    private val env: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }

    private val modelFile: File
        get() = File(context.filesDir, "bubble-gate/$MODEL_FILE_NAME")

    private val mutableDownloadProgress = MutableStateFlow(-1f)
    val downloadProgress: StateFlow<Float> = mutableDownloadProgress

    @Volatile
    private var downloading = false

    @Volatile
    private var readyCached = false

    private var session: OrtSession? = null
    private var sessionXnnpack = false

    /** 串行化推理：同神经修复，防跨页并发抢 CPU/内存峰值。 */
    private val runLock = Any()

    /** 连败熔断：模型在真机跑不通时别每页白等。 */
    @Volatile
    private var consecutiveFailures = 0

    @Volatile
    var lastFailureReason: String = ""
        private set

    /** 模型已下载且大小/SHA 校验过（SHA 只验一次缓存）。 */
    fun isReady(): Boolean {
        if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) return false
        val file = modelFile
        if (!file.isFile || file.length() != MODEL_BYTES) {
            readyCached = false
            return false
        }
        if (readyCached) return true
        return try {
            (sha256(file) == MODEL_SHA256).also { readyCached = it }
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) { "BubbleGate sha check failed" }
            false
        }
    }

    fun modelInfo(): String {
        val bytes = if (modelFile.isFile) modelFile.length() else 0L
        return "气泡门控 · ${bytes / 1024 / 1024}MB"
    }

    /** 设置页点下载：断点续传 .part，大小+SHA 校验后改名。 */
    suspend fun downloadModel(): Boolean = withContext(Dispatchers.IO) {
        if (isReady()) return@withContext true
        if (downloading) return@withContext false
        downloading = true
        mutableDownloadProgress.value = 0f
        try {
            val dir = modelFile.parentFile
            dir?.mkdirs()
            val part = File(dir, "$MODEL_FILE_NAME.part")
            var ok = false
            for (url in MODEL_URLS) {
                if (downloadFrom(url, part)) {
                    ok = true
                    break
                }
                logcat(LogPriority.WARN) { "BubbleGate download failed from $url" }
            }
            if (!ok) return@withContext false
            if (part.length() != MODEL_BYTES || sha256(part) != MODEL_SHA256) {
                logcat(LogPriority.WARN) { "BubbleGate download verify failed" }
                part.delete()
                return@withContext false
            }
            if (modelFile.exists()) modelFile.delete()
            val renamed = part.renameTo(modelFile)
            readyCached = renamed
            if (renamed) consecutiveFailures = 0
            renamed
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) { "BubbleGate download failed" }
            false
        } finally {
            downloading = false
            mutableDownloadProgress.value = -1f
        }
    }

    private fun downloadFrom(url: String, part: File): Boolean {
        val client = OkHttpClient()
        var downloaded = if (part.isFile) part.length() else 0L
        if (downloaded > MODEL_BYTES) {
            part.delete()
            downloaded = 0L
        }
        val request = Request.Builder().url(url).apply {
            if (downloaded > 0) header("Range", "bytes=$downloaded-")
        }.build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful && response.code != 206) return false
            val body = response.body ?: return false
            if (response.code == 200) downloaded = 0L
            val total = downloaded + body.contentLength().coerceAtLeast(0)
            FileOutputStream(part, downloaded > 0).use { out ->
                val buffer = ByteArray(64 * 1024)
                body.byteStream().use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        downloaded += read
                        if (total > 0) {
                            mutableDownloadProgress.value =
                                (downloaded.toFloat() / total).coerceIn(0f, 1f)
                        }
                    }
                }
            }
            return downloaded == MODEL_BYTES
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun createSession(): OrtSession {
        // 同 OCR/神经修复：先试 XNNPACK EP，失败回落纯 CPU EP。
        try {
            val options = OrtSession.SessionOptions().apply {
                addXnnpack(mapOf("intra_op_num_threads" to "4"))
                addConfigEntry("session.intra_op.allow_spinning", "0")
                setIntraOpNumThreads(1)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            val created = env.createSession(modelFile.absolutePath, options)
            sessionXnnpack = true
            return created
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) { "BubbleGate XNNPACK session failed, CPU EP fallback" }
        }
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(4)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        sessionXnnpack = false
        return env.createSession(modelFile.absolutePath, options)
    }

    /**
     * 整页检测气泡/气泡内文字/气泡外文字。成功返回过滤后
     * 框列表（可能为空=整页无气泡，仍是有效门控信息）；
     * 模型未就绪/源图已回收/推理失败返回 null，调用方完全
     * 回退现有规则。阻塞调用，须在 IO/Default 线程跑。
     */
    fun detect(bitmap: Bitmap): GateResult? {
        if (!isReady()) {
            lastFailureReason = "模型未就绪"
            return null
        }
        if (bitmap.isRecycled || bitmap.width < 16 || bitmap.height < 16) {
            lastFailureReason = "源图异常"
            return null
        }
        val startedMs = System.currentTimeMillis()
        synchronized(runLock) {
            return try {
                val active = session ?: createSession().also { session = it }
                // 双线性拉伸 640²（训练尺寸，整页缩放非裁剪）。
                val scaled = Bitmap.createScaledBitmap(
                    bitmap, INPUT_SIZE, INPUT_SIZE, true,
                )
                val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
                scaled.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
                if (scaled !== bitmap) scaled.recycle()
                val input = FloatArray(3 * INPUT_SIZE * INPUT_SIZE)
                // CHW 平面 RGB/255（do_normalize=false，不减均值）。
                for (i in pixels.indices) {
                    val pixel = pixels[i]
                    input[i] = Color.red(pixel) / 255f
                    input[INPUT_SIZE * INPUT_SIZE + i] = Color.green(pixel) / 255f
                    input[2 * INPUT_SIZE * INPUT_SIZE + i] =
                        Color.blue(pixel) / 255f
                }
                val imageRaw = ByteBuffer.allocateDirect(input.size * 4)
                    .order(ByteOrder.nativeOrder())
                val imageBuffer = imageRaw.asFloatBuffer()
                imageBuffer.put(input)
                imageBuffer.flip()
                val sizeRaw = ByteBuffer.allocateDirect(2 * 8)
                    .order(ByteOrder.nativeOrder())
                val sizeBuffer = sizeRaw.asLongBuffer()
                sizeBuffer.put(bitmap.width.toLong())
                sizeBuffer.put(bitmap.height.toLong())
                sizeBuffer.flip()
                OnnxTensor.createTensor(
                    env,
                    imageBuffer,
                    longArrayOf(1, 3, INPUT_SIZE.toLong(), INPUT_SIZE.toLong()),
                ).use { imageTensor ->
                    OnnxTensor.createTensor(
                        env, sizeBuffer, longArrayOf(1, 2),
                    ).use { sizeTensor ->
                        active.run(
                            mapOf(
                                "images" to imageTensor,
                                "orig_target_sizes" to sizeTensor,
                            ),
                        ).use { result ->
                            val labels = readLongs(result, "labels")
                            val scores = readFloats(result, "scores")
                            val boxes = readFloats(result, "boxes")
                            check(
                                labels.size == NUM_QUERIES &&
                                    scores.size == NUM_QUERIES &&
                                    boxes.size == NUM_QUERIES * 4,
                            ) {
                                "BubbleGate output shape labels=${labels.size} " +
                                    "scores=${scores.size} boxes=${boxes.size}"
                            }
                            val kept = mutableListOf<GateBox>()
                            for (i in 0 until NUM_QUERIES) {
                                val score = scores[i]
                                val label = labels[i].toInt()
                                if (score < SCORE_THRESHOLD) continue
                                if (label !in LABEL_BUBBLE..LABEL_TEXT_FREE) {
                                    continue
                                }
                                val left = boxes[i * 4].toInt()
                                    .coerceIn(0, bitmap.width)
                                val top = boxes[i * 4 + 1].toInt()
                                    .coerceIn(0, bitmap.height)
                                val right = boxes[i * 4 + 2].toInt()
                                    .coerceIn(0, bitmap.width)
                                val bottom = boxes[i * 4 + 3].toInt()
                                    .coerceIn(0, bitmap.height)
                                if (right - left < 4 || bottom - top < 4) {
                                    continue
                                }
                                kept += GateBox(
                                    Rect(left, top, right, bottom), label, score,
                                )
                            }
                            consecutiveFailures = 0
                            lastFailureReason = ""
                            GateResult(
                                dedupe(kept),
                                System.currentTimeMillis() - startedMs,
                            )
                        }
                    }
                }
            } catch (e: Throwable) {
                consecutiveFailures++
                lastFailureReason = e.javaClass.simpleName
                logcat(LogPriority.WARN, e) {
                    "BubbleGate detect failed x$consecutiveFailures xnnpack=$sessionXnnpack"
                }
                // XNNPACK 运行期分区失败：退役 session，下次纯 CPU 重建。
                if (sessionXnnpack) {
                    try {
                        session?.close()
                    } catch (ignored: Throwable) {
                    }
                    session = null
                    sessionXnnpack = false
                    // 本次失败不计熔断，给 CPU EP 一次机会。
                    consecutiveFailures =
                        (consecutiveFailures - 1).coerceAtLeast(0)
                }
                null
            }
        }
    }

    private fun readLongs(
        result: OrtSession.Result,
        name: String,
    ): LongArray {
        val tensor = result.get(name).orElseThrow {
            IllegalStateException("BubbleGate missing output $name")
        } as OnnxTensor
        val buffer = tensor.longBuffer
        val out = LongArray(buffer.remaining())
        buffer.get(out)
        return out
    }

    private fun readFloats(
        result: OrtSession.Result,
        name: String,
    ): FloatArray {
        val tensor = result.get(name).orElseThrow {
            IllegalStateException("BubbleGate missing output $name")
        } as OnnxTensor
        val buffer = tensor.floatBuffer
        val out = FloatArray(buffer.remaining())
        buffer.get(out)
        return out
    }

    /** 同类框 IoU>0.5 只留高分（300 query 有重复框）。 */
    private fun dedupe(boxes: List<GateBox>): List<GateBox> {
        val sorted = boxes.sortedByDescending { it.score }
        val kept = mutableListOf<GateBox>()
        for (box in sorted) {
            val duplicate = kept.any {
                it.label == box.label && iou(it.rect, box.rect) > 0.5f
            }
            if (!duplicate) kept += box
        }
        return kept
    }

    private fun iou(a: Rect, b: Rect): Float {
        val interW = max(0, min(a.right, b.right) - max(a.left, b.left))
        val interH = max(0, min(a.bottom, b.bottom) - max(a.top, b.top))
        val inter = interW.toFloat() * interH
        if (inter <= 0f) return 0f
        val union = a.width().toFloat() * a.height() +
            b.width().toFloat() * b.height() - inter
        return if (union > 0f) inter / union else 0f
    }

    companion object {
        const val LABEL_BUBBLE = 0
        const val LABEL_TEXT_BUBBLE = 1
        const val LABEL_TEXT_FREE = 2
        const val MODEL_FILE_NAME = "detector-v4-s_int8.onnx"
        const val MODEL_BYTES = 11_120_765L
        const val MODEL_SHA256 =
            "5fe9e4f576e49d4e7e8b0e029d6d3cdc252abd4694113e1cae120e62c931ea79"
        private const val INPUT_SIZE = 640
        private const val NUM_QUERIES = 300

        /**
         * 检测置信门槛：软门控宁可多放框进判定、靠规则兜底，
         * 也不因门槛太高漏检气泡把真台词打进加严分支。
         * 真机日志（门控计数）出来后再调。
         */
        const val SCORE_THRESHOLD = 0.30f
        private const val MAX_CONSECUTIVE_FAILURES = 3
        val MODEL_URLS = listOf(
            "https://huggingface.co/ogkalu/comic-text-and-bubble-detector/" +
                "resolve/main/" + MODEL_FILE_NAME,
            "https://hf-mirror.com/ogkalu/comic-text-and-bubble-detector/" +
                "resolve/main/" + MODEL_FILE_NAME,
        )
    }
}
