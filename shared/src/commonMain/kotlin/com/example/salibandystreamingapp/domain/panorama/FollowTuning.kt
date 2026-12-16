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
        // Calibrated so the default (0.7) behaves like the O2U18 operator measured in
        // training/camerawork_report.json, a bit snappier; 1.0 = fast breaks.
        return base.copy(
            smoothTimeSec = lerp(1.2f, 0.25f, s),
            maxPanSpeed = lerp(0.3f, 1.2f, s),
            deadZoneFraction = lerp(0.18f, 0.06f, s),
            maxZoomSpeed = lerp(0.06f, 0.2f, s),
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
