package com.example.trainingapplication.domain.port.outbound

import android.view.Surface
import com.example.trainingapplication.domain.model.Advertisement
import com.example.trainingapplication.domain.model.ScoreboardState

interface OverlayRendererPort {
    fun initialize(outputSurface: Surface, width: Int, height: Int)
    fun updateScoreboard(state: ScoreboardState)
    fun updateAdvertisement(ad: Advertisement?)
    fun renderFrame(inputTexture: Int)
    fun release()
}
