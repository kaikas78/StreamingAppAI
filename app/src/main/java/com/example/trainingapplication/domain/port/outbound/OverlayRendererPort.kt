package com.example.trainingapplication.domain.port.outbound

import android.view.Surface
import com.example.trainingapplication.domain.model.Advertisement
import com.example.trainingapplication.domain.model.ScoreboardState

interface OverlayRendererPort {
    /**
     * Set up the EGL context and GL programs. Must be called once before any
     * other method. [outputSurface] is the encoder's input Surface.
     *
     * [videoRotationDegrees] is the CW rotation (0 / 90 / 180 / 270) needed to
     * make the encoded frame appear upright — obtain it from
     * [VideoCapturePort.getVideoRotationDegrees] at stream-start time.
     * Defaults to 0 (no rotation) so existing callers still compile without
     * changes.
     */
    fun initialize(outputSurface: Surface, width: Int, height: Int, videoRotationDegrees: Int = 0)

    /**
     * Returns the Surface that Camera2 must target. The GL compositor owns a
     * SurfaceTexture backed by an OES texture; every camera frame delivered to
     * this Surface triggers a full render pass (camera + overlays) that is then
     * pushed to the encoder via [outputSurface].
     *
     * Call only after [initialize].
     */
    fun getCameraInputSurface(): Surface

    fun updateScoreboard(state: ScoreboardState)
    fun updateAdvertisement(ad: Advertisement?)

    /** No-op — rendering is driven internally by the SurfaceTexture callback. */
    fun renderFrame(inputTexture: Int)

    fun release()
}
