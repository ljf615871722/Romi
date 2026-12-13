package eu.kanade.tachiyomi.ui.reader.translate

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import logcat.LogPriority
import okhttp3.OkHttpClient
import okhttp3.Request
import tachiyomi.core.common.util.system.logcat

/**
 * p45 神经修复（Boss 2026-12-14 批准排上试试）：文字压复杂
 * 画面（网点/头发/彩图）时，现擦笔迹+采样色填充判定不可靠
 * 只能退白框；神经模型按周围画面补全背景，减少白框回退。
 *
 * 选型对照（2026-12-14 调研，见 translate-p45/NOTES.md）：
 * - manga-image-translator/BallonsTranslator 用 LaMa 系
 *   （lama_large ~208MB / lama_mpe / AOT ~22MB 漫画调优但
 *   权重出自 GPL 项目、ONNX 导出不规范）；Koharu 用
 *   AnimeMangaInpainting（big-lama 漫画微调，fp16 仍 ~107MB）。
 *   LaMa 质量最好但体积大、含 DFT 傅里叶算子，手机端
 *   512² 推理与下载都重。
 * - MI-GAN（Picsart，ICCV 2023《A Simple Baseline for Image
 *   Inpainting on Mobile Devices》）专为手机设计：官方
 *   ONNX pipeline 28MB、MIT 权重、uint8 进出、图内自带
 *   按洞裁剪 512²+贴回，标准卷积无 DFT。质量逊于 LaMa
 *   大模型，但咱们只补气泡大小的文字洞，够用且快。
 * 定案 MI-GAN pipeline v2，设置下载不打包（同 Sakura 模式，
 * 但只有约 28MB，点下载即下不强制 Wi-Fi）。模型没下/失败
 * 一律退现有白框，绝不叠字、绝不整页失败。
 *
 * 接口（官方 andraniksargsyan/migan）：image uint8
 * [1,3,H,W] RGB、mask uint8 [1,1,H,W]（255=保留，
 * 0=要补的洞，注意与 LaMa 极性相反）；输出 result uint8
 * [1,3,H,W] 已合成。调用方仍只把 mask 内像素贴回原图，
 * 未遮像素逐字节不动，防模型改动画其他部分。
 */
@Inject
@SingleIn(AppScope::class)
class NeuralInpaintEngine(
    private val context: Context,
) {

    private val env: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }

    private val modelFile: File
        get() = File(context.filesDir, "inpaint/$MODEL_FILE_NAME")

    private val mutableDownloadProgress = MutableStateFlow(-1f)
    val downloadProgress: StateFlow<Float> = mutableDownloadProgress

    @Volatile
    private var downloading = false

    @Volatile
    private var readyCached = false

    private var session: OrtSession? = null
    private var sessionXnnpack = false

    /** 串行化推理：单 session 并发 run 虽安全，但内存峰值叠加
     *  且多页渲染抢 CPU；渲染本就逐框顺序，锁只挡跨页并发。 */
    private val runLock = Any()

    /** 连败熔断：模型/算子在真机跑不通时别每页白等。 */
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
            logcat(LogPriority.WARN, e) { "MI-GAN sha check failed" }
            false
        }
    }

    fun modelInfo(): String {
        val bytes = if (modelFile.isFile) modelFile.length() else 0L
        return "MI-GAN · ${bytes / 1024 / 1024}MB"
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
                logcat(LogPriority.WARN) { "MI-GAN download failed from $url" }
            }
            if (!ok) return@withContext false
            if (part.length() != MODEL_BYTES || sha256(part) != MODEL_SHA256) {
                logcat(LogPriority.WARN) { "MI-GAN download verify failed" }
                part.delete()
                return@withContext false
            }
            if (modelFile.exists()) modelFile.delete()
            val renamed = part.renameTo(modelFile)
            readyCached = renamed
            if (renamed) consecutiveFailures = 0
            renamed
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) { "MI-GAN download failed" }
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
        // 同 OCR：先试 XNNPACK EP，失败回落纯 CPU EP。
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
            logcat(LogPriority.WARN, e) { "MI-GAN XNNPACK session failed, CPU EP fallback" }
        }
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(4)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        sessionXnnpack = false
        return env.createSession(modelFile.absolutePath, options)
    }

    /**
     * 神经补全一块裁剪区。[mask] true=要补的洞（原文字迹），
     * 尺寸须与 [crop] 一致。成功返回同尺寸新 Bitmap（调用方
     * 只贴 mask 内像素）；任何失败返回 null 并记原因，调用方
     * 退白框。阻塞调用，须在渲染/IO 线程跑。
     */
    fun inpaint(crop: Bitmap, mask: BooleanArray): Bitmap? {
        if (!isReady()) {
            lastFailureReason = "模型未就绪"
            return null
        }
        val w = crop.width
        val h = crop.height
        if (w < 16 || h < 16 || mask.size != w * h) {
            lastFailureReason = "区域异常"
            return null
        }
        synchronized(runLock) {
            return try {
                val active = session ?: createSession().also { session = it }
                val pixels = IntArray(w * h)
                crop.getPixels(pixels, 0, w, 0, 0, w, h)
                val imageBuffer = ByteBuffer.allocateDirect(3 * w * h)
                // CHW 平面：先 R 平面、再 G、再 B。
                for (channel in 0..2) {
                    for (pixel in pixels) {
                        val value = when (channel) {
                            0 -> Color.red(pixel)
                            1 -> Color.green(pixel)
                            else -> Color.blue(pixel)
                        }
                        imageBuffer.put(value.toByte())
                    }
                }
                imageBuffer.flip()
                val maskBuffer = ByteBuffer.allocateDirect(w * h)
                for (hole in mask) {
                    // MI-GAN 极性：0=洞要补，255=保留。
                    maskBuffer.put(if (hole) 0 else 255.toByte())
                }
                maskBuffer.flip()
                val shape = longArrayOf(1, 3, h.toLong(), w.toLong())
                val maskShape = longArrayOf(1, 1, h.toLong(), w.toLong())
                OnnxTensor.createTensor(
                    env, imageBuffer, shape, OnnxJavaType.UINT8,
                ).use { imageTensor ->
                    OnnxTensor.createTensor(
                        env, maskBuffer, maskShape, OnnxJavaType.UINT8,
                    ).use { maskTensor ->
                        active.run(
                            mapOf(
                                "image" to imageTensor,
                                "mask" to maskTensor,
                            ),
                        ).use { result ->
                            val output = result[0] as OnnxTensor
                            val outBuffer = output.byteBuffer
                            val out = ByteArray(outBuffer.remaining())
                            outBuffer.get(out)
                            check(out.size == 3 * w * h) {
                                "MI-GAN output ${out.size} != ${3 * w * h}"
                            }
                            val outPixels = IntArray(w * h)
                            for (i in outPixels.indices) {
                                val r = out[i].toInt() and 0xFF
                                val g = out[w * h + i].toInt() and 0xFF
                                val b = out[2 * w * h + i].toInt() and 0xFF
                                outPixels[i] = Color.rgb(r, g, b)
                            }
                            val filled = Bitmap.createBitmap(
                                w, h, Bitmap.Config.ARGB_8888,
                            )
                            filled.setPixels(outPixels, 0, w, 0, 0, w, h)
                            consecutiveFailures = 0
                            lastFailureReason = ""
                            filled
                        }
                    }
                }
            } catch (e: Throwable) {
                consecutiveFailures++
                lastFailureReason = e.javaClass.simpleName
                logcat(LogPriority.WARN, e) {
                    "MI-GAN inpaint failed x$consecutiveFailures xnnpack=$sessionXnnpack"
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

    companion object {
        const val MODEL_FILE_NAME = "migan_pipeline_v2.onnx"
        const val MODEL_BYTES = 28_079_181L
        const val MODEL_SHA256 =
            "6f1f3530a1a2324b19752018ce756088b07973cda8d7d890034ace5c8a48c40b"
        private const val MAX_CONSECUTIVE_FAILURES = 3
        val MODEL_URLS = listOf(
            "https://huggingface.co/andraniksargsyan/migan/resolve/main/" +
                MODEL_FILE_NAME,
            "https://hf-mirror.com/andraniksargsyan/migan/resolve/main/" +
                MODEL_FILE_NAME,
        )
    }
}
