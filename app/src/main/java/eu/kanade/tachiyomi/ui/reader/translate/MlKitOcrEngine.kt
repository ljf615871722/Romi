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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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
    private val processMutex = Mutex()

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

    override suspend fun recognize(bitmap: Bitmap): List<OcrLine> = processMutex.withLock {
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
