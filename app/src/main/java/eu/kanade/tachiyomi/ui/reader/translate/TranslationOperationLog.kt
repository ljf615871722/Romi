package eu.kanade.tachiyomi.ui.reader.translate

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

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

    private val lock = ReentrantLock()

    // p32 日志异步写：旧 log() 在调用线程同步 appendText
    // （开文件+写+关+查长度），dismiss/重试在主线程调用，
    // 渲染心跳每页约30行与主线程抢同一把锁（tryLock 最多
    // 堵50ms），是点「看原图」迟钝/App 偶尔卡顿的嫌疑源。
    // 现单线程有界队列异步落盘，log() 只入队立即返回，
    // 队列满丢行（诊断工具不许反噬 UI）；时间戳入队时取，
    // 顺序与时刻不变。readAll/clear 先排空队列再读。
    private val writer = ThreadPoolExecutor(
        1, 1, 0L, TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(512),
        { r -> Thread(r, "fengman-oplog").apply { isDaemon = true } },
        ThreadPoolExecutor.DiscardPolicy(),
    )

    private fun flushQueue() {
        try {
            writer.submit { }.get(2L, TimeUnit.SECONDS)
        } catch (e: Exception) {
            // 排空失败不挡读日志。
        }
    }

    /**
     * p26 日志永不堵管线：旧 @Synchronized 在超 512KB 时锁内
     * readLines+writeText 全量重写，VM/管线/后台同时记日志
     * 会跨线程互卡且协程取消无效。现 tryLock 50ms 拿不到
     * 直接丢弃这一行——日志是诊断工具，不许反噬翻译。
     */
    fun log(event: String, detail: String = "") {
        val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
        val safe = detail.replace('\n', ' ').take(600)
        writer.execute { writeLine(time, event, safe) }
    }

    private fun writeLine(time: String, event: String, safe: String) {
        val acquired = try {
            lock.tryLock(50L, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            false
        }
        if (!acquired) return
        try {
            file.appendText("$time $event${if (safe.isEmpty()) "" else " $safe"}\n")
            if (file.length() > MAX_BYTES) {
                val lines = file.readLines()
                file.writeText(lines.drop(lines.size / 2).joinToString("\n") + "\n")
            }
        } catch (e: Exception) {
            // 日志失败绝不影响翻译。
        } finally {
            lock.unlock()
        }
    }

    fun readAll(): String {
        flushQueue()
        lock.lock()
        return try {
            if (file.isFile) {
                file.readText().ifBlank { "暂无记录" }
            } else {
                "暂无记录"
            }
        } catch (e: Exception) {
            "读取失败"
        } finally {
            lock.unlock()
        }
    }

    fun clear() {
        flushQueue()
        lock.lock()
        try {
            file.delete()
        } catch (e: Exception) {
            // 忽略
        } finally {
            lock.unlock()
        }
    }

    fun sizeBytes(): Long {
        lock.lock()
        return try {
            if (file.isFile) file.length() else 0L
        } finally {
            lock.unlock()
        }
    }

    companion object {
        private const val FILE_NAME = "translation-operation-log.txt"
        private const val MAX_BYTES = 512L * 1024
    }
}
