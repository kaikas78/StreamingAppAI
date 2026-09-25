// SUPERSEDED for the live publish path as of the AC1.1 decision
// (2026-09-24) — see specs/features/ios-phase1-camera-encoder-rtmp.md.
// HaishinKit's RTMPStream needs to own camera+mic capture and encoding
// itself (attachCamera/attachAudio); an AVCaptureDevice can't be attached
// to two AVCaptureSessions at once, so this file's session can't run
// alongside HaishinKit's. Kept as a reference / fallback in case Option
// (b) (a muxer-only library or hand-rolled RTMP publisher) is needed later.

import AVFoundation
import CoreMedia

/// `VideoCapturing` implementation using AVFoundation.
///
/// Mirrors `Camera2Adapter.kt` for Track A's scope only — see that file's
/// KDoc for the full feature set (zoom, external/UVC camera, multi-surface
/// preview) this does NOT yet replicate.
///
/// NOT compiled/build-verified from this session — Xcode can't run in the
/// sandbox that wrote this file. Expect to fix minor signature mismatches
/// in Xcode; the overall shape (AVCaptureSession + two data-output
/// delegates) is standard AVFoundation and shouldn't need structural
/// changes.
final class AVCaptureAdapter: NSObject, VideoCapturing {
    enum CaptureError: Error {
        case noCameraAvailable
        case noMicrophoneAvailable
        case configurationFailed
    }

    private let session = AVCaptureSession()
    private let videoOutput = AVCaptureVideoDataOutput()
    private let audioOutput = AVCaptureAudioDataOutput()
    private let captureQueue = DispatchQueue(label: "com.example.salibandystreamingapp.capture")

    private var onVideoFrame: ((CMSampleBuffer) -> Void)?
    private var onAudioSample: ((CMSampleBuffer) -> Void)?

    var videoRotationDegrees: Int { 0 } // see VideoCapturing.swift's KDoc-equivalent comment

    /// Exposed so `CameraPreviewView` (SwiftUI) can attach an
    /// `AVCaptureVideoPreviewLayer` to the same running session.
    var captureSession: AVCaptureSession { session }

    func startCapture(onVideoFrame: @escaping (CMSampleBuffer) -> Void,
                       onAudioSample: @escaping (CMSampleBuffer) -> Void) throws {
        self.onVideoFrame = onVideoFrame
        self.onAudioSample = onAudioSample

        guard let camera = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back) else {
            throw CaptureError.noCameraAvailable
        }
        guard let microphone = AVCaptureDevice.default(for: .audio) else {
            throw CaptureError.noMicrophoneAvailable
        }

        session.beginConfiguration()
        defer { session.commitConfiguration() }
        session.sessionPreset = .hd1920x1080

        let videoInput = try AVCaptureDeviceInput(device: camera)
        guard session.canAddInput(videoInput) else { throw CaptureError.configurationFailed }
        session.addInput(videoInput)

        let audioInput = try AVCaptureDeviceInput(device: microphone)
        guard session.canAddInput(audioInput) else { throw CaptureError.configurationFailed }
        session.addInput(audioInput)

        videoOutput.setSampleBufferDelegate(self, queue: captureQueue)
        videoOutput.videoSettings = [
            kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_420YpCbCr8BiPlanarFullRange
        ]
        guard session.canAddOutput(videoOutput) else { throw CaptureError.configurationFailed }
        session.addOutput(videoOutput)
        videoOutput.connection(with: .video)?.videoOrientation = .landscapeRight

        audioOutput.setSampleBufferDelegate(self, queue: captureQueue)
        guard session.canAddOutput(audioOutput) else { throw CaptureError.configurationFailed }
        session.addOutput(audioOutput)

        captureQueue.async { [session] in session.startRunning() }
    }

    func stopCapture() {
        session.stopRunning()
        onVideoFrame = nil
        onAudioSample = nil
    }
}

extension AVCaptureAdapter: AVCaptureVideoDataOutputSampleBufferDelegate, AVCaptureAudioDataOutputSampleBufferDelegate {
    func captureOutput(_ output: AVCaptureOutput, didOutput sampleBuffer: CMSampleBuffer, from connection: AVCaptureConnection) {
        if output === videoOutput {
            onVideoFrame?(sampleBuffer)
        } else {
            onAudioSample?(sampleBuffer)
        }
    }
}

/// Requests camera + microphone permission (both needed — YouTube requires
/// an audio track, per `RtmpStreamAdapter.kt`'s comments). Split into its
/// own function so `VideoCapturing.swift`'s `CapturePermissions` enum stays
/// a thin, testable wrapper.
func AVCaptureDeviceRequestVideoThenAudio(completion: @escaping (Bool, Bool) -> Void) {
    AVCaptureDevice.requestAccess(for: .video) { videoGranted in
        AVCaptureDevice.requestAccess(for: .audio) { audioGranted in
            DispatchQueue.main.async { completion(videoGranted, audioGranted) }
        }
    }
}
