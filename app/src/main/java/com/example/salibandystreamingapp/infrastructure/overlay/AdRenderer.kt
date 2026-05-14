package com.example.salibandystreamingapp.infrastructure.overlay

import android.graphics.Bitmap
import com.example.salibandystreamingapp.domain.model.Advertisement

/**
 * Legacy ad renderer — kept for reference only. Superseded by [LocalAdRenderer].
 */
@Deprecated("Use LocalAdRenderer instead", replaceWith = ReplaceWith("LocalAdRenderer"))
class AdRenderer {

    private val loadedBitmaps = mutableMapOf<String, Bitmap?>()

    fun loadAdvertisement(ad: Advertisement): Bitmap? = loadedBitmaps[ad.id]

    fun getBitmap(ad: Advertisement): Bitmap? = loadedBitmaps[ad.id]

    fun preloadAll(ads: List<Advertisement>) = Unit

    fun release() {
        loadedBitmaps.values.forEach { it?.recycle() }
        loadedBitmaps.clear()
    }
}
