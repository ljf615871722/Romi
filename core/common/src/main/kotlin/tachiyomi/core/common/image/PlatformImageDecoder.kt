package tachiyomi.core.common.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Movie
import android.graphics.Rect
import android.graphics.ImageDecoder as AndroidImageDecoder
import android.media.ExifInterface
import io.github.yuroyami.imagekodec.ImageKodec
import io.github.yuroyami.imagekodec.KiteBitmap
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Decoder backed by Android's platform image decoders (JPEG, PNG, WebP, GIF, AVIF on
 * Android 12+) plus the pure-Kotlin Apache-2.0 ImageKodec for JXL/JP2/TIFF (and AVIF
 * fallback). HEIF/HEVC is intentionally unsupported so no LGPL libheif/libde265 is
 * shipped.
 *
 * It keeps the small API surface the app's reader and Coil decoder use (streaming
 * feed, sampled/region decode, first-frame and GIF animation) without bundling any
 * third-party native decoder.
 */
class PlatformImageDecoder private constructor(
    initial: ByteArray,
    complete: Boolean,
    val format: Format,
    overrideWidth: Int,
    overrideHeight: Int,
    private val orientation: Int,
) : Closeable {
    private val data = ByteArrayOutputStream().apply { write(initial) }

    @Volatile
    private var complete: Boolean = complete

    @Volatile
    private var markCompleteCalled: Boolean = false

    @Volatile
    private var cachedBytes: ByteArray? = if (complete) initial else null

    @Volatile
    private var cachedGifInfo: GifInfo? = null

    @Volatile
    private var gifInfoParsed: Boolean = false

    @Volatile
    private var cachedMovie: Movie? = null

    @Volatile
    private var cachedKiteBitmap: KiteBitmap? = null

    @Volatile
    private var regionDecoder: BitmapRegionDecoder? = null

    @Volatile
    private var regionDecoderFailed: Boolean = false

    val width: Int = overrideWidth

    val height: Int = overrideHeight

    val isHdr: Boolean = false

    val hdrKind: HdrKind = HdrKind.NONE

    val hdrHeadroom: Float = 0f

    @Volatile
    private var more: Boolean = true

    @Volatile
    var page: Int = 0
        private set

    @Volatile
    private var regionDecoded: Boolean = false

    private val closed = AtomicBoolean(false)

    val pages: Int
        get() = synchronized(this) {
            checkOpen()
            if (format == Format.GIF && complete) {
                gifInfo()?.frames?.coerceAtLeast(1) ?: 1
            } else {
                1
            }
        }

    val isAnimated: Boolean get() = pages > 1

    val hasNext: Boolean get() = more && !closed.get()

    enum class Format {
        PNG,
        JPEG,
        TIFF,
        WEBP,
        GIF,
        AVIF,
        HEIF,
        JXL,
        JP2,
        UNKNOWN,
    }

    enum class HdrKind {
        NONE,
        GAINMAP,
        PQ,
        HLG,
        LINEAR,
    }

    /** Present for API compatibility with the removed decoder; platform decoding is SDR only. */
    class Gainmap internal constructor(
        val width: Int,
        val height: Int,
        val channels: Int,
        val gamma: FloatArray,
        val minContentBoost: FloatArray,
        val maxContentBoost: FloatArray,
        val offsetSdr: FloatArray,
        val offsetHdr: FloatArray,
    ) {
        val pixels: ByteBuffer get() = ByteBuffer.allocate(0)

        val headroomStops: Float get() = 0f
    }

    open class DecodeException internal constructor(message: String) : Exception(message)

    class UnknownFormatException internal constructor(message: String) : DecodeException(message)

    class OutOfMemoryException internal constructor(message: String) : DecodeException(message)

    class NeedMoreDataException internal constructor(message: String) : DecodeException(message)

    class Frame internal constructor(
        buffer: ByteBuffer,
        val width: Int,
        val height: Int,
        val index: Int,
        val duration: Int,
    ) : Closeable {
        private val closed = AtomicBoolean(false)

        @Volatile
        private var pixels: ByteBuffer? = buffer

        val changed: Boolean = true

        val partial: Boolean = false

        internal val last: Boolean = true

        val dirtyX: Int = 0

        val dirtyY: Int = 0

        val dirtyWidth: Int = 0

        val dirtyHeight: Int = 0

        val image: ByteBuffer
            get() {
                val p = pixels
                if (closed.get() || p == null) throw IllegalStateException("Frame has been closed")
                return p.duplicate().order(ByteOrder.nativeOrder())
            }

        override fun close() {
            if (closed.compareAndSet(false, true)) {
                pixels = null
            }
        }

        fun toByteArray(): ByteArray {
            val src = image
            return ByteArray(src.remaining()).also { src.get(it) }
        }

        fun copyTo(dst: ByteBuffer) {
            val src = image
            require(dst.remaining() >= src.remaining()) {
                "destination holds ${dst.remaining()} bytes, need ${src.remaining()}"
            }
            dst.put(src)
        }
    }

    @Synchronized
    @Throws(DecodeException::class)
    fun decodeNext(): Frame {
        checkOpen()
        if (!complete) throw NeedMoreDataException("Image is still loading")
        if (regionDecoded) rewind()
        if (!more) throw DecodeException("No more frames")

        if (format == Format.GIF) {
            val info = gifInfo()
            if (info != null && info.frames > 1) {
                val idx = page
                val bitmap = renderGifFrame(idx)
                page = if (idx + 1 >= info.frames) 0 else idx + 1
                return frameFromBitmap(bitmap, idx, info.delays.getOrElse(idx) { DEFAULT_GIF_DELAY_MS })
            }
        }

        val bitmap = decodeFirstBitmap(null, 1)
        page = 0
        more = false
        return frameFromBitmap(bitmap, 0, 0)
    }

    @JvmOverloads
    @Synchronized
    @Throws(DecodeException::class)
    fun decode(region: Rect? = null, sampleSize: Int = 1): Frame {
        val r = checkRegion(region, sampleSize)
        if (!complete) throw DecodeException("Image is still loading")
        val bitmap = decodeFirstBitmap(r, sampleSize)
        regionDecoded = true
        return frameFromBitmap(bitmap, 0, 0)
    }

    @JvmOverloads
    @Synchronized
    @Throws(DecodeException::class)
    fun decodeToBitmap(region: Rect? = null, sampleSize: Int = 1): Bitmap {
        val r = checkRegion(region, sampleSize)
        if (!complete) throw DecodeException("Image is still loading")
        val bitmap = decodeFirstBitmap(r, sampleSize)
        regionDecoded = true
        return bitmap
    }

    @Synchronized
    @Throws(DecodeException::class)
    fun rewind() {
        checkOpen()
        if (!complete) throw DecodeException("Image is still loading")
        more = true
        page = 0
        regionDecoded = false
    }

    @Synchronized
    @Throws(DecodeException::class)
    fun getGainmap(): Gainmap? {
        checkOpen()
        return null
    }

    @JvmOverloads
    @Synchronized
    @Throws(DecodeException::class)
    fun pushData(data: ByteArray, offset: Int = 0, length: Int = data.size) {
        checkOpen()
        if (markCompleteCalled) throw DecodeException("Decoder is already complete")
        require(
            offset >= 0 && length >= 0 && offset <= data.size &&
                length <= data.size - offset
        ) {
            "offset $offset length $length out of bounds for ${data.size}"
        }
        this.data.write(data, offset, length)
        cachedBytes = null
        cachedGifInfo = null
        gifInfoParsed = false
        cachedMovie = null
        cachedKiteBitmap = null
    }

    @Synchronized
    @Throws(DecodeException::class)
    fun markComplete() {
        checkOpen()
        if (markCompleteCalled) throw DecodeException("Decoder is already complete")
        markCompleteCalled = true
        complete = true
        cachedBytes = null
        cachedGifInfo = null
        gifInfoParsed = false
        cachedMovie = null
        cachedKiteBitmap = null
    }

    @Synchronized
    @Throws(DecodeException::class)
    fun listTags(): List<String> {
        checkOpen()
        return emptyList()
    }

    @Synchronized
    @Throws(DecodeException::class)
    fun getTag(name: String): String? {
        checkOpen()
        return null
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        synchronized(this) {
            cachedMovie = null
            cachedKiteBitmap = null
            cachedBytes = null
            cachedGifInfo = null
            try {
                regionDecoder?.recycle()
            } catch (_: Exception) {
            }
            regionDecoder = null
            data.reset()
        }
    }

    private fun checkOpen() {
        if (closed.get()) throw DecodeException("ImageDecoder has been closed")
    }

    private fun checkRegion(region: Rect?, sampleSize: Int): Rect {
        checkOpen()
        require(sampleSize >= 1) { "sampleSize $sampleSize is below 1" }
        if (region != null) {
            require(
                !region.isEmpty && region.left >= 0 && region.top >= 0 &&
                    region.right <= width && region.bottom <= height
            ) { "region $region is not inside ${width}x$height" }
        }
        return region ?: Rect(0, 0, width, height)
    }

    private fun bytes(): ByteArray {
        cachedBytes?.let { return it }
        val snapshot = data.toByteArray()
        cachedBytes = snapshot
        return snapshot
    }

    private fun decodeFirstBitmap(region: Rect?, sampleSize: Int): Bitmap {
        if (format == Format.GIF) {
            return cropAndSample(renderGifFrame(0), region, sampleSize)
        }
        if (format == Format.JXL || format == Format.JP2 || format == Format.TIFF) {
            return decodeWithImageKodec(bytes(), region, sampleSize)
        }
        if (format == Format.AVIF) {
            return try {
                decodePlatformBitmap(region, sampleSize)
            } catch (_: DecodeException) {
                decodeWithImageKodec(bytes(), region, sampleSize)
            }
        }
        return decodePlatformBitmap(region, sampleSize)
    }

    private fun decodePlatformBitmap(region: Rect?, sampleSize: Int): Bitmap {
        val full = region == null ||
            (region.left == 0 && region.top == 0 && region.right == width && region.bottom == height)
        if (!full && region != null) {
            decodeRegionWithPlatform(bytes(), region, sampleSize)?.let { return it }
        }
        val sampled = decodeWithPlatform(bytes(), sampleSize)
        if (full) return sampled
        val target = region ?: return sampled
        val sx = sampled.width.toFloat() / width
        val sy = sampled.height.toFloat() / height
        val left = (target.left * sx).toInt().coerceIn(0, sampled.width)
        val top = (target.top * sy).toInt().coerceIn(0, sampled.height)
        val right = (target.right * sx).toInt().coerceIn(left, sampled.width)
        val bottom = (target.bottom * sy).toInt().coerceIn(top, sampled.height)
        if (left == 0 && top == 0 && right == sampled.width && bottom == sampled.height) {
            return sampled
        }
        val cropped = Bitmap.createBitmap(sampled, left, top, right - left, bottom - top)
        if (cropped !== sampled) sampled.recycle()
        return cropped
    }

    private fun decodeWithImageKodec(bytes: ByteArray, region: Rect?, sampleSize: Int): Bitmap {
        val kb = try {
            cachedKiteBitmap ?: ImageKodec.decode(bytes, applyOrientation = true).also {
                cachedKiteBitmap = it
            }
        } catch (e: OutOfMemoryError) {
            throw OutOfMemoryException("Image does not fit in memory")
        } catch (e: Exception) {
            throw DecodeException("Failed to decode image: ${e.message}")
        }
        return kiteToBitmap(kb, region, sampleSize)
    }

    private fun kiteToBitmap(kb: KiteBitmap, region: Rect?, sampleSize: Int): Bitmap {
        val left = (region?.left ?: 0).coerceIn(0, kb.width)
        val top = (region?.top ?: 0).coerceIn(0, kb.height)
        val right = (region?.right ?: kb.width).coerceIn(left, kb.width)
        val bottom = (region?.bottom ?: kb.height).coerceIn(top, kb.height)
        val w = right - left
        val h = bottom - top
        if (w <= 0 || h <= 0) throw DecodeException("Empty decode region")
        val sample = sampleSize.coerceAtLeast(1)
        val outW = ((w.toLong() + sample - 1) / sample).toInt().coerceAtLeast(1)
        val outH = ((h.toLong() + sample - 1) / sample).toInt().coerceAtLeast(1)
        if (left == 0 && top == 0 && w == kb.width && h == kb.height && sample == 1) {
            return Bitmap.createBitmap(kb.argb, kb.width, kb.height, Bitmap.Config.ARGB_8888)
        }
        val pixels = IntArray(outW * outH)
        for (y in 0 until outH) {
            val sy = (top + y * sample).coerceAtMost(bottom - 1)
            val row = sy * kb.width
            for (x in 0 until outW) {
                val sx = (left + x * sample).coerceAtMost(right - 1)
                pixels[y * outW + x] = kb.argb[row + sx]
            }
        }
        return Bitmap.createBitmap(pixels, outW, outH, Bitmap.Config.ARGB_8888)
    }

    private fun decodeRegionWithPlatform(bytes: ByteArray, region: Rect, sampleSize: Int): Bitmap? {
        if (format == Format.GIF || orientation != 1 || regionDecoderFailed) return null
        return try {
            val decoder = regionDecoder ?: BitmapRegionDecoder
                .newInstance(bytes, 0, bytes.size, false)
                ?.also { regionDecoder = it }
            if (decoder == null) {
                regionDecoderFailed = true
                return null
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize.coerceAtLeast(1)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            decoder.decodeRegion(region, options)
        } catch (_: Exception) {
            regionDecoderFailed = true
            null
        }
    }

    private fun decodeWithPlatform(bytes: ByteArray, sampleSize: Int): Bitmap {
        try {
            val direct = ByteBuffer.allocateDirect(bytes.size)
            direct.put(bytes)
            direct.flip()
            val source = AndroidImageDecoder.createSource(direct)
            return AndroidImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.setAllocator(AndroidImageDecoder.ALLOCATOR_SOFTWARE)
                decoder.setMutableRequired(false)
                if (sampleSize > 1) {
                    val w = ((info.size.width.toLong() + sampleSize - 1) / sampleSize)
                        .toInt().coerceAtLeast(1)
                    val h = ((info.size.height.toLong() + sampleSize - 1) / sampleSize)
                        .toInt().coerceAtLeast(1)
                    decoder.setTargetSize(w, h)
                }
            }
        } catch (e: OutOfMemoryError) {
            throw OutOfMemoryException("Image does not fit in memory")
        } catch (_: Exception) {
            // Some animated sources are rejected by decodeBitmap; BitmapFactory still
            // returns their first frame, which matches the still-image fallback.
            try {
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize.coerceAtLeast(1)
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                    ?: throw DecodeException("Failed to decode image")
            } catch (e: OutOfMemoryError) {
                throw OutOfMemoryException("Image does not fit in memory")
            } catch (e: DecodeException) {
                throw e
            } catch (e: Exception) {
                throw DecodeException("Failed to decode image: ${e.message}")
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun renderGifFrame(index: Int): Bitmap {
        val info = gifInfo() ?: return decodeWithPlatform(bytes(), 1)
        val movie = cachedMovie ?: try {
            Movie.decodeByteArray(bytes(), 0, bytes().size)
        } catch (_: Exception) {
            null
        }?.also { cachedMovie = it }
        if (movie == null) return decodeWithPlatform(bytes(), 1)
        val w = movie.width().takeIf { it > 0 } ?: width
        val h = movie.height().takeIf { it > 0 } ?: height
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val start = frameStartMs(info, index)
        val duration = movie.duration()
        val time = if (duration > 0) start.coerceIn(0, duration - 1) else start
        movie.setTime(time)
        Canvas(bitmap).also { movie.draw(it, 0f, 0f) }
        return bitmap
    }

    private fun frameStartMs(info: GifInfo, index: Int): Int {
        var total = 0
        val end = index.coerceIn(0, info.delays.size)
        for (i in 0 until end) {
            total += info.delays[i]
        }
        return total
    }

    private fun cropAndSample(bitmap: Bitmap, region: Rect?, sampleSize: Int): Bitmap {
        var bmp = bitmap
        if (region != null) {
            val left = region.left.coerceIn(0, bmp.width)
            val top = region.top.coerceIn(0, bmp.height)
            val right = region.right.coerceIn(left, bmp.width)
            val bottom = region.bottom.coerceIn(top, bmp.height)
            if (left != 0 || top != 0 || right != bmp.width || bottom != bmp.height) {
                val cropped = Bitmap.createBitmap(bmp, left, top, right - left, bottom - top)
                if (cropped !== bmp) bmp.recycle()
                bmp = cropped
            }
        }
        if (sampleSize > 1) {
            val w = ((bmp.width.toLong() + sampleSize - 1) / sampleSize)
                .toInt().coerceAtLeast(1)
            val h = ((bmp.height.toLong() + sampleSize - 1) / sampleSize)
                .toInt().coerceAtLeast(1)
            if (w != bmp.width || h != bmp.height) {
                val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)
                if (scaled !== bmp) bmp.recycle()
                bmp = scaled
            }
        }
        return bmp
    }

    private fun frameFromBitmap(bitmap: Bitmap, index: Int, duration: Int): Frame {
        val argb = if (bitmap.config == Bitmap.Config.ARGB_8888) {
            bitmap
        } else {
            val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false)
            bitmap.recycle()
            copy
        }
        val w = argb.width
        val h = argb.height
        val buffer = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        try {
            argb.copyPixelsToBuffer(buffer)
        } finally {
            argb.recycle()
        }
        buffer.rewind()
        return Frame(buffer, w, h, index, duration)
    }

    private fun gifInfo(): GifInfo? {
        if (gifInfoParsed) return cachedGifInfo
        val info = try {
            parseGif(bytes())
        } catch (_: Exception) {
            null
        }
        cachedGifInfo = info
        gifInfoParsed = true
        return info
    }

    private data class GifInfo(val frames: Int, val delays: IntArray)

    companion object {
        private const val MAX_HEADER_BYTES = 512 * 1024
        private const val READ_CHUNK_BYTES = 64 * 1024
        private const val DEFAULT_GIF_DELAY_MS = 100

        @JvmStatic
        @JvmOverloads
        @Throws(DecodeException::class, IOException::class)
        fun open(inputStream: InputStream, complete: Boolean = true): PlatformImageDecoder {
            var initial = if (complete) {
                readAll(inputStream)
            } else {
                readChunk(inputStream) ?: ByteArray(0)
            }
            var format = detectFormat(initial)
            var header = format?.let { parseHeader(initial, it) }
            if (!complete) {
                var reads = 0
                while (format == null || header == null) {
                    if (initial.size >= MAX_HEADER_BYTES) break
                    if (format == null && initial.size >= 64) break
                    if (reads >= 16) break
                    val more = readChunk(inputStream) ?: break
                    initial += more
                    format = detectFormat(initial)
                    header = format?.let { parseHeader(initial, it) }
                    reads++
                }
            }
            if (format == null) {
                throw UnknownFormatException("Unsupported or unrecognized image format")
            }
            if (header == null) {
                throw DecodeException("Cannot read image header")
            }
            return PlatformImageDecoder(initial, complete, format, header.width, header.height, header.orientation)
        }

        /** Lightweight magic-byte format probe. Returns null for unsupported formats, including HEIF. */
        fun detectFormat(bytes: ByteArray): Format? {
            val n = bytes.size
            if (n >= 3 &&
                (bytes[0].toInt() and 0xFF) == 0xFF &&
                (bytes[1].toInt() and 0xFF) == 0xD8 &&
                (bytes[2].toInt() and 0xFF) == 0xFF
            ) {
                return Format.JPEG
            }
            if (n >= 8 &&
                bytes[0] == 0x89.toByte() &&
                bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() &&
                bytes[3] == 0x47.toByte() &&
                bytes[4] == 0x0D.toByte() &&
                bytes[5] == 0x0A.toByte() &&
                bytes[6] == 0x1A.toByte() &&
                bytes[7] == 0x0A.toByte()
            ) {
                return Format.PNG
            }
            if (n >= 6) {
                val gif = String(bytes, 0, 6, Charsets.US_ASCII)
                if (gif == "GIF87a" || gif == "GIF89a") return Format.GIF
            }
            if (n >= 12 &&
                String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP"
            ) {
                return Format.WEBP
            }
            if (n >= 4 &&
                ((bytes[0] == 'I'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
                    bytes[2] == 0x2A.toByte() && bytes[3] == 0x00.toByte()) ||
                    (bytes[0] == 'M'.code.toByte() && bytes[1] == 'M'.code.toByte() &&
                        bytes[2] == 0x00.toByte() && bytes[3] == 0x2A.toByte()))
            ) {
                return Format.TIFF
            }
            if (n >= 2 &&
                (bytes[0].toInt() and 0xFF) == 0xFF &&
                ((bytes[1].toInt() and 0xFF) == 0x4F || (bytes[1].toInt() and 0xFF) == 0x0A)
            ) {
                return if ((bytes[1].toInt() and 0xFF) == 0x4F) Format.JP2 else Format.JXL
            }
            if (n >= 12 &&
                bytes[0].toInt() == 0 && bytes[1].toInt() == 0 &&
                bytes[2].toInt() == 0 && bytes[3].toInt() == 0x0C &&
                String(bytes, 4, 4, Charsets.US_ASCII) == "JXL " &&
                bytes[8].toInt() == 0x0D && bytes[9].toInt() == 0x0A &&
                (bytes[10].toInt() and 0xFF) == 0x87 && bytes[11].toInt() == 0x0A
            ) {
                return Format.JXL
            }
            if (n >= 12 &&
                bytes[0].toInt() == 0 && bytes[1].toInt() == 0 &&
                bytes[2].toInt() == 0 && bytes[3].toInt() == 0x0C &&
                String(bytes, 4, 4, Charsets.US_ASCII) == "jP  "
            ) {
                return Format.JP2
            }
            if (n >= 12 && String(bytes, 4, 4, Charsets.US_ASCII) == "ftyp") {
                val major = String(bytes, 8, 4, Charsets.US_ASCII)
                val brands = ArrayList<String>(8)
                brands.add(major)
                val boxSize = ((bytes[0].toInt() and 0xFF) shl 24) or
                    ((bytes[1].toInt() and 0xFF) shl 16) or
                    ((bytes[2].toInt() and 0xFF) shl 8) or
                    (bytes[3].toInt() and 0xFF)
                val end = if (boxSize in 12..n) boxSize else n
                var pos = 16
                while (pos + 4 <= end) {
                    brands.add(String(bytes, pos, 4, Charsets.US_ASCII))
                    pos += 4
                }
                if (brands.any { it == "avif" || it == "avis" }) return Format.AVIF
                // HEIF/HEVC brands (heic/heix/hevc/hevx/mif1/msf1/...) are deliberately unsupported.
                return null
            }
            return null
        }

        private fun parseHeader(bytes: ByteArray, format: Format): Header? {
            if (format == Format.JXL || format == Format.JP2 || format == Format.TIFF) {
                return try {
                    val info = ImageKodec.probe(bytes)
                    var w = info.width
                    var h = info.height
                    val orientation = info.orientation.exifValue
                    if (info.orientation.swapsAxes) {
                        val tmp = w
                        w = h
                        h = tmp
                    }
                    if (w > 0 && h > 0) Header(w, h, orientation) else null
                } catch (_: Exception) {
                    null
                }
            }
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            try {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            } catch (_: Throwable) {
            }
            var w = options.outWidth
            var h = options.outHeight
            var orientation = if (format == Format.GIF) 1 else readOrientation(bytes)
            if ((w <= 0 || h <= 0) && format == Format.GIF && bytes.size >= 10) {
                w = le16(bytes, 6)
                h = le16(bytes, 8)
            }
            if (w <= 0 || h <= 0) {
                try {
                    val info = ImageKodec.probe(bytes)
                    w = info.width
                    h = info.height
                    orientation = info.orientation.exifValue
                } catch (_: Exception) {
                }
            }
            if (w <= 0 || h <= 0) return null
            if (orientation in 5..8) {
                val tmp = w
                w = h
                h = tmp
            }
            return Header(w, h, orientation)
        }

        private fun readOrientation(bytes: ByteArray): Int = try {
            ExifInterface(ByteArrayInputStream(bytes))
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        private fun readAll(input: InputStream): ByteArray {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(READ_CHUNK_BYTES)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                if (n > 0) out.write(buffer, 0, n)
            }
            return out.toByteArray()
        }

        private fun readChunk(input: InputStream): ByteArray? {
            val buffer = ByteArray(READ_CHUNK_BYTES)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) return null
                if (n > 0) return buffer.copyOf(n)
            }
        }

        private fun le16(bytes: ByteArray, offset: Int): Int =
            (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

        private fun parseGif(bytes: ByteArray): GifInfo? {
            if (bytes.size < 13) return null
            var pos = 13
            val packed = bytes[10].toInt() and 0xFF
            if (packed and 0x80 != 0) {
                pos += 3 * (1 shl ((packed and 0x07) + 1))
            }
            val delays = ArrayList<Int>()
            var pendingDelay = DEFAULT_GIF_DELAY_MS
            while (pos < bytes.size) {
                val block = bytes[pos].toInt() and 0xFF
                pos++
                when (block) {
                    0x3B -> break
                    0x21 -> {
                        if (pos >= bytes.size) break
                        val label = bytes[pos].toInt() and 0xFF
                        pos++
                        if (label == 0xF9 &&
                            pos + 5 <= bytes.size &&
                            (bytes[pos].toInt() and 0xFF) == 4
                        ) {
                            val delay = (bytes[pos + 2].toInt() and 0xFF) or
                                ((bytes[pos + 3].toInt() and 0xFF) shl 8)
                            pendingDelay = if (delay > 0) delay * 10 else DEFAULT_GIF_DELAY_MS
                        }
                        pos = skipSubBlocks(bytes, pos)
                    }
                    0x2C -> {
                        if (pos + 9 > bytes.size) break
                        val imagePacked = bytes[pos + 8].toInt() and 0xFF
                        pos += 9
                        if (imagePacked and 0x80 != 0) {
                            pos += 3 * (1 shl ((imagePacked and 0x07) + 1))
                        }
                        if (pos >= bytes.size) break
                        pos++
                        pos = skipSubBlocks(bytes, pos)
                        delays.add(pendingDelay)
                        pendingDelay = DEFAULT_GIF_DELAY_MS
                    }
                    else -> break
                }
            }
            if (delays.isEmpty()) return null
            return GifInfo(delays.size, delays.toIntArray())
        }

        private fun skipSubBlocks(bytes: ByteArray, start: Int): Int {
            var p = start
            while (p < bytes.size) {
                val len = bytes[p].toInt() and 0xFF
                p++
                if (len == 0) break
                p += len
            }
            return p
        }

        private data class Header(val width: Int, val height: Int, val orientation: Int)
    }
}
