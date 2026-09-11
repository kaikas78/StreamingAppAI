package com.example.salibandystreamingapp.infrastructure.storage

import com.example.salibandystreamingapp.domain.model.Advertisement
import com.example.salibandystreamingapp.domain.port.outbound.AssetStoragePort
import com.example.salibandystreamingapp.infrastructure.storage.db.AdvertisementDao
import com.example.salibandystreamingapp.infrastructure.storage.db.AdvertisementEntity
import javax.inject.Inject

class RoomAssetAdapter @Inject constructor(
    private val dao: AdvertisementDao
) : AssetStoragePort {

    override suspend fun saveAdvertisement(ad: Advertisement): Result<Unit> =
        runCatching { dao.insert(ad.toEntity()) }

    override suspend fun getAdvertisements(): Result<List<Advertisement>> =
        runCatching { dao.getAll().map { it.toDomain() } }

    override suspend fun deleteAdvertisement(adId: String): Result<Unit> =
        runCatching { dao.deleteById(adId) }

    private fun Advertisement.toEntity() = AdvertisementEntity(
        id                = id,
        name              = name,
        sourceUri         = sourceUri,
        mediaType         = mediaType,
        pageIndex         = pageIndex,
        durationSeconds   = durationSeconds,
        order             = order,
        includeInRotation = includeInRotation
    )

    private fun AdvertisementEntity.toDomain() = Advertisement(
        id                = id,
        name              = name,
        sourceUri         = sourceUri,
        mediaType         = mediaType,
        pageIndex         = pageIndex,
        durationSeconds   = durationSeconds,
        order             = order,
        includeInRotation = includeInRotation
    )
}
