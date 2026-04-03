package com.example.trainingapplication.domain.port.inbound

interface UpdateScoreManuallyUseCase {
    suspend fun execute(sessionId: String, homeGoals: Int, awayGoals: Int): Result<Unit>
}
