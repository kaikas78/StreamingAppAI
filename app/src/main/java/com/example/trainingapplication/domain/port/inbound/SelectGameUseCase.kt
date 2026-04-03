package com.example.trainingapplication.domain.port.inbound

import com.example.trainingapplication.domain.model.Game

interface SelectGameUseCase {
    suspend fun execute(): Result<List<Game>>
}
