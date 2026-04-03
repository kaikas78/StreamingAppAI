package com.example.trainingapplication.domain.port.inbound

import com.example.trainingapplication.domain.model.OverlayConfig

interface ConfigureOverlayUseCase {
    suspend fun execute(sessionId: String, config: OverlayConfig): Result<Unit>
}
