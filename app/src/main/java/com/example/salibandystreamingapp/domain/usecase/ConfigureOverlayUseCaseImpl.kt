package com.example.salibandystreamingapp.domain.usecase

import com.example.salibandystreamingapp.domain.model.OverlayConfig
import com.example.salibandystreamingapp.domain.port.inbound.ConfigureOverlayUseCase
import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import javax.inject.Inject

class ConfigureOverlayUseCaseImpl @Inject constructor(
    private val configurationPort: ConfigurationPort
) : ConfigureOverlayUseCase {

    override suspend fun execute(sessionId: String, config: OverlayConfig): Result<Unit> =
        runCatching { configurationPort.saveDefaultOverlayConfig(config) }
}
