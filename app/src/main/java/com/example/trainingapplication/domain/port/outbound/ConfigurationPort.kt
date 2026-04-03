package com.example.trainingapplication.domain.port.outbound

import com.example.trainingapplication.domain.model.OverlayConfig

interface ConfigurationPort {
    suspend fun getDefaultOverlayConfig(): OverlayConfig
    suspend fun saveDefaultOverlayConfig(config: OverlayConfig)
    suspend fun getYouTubeStreamKey(): String?
    suspend fun saveYouTubeStreamKey(key: String)
    suspend fun getTorneopalApiKey(): String?
    suspend fun saveTorneopalApiKey(key: String)
}
