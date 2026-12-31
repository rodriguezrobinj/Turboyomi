package eu.kanade.tachiyomi.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.IOException
import java.io.InputStream

/**
 * Desktop counterpart of Mihon's ImageDecoder for extensions targeting tachiyomix 1.7.
 */
@Suppress("UNUSED")
object ImageDecoder {

    /**
     * Decode an image, or the first frame of an animated one. Blocking; safe to call from
     * several threads.
     *
     * @since tachiyomix 1.7
     * @param stream the encoded image, read to the end. The caller closes it.
     * @return a new bitmap, recycled by the caller.
     * @throws IOException if the image can't be decoded.
     */
    fun decode(stream: InputStream): Bitmap = try {
        BitmapFactory.decodeStream(stream) ?: throw IOException("Failed to decode image")
    } catch (e: IOException) {
        throw e
    } catch (e: Exception) {
        throw IOException(e)
    }
}
