package com.example.salibandystreamingapp.domain.port.inbound

import com.example.salibandystreamingapp.domain.model.Game

interface SelectGameUseCase {
    suspend fun execute(): Result<List<Game>>
}
