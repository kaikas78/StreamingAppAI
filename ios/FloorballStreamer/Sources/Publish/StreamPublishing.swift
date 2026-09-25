import Foundation
import CoreGraphics

/// Mirrors `StreamPublisherPort` (shared/.../domain/port/outbound/StreamPublisherPort.kt)
/// in *intent* — but the shape had to change from Android's after the AC1.1
/// decision (see specs/features/ios-phase1-camera-encoder-rtmp.md): Android's
/// port is muxer-only (fed pre-encoded frames from separate capture/encode
/// ports). HaishinKit owns capture+encode itself, so this protocol takes a
/// camera/mic to attach and stream settings, not encoded packets.
///
/// Extended in Phase 4 (specs/features/ios-phase4-swiftui-operator-ui.md)
/// with `startPreview`/`switchCamera`/`setZoomFactor`/`setMuted`: the
/// operator console needs a live camera preview and camera/zoom/mic
/// controls before and during a stream, which Phase 1's original minimal
/// spike (`ContentView.swift`) never needed.
protocol StreamPublishing: AnyObject {
    var connectionStatus: ((StreamConnectionStatus) -> Void)? { get set }
    var maxZoomFactor: CGFloat { get }
    var currentZoomFactor: CGFloat { get }

    /// Attaches camera + mic and starts local capture/preview WITHOUT
    /// connecting to an RTMP endpoint — lets the operator frame the shot,
    /// switch cameras, and check zoom/mic before "Start Stream" is tapped,
    /// matching Android's always-visible camera preview. No-op if a
    /// session (preview or live) is already active.
    func startPreview(cameraSource: CameraSource)

    /// Connects to the RTMP endpoint. If a not-yet-connected preview
    /// session is active, reuses it (no camera reattach/flicker); if the
    /// active session has already been connected once before (a genuine
    /// reconnect after Live/Error/Stopped), a brand-new session is created
    /// instead, preserving Phase 1's original "fresh instance per
    /// connection attempt" invariant — see `RTMPPublisher`'s header
    /// comment on why that matters. `bitrate`/`keyFrameIntervalSeconds`
    /// mirror `EncoderConfig.kt`'s defaults (4 Mbps / 2s).
    func startAndConnect(url: String, streamKey: String, bitrate: Int, keyFrameIntervalSeconds: Int, cameraSource: CameraSource)
    func disconnect()

    /// Re-attaches a different camera on the CURRENT session without
    /// creating a new RTMPStream/RTMPConnection or touching the RTMP
    /// connection — mirrors Android's camera-switch behavior ("restarting
    /// only the camera capture pipeline ... without touching the RTMP
    /// connection", per the Phase 4 research on `StreamingViewModel.kt`).
    /// No-op if nothing is attached yet.
    func switchCamera(to source: CameraSource)

    /// Standard `AVCaptureDevice.videoZoomFactor`, clamped to
    /// `maxZoomFactor`. No-op if no camera is attached.
    func setZoomFactor(_ factor: CGFloat)

    /// `IOStream.audioMixerSettings.isMuted` — CONFIRMED real, documented
    /// property (fetched from docs.haishinkit.com/swift/1.9.2/Structs/
    /// IOAudioMixerSettings.html for Phase 4: "Specifies the muted that
    /// indicates whether the audio output is muted."). Substitutes
    /// silence rather than stopping the audio track, matching Android's
    /// mic-mute behavior (gating the track outright makes YouTube flag a
    /// dead audio track).
    func setMuted(_ muted: Bool)
}

/// Mirrors `StreamStatus` (shared/.../domain/model/StreamSession.kt).
enum StreamConnectionStatus: Equatable {
    case idle
    case connecting
    case live
    case stopped
    case error(String)
}
