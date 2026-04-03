package com.example.trainingapplication.domain.port.inbound

import com.example.trainingapplication.domain.model.Game
import com.example.trainingapplication.domain.model.OverlayConfig
import com.example.trainingapplication.domain.model.RtmpTarget
import com.example.trainingapplication.domain.model.StreamSession

interface StartStreamUseCase {
    suspend fun execute(game: Game, target: RtmpTarget, config: OverlayConfig): Result<StreamSession>
}
