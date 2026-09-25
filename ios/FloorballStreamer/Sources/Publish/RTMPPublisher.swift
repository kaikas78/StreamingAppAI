import Foundation
import AVFoundation
import CoreMedia
import HaishinKit
import Logboard

/// `StreamPublishing` implementation backed by HaishinKit, per the AC1.1
/// decision in specs/features/ios-phase1-camera-encoder-rtmp.md: HaishinKit
/// owns camera+mic capture and encoding directly, rather than our own
/// AVCaptureAdapter/VideoToolboxEncoder/AVFoundationAudioEncoder (now
/// superseded — see those files' headers) feeding it pre-encoded frames.
///
/// Two layers, deliberately kept separate:
/// - The reconnect/generation-counter lifecycle below is carried over from
///   `RtmpStreamAdapter.kt` and is library-agnostic — high confidence.
/// - `HaishinKitSession` at the bottom calls the real HaishinKit 1.9.9 API
///   (confirmed pinned version — see ios/FloorballStreamer.xcodeproj's
///   Package.resolved). Written from strong, but still NOT
///   compiled-or-run, knowledge of that API generation (RTMPConnection +
///   RTMPStream + NotificationCenter-based `.rtmpStatus` events, the
///   pattern used throughout HaishinKit's 1.x line). Meaningfully more
///   confident than a version-unknown guess, but still unverified — expect
///   to fix property/enum-case names here first if the build fails.
///
/// The Android original's key-frame gate (drop delta frames until the
/// first IDR after reconnect) is DELIBERATELY DROPPED here: that existed
/// because Pedro's raw muxer needed the caller to manage IDR sequencing
/// itself. HaishinKit owns encoding, so it handles this internally as part
/// of its own publish path — if streams look corrupted right after a
/// reconnect, this assumption is the first place to check.
///
/// Corrected 2026-09-24 (see ios-phase2-overlay-compositor.md's research):
/// `attachCamera`/`attachAudio` do NOT take a trailing `onError` closure in
/// the confirmed 1.9.9 API — their real signature is
/// `attachCamera(_:track:configuration:)` / `attachAudio(_:track:configuration:)`,
/// both `Void`, no error callback. Device/format errors instead arrive via
/// `IOStreamDelegate` (`stream(_:videoErrorOccurred:)` /
/// `stream(_:audioErrorOccurred:)`), confirmed from `IOStream`'s real doc
/// page. `HaishinKitTrack.camera`/`.audio` (below) are the track numbers
/// Phase 2's `VideoTrackScreenObject` must reuse so the overlay compositor's
/// base layer reads the same camera this attaches.
///
/// Restructured again 2026-09-24 for Phase 4
/// (specs/features/ios-phase4-swiftui-operator-ui.md): `start(...)` split
/// into `attachCapture(cameraSource:)` (camera/mic attach + local preview,
/// no network) and `connect(...)` (RTMP connect only), so the operator
/// console can show a live camera preview — with working camera-switch/
/// zoom/mic controls — before "Start Stream" is tapped, matching Android's
/// always-on preview. `switchCamera`/`setZoomFactor` are standard,
/// well-documented `AVCaptureDevice` APIs (high confidence, HaishinKit-
/// independent); `setMuted` uses `IOStream.audioMixerSettings.isMuted`,
/// confirmed real via a version-pinned doc fetch (see `StreamPublishing.swift`).
enum HaishinKitTrack {
    static let camera: UInt8 = 0
    static let audio: UInt8 = 0
}

final class RTMPPublisher: StreamPublishing {
    var connectionStatus: ((StreamConnectionStatus) -> Void)?
    /// Forwarded from whichever session is currently active — see
    /// `wireCallbacks` below. Instant Replay (Track B) is the only
    /// consumer today (`StreamingCoordinator` sets this once).
    var onVideoFrameCaptured: ((CMSampleBuffer) -> Void)?

    private let makeSession: () -> HaishinKitSessionProtocol
    private var activeSession: HaishinKitSessionProtocol?
    private var activeGeneration = 0

    /// True once `activeSession` has had `connect(...)` called on it at
    /// least once. Distinguishes "still just previewing" (camera/zoom/mic
    /// controls act on this same session, and the first `startAndConnect`
    /// call reuses it without a reattach) from "already connected once"
    /// (a further `startAndConnect` call — a genuine reconnect after
    /// Live/Error/Stopped — always gets a brand-new session, preserving
    /// this file's original reconnect-safety invariant unchanged).
    private var hasConnectedActiveSession = false

    /// Exposed so `CameraPreviewView` can attach an `MTHKView` to whichever
    /// session is currently active.
    var currentStream: RTMPStream? { activeSession?.stream }
    var maxZoomFactor: CGFloat { activeSession?.maxZoomFactor ?? 1.0 }
    var currentZoomFactor: CGFloat { activeSession?.currentZoomFactor ?? 1.0 }

    init(makeSession: @escaping () -> HaishinKitSessionProtocol = { HaishinKitSession() }) {
        self.makeSession = makeSession
    }

    func startPreview(cameraSource: CameraSource) {
        guard activeSession == nil else { return }
        activeGeneration += 1
        let generation = activeGeneration
        let session = makeSession()
        wireCallbacks(session, generation: generation)
        session.attachCapture(cameraSource: cameraSource)
        activeSession = session
        hasConnectedActiveSession = false
        connectionStatus?(.idle)
    }

    func startAndConnect(url: String, streamKey: String, bitrate: Int, keyFrameIntervalSeconds: Int, cameraSource: CameraSource) {
        activeGeneration += 1
        let generation = activeGeneration
        let previous = activeSession

        let session: HaishinKitSessionProtocol
        if let previous, !hasConnectedActiveSession {
            // Reuse the still-just-previewing session — avoids a camera
            // reattach/flicker for the common "preview, then tap Start"
            // path.
            session = previous
            wireCallbacks(session, generation: generation)
        } else {
            // A genuine reconnect (or no preview was ever started): fresh
            // instance, matching the original invariant — see
            // RtmpStreamAdapter.kt's comment on why each attempt gets a
            // fresh instance: an abandoned attempt's late callbacks must
            // never touch the state of the attempt that replaced it.
            session = makeSession()
            wireCallbacks(session, generation: generation)
            session.attachCapture(cameraSource: cameraSource)
            previous?.stop()
        }
        activeSession = session
        hasConnectedActiveSession = true

        connectionStatus?(.connecting)
        session.connect(url: url, streamKey: streamKey, bitrate: bitrate, keyFrameIntervalSeconds: keyFrameIntervalSeconds)
    }

    func disconnect() {
        activeGeneration += 1 // invalidate first — see startAndConnect()'s comment
        let session = activeSession
        activeSession = nil
        hasConnectedActiveSession = false
        session?.stop()
        connectionStatus?(.stopped)
    }

    func switchCamera(to source: CameraSource) {
        activeSession?.switchCamera(to: source)
    }

    func setZoomFactor(_ factor: CGFloat) {
        activeSession?.setZoomFactor(factor)
    }

    func setMuted(_ muted: Bool) {
        activeSession?.setMuted(muted)
    }

    private func wireCallbacks(_ session: HaishinKitSessionProtocol, generation: Int) {
        session.onConnectionSuccess = { [weak self] in
            guard let self = self, generation == self.activeGeneration else { return }
            self.connectionStatus?(.live)
        }
        session.onConnectionFailed = { [weak self] reason in
            guard let self = self, generation == self.activeGeneration else { return }
            self.connectionStatus?(.error(reason))
        }
        session.onDisconnect = { [weak self] in
            guard let self = self, generation == self.activeGeneration else { return }
            self.connectionStatus?(.stopped)
        }
        session.onVideoFrameCaptured = { [weak self] sampleBuffer in
            guard let self = self, generation == self.activeGeneration else { return }
            self.onVideoFrameCaptured?(sampleBuffer)
        }
    }

    // MARK: - Instant Replay (Track B)

    /// Detaches the live camera on whichever session is currently active —
    /// no-op if nothing is attached (e.g. replay somehow triggered before
    /// `startPreview`/`startAndConnect`).
    func pauseCameraForReplay() {
        activeSession?.pauseCameraForReplay()
    }

    /// Re-attaches the camera that was active before `pauseCameraForReplay()`.
    func resumeCameraAfterReplay() {
        activeSession?.resumeCameraAfterReplay()
    }

    /// Re-publishes a buffered/saved frame through the active session's
    /// stream. No-op (silently drops the frame) if no session is active —
    /// mirrors this file's existing pattern of no-op-ing rather than
    /// crashing when called before a session exists.
    func publishReplayFrame(_ sampleBuffer: CMSampleBuffer) {
        activeSession?.publishReplayFrame(sampleBuffer)
    }
}

/// Isolates the real HaishinKit calls from `RTMPPublisher`'s reconnect
/// state machine, so the state machine can be unit tested with a fake.
protocol HaishinKitSessionProtocol: AnyObject {
    var onConnectionSuccess: (() -> Void)? { get set }
    var onConnectionFailed: ((String) -> Void)? { get set }
    var onDisconnect: (() -> Void)? { get set }
    /// See `StreamPublishing.onVideoFrameCaptured`'s doc comment — this is
    /// the per-session source `RTMPPublisher.wireCallbacks` forwards from.
    var onVideoFrameCaptured: ((CMSampleBuffer) -> Void)? { get set }
    /// `nil` for a fake used in tests; the real `RTMPStream` for
    /// `CameraPreviewView` to attach to otherwise.
    var stream: RTMPStream? { get }
    var maxZoomFactor: CGFloat { get }
    var currentZoomFactor: CGFloat { get }

    func attachCapture(cameraSource: CameraSource)
    func connect(url: String, streamKey: String, bitrate: Int, keyFrameIntervalSeconds: Int)
    func stop()
    func switchCamera(to source: CameraSource)
    func setZoomFactor(_ factor: CGFloat)
    func setMuted(_ muted: Bool)
    func pauseCameraForReplay()
    func resumeCameraAfterReplay()
    func publishReplayFrame(_ sampleBuffer: CMSampleBuffer)
}

/// Real HaishinKit 1.9.9 integration. See this file's header for the
/// confidence caveat — written from strong knowledge of this API
/// generation, not compiled.
final class HaishinKitSession: NSObject, HaishinKitSessionProtocol {
    var onConnectionSuccess: (() -> Void)?
    var onConnectionFailed: ((String) -> Void)?
    var onDisconnect: (() -> Void)?
    var onVideoFrameCaptured: ((CMSampleBuffer) -> Void)?

    private let connection = RTMPConnection()
    private(set) lazy var rtmpStream = RTMPStream(connection: connection)
    var stream: RTMPStream? { rtmpStream }

    private var streamKey: String = ""
    private var currentCameraDevice: AVCaptureDevice?

    /// Capped at 8x even when the device reports a higher
    /// `activeFormat.videoMaxZoomFactor` — a conservative spike default,
    /// not a confirmed Android-parity value (Android's own max zoom comes
    /// from `CameraCharacteristics`, not read for this spec).
    var maxZoomFactor: CGFloat {
        min(currentCameraDevice?.activeFormat.videoMaxZoomFactor ?? 1.0, 8.0)
    }
    var currentZoomFactor: CGFloat {
        currentCameraDevice?.videoZoomFactor ?? 1.0
    }

    func attachCapture(cameraSource: CameraSource) {
        rtmpStream.delegate = self
        let device = Self.resolveCameraDevice(cameraSource)
        currentCameraDevice = device
        // Confirmed 1.9.9 signature — see this file's header note. No
        // onError closure; attach failures surface via IOStreamDelegate
        // below instead.
        rtmpStream.attachCamera(device, track: HaishinKitTrack.camera)
        rtmpStream.attachAudio(AVCaptureDevice.default(for: .audio), track: HaishinKitTrack.audio)
    }

    func connect(url: String, streamKey: String, bitrate: Int, keyFrameIntervalSeconds: Int) {
        self.streamKey = streamKey

        rtmpStream.videoSettings.bitRate = bitrate
        rtmpStream.videoSettings.maxKeyFrameIntervalDuration = Float(keyFrameIntervalSeconds)
        rtmpStream.audioSettings.bitRate = 128_000

        connection.addEventListener(.rtmpStatus, selector: #selector(handleRTMPStatus), observer: self)
        connection.addEventListener(.ioError, selector: #selector(handleRTMPIOError), observer: self)
        connection.connect(url)
    }

    func stop() {
        connection.removeEventListener(.rtmpStatus, selector: #selector(handleRTMPStatus), observer: self)
        connection.removeEventListener(.ioError, selector: #selector(handleRTMPIOError), observer: self)
        rtmpStream.close()
        connection.close()
    }

    func switchCamera(to source: CameraSource) {
        let device = Self.resolveCameraDevice(source)
        currentCameraDevice = device
        rtmpStream.attachCamera(device, track: HaishinKitTrack.camera)
    }

    func setZoomFactor(_ factor: CGFloat) {
        guard let device = currentCameraDevice else { return }
        let clamped = max(1.0, min(factor, maxZoomFactor))
        do {
            try device.lockForConfiguration()
            device.videoZoomFactor = clamped
            device.unlockForConfiguration()
        } catch {
            // Best-effort — no device available to verify this against.
        }
    }

    func setMuted(_ muted: Bool) {
        // CONFIRMED real, documented property — see StreamPublishing.swift's
        // doc comment for the fetched source.
        rtmpStream.audioMixerSettings.isMuted = muted
    }

    /// `device: nil` is a CONFIRMED valid call — `attachCamera`'s `device`
    /// parameter is `Optional<AVCaptureDevice>` in the real 1.9.9 signature
    /// (same signature already used by `attachCapture`/`switchCamera`
    /// above), and detaching the camera this way is how `IOStreamDelegate`'s
    /// `stream(_:track:didInput:)` callback (this file's bottom extension)
    /// stops firing for new live frames — the actual "gate" that keeps a
    /// live frame from racing a replay frame through the encoder.
    /// `currentCameraDevice` itself is left untouched so
    /// `resumeCameraAfterReplay()` knows what to reattach.
    func pauseCameraForReplay() {
        rtmpStream.attachCamera(nil, track: HaishinKitTrack.camera)
    }

    /// Reattaches `currentCameraDevice` — the exact call `switchCamera(to:)`
    /// already makes, so this resumes live capture/encode/publish exactly
    /// as an ordinary camera switch would (including whatever GOP/keyframe
    /// behavior HaishinKit's encoder applies on a fresh `attachCamera` —
    /// no separate manual keyframe request is needed here, unlike
    /// Android's `videoEncoderPort.requestKeyFrame()` +
    /// `streamPublisherPort.armKeyFrameGate()` pair).
    func resumeCameraAfterReplay() {
        rtmpStream.attachCamera(currentCameraDevice, track: HaishinKitTrack.camera)
    }

    /// CONFIRMED real API — `IOStream.append(_:track:)` (`RTMPStream`
    /// inherits it from `IOStream`) — see this file's header note on the
    /// ReplayKit broadcast-extension example that confirms `append` re-
    /// encodes and publishes a manually-supplied sample exactly as it
    /// would a live one.
    func publishReplayFrame(_ sampleBuffer: CMSampleBuffer) {
        rtmpStream.append(sampleBuffer, track: HaishinKitTrack.camera)
    }

    /// `.external` (USB/UVC) is explicitly out of scope for iOS v1 per
    /// ios-support.md's Phase 1 notes — falls back to the back camera
    /// rather than silently doing nothing. Phase 4's Settings UI only ever
    /// offers Automatic/Back/Front, so this branch is unreachable from the
    /// UI today; kept for completeness against the shared `CameraSource`
    /// enum (mirrored from Android, which does support USB/OTG cameras).
    private static func resolveCameraDevice(_ source: CameraSource) -> AVCaptureDevice? {
        switch source {
        case .auto, .external:
            return AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back)
        case .builtInBack:
            return AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back)
        case .builtInFront:
            return AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .front)
        }
    }

    @objc
    private func handleRTMPStatus(_ notification: Notification) {
        let event = Event.from(notification)
        guard let data = event.data as? ASObject, let code = data["code"] as? String else { return }

        switch code {
        case RTMPConnection.Code.connectSuccess.rawValue:
            rtmpStream.publish(streamKey)
            onConnectionSuccess?()
        case RTMPConnection.Code.connectFailed.rawValue,
             RTMPConnection.Code.connectClosed.rawValue:
            onConnectionFailed?(code)
        default:
            break // other codes (e.g. NetStream.Publish.*) not surfaced yet
        }
    }

    @objc
    private func handleRTMPIOError(_ notification: Notification) {
        onDisconnect?()
    }
}

// MARK: - IOStreamDelegate

/// Wired via `rtmpStream.delegate = self` in `attachCapture()`. This
/// reports capture-device/format errors that `attachCamera`/`attachAudio`
/// no longer surface via a completion closure (see this file's header
/// note).
///
/// CONFIDENCE CAVEAT: the exact method signatures below (parameter types
/// for the buffer/track/state arguments) are reconstructed from a fetched
/// documentation summary of `IOStreamDelegate`'s six methods, not the
/// literal protocol declaration — if Xcode reports a conformance error
/// here, this is the first place to check and correct against the real
/// declaration (Xcode's autocomplete/fix-it for "does not conform to
/// protocol" will show the exact expected signatures).
extension HaishinKitSession: IOStreamDelegate {
    func stream(_ stream: some IOStream, track: UInt8, didInput audio: AVAudioBuffer, when: AVAudioTime) {}
    func stream(_ stream: some IOStream, track: UInt8, didInput video: CMSampleBuffer) {
        onVideoFrameCaptured?(video)
    }

    func stream(_ stream: some IOStream, videoErrorOccurred error: IOVideoUnitError) {
        onConnectionFailed?("Camera error: \(error)")
    }

    func stream(_ stream: some IOStream, audioErrorOccurred error: IOAudioUnitError) {
        onConnectionFailed?("Microphone error: \(error)")
    }

    func stream(_ stream: some IOStream, willChangeReadyState state: IOStream.ReadyState) {}
    func stream(_ stream: some IOStream, didChangeReadyState state: IOStream.ReadyState) {}

    // Confirmed real via the 2026-09-25 CI compile error itself (the first
    // two methods above weren't flagged, but the protocol also requires
    // these two -- Xcode's error gave their exact signatures). Not wired to
    // a callback: a capture-session interruption (e.g. a phone call) isn't
    // handled specially by this app yet, same no-op treatment as
    // willChangeReadyState/didChangeReadyState above.
    func stream(_ stream: some IOStream, sessionWasInterrupted session: AVCaptureSession, reason: AVCaptureSession.InterruptionReason?) {}
    func stream(_ stream: some IOStream, sessionInterruptionEnded session: AVCaptureSession) {}
}
