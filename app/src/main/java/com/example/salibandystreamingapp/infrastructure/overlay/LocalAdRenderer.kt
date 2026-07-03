package com.example.salibandystreamingapp.infrastructure.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.example.salibandystreamingapp.domain.model.Advertisement
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayInputStream
import javax.inject.Inject

private const val TAG = "LocalAdRenderer"

/**
 * Rotation/flip implied by an EXIF `Orientation` tag value, decoupled from any
 * Android Bitmap/Matrix API so it can be unit tested on the plain JVM.
 */
internal data class ExifTransform(
    val rotationDegrees: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
) {
    val isIdentity: Boolean get() = rotationDegrees == 0 && !flipHorizontal && !flipVertical
}

/** Maps an [ExifInterface] `TAG_ORIENTATION` value to the transform needed to display it upright. */
internal fun exifTransformFor(orientation: Int): ExifTransform = when (orientation) {
    ExifInterface.ORIENTATION_ROTATE_90       -> ExifTransform(rotationDegrees = 90)
    ExifInterface.ORIENTATION_ROTATE_180      -> ExifTransform(rotationDegrees = 180)
    ExifInterface.ORIENTATION_ROTATE_270      -> ExifTransform(rotationDegrees = 270)
    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> ExifTransform(flipHorizontal = true)
    ExifInterface.ORIENTATION_FLIP_VERTICAL   -> ExifTransform(flipVertical = true)
    ExifInterface.ORIENTATION_TRANSPOSE       -> ExifTransform(rotationDegrees = 90, flipHorizontal = true)
    ExifInterface.ORIENTATION_TRANSVERSE      -> ExifTransform(rotationDegrees = 270, flipHorizontal = true)
    else                                       -> ExifTransform()
}

/**
 * Loads advertisement bitmaps from local content:// URIs.
 *
 * Supports IMAGE and PDF_PAGE media types. Bitmaps are cached by
 * "${ad.id}_${ad.pageIndex}". All methods that touch files are blocking —
 * always call them from an IO dispatcher/thread.
 */
class LocalAdRenderer @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val cache = mutableMapOf<String, Bitmap?>()

    /**
     * Returns (and caches) the bitmap for [ad]. Blocking — call from IO thread.
     */
    fun loadBitmap(ad: Advertisement): Bitmap? {
        val key = "${ad.id}_${ad.pageIndex}"
        if (cache.containsKey(key)) return cache[key]

        val bitmap = when (ad.mediaType) {
            "IMAGE"    -> loadImage(ad.sourceUri)
            "PDF_PAGE" -> loadPdfPage(ad.sourceUri, ad.pageIndex)
            else       -> {
                Log.w(TAG, "Unknown mediaType: ${ad.mediaType}")
                null
            }
        }
        cache[key] = bitmap
        return bitmap
    }

    fun release() {
        cache.values.forEach { it?.recycle() }
        cache.clear()
    }

    // ── Private ───────────────────────────────────────────────────────────

    private fun loadImage(uriString: String): Bitmap? = try {
        val uri = Uri.parse(uriString)
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        if (bytes == null) {
            null
        } else {
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            bitmap?.let { correctExifOrientation(it, bytes) }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to load image from $uriString", e)
        null
    }

    /**
     * Photos picked from a phone's gallery are usually stored as raw sensor pixel
     * data plus an EXIF `Orientation` tag rather than physically rotated pixels.
     * The GL overlay pipeline (`OpenGlOverlayAdapter`) uploads this bitmap's pixels
     * to a texture as-is and applies no rotation of its own for ad quads, so without
     * this correction, portrait/rotated ad photos render sideways or upside down
     * during the live stream even though they look correct in the ad-picker preview
     * (which uses Coil's `AsyncImage`, honoring EXIF automatically).
     */
    private fun correctExifOrientation(bitmap: Bitmap, bytes: ByteArray): Bitmap {
        val orientation = try {
            ExifInterface(ByteArrayInputStream(bytes))
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read EXIF orientation, leaving image as-is", e)
            ExifInterface.ORIENTATION_NORMAL
        }
        val transform = exifTransformFor(orientation)
        if (transform.isIdentity) return bitmap

        val matrix = Matrix().apply {
            if (transform.flipHorizontal) postScale(-1f, 1f)
            if (transform.flipVertical) postScale(1f, -1f)
            if (transform.rotationDegrees != 0) postRotate(transform.rotationDegrees.toFloat())
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    private fun loadPdfPage(uriString: String, pageIndex: Int): Bitmap? = try {
        val uri = Uri.parse(uriString)
        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                if (pageIndex >= renderer.pageCount) {
                    Log.w(TAG, "pageIndex $pageIndex >= pageCount ${renderer.pageCount}")
                    return null
                }
                renderer.openPage(pageIndex).use { page ->
                    // Render at ~1280×720; preserve aspect ratio
                    val targetW = 1280
                    val targetH = (targetW.toFloat() / page.width * page.height).toInt()
                        .coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                }
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to render PDF page $pageIndex from $uriString", e)
        null
    }
}
