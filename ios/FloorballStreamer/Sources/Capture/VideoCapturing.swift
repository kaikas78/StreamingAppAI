import CoreMedia

/// Mirrors `VideoCapturePort`
/// (shared/src/commonMain/.../domain/port/outbound/VideoCapturePort.kt).
///
/// Track A scope (see specs/features/ios-phase1-camera-encoder-rtmp.md):
/// plain Swift, not yet wired to the actual Kotlin expect/actual port —
/// that's Track B. Deliberately narrower than the Android port for now:
/// no zoom, no external-camera, no multi-surface fan-out (Android needs
/// that to feed both a UI preview surface and the GL overlay compositor
/// simultaneously; Phase 1 has no overlay compositor yet).
protocol VideoCapturing: AnyObject {
    /// Starts the camera and begins delivering frames to `onFrame`.
    /// Throws if the camera/microphone can't be configured — does NOT
    /// handle permission prompting; call `CapturePermissions.request()`
    /// first.
    func startCapture(onVideoFrame: @escaping (CMSampleBuffer) -> Void,
                       onAudioSample: @escaping (CMSampleBuffer) -> Void) throws

    func stopCapture()

    /// Degrees (0/90/180/270) the frame must be rotated to appear upright.
    /// Mirrors `VideoCapturePort.getVideoRotationDegrees()`. Always 0 in
    /// Track A: `AVCaptureConnection.videoOrientation` is set to
    /// `.landscapeRight` at capture time, so frames already arrive upright
    /// for that fixed orientation. Revisit once the app needs to support
    /// rotating the phone freely mid-stream, the way Android's port implies.
    var videoRotationDegrees: Int { get }
}

/// Small standalone helper — Track A has no dependency-injection container
/// yet, unlike the Android app's Hilt setup.
enum CapturePermissions {
    static func request(completion: @escaping (_ videoGranted: Bool, _ audioGranted: Bool) -> Void) {
        AVCaptureDeviceRequestVideoThenAudio(completion: completion)
    }
}
