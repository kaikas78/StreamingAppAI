package com.example.salibandystreamingapp.domain.model

data class OverlayConfig(
    val scoreboardEnabled: Boolean = true,
    val scoreboardPosition: OverlayPosition = OverlayPosition.BOTTOM_LEFT,
    val advertisementsEnabled: Boolean = true,
    val adRotationIntervalSeconds: Int = 30
)

enum class OverlayPosition {
    TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, TOP_CENTER, BOTTOM_CENTER
}
