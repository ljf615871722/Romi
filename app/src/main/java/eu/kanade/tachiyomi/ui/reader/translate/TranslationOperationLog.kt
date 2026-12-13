package eu.kanade.tachiyomi.ui.reader.translate

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * p23 翻译操作日志（Boss 要求：干什么了都有记录，方便查）。
 * 本地文件 filesDir/translation-operation-log.txt，上限 512KB
 * 超限截前半。只记操作与结果（引擎/耗时/气泡数/失败原因），
 * 绝不记 API Key、绝不记原文/译文全文。
 */
@Inject
@SingleIn(AppScope::class)
class TranslationOperationLog(
    private val context: Context,
) {
    private val file: File
        get() = File(context.filesDir, FILE_NAME)

    @Synchronized
    fun log(event: String, detail: String = "") {
        try {
            val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
            val safe = detail.replace('\n', ' ').take(600)
            file.appendText("$time $event${if (safe.isEmpty()) "" else " $safe"}\n")
            if (file.length() > MAX_BYTES) {
                val lines = file.readLines()
                file.writeText(lines.drop(lines.size / 2).joinToString("\n") + "\n")
            }
        } catch (e: Exception) {
            // 日志失败绝不影响翻译。
        }
    }

    @Synchronized
    fun readAll(): String = try {
        if (file.isFile) file.readText().ifBlank { "暂无记录" } else "暂无记录"
    } catch (e: Exception) {
        "读取失败"
    }

    @Synchronized
    fun clear() {
        try {
            file.delete()
        } catch (e: Exception) {
            // 忽略
        }
    }

    @Synchronized
    fun sizeBytes(): Long = if (file.isFile) file.length() else 0L

    companion object {
        private const val FILE_NAME = "translation-operation-log.txt"
        private const val MAX_BYTES = 512L * 1024
    }
}
