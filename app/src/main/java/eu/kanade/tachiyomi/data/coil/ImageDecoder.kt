package eu.kanade.tachiyomi.data.coil

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.core.graphics.createBitmap
import coil3.Canvas
import coil3.Image
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.DecodeUtils
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.request.maxBitmapSize
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import logcat.LogPriority
import okio.BufferedSource
import tachiyomi.core.common.image.PlatformImageDecoder
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.core.common.util.system.logcat
import kotlin.math.min
import kotlin.math.sqrt

/**
 * A [Decoder] backed by the platform image decoder plus ImageKodec (pure Kotlin,
 * Apache-2.0), used for the reader's custom decode paths (new decoder, webtoon
 * strips) and AVIF/JXL/JP2. HEIF/HEVC is intentionally not supported so no LGPL
 * libheif/libde265 is shipped.
 */
class ImageDecoder(private val resources: ImageSource, private val options: Options) : Decoder {

    /**
     * Wraps a raw [PlatformImageDecoder.Frame] as a Coil [Image] for callers that want
     * direct access to the RGBA [java.nio.ByteBuffer] (e.g. the new-decoder path).
     */
    class DecodeResultImage(
        val frame: PlatformImageDecoder.Frame,
        val isHdr: Boolean,
        val hdrHeadroom: Float,
        val gainmap: PlatformImageDecoder.Gainmap?,
    ) : Image {
        val image: java.nio.ByteBuffer get() = frame.image

        // Taken now: a caller may close the frame once it has the pixels.
        override val size: Long = frame.image.capacity().toLong()
        override val width: Int get() = frame.width
        override val height: Int get() = frame.height
        override val shareable: Boolean get() = true
        override fun draw(canvas: Canvas) {}
    }

    /**
     * A page cut into immutable strips of about [STRIP_BYTES] each. The renderer uploads an
     * immutable bitmap only when it is drawn, so only the strips on screen reach the GPU instead of
     * the whole page as one texture.
     */
    class StripsImage(val strips: List<Bitmap>) : Image {
        override val size: Long = strips.sumOf { it.allocationByteCount.toLong() }
        override val width: Int = strips.firstOrNull()?.width ?: 0
        override val height: Int = strips.sumOf { it.height }
        override val shareable: Boolean get() = false
        override fun draw(canvas: Canvas) {}
    }

    override suspend fun decode(): DecodeResult {
        if (options.webtoonStrips) return decodeStrips()

        return resources.source().use {
            PlatformImageDecoder.open(it.inputStream()).use { dec ->
                // Raw frame for custom rendering; sampling is the caller's.
                if (options.newDecoder) {
                    return@use DecodeResult(
                        image = DecodeResultImage(
                            dec.decodeNext(),
                            dec.isHdr,
                            dec.hdrHeadroom,
                            if (dec.hdrKind == PlatformImageDecoder.HdrKind.GAINMAP) dec.getGainmap() else null,
                        ),
                        isSampled = false,
                    )
                }

                // Shrunk while decoding. Sizes round up, so may be a pixel over BitmapFactory's.
                // maxBitmapSize is a cooperative cap (4096 by default): an ORIGINAL-size
                // request for a huge page must not allocate past it.
                val dstSize = DecodeUtils.computeDstSize(
                    srcWidth = dec.width,
                    srcHeight = dec.height,
                    targetSize = options.size,
                    scale = options.scale,
                    maxSize = options.maxBitmapSize,
                )
                val sampleSize = DecodeUtils.calculateInSampleSize(
                    srcWidth = dec.width,
                    srcHeight = dec.height,
                    dstWidth = dstSize.first,
                    dstHeight = dstSize.second,
                    scale = options.scale,
                )
                DecodeResult(
                    image = dec.decodeToBitmap(null, sampleSize).asImage(),
                    isSampled = sampleSize > 1,
                )
            }
        }
    }

    /**
     * Copies bands of rows straight from the native frame into strips, so the page never exists as
     * one Java bitmap on top of the frame. The frame is decoded once, at the largest whole fraction
     * still at least the strip width: per-strip regions would re-decode the rows above each.
     *
     * Strips keep the resolution a power-of-two sample size leaves, like the other paths, so zooming
     * in still shows the page's detail, unless that would make the page take more than
     * [MAX_PAGE_BYTES]. They are never narrower than the view, so the page stays sharp unzoomed.
     */
    private suspend fun decodeStrips(): DecodeResult = stripDecodes.withPermit {
        val decoded = resources.sourceOrNull()?.use { src ->
            try {
                PlatformImageDecoder.open(src.inputStream()).use { dec ->
                    val bytesPerPixel = if (dec.isHdr) 8 else 4
                    val viewWidth = options.size.widthPx(options.scale) { dec.width }
                    val sampleSize = DecodeUtils.calculateInSampleSize(
                        srcWidth = dec.width,
                        srcHeight = dec.height,
                        dstWidth = viewWidth,
                        dstHeight = options.size.heightPx(options.scale) { dec.height },
                        scale = options.scale,
                    )
                    val budgetWidth = sqrt(MAX_PAGE_BYTES.toDouble() / bytesPerPixel * dec.width / dec.height).toInt()
                    val stripWidth = maxOf(viewWidth, min(dec.width / sampleSize, budgetWidth))
                        // Older GPUs can't draw a texture wider than this
                        .coerceAtMost(MAX_STRIP_WIDTH)
                        .coerceIn(1, dec.width)
                    // ceil(width / decodeSample) >= stripWidth: strips only scale down
                    val decodeSample = (dec.width / stripWidth).coerceAtLeast(1)
                    Triple(dec.decode(null, decodeSample), dec.isHdr, stripWidth to dec.width)
                }
            } catch (e: PlatformImageDecoder.DecodeException) {
                logcat(LogPriority.ERROR, e) { "ImageDecoder.open failed: ${e.message}" }
                null
            }
        }
        check(decoded != null) { "Failed to initialize decoder" }
        val (frame, isHdr, widths) = decoded
        val (stripWidth, pageWidth) = widths

        // The frame is already decoded at decodeSample, so the page bitmap is at
        // sampled resolution — no full-resolution transient allocation any more.
        val page = frame.use {
            val config = if (isHdr) Bitmap.Config.RGBA_F16 else Bitmap.Config.ARGB_8888
            createBitmap(frame.width, frame.height, config).also {
                frame.image.rewind()
                it.copyPixelsFromBuffer(frame.image)
            }
        }
        val scale = stripWidth.toFloat() / page.width

        val config = page.config ?: Bitmap.Config.ARGB_8888
        val bytesPerPixel = page.rowBytes / page.width

        // Strips of about the same size in bytes, so each takes about as long to upload
        val stripRows = (STRIP_BYTES / (stripWidth * bytesPerPixel)).coerceAtLeast(1)
        val bandRows = (stripRows / scale).toInt().coerceIn(1, page.height)
        val matrix = Matrix().apply { setScale(scale, scale) }
        val strips = (0..<page.height step bandRows).map { top ->
            val rows = min(bandRows, page.height - top)
            val band = if (stripWidth < page.width) {
                Bitmap.createBitmap(page, 0, top, page.width, rows, matrix, true)
            } else {
                Bitmap.createBitmap(page, 0, top, page.width, rows)
            }
            // createBitmap returns a mutable bitmap despite its docs, and copy is the only way to an immutable one
            band.copy(config, false).also { if (band !== page) band.recycle() }
        }
        page.recycle()
        DecodeResult(image = StripsImage(strips), isSampled = stripWidth < pageWidth)
    }

    class Factory : Decoder.Factory {
        override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? {
            return if (options.newDecoder || options.customDecoder || options.webtoonStrips || isApplicable(result.source.source())) {
                ImageDecoder(result.source, options)
            } else {
                null
            }
        }

        private fun isApplicable(source: BufferedSource): Boolean {
            val type = source.peek().inputStream().use {
                ImageUtil.findImageType(it)
            }
            return when (type) {
                ImageUtil.ImageType.AVIF,
                ImageUtil.ImageType.JXL,
                ImageUtil.ImageType.JP2,
                -> true

                else -> false
            }
        }

        override fun equals(other: Any?) = other is Factory

        override fun hashCode() = javaClass.hashCode()
    }
}

private const val STRIP_BYTES = 4 * 1024 * 1024

private const val MAX_PAGE_BYTES = 128 * 1024 * 1024

private const val MAX_STRIP_WIDTH = 4096

// Each decode holds the whole page until its strips are copied, and the reader loads pages ahead in parallel
private val stripDecodes = Semaphore(1)
