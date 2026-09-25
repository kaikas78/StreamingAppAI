import Foundation
import CoreMedia
import HaishinKit
@testable import FloorballStreamer

/// Fake `HaishinKitSessionProtocol` — this protocol's own doc comment in
/// Publish/RTMPPublisher.swift says exactly why it exists ("so the state
/// machine can be unit tested with a fake"); this is that fake, written
/// for Phase 4's TDD pass. Records call counts/arguments rather than doing
/// anything real, so `RTMPPublisherTests` can assert on
/// `RTMPPublisher`'s session-reuse-vs-fresh-session decisions without
/// touching AVFoundation/HaishinKit at all — and so `StreamingViewModel`
/// tests can construct a real `StreamingCoordinator`/`RTMPPublisher` pair
/// (needed because `StreamingViewModel.init` unconditionally calls
/// `coordinator.startPreview()`) without triggering real camera capture
/// during a test run, which would be both slow and of unknown behavior on
/// a Simulator with no camera hardware (see `StreamingCoordinator`'s
/// injectable-`publisher` init comment).
final class FakeHaishinKitSession: HaishinKitSessionProtocol {
    var onConnectionSuccess: (() -> Void)?
    var onConnectionFailed: ((String) -> Void)?
    var onDisconnect: (() -> Void)?
    var onVideoFrameCaptured: ((CMSampleBuffer) -> Void)?

    /// Always nil — matches this protocol's own doc comment ("`nil` for a
    /// fake used in tests").
    var stream: RTMPStream? { nil }
    var maxZoomFactor: CGFloat = 4.0
    var currentZoomFactor: CGFloat = 1.0

    private(set) var attachCaptureCallCount = 0
    private(set) var connectCallCount = 0
    private(set) var stopCallCount = 0
    private(set) var lastConnectURL: String?
    private(set) var lastStreamKey: String?
    private(set) var lastCameraSource: CameraSource?

    func attachCapture(cameraSource: CameraSource) {
        attachCaptureCallCount += 1
        lastCameraSource = cameraSource
    }

    func connect(url: String, streamKey: String, bitrate: Int, keyFrameIntervalSeconds: Int) {
        connectCallCount += 1
        lastConnectURL = url
        lastStreamKey = streamKey
    }

    func stop() {
        stopCallCount += 1
    }

    func switchCamera(to source: CameraSource) {
        lastCameraSource = source
    }

    func setZoomFactor(_ factor: CGFloat) {
        currentZoomFactor = max(1.0, min(factor, maxZoomFactor))
    }

    func setMuted(_ muted: Bool) {}

    private(set) var pauseCameraForReplayCallCount = 0
    private(set) var resumeCameraAfterReplayCallCount = 0
    private(set) var publishedReplayFrames: [CMSampleBuffer] = []

    func pauseCameraForReplay() {
        pauseCameraForReplayCallCount += 1
    }

    func resumeCameraAfterReplay() {
        resumeCameraAfterReplayCallCount += 1
    }

    func publishReplayFrame(_ sampleBuffer: CMSampleBuffer) {
        publishedReplayFrames.append(sampleBuffer)
    }
}
