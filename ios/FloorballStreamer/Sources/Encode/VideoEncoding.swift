import CoreMedia
import Foundation

/// Mirrors `VideoEncoderPort` (video half — audio is `AudioEncoding`,
/// since Android splits them into `VideoEncoderPort`/`AudioEncoderPort`
/// too, both feeding the same `StreamPublisherPort`).
protocol VideoEncoding: AnyObject {
    /// SPS + PPS, once, right after the first keyframe — mirrors
    /// `VideoEncoderPort.videoInfo: Flow<Pair<ByteArray, ByteArray>>`.
    var onVideoInfo: ((_ sps: Data, _ pps: Data) -> Void)? { get set }
    /// Mirrors `VideoEncoderPort.encodedPackets: Flow<EncodedPacket>` (video only).
    var onEncodedPacket: ((EncodedVideoPacket) -> Void)? { get set }

    func start(width: Int32, height: Int32, bitrate: Int32, keyFrameIntervalSeconds: Int32) throws
    func encode(sampleBuffer: CMSampleBuffer)
    /// Mirrors `VideoEncoderPort.requestKeyFrame()` — used after a replay
    /// hand-off so YouTube gets a decodeable frame immediately. See
    /// `RtmpStreamAdapter.kt`'s `KEY_FRAME_WAIT_TIMEOUT_MS` comment for why
    /// the *publisher* side also needs a timeout: this request is
    /// best-effort, same as `MediaCodec`'s `PARAMETER_KEY_REQUEST_SYNC_FRAME`
    /// on Android — it can be silently ignored by hardware.
    func requestKeyFrame()
    func stop()
}

/// Mirrors `EncodedPacket` (shared/.../domain/model/EncodedPacket.kt) for
/// video. Annex-B format (start-code delimited NALs) — see
/// `VideoToolboxEncoder`'s AVCC->Annex-B conversion note.
struct EncodedVideoPacket {
    let data: Data
    let presentationTimeStamp: CMTime
    let isKeyFrame: Bool
}
