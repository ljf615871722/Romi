package eu.kanade.tachiyomi.data.cache

import android.content.Context
import android.os.StatFs
import android.text.format.Formatter
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.DownloadStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import logcat.LogPriority
import mihon.core.metro.AppCoroutineScope
import okhttp3.Response
import tachiyomi.core.common.cache.TtlDiskCache
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.library.service.LibraryPreferences
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.time.Duration.Companion.hours

/**
 * The page lists and images of chapters read online.
 *
 * Page lists expire after an hour, as sources sign or rotate their image URLs. Images are kept by
 * least-recent use under a size cap instead: the bytes for an image URL don't change, so they never
 * expire — they just get evicted, oldest-read first, when the cache is full.
 */
@Inject
@SingleIn(AppScope::class)
class ChapterCache(
    private val context: Context,
    private val json: Json,
    private val libraryPreferences: LibraryPreferences,
    @AppCoroutineScope scope: CoroutineScope,
) {

    private val root = File(context.cacheDir, "chapter_cache")

    // Out of the cache directory, so the system clearing that leaves the indexes
    private val indexes = File(context.noBackupFilesDir, "chapter_cache")

    // Page lists keep their 1-hour TTL: they're tiny JSON, so size is never the problem, and the
    // TTL is what keeps signed or rotated image URLs fresh. This is a freshness mechanism, not a
    // space mechanism — don't merge it with the images' LRU cap below.
    private val pageLists = TtlDiskCache(File(root, "pages"), File(indexes, "pages.index"), 1.hours, scope)

    // Page images: LRU, not TTL. An image URL's bytes don't change — a source that rotates or
    // signs URLs issues a new URL, which is a different key — so expiry only re-downloads pages
    // that are still good, while a size cap bounds disk use. Freshness is enforced one level up,
    // by the page list's TTL above. Same directory and index format as before, so the images
    // cached by 4.6.32 survive the upgrade; their write times become the initial LRU order.
    private val images = TtlDiskCache(
        File(root, "images"),
        File(indexes, "images.index"),
        ttl = null,
        scope = scope,
        maxSizeBytes = { imageCacheMaxSizeBytes() },
    )

    init {
        scope.launch {
            pageLists.warmUp()
            images.warmUp()
            // 岚漫：旧版用的 chapter_disk_cache（DiskLruCache，100MB 上限）目录在新版里不再使用，
            // 删掉它，不然白占最多 100MB。只删这个固定名字的目录，不碰别的缓存。
            File(context.cacheDir, "chapter_disk_cache").takeIf { it.exists() }?.deleteRecursively()
        }
    }

    suspend fun readableSize(): String = Formatter.formatFileSize(context, pageLists.totalSize() + images.totalSize())

    suspend fun getPageList(chapter: Chapter): List<Page>? {
        val input = pageLists.open(chapter.key) ?: return null
        return try {
            json.decodeFromString(withContext(Dispatchers.IO) { input.bufferedReader().use { it.readText() } })
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            logcat(LogPriority.WARN, e) { "Failed to read page list from cache" }
            pageLists.remove(chapter.key)
            null
        }
    }

    suspend fun putPageList(chapter: Chapter, pages: List<Page>) {
        try {
            val value = json.encodeToString(pages).toByteArray()
            pageLists.put(chapter.key) { it.write(value) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            logcat(LogPriority.WARN, e) { "Failed to put page list to cache" }
        }
    }

    suspend fun isImageInCache(imageUrl: String): Boolean = imageUrl in images

    /**
     * The image's file, or null when it isn't cached.
     */
    suspend fun getImageFile(imageUrl: String): File? = images.get(imageUrl)

    /**
     * Opens the image, or returns null when it isn't cached.
     */
    suspend fun openImage(imageUrl: String): InputStream? = images.open(imageUrl)

    suspend fun removeImage(imageUrl: String) {
        images.remove(imageUrl)
    }

    /**
     * Stores the image [response] holds, and closes it.
     *
     * @param live also receives the bytes as they arrive.
     */
    @Throws(IOException::class)
    suspend fun putImage(imageUrl: String, response: Response, live: DownloadStream? = null): File {
        response.body.use { body ->
            live?.reserve(body.contentLength())
            return images.put(imageUrl) { out ->
                body.source().use { source ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        val n = source.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        live?.append(buffer, 0, n)
                    }
                }
            }
        }
    }

    /**
     * Removes everything, returning how many entries there were.
     */
    suspend fun clear(): Int = pageLists.clear() + images.clear()

    /**
     * The images cache cap in bytes. The setting stores 0 for automatic, otherwise the cap
     * itself. Automatic is a tenth of the free space, between 256 MB and 1 GB; a stored value is
     * clamped to 256 MB–2 GB. Read on every write and load, so changing the setting takes effect
     * without a restart, and lowering it evicts down to the new cap on the next load.
     */
    private fun imageCacheMaxSizeBytes(): Long {
        val stored = libraryPreferences.chapterImageCacheSize.get()
        if (stored > 0) return stored.coerceIn(MIN_IMAGE_CACHE_SIZE, MAX_IMAGE_CACHE_SIZE)
        val available = try {
            StatFs(context.cacheDir.path).availableBytes
        } catch (_: Exception) {
            0L
        }
        return (available / 10).coerceIn(MIN_IMAGE_CACHE_SIZE, DEFAULT_IMAGE_CACHE_SIZE)
    }

    private val Chapter.key: String
        get() = "$mangaId$url"

    private companion object {
        const val MB = 1024L * 1024
        const val MIN_IMAGE_CACHE_SIZE = 256L * MB
        const val DEFAULT_IMAGE_CACHE_SIZE = 1024L * MB
        const val MAX_IMAGE_CACHE_SIZE = 2048L * MB
    }
}
