package com.example.salibandystreamingapp.infrastructure.overlay

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.example.salibandystreamingapp.domain.model.Advertisement
import java.net.HttpURLConnection
import java.net.URL

/**
 * Downloads and caches advertisement bitmaps from their web URLs.
 *
 * [loadAdvertisement] is a blocking call — always invoke it from an IO thread / coroutine.
 */
class AdRenderer {

    private val loadedBitmaps = mutableMapOf<String, Bitmap?>()

    /**
     * Returns the bitmap for [ad], downloading it from [Advertisement.imageUrl] if not yet cached.
     * Network access is blocking — call only from an IO dispatcher.
     */
    fun loadAdvertisement(ad: Advertisement): Bitmap? =
        loadedBitmaps.getOrPut(ad.id) { downloadBitmap(ad.imageUrl) }

    fun getBitmap(ad: Advertisement): Bitmap? = loadedBitmaps[ad.id]

    /** Pre-download all ads so they're ready before the first activation. */
    fun preloadAll(ads: List<Advertisement>) {
        ads.forEach { loadAdvertisement(it) }
    }

    fun release() {
        loadedBitmaps.values.forEach { it?.recycle() }
        loadedBitmaps.clear()
    }

    // ── Private ───────────────────────────────────────────────────────────

    private fun downloadBitmap(imageUrl: String): Bitmap? {
        if (imageUrl.isBlank()) return null
        return try {
            val connection = URL(imageUrl).openConnection() as HttpURLConnection
            connection.connectTimeout = 8_000
            connection.readTimeout    = 15_000
            connection.doInput        = true
            connection.connect()
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                Log.w("AdRenderer", "HTTP ${connection.responseCode} loading ad: $imageUrl")
                return null
            }
            BitmapFactory.decodeStream(connection.inputStream).also {
                connection.inputStream.close()
            }
        } catch (e: Exception) {
            Log.e("AdRenderer", "Failed to download ad bitmap from $imageUrl", e)
            null
        }
    }
}
