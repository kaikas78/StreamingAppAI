package com.example.salibandystreamingapp.domain.port.inbound

interface StopStreamUseCase {
    suspend fun execute(sessionId: String): Result<Unit>
}
