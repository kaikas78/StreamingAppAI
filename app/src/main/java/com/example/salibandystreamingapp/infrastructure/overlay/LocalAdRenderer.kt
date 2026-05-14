package com.example.salibandystreamingapp.infrastructure.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.util.Log
import com.example.salibandystreamingapp.domain.model.Advertisement
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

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
                Log.w("LocalAdRenderer", "Unknown mediaType: ${ad.mediaType}")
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
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream)
        }
    } catch (e: Exception) {
        Log.e("LocalAdRenderer", "Failed to load image from $uriString", e)
        null
    }

    private fun loadPdfPage(uriString: String, pageIndex: Int): Bitmap? = try {
        val uri = Uri.parse(uriString)
        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                if (pageIndex >= renderer.pageCount) {
                    Log.w("LocalAdRenderer", "pageIndex $pageIndex >= pageCount ${renderer.pageCount}")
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
        Log.e("LocalAdRenderer", "Failed to render PDF page $pageIndex from $uriString", e)
        null
    }
}
