import CoreMedia
import Foundation

/// Mirrors `AudioEncoderPort` (shared/.../domain/port/outbound/AudioEncoderPort.kt).
protocol AudioEncoding: AnyObject {
    /// Mirrors `StreamPublisherPort.setAudioInfo(sampleRate, isStereo)` being
    /// fed from the encoder side, the same way `VideoEncoding.onVideoInfo` does.
    var onAudioInfo: ((_ sampleRate: Int, _ isStereo: Bool) -> Void)? { get set }
    var onEncodedPacket: ((_ data: Data, _ presentationTimeStamp: CMTime) -> Void)? { get set }

    func start(sampleRate: Double, channels: UInt32) throws
    func encode(sampleBuffer: CMSampleBuffer)
    func stop()
}
