package ca.mpreg.imagedecoder

import android.graphics.Bitmap
import android.graphics.Rect
import tachiyomi.core.common.image.PlatformImageDecoder
import java.io.Closeable
import java.io.IOException
import java.io.InputStream

/**
 * Pure-Kotlin compatibility shim for the subset of `ca.mpreg:imagedecoder` that
 * `com.github.mihonapp:subsampling-scale-image-view` links against.
 *
 * The original artifact is excluded in app/build.gradle.kts because it statically
 * bundles libheif/libde265 (LGPL-3.0). This shim delegates to the Android platform
 * decoder and pure-Kotlin ImageKodec and contains no native code. HEIF/HEVC is not
 * supported; AVIF/JXL/JP2/JPX and the common formats remain supported.
 */
class ImageDecoder private constructor(
    private val delegate: PlatformImageDecoder,
) : Closeable {
    val width: Int get() = delegate.width

    val height: Int get() = delegate.height

    val isHdr: Boolean get() = delegate.isHdr

    fun decode(region: Rect? = null, sampleSize: Int = 1): Frame =
        Frame(delegate.decode(region, sampleSize))

    fun decodeToBitmap(region: Rect? = null, sampleSize: Int = 1): Bitmap =
        delegate.decodeToBitmap(region, sampleSize)

    override fun close() = delegate.close()

    class Frame internal constructor(
        private val delegate: PlatformImageDecoder.Frame,
    ) : Closeable {
        val width: Int get() = delegate.width

        val height: Int get() = delegate.height

        fun toByteArray(): ByteArray = delegate.toByteArray()

        override fun close() = delegate.close()
    }

    companion object {
        @JvmStatic
        @JvmOverloads
        @Throws(PlatformImageDecoder.DecodeException::class, IOException::class)
        fun open(inputStream: InputStream, complete: Boolean = true): ImageDecoder =
            ImageDecoder(PlatformImageDecoder.open(inputStream, complete))
    }
}
