package com.example.salibandystreamingapp.domain.port.inbound

import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.OverlayConfig
import com.example.salibandystreamingapp.domain.model.RtmpTarget
import com.example.salibandystreamingapp.domain.model.StreamSession

interface StartStreamUseCase {
    suspend fun execute(game: Game, target: RtmpTarget, config: OverlayConfig): Result<StreamSession>
}
