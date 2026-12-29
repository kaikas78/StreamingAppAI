package com.example.salibandystreamingapp.domain.panorama

/**
 * The three operator-facing knobs for auto-follow (PANO panel sliders), mapped
 * onto the detailed [VirtualCameraController] and [ActionFocusEstimator] configs.
 */
data class FollowTuning(
    /** 0 = slow and calm, 1 = snappy (follows fast breaks). */
    val speed: Float = 0.7f,
    /** Narrowest frame as a fraction of the panorama width. Bigger = less zoom. */
    val minWidth: Float = 0.5f,
    /** 0 = ball carrier centred, 1 = maximum room ahead of the play. */
    val lead: Float = 0.6f,
) {
    fun controllerConfig(base: VirtualCameraController.Config = VirtualCameraController.Config()): VirtualCameraController.Config {
        val s = speed.coerceIn(0f, 1f)
        // Default (0.7) tuned in a simulated game to change direction about as often as the
        // O2U18 operator (≈ 7.5 times/min, training/camerawork_report.json) instead of the
        // 33/min measured from the 2026-12-19 stream; 1.0 = follows fast breaks closely.
        return base.copy(
            smoothTimeSec = lerp(1.0f, 0.25f, s),
            maxPanSpeed = lerp(0.4f, 1.4f, s),
            deadZoneFraction = lerp(0.20f, 0.07f, s),
            maxZoomSpeed = lerp(0.06f, 0.2f, s),
            retargetDelaySec = lerp(0.5f, 0.1f, s),
            minWidth = minWidth.coerceIn(0.2f, 1f),
        )
    }

    fun estimatorConfig(base: ActionFocusEstimator.Config = ActionFocusEstimator.Config()): ActionFocusEstimator.Config =
        base.copy(
            minWidth = minWidth.coerceIn(0.2f, 1f),
            leadFraction = 0.35f * lead.coerceIn(0f, 1f),
        )

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
}
