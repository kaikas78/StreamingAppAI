package com.example.salibandystreamingapp.domain.port.inbound

interface UpdateScoreManuallyUseCase {
    suspend fun execute(sessionId: String, homeGoals: Int, awayGoals: Int): Result<Unit>
}
