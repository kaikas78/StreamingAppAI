package com.example.salibandystreamingapp.domain.port.outbound

import com.example.salibandystreamingapp.domain.panorama.AnalysisFrame
import com.example.salibandystreamingapp.domain.panorama.Detection
import com.example.salibandystreamingapp.domain.panorama.PanoramaParams
import com.example.salibandystreamingapp.domain.panorama.RemoteCameraInfo
import com.example.salibandystreamingapp.domain.panorama.RemoteCameraState
import com.example.salibandystreamingapp.domain.panorama.VirtualCameraRect
import com.example.salibandystreamingapp.domain.platform.PlatformSurface
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Panorama extension of the GL compositor (implemented by the same object as
 * [OverlayRendererPort]). All calls are no-ops until [OverlayRendererPort.initialize]
 * has run, and [OverlayRendererPort.release] turns panorama mode off again.
 */
interface PanoramaCompositorPort {
    /**
     * Switch the camera pass from "local camera full-frame" to "stitched panorama
     * cropped by the virtual camera". Returns the surface the remote-camera decoder
     * must render into. Blocks briefly on the GL thread.
     */
    fun enablePanorama(params: PanoramaParams, remoteWidth: Int, remoteHeight: Int): PlatformSurface?

    fun updatePanoramaParams(params: PanoramaParams)

    fun setVirtualCamera(rect: VirtualCameraRect)

    /** Call with false when the remote feed is lost so its stale last frame isn't stitched in. */
    fun setRemoteFeedActive(active: Boolean)

    /** Full-panorama snapshots (~10 fps) for the AI and the operator mini-map. Only while panorama is enabled. */
    val analysisFrames: SharedFlow<AnalysisFrame>

    fun disablePanorama()

    /**
     * One upright snapshot from each camera (main, remote), [width]×[height] RGBA, rows
     * top-down, before stitching — used by seam auto-alignment. Null when panorama
     * isn't running or no remote frame has arrived yet.
     */
    suspend fun captureCameraFrames(width: Int, height: Int): Pair<AnalysisFrame, AnalysisFrame>?

    /**
     * The current virtual-camera view (what the stream shows, without overlays) at
     * [width]×[height], straight from the cameras — sharper than the H.264 stream.
     * Used to collect training images for a ball detector. Null when panorama isn't running.
     */
    suspend fun captureVirtualFrame(width: Int, height: Int): AnalysisFrame?
}

/** Main phone side of the two-phone link: accepts the camera phone and decodes its video into a surface. */
interface RemoteCameraReceiverPort {
    val state: StateFlow<RemoteCameraState>
    val remoteInfo: StateFlow<RemoteCameraInfo?>

    /** Start listening on [port]; decoded frames are rendered into [output]. */
    fun start(port: Int, output: PlatformSurface)

    fun stop()

    /** This phone's IPv4 addresses, for the operator to type into the camera phone. */
    fun localAddresses(): List<String>
}

/**
 * Action camera live view over the camera's own WiFi (RTSP or MJPEG), decoded into the
 * compositor's remote slot. Reconnects until [stop].
 */
interface ActionCameraReceiverPort {
    val state: StateFlow<RemoteCameraState>
    /** Stream URL in use (found automatically when none was given). */
    val activeUrl: StateFlow<String?>
    /** Short status for the operator panel, e.g. "Connect this phone to the camera's WiFi". */
    val status: StateFlow<String?>

    /** Start receiving into [output]; a blank [url] = find the camera's live view automatically. */
    fun start(url: String, output: PlatformSurface)

    fun stop()
}

/** Camera phone side: encodes the camera and pushes it to the main phone, reconnecting automatically. */
interface RemoteCameraSenderPort {
    val state: StateFlow<RemoteCameraState>

    /** Configure the encoder; returns the surface the camera must draw into. */
    fun prepare(width: Int, height: Int, bitrateBps: Int, frameRate: Int): PlatformSurface

    fun connect(host: String, port: Int, info: RemoteCameraInfo)

    fun stop()
}

/** Finds people and the ball in a panorama analysis frame. */
interface ObjectDetectorPort {
    /** False when no model is bundled; callers then fall back to motion-only following. */
    val isAvailable: Boolean

    /** Blocking; run off the main thread. */
    fun detect(frame: AnalysisFrame): List<Detection>
}
