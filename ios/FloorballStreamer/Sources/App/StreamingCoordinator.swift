import Foundation
import Combine
import CoreMedia
import HaishinKit

/// Wires the (now HaishinKit-owned) capture+encode+publish pipeline for
/// this Track A spike, and — as of Phase 2 — the overlay compositor on top
/// of it. Stands in for the domain use cases (`StartStreamUseCase`/
/// `StopStreamUseCase`) until Track B connects this to the real `:shared`
/// KMP module — see specs/features/ios-support.md.
///
/// Extended in Phase 4 (specs/features/ios-phase4-swiftui-operator-ui.md)
/// with `startPreview`/camera-switch/zoom/mic-mute — `StreamingViewModel`
/// (Phase 4) is this class's actual caller now, matching this file's
/// original "until Phase 4's SwiftUI operator UI exists to call these"
/// comment.
final class StreamingCoordinator: ObservableObject {
    @Published var status: StreamConnectionStatus = .idle
    /// Re-published so `CameraPreviewView` can attach `MTHKView` to
    /// whichever `RTMPStream` is currently active (nil before
    /// `startPreview`/`startStream` is called).
    @Published var previewStream: RTMPStream?
    @Published private(set) var zoomFactor: CGFloat = 1.0
    @Published private(set) var maxZoomFactor: CGFloat = 1.0
    @Published private(set) var micMuted: Bool = false
    @Published private(set) var cameraSource: CameraSource = .auto

    private let publisher: RTMPPublisher

    /// Owns the current overlay compositor. `RTMPPublisher` builds a fresh
    /// `RTMPStream` on every non-reused `startAndConnect` (see its
    /// preview-reuse/generation-counter comments), so this is torn down
    /// and rebuilt alongside `previewStream` rather than created once —
    /// there is no single long-lived stream instance to hold onto across
    /// every reconnect (only across the preview-then-first-connect case).
    private var overlayRenderer: HaishinKitOverlayRenderer?

    /// Matches `EncoderConfig.kt`'s default (`VideoResolution.FHD_1080P` —
    /// shared/.../domain/model/{EncoderConfig,VideoResolution}.kt).
    private static let defaultWidth = 1920
    private static let defaultHeight = 1080

    /// `publisher` is injectable (default: a real `RTMPPublisher()`) so
    /// `StreamingViewModel`'s unit tests (added for Phase 4's TDD pass —
    /// see StreamingViewModelTests.swift's header) can pass an
    /// `RTMPPublisher(makeSession: { FakeHaishinKitSession() })` instead —
    /// `StreamingViewModel.init` unconditionally calls
    /// `coordinator.startPreview()`, which would otherwise reach real
    /// AVFoundation/HaishinKit camera APIs during a test run. Every
    /// existing call site (`StreamingCoordinator()`) is unaffected by the
    /// default value.
    init(publisher: RTMPPublisher = RTMPPublisher()) {
        self.publisher = publisher
        publisher.connectionStatus = { [weak self] status in
            DispatchQueue.main.async {
                self?.status = status
                self?.handleStreamChange()
            }
        }
        // Instant Replay (Track B) — forwarded straight through rather than
        // hopped onto the main queue like connectionStatus above: this
        // fires once per captured video frame (~30/s), and `ReplayBuffer`'s
        // `add(_:)` is itself thread-safe (see its own `DispatchQueue`),
        // so there's no need to pay a main-queue hop on every frame just
        // to feed the buffer. `onVideoFrameCaptured` (below) is `nil` until
        // `StreamingViewModel` sets it, so frames are silently dropped
        // before that, same as before this feature existed.
        publisher.onVideoFrameCaptured = { [weak self] sampleBuffer in
            self?.onVideoFrameCaptured?(sampleBuffer)
        }
    }

    /// Set by `StreamingViewModel` to `replayBuffer.add`. `Optional` (rather
    /// than owning a `ReplayBuffer` here) keeps this class a thin pass-
    /// through, matching its own header comment — buffering policy belongs
    /// in the view model alongside `replayDurationSeconds`/the rest of the
    /// replay state machine, not in this coordinator.
    var onVideoFrameCaptured: ((CMSampleBuffer) -> Void)?

    /// Attaches camera/mic and starts local preview without connecting —
    /// call when the Streaming screen appears, before the operator taps
    /// Start Stream. Safe to call once; a second call while already
    /// previewing/live is a no-op (see `RTMPPublisher.startPreview`).
    func startPreview() {
        publisher.startPreview(cameraSource: cameraSource)
    }

    func startStream(url: String, streamKey: String) {
        // Defaults match EncoderConfig.kt (shared/.../domain/model/EncoderConfig.kt):
        // 4 Mbps, 2s keyframe interval.
        publisher.startAndConnect(url: url, streamKey: streamKey, bitrate: 4_000_000, keyFrameIntervalSeconds: 2, cameraSource: cameraSource)
    }

    func stopStream() {
        publisher.disconnect()
    }

    // MARK: - Camera / zoom / mic (Phase 4)

    func setCameraSource(_ source: CameraSource) {
        cameraSource = source
        publisher.switchCamera(to: source)
        maxZoomFactor = publisher.maxZoomFactor
        // Zoom is meaningless carried over to a different lens — reset,
        // matching the Phase 4 research's note on Android's own behavior.
        setZoomFactor(1.0)
    }

    func setZoomFactor(_ factor: CGFloat) {
        publisher.setZoomFactor(factor)
        zoomFactor = publisher.currentZoomFactor
    }

    func setMicMuted(_ muted: Bool) {
        micMuted = muted
        publisher.setMuted(muted)
    }

    // MARK: - Instant Replay (Track B)

    func pauseCameraForReplay() {
        publisher.pauseCameraForReplay()
    }

    func resumeCameraAfterReplay() {
        publisher.resumeCameraAfterReplay()
    }

    func publishReplayFrame(_ sampleBuffer: CMSampleBuffer) {
        publisher.publishReplayFrame(sampleBuffer)
    }

    // MARK: - Overlay forwarding (Phase 2)
    //
    // Thin pass-through to `overlayRenderer`, mirroring how
    // `StreamingViewModel`/`OverlaySettingsViewModel` call
    // `OverlayRendererPort` on Android.

    func updateScoreboard(_ state: ScoreboardState) {
        overlayRenderer?.updateScoreboard(state)
    }

    func updateAdvertisement(_ ad: Advertisement?) {
        overlayRenderer?.updateAdvertisement(ad)
    }

    func updateGoalBanner(_ event: GoalEvent?, scoringTeamShortName: String? = nil) {
        overlayRenderer?.updateGoalBanner(event, scoringTeamShortName: scoringTeamShortName)
    }

    func updatePenaltyBanner(_ event: PenaltyEvent?, penalizedTeamShortName: String? = nil) {
        overlayRenderer?.updatePenaltyBanner(event, penalizedTeamShortName: penalizedTeamShortName)
    }

    func updateReplayIndicator(_ visible: Bool) {
        overlayRenderer?.updateReplayIndicator(visible)
    }

    func updateScoreboardPosition(normX: Float, normY: Float) {
        overlayRenderer?.updateScoreboardPosition(normX: normX, normY: normY)
    }

    // MARK: - Private

    private func handleStreamChange() {
        let newStream = publisher.currentStream
        guard newStream !== previewStream else {
            // Same underlying stream (e.g. the preview-then-connect reuse
            // case) — nothing to rebuild, but the zoom range may have just
            // become known now that a camera is attached for the first time.
            maxZoomFactor = publisher.maxZoomFactor
            zoomFactor = publisher.currentZoomFactor
            return
        }

        overlayRenderer?.release()
        overlayRenderer = nil

        previewStream = newStream
        maxZoomFactor = publisher.maxZoomFactor
        zoomFactor = publisher.currentZoomFactor
        if let newStream {
            let renderer = HaishinKitOverlayRenderer(stream: newStream)
            renderer.initialize(width: Self.defaultWidth, height: Self.defaultHeight)
            overlayRenderer = renderer
        }
    }
}
