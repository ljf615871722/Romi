package eu.kanade.tachiyomi.ui.reader.translate

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.io.File
import java.io.FileOutputStream

/**
 * 译图持久缓存（Boss 需求 2026-12-12：下次再看同一本日漫，
 * 出来的是翻译过的内容，不用每页重新点翻译等几秒）。
 *
 * 键 = mangaId + chapterId + pageIndex：三者都是数据库稳定 id，
 * 不随图源签名 URL 变化而失效（图片 URL hash 会因签名过期/换源
 * 漂移，命中率不可控）。代价：图源若原地替换同章节图片，
 * 缓存会短暂对不上——设置页可一键清空，文件名带管线版本号，
 * OCR/翻译大改时升 [CACHE_VERSION] 整体失效旧缓存。
 *
 * 存 filesDir 私有目录（非 cacheDir：系统清缓存不会误删，
 * Boss 要的是持久；卸载 App 时随之删除）。译图 JPEG q92
 * （1488x2232 约 0.4~0.7MB，文字边缘可接受），上限 p43 起
 * 可调（2/5/10/20GB，默认 5GB，Boss 2026-12-13 批准，
 * 整章预译一章约百 MB，2GB 太小）；超限按 lastModified
 * LRU 淘汰，命中时 touch。
 * 无文字页存空标记文件，避免每次重跑 OCR。
 *
 * 全部方法做文件 IO，调用方须在 IO 线程；内部 synchronized
 * 防并发写/淘汰/清空互相踩。任何失败只记日志、降级为未命中，
 * 绝不带崩阅读器。
 */
@Inject
@SingleIn(AppScope::class)
class TranslatedPageCache(
    private val context: Context,
) {

    private val dir: File
        get() = File(context.filesDir, DIR_NAME)

    private fun imageFile(key: String) = File(dir, "v${CACHE_VERSION}_$key.jpg")

    private fun noTextFile(key: String) = File(dir, "v${CACHE_VERSION}_$key.notext")

    // p12 质量标记：低质量译文（ML Kit 兜底/部分/截断补）旁
    // 存 .lowq 空标记，命中时先秒出、后台重译覆盖（大肥鱼条20）。
    private fun lowQualityFile(key: String) = File(dir, "v${CACHE_VERSION}_$key.lowq")

    /** 缓存命中结果：译图 + 是否低质量（待后台重译）。 */
    data class CachedPage(val bitmap: Bitmap, val lowQuality: Boolean)

    /** 命中返回译图 Bitmap（显示层绝不 recycle，断引用交 GC，p13 定案），未命中/损坏返回 null。 */
    fun get(key: String): Bitmap? = getWithQuality(key)?.bitmap

    /**
     * 命中返回译图+质量标记，未命中/损坏返回 null。
     * p26 拆锁：旧逻辑锁内 decodeFile 整图，后台 put 锁内
     * compress 时本页查缓存被 synchronized 死堵且协程取消
     * 无效（假预算）。现锁内只查文件/标记，解码在锁外。
     */
    fun getWithQuality(key: String): CachedPage? {
        val file = imageFile(key)
        val lowQuality = synchronized(this) {
            purgeOldVersions()
            if (!file.isFile || file.length() == 0L) return null
            lowQualityFile(key).isFile
        }
        val bitmap = try {
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Decode cached translated page failed" }
            null
        }
        if (bitmap == null) {
            // 损坏文件删掉，下次重新翻译写入，不反复命中坏文件。
            synchronized(this) { file.delete() }
            return null
        }
        // LRU touch：最近看过的页最后淘汰。
        file.setLastModified(System.currentTimeMillis())
        return CachedPage(bitmap, lowQuality)
    }

    /** 是否有译图缓存（不解码，p14优化：预翻译查缓存旧逻辑
     *  get() 全解码 JPEG 只为判空，纯浪费）。 */
    @Synchronized
    fun has(key: String): Boolean =
        imageFile(key).let { it.isFile && it.length() > 0L }

    /** 该页缓存是否为低质量（不解码，只查标记）。 */
    @Synchronized
    fun isLowQuality(key: String): Boolean =
        imageFile(key).isFile && lowQualityFile(key).isFile

    /** 该页之前判定无可译文字（纯图/全拟声），不用再跑 OCR。 */
    @Synchronized
    fun isNoText(key: String): Boolean {
        val file = noTextFile(key)
        if (!file.isFile) return false
        file.setLastModified(System.currentTimeMillis())
        return true
    }

    /**
     * 写入译图并按上限淘汰。先写临时文件再改名，中途被杀
     * 不留半截文件冒充命中。bitmap 由调用方保证写入期间不 recycle
     * （VM 传的是副本）。
     */
    fun put(key: String, bitmap: Bitmap, lowQuality: Boolean = false) {
        try {
            dir.mkdirs()
            // purge 必须在写 tmp 前（它会清 .tmp 残留）。
            synchronized(this) { purgeOldVersions() }
            // p26 拆锁：JPEG compress（数百 ms 级）在锁外做，
            // tmp 文件名带 nanoTime 防并发写同键互踩；锁内只
            // 做改名/标记/淘汰，本页查缓存不再被压缩堵住。
            val tmp = File(
                dir,
                "v${CACHE_VERSION}_$key.${System.nanoTime()}.tmp",
            )
            FileOutputStream(tmp).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            }
            synchronized(this) {
                val target = imageFile(key)
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                noTextFile(key).delete()
                // 质量标记与译图同生共死：高质量覆盖删标记，
                // 低质量写入建标记等后台重译。
                if (lowQuality) {
                    lowQualityFile(key).apply {
                        if (!exists()) createNewFile()
                        setLastModified(System.currentTimeMillis())
                    }
                } else {
                    lowQualityFile(key).delete()
                }
                // p26 trim 全扫降频：listFiles 扫数千文件不必
                // 每写一页都做，每 20 次写入扫一次，超限最多
                // 多留 19 页，上限语义不变。
                if (++putsSinceTrim >= TRIM_EVERY_PUTS) {
                    putsSinceTrim = 0
                    trimToLimit()
                }
            }
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Cache translated page failed" }
        }
    }

    private var putsSinceTrim = 0

    @Synchronized
    fun putNoText(key: String) {
        try {
            dir.mkdirs()
            val file = noTextFile(key)
            if (!file.exists()) file.createNewFile()
            file.setLastModified(System.currentTimeMillis())
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Cache no-text marker failed" }
        }
    }

    /** 缓存总占用字节（设置页显示）。 */
    @Synchronized
    fun sizeBytes(): Long {
        purgeOldVersions()
        return dir.listFiles()?.sumOf { it.length() } ?: 0L
    }

    private var oldVersionsPurged = false

    /**
     * 删掉非当前管线版本的缓存文件（每进程只跑一次）。
     * 版本号从文件名 v{版本}_ 解析；解析不了的临时文件一并清。
     */
    private fun purgeOldVersions() {
        if (oldVersionsPurged) return
        oldVersionsPurged = true
        try {
            dir.listFiles()?.forEach { file ->
                val version = VERSION_REGEX.find(file.name)?.groupValues?.get(1)?.toIntOrNull()
                if (version != CACHE_VERSION || file.name.endsWith(".tmp")) file.delete()
            }
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Purge old translated cache failed" }
        }
    }

    /** 清空全部译文缓存（设置页按钮）。 */
    @Synchronized
    fun clear() {
        try {
            dir.listFiles()?.forEach { it.delete() }
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Clear translated page cache failed" }
        }
    }

    /** 单本漫画的缓存占用（设置页按本列出/删除）。 */
    data class MangaUsage(
        val mangaId: Long,
        val bytes: Long,
        val pages: Int,
    )

    /** 按漫画聚合占用，大的在前。文件名 v{版本}_{mangaId}-... 解析。 */
    @Synchronized
    fun usageByManga(): List<MangaUsage> {
        val byManga = mutableMapOf<Long, Pair<Long, Int>>()
        dir.listFiles()?.forEach { file ->
            val mangaId = mangaIdOf(file.name) ?: return@forEach
            val (bytes, pages) = byManga[mangaId] ?: (0L to 0)
            byManga[mangaId] = (bytes + file.length()) to
                (pages + if (file.name.endsWith(".jpg")) 1 else 0)
        }
        return byManga.map { (id, usage) -> MangaUsage(id, usage.first, usage.second) }
            .sortedByDescending { it.bytes }
    }

    /** 只删某一本的翻译缓存（Boss 按本清除）。 */
    @Synchronized
    fun clearManga(mangaId: Long) {
        try {
            dir.listFiles()?.forEach { file ->
                if (mangaIdOf(file.name) == mangaId) file.delete()
            }
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Clear manga translated cache failed" }
        }
    }

    private fun mangaIdOf(fileName: String): Long? =
        FILE_NAME_REGEX.matchEntire(fileName)?.groupValues?.get(1)?.toLongOrNull()

    /** p43 缓存上限档位（GB），设置页可选，默认 5GB。 */
    fun limitGb(): Int {
        val saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_LIMIT_GB, DEFAULT_LIMIT_GB)
        return if (saved in LIMIT_GB_OPTIONS) saved else DEFAULT_LIMIT_GB
    }

    /** 改上限立即按新上限 LRU 清理（调小当场释放空间）。IO 线程调用。 */
    @Synchronized
    fun setLimitGb(gb: Int) {
        val value = if (gb in LIMIT_GB_OPTIONS) gb else DEFAULT_LIMIT_GB
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt(KEY_LIMIT_GB, value).apply()
        trimToLimit()
    }

    fun limitBytes(): Long = limitGb().toLong() * 1024 * 1024 * 1024

    /** 超上限按 lastModified 从旧到新删，直到降回上限内。 */
    private fun trimToLimit() {
        val limit = limitBytes()
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        var total = files.sumOf { it.length() }
        if (total <= limit) return
        for (file in files.sortedBy { it.lastModified() }) {
            if (total <= limit) break
            val length = file.length()
            if (file.delete()) total -= length
        }
    }

    companion object {
        private const val DIR_NAME = "translated-pages"

        /** 管线大改（OCR/嵌字/翻译质量）时 +1，旧缓存整体失效。 */
        // p8 升 v2：v1 缓存含拟声误识别烂译文（韩升洙议员/芯片/盛况类），
        // 整体失效重译；旧文件首次访问时 purgeOldVersions 删掉释放空间。
        // p42 升 v3：v2 缓存含过大白框/整框填充的旧译图，
        // 气泡区域排版+笔画擦字大改，整体失效重译。
        // 以后 OCR/翻译/过滤大改继续 +1，不要复用旧版本号。
        private const val CACHE_VERSION = 3

        private const val JPEG_QUALITY = 92

        /** p43 上限档位与默认（GB）。 */
        val LIMIT_GB_OPTIONS = listOf(2, 5, 10, 20)
        const val DEFAULT_LIMIT_GB = 5
        private const val PREFS_NAME = "manga_translation"
        private const val KEY_LIMIT_GB = "translation_cache_limit_gb"

        /** p26 每写入多少页做一次 LRU 全扫淘汰。 */
        private const val TRIM_EVERY_PUTS = 20

        private val FILE_NAME_REGEX = Regex("""v\d+_(-?\d+)-.+\.(jpg|notext|lowq)""")

        private val VERSION_REGEX = Regex("""^v(\d+)_""")
    }
}
