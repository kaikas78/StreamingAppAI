package com.example.trainingapplication.domain.port.inbound

interface StopStreamUseCase {
    suspend fun execute(sessionId: String): Result<Unit>
}
