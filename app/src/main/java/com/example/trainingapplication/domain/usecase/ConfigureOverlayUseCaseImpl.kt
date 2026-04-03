package com.example.trainingapplication.domain.usecase

import com.example.trainingapplication.domain.model.OverlayConfig
import com.example.trainingapplication.domain.port.inbound.ConfigureOverlayUseCase
import com.example.trainingapplication.domain.port.outbound.ConfigurationPort
import javax.inject.Inject

class ConfigureOverlayUseCaseImpl @Inject constructor(
    private val configurationPort: ConfigurationPort
) : ConfigureOverlayUseCase {

    override suspend fun execute(sessionId: String, config: OverlayConfig): Result<Unit> =
        runCatching { configurationPort.saveDefaultOverlayConfig(config) }
}
