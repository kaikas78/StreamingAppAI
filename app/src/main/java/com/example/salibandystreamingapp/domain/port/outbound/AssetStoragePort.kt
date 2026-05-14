package com.example.salibandystreamingapp.domain.port.outbound

import com.example.salibandystreamingapp.domain.model.Advertisement

interface AssetStoragePort {
    suspend fun saveAdvertisement(ad: Advertisement): Result<Unit>
    suspend fun getAdvertisements(): Result<List<Advertisement>>
    suspend fun deleteAdvertisement(adId: String): Result<Unit>
}
