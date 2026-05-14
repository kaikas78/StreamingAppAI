package com.example.salibandystreamingapp.domain.usecase

import com.example.salibandystreamingapp.domain.model.Advertisement
import com.example.salibandystreamingapp.domain.port.inbound.ManageAdvertisementsUseCase
import com.example.salibandystreamingapp.domain.port.outbound.AssetStoragePort
import javax.inject.Inject

class ManageAdvertisementsUseCaseImpl @Inject constructor(
    private val assetStoragePort: AssetStoragePort
) : ManageAdvertisementsUseCase {

    override suspend fun getAll(): Result<List<Advertisement>> =
        assetStoragePort.getAdvertisements()

    override suspend fun add(ad: Advertisement): Result<Unit> =
        assetStoragePort.saveAdvertisement(ad)

    override suspend fun remove(adId: String): Result<Unit> =
        assetStoragePort.deleteAdvertisement(adId)

    override suspend fun reorder(adIds: List<String>): Result<Unit> = runCatching {
        val ads = assetStoragePort.getAdvertisements().getOrThrow()
        val adMap = ads.associateBy { it.id }
        adIds.mapIndexedNotNull { index, id -> adMap[id]?.copy(order = index) }
            .forEach { assetStoragePort.saveAdvertisement(it) }
    }
}
