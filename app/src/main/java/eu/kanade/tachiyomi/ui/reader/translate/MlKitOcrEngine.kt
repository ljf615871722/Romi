package eu.kanade.tachiyomi.ui.reader.translate

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.suspendCancellableCoroutine
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.util.concurrent.atomic.AtomicInteger

/**
 * ML Kit 日文 OCR（打包版 com.google.mlkit:text-recognition-japanese）。
 *
 * P0 的默认引擎，Boss 真机试后认为竖排多列识别碎、顺序乱，
 * 2026-12-12 起降为兜底：[PpOcrMangaEngine] 失败时回退到这里，
 * 也方便日后对比。过滤/聚类不在这里做，见 [MangaPageTranslator]。
 */
@Inject
@SingleIn(AppScope::class)
class MlKitOcrEngine : OcrEngine {

    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }

    // p11：同一 recognizer 串行 process。预翻译/本页并发调用
    // + 调用方 recycle 原图竞态，是 ML Kit 回退失败嫌疑之一。
    // p15：等锁有预算且本页优先。旧 withLock 无界排队，
    // 后台预翻译占着 recognizer 时本页回退在锁外干等、
    // 预算被排队吃光报「回退忙(等锁超时)」。现在轮询
    // tryLock：本页等锁上限 1.5s 并报排队进度，后台见
    // 本页等锁/持有立即让路；超时明确抛 busy 带等待时长。
    // 已在跑的 process Task 取消不掉，只能等它收尾。
    private val processMutex = Mutex()
    private val foregroundWaiters = AtomicInteger(0)

    @Volatile
    private var holderPriority: TranslationPriority? = null

    @Volatile
    private var warmedUp = false

    /** 阅读器打开即预热：首次 process 冷加载模型常超回退预算。 */
    fun preload() {
        if (warmedUp) return
        warmedUp = true
        Thread {
            try {
                val tiny = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
                recognizer.process(InputImage.fromBitmap(tiny, 0))
                    .addOnCompleteListener { tiny.recycle() }
                logcat(LogPriority.INFO) { "ML Kit OCR recognizer warmed up" }
            } catch (e: Throwable) {
                warmedUp = false
                logcat(LogPriority.WARN, e) { "ML Kit OCR warmup failed" }
            }
        }.apply { isDaemon = true; name = "mlkit-ocr-preload" }.start()
    }

    override suspend fun recognize(bitmap: Bitmap): List<OcrLine> =
        recognize(bitmap, TranslationPriority.Foreground, null)

    suspend fun recognize(
        bitmap: Bitmap,
        priority: TranslationPriority,
        onWaiting: (() -> Unit)?,
    ): List<OcrLine> {
        val waitBudgetMs =
            if (priority == TranslationPriority.Foreground) 1_500L else 500L
        val waitStartMs = System.currentTimeMillis()
        if (priority == TranslationPriority.Foreground) {
            foregroundWaiters.incrementAndGet()
        }
        var locked = false
        var waitingNotified = false
        try {
            while (true) {
                if (priority == TranslationPriority.Background &&
                    (foregroundWaiters.get() > 0 ||
                        holderPriority == TranslationPriority.Foreground)
                ) {
                    throw IllegalStateException("MLKit OCR 让路本页")
                }
                if (processMutex.tryLock()) {
                    if (priority == TranslationPriority.Background &&
                        foregroundWaiters.get() > 0
                    ) {
                        processMutex.unlock()
                        throw IllegalStateException("MLKit OCR 让路本页")
                    }
                    locked = true
                    break
                }
                if (System.currentTimeMillis() - waitStartMs >= waitBudgetMs) {
                    break
                }
                if (!waitingNotified) {
                    waitingNotified = true
                    try {
                        onWaiting?.invoke()
                    } catch (e: Throwable) {
                        // 进度回调异常不杀 OCR 回退。
                    }
                }
                delay(50L)
            }
        } finally {
            if (priority == TranslationPriority.Foreground) {
                foregroundWaiters.decrementAndGet()
            }
        }
        if (!locked) {
            throw IllegalStateException(
                "MLKit OCR busy(wait ${waitBudgetMs}ms)",
            )
        }
        holderPriority = priority
        try {
        // p12 bitmap 所有权：防御副本归本引擎，源图绝不回收。
        // check 与 copy 之间源图仍可能被回收（竞态窗口），copy
        // 对已回收源图返回 null 或抛错，统一转 IllegalState
        // 带清原因，不让 IllegalArgument 裸奔上屏。
        val copy = try {
            check(!bitmap.isRecycled) { "bitmap recycled before ML Kit OCR" }
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } catch (e: IllegalArgumentException) {
            throw IllegalStateException("bitmap recycled before ML Kit OCR", e)
        } ?: throw IllegalStateException(
            "bitmap recycled before ML Kit OCR (copy null config=${bitmap.config})",
        )
        // p12：副本回收挂 Task 完成回调，不挂协程 finally。
        // 调用方超时取消等待时 process 还在读副本，旧 finally
        // 立即 recycle 是同类竞态；Task 真结束才回收。
        val task = recognizer.process(InputImage.fromBitmap(copy, 0))
        task.addOnCompleteListener { if (copy !== bitmap) copy.recycle() }
        val ocrText = task.awaitTask()
        val lines = mutableListOf<OcrLine>()
        for (block in ocrText.textBlocks) {
            for (line in block.lines) {
                val rect = line.boundingBox ?: continue
                val text = line.text.trim()
                if (text.isEmpty()) continue
                lines += OcrLine(
                    text = text,
                    rect = Rect(rect),
                    confidence = line.confidence,
                    vertical = rect.height() > rect.width() * VERTICAL_RATIO,
                )
            }
        }
        return lines
        } finally {
            // 先清持有者再放锁，防跨页登记被旧 finally 清掉。
            holderPriority = null
            processMutex.unlock()
        }
    }

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { e ->
            if (cont.isActive) cont.resumeWithException(e)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.cancel()
        }
    }

    private companion object {
        const val VERTICAL_RATIO = 1.2f
    }
}
