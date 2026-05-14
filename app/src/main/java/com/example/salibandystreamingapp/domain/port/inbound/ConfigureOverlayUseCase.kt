package com.example.salibandystreamingapp.domain.port.inbound

import com.example.salibandystreamingapp.domain.model.OverlayConfig

interface ConfigureOverlayUseCase {
    suspend fun execute(sessionId: String, config: OverlayConfig): Result<Unit>
}
