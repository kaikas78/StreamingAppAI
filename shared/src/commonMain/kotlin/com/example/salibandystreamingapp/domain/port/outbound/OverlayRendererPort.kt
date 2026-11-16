package com.example.salibandystreamingapp.domain.port.outbound

import com.example.salibandystreamingapp.domain.platform.PlatformSurface
import com.example.salibandystreamingapp.domain.model.Advertisement
import com.example.salibandystreamingapp.domain.model.GoalEvent
import com.example.salibandystreamingapp.domain.model.PenaltyEvent
import com.example.salibandystreamingapp.domain.model.ScoreboardState

interface OverlayRendererPort {
    /**
     * Set up the EGL context and GL programs. Must be called once before any
     * other method. [outputSurface] is the encoder's input PlatformSurface.
     *
     * [videoRotationDegrees] is the CW rotation (0 / 90 / 180 / 270) needed to
     * make the encoded frame appear upright — obtain it from
     * [VideoCapturePort.getVideoRotationDegrees] at stream-start time.
     * Defaults to 0 (no rotation) so existing callers still compile without
     * changes.
     */
    fun initialize(outputSurface: PlatformSurface, width: Int, height: Int, videoRotationDegrees: Int = 0)

    /**
     * Returns the PlatformSurface that Camera2 must target. The GL compositor owns a
     * SurfaceTexture backed by an OES texture; every camera frame delivered to
     * this PlatformSurface triggers a full render pass (camera + overlays) that is then
     * pushed to the encoder via [outputSurface].
     *
     * Call only after [initialize].
     */
    fun getCameraInputSurface(): PlatformSurface

    /**
     * Changes the camera-image rotation set by [initialize] on an
     * already-running compositor. Must be called whenever the camera feeding
     * [getCameraInputSurface] changes while streaming (e.g. USB camera →
     * built-in rear camera): each camera has its own sensor orientation
     * (USB = 0, a typical rear lens = 90), and keeping the old value streams
     * the new camera's image sideways and stretched even though the phone's
     * own preview looks correct. Same value semantics as [initialize]'s
     * videoRotationDegrees.
     */
    fun updateVideoRotation(videoRotationDegrees: Int)

    fun updateScoreboard(state: ScoreboardState)
    fun updateAdvertisement(ad: Advertisement?)
    /**
     * Show or hide the goal banner at the bottom of the stream.
     * Pass [event] to display scorer/assist; pass null to hide the banner.
     * [scoringTeamShortName] is the scoring side's short team name (e.g.
     * "O2JKL"), resolved by the caller from [event]'s
     * [com.example.salibandystreamingapp.domain.model.GoalEvent.scoringTeam]
     * against the current game's actual team names — shown next to the
     * "MAALI!" header when present.
     */
    fun updateGoalBanner(event: GoalEvent?, scoringTeamShortName: String? = null)

    /**
     * Show or hide the penalty ("jäähy") banner at the bottom of the stream,
     * stacked above the goal banner. Pass [event] to display the penalized
     * player and reason; pass null to hide the banner.
     * [penalizedTeamShortName] is the penalized side's short team name (e.g.
     * "O2JKL"), resolved by the caller from [event]'s
     * [com.example.salibandystreamingapp.domain.model.PenaltyEvent.penalizedTeam]
     * against the current game's actual team names — shown next to the
     * "Jäähy" header when present.
     */
    fun updatePenaltyBanner(event: PenaltyEvent?, penalizedTeamShortName: String? = null)

    /**
     * Show or hide the "REPLAY" badge in the upper-left corner of the stream.
     * Call with [visible] = true when a replay starts and false when it ends.
     */
    fun updateReplayIndicator(visible: Boolean)

    /**
     * Move the scoreboard overlay to a new position in the encoded stream.
     *
     * [normX] and [normY] are the top-left corner of the scoreboard expressed as
     * fractions of the phone screen container (0.0 = left/top edge, 1.0 = right/bottom
     * edge). The adapter maps these to stream pixel coordinates so the scoreboard
     * appears at the same relative position in the YouTube stream.
     *
     * This is a no-op until [initialize] has been called (i.e. the stream is live).
     */
    fun updateScoreboardPosition(normX: Float, normY: Float)

    /** No-op — rendering is driven internally by the SurfaceTexture callback. */
    fun renderFrame(inputTexture: Int)

    fun release()
}
