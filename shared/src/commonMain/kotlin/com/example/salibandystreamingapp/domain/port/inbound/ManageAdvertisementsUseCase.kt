package com.example.salibandystreamingapp.domain.port.inbound

import com.example.salibandystreamingapp.domain.model.Advertisement

interface ManageAdvertisementsUseCase {
    suspend fun getAll(): Result<List<Advertisement>>
    suspend fun add(ad: Advertisement): Result<Unit>
    suspend fun remove(adId: String): Result<Unit>
    suspend fun reorder(adIds: List<String>): Result<Unit>
}
