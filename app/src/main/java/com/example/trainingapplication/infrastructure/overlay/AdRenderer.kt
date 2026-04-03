package com.example.trainingapplication.infrastructure.overlay

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.trainingapplication.domain.model.Advertisement

class AdRenderer {

    private val loadedBitmaps = mutableMapOf<String, Bitmap?>()

    fun loadAdvertisement(ad: Advertisement): Bitmap? {
        return loadedBitmaps.getOrPut(ad.id) {
            BitmapFactory.decodeFile(ad.localImagePath)
        }
    }

    fun getBitmap(ad: Advertisement): Bitmap? = loadedBitmaps[ad.id]

    fun preloadAll(ads: List<Advertisement>) {
        ads.forEach { loadAdvertisement(it) }
    }

    fun release() {
        loadedBitmaps.values.forEach { it?.recycle() }
        loadedBitmaps.clear()
    }
}
