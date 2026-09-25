import CoreMedia

/// Small helpers for reading and rewriting a `CMSampleBuffer`'s presentation
/// timestamp — the iOS equivalent of the timestamp arithmetic
/// `RtmpStreamAdapter.kt` does on raw H.264 NAL units when it replays a
/// buffered packet: the buffered sample's original wall-clock time is
/// meaningless once it's being re-shown minutes later, so its PTS is
/// shifted forward to land just after "now" on the live publish timeline
/// before it's handed to `IOStream.append`.
///
/// Built from standard, well-documented CoreMedia APIs (`CMSampleBuffer`,
/// `CMSampleTimingInfo`, `CMSampleBufferCreateCopyWithNewTiming`) — these
/// are stable, long-standing Apple APIs, not HaishinKit-specific, so the
/// confidence here is materially higher than for the HaishinKit call sites
/// elsewhere in this feature. Still: written from documentation, never
/// compiled or run against a real sample buffer.
enum ReplayFrameRetiming {
    /// The buffer's presentation timestamp, converted to microseconds —
    /// mirrors `EncodedPacket.timestampUs` on Android so `ReplayBuffer`'s
    /// eviction/snapshot math can be duration-based regardless of platform.
    static func presentationTimeMicroseconds(of sampleBuffer: CMSampleBuffer) -> Int64 {
        let pts = CMSampleBufferGetPresentationTimeStamp(sampleBuffer)
        guard pts.isValid, pts.timescale != 0 else { return 0 }
        return Int64((pts.seconds * 1_000_000).rounded())
    }

    /// Returns a copy of `sampleBuffer` with its presentation (and decode,
    /// where present) timestamp shifted forward by `microseconds`, leaving
    /// duration untouched. Used to slide a buffered/saved frame's original
    /// capture time onto the live publish timeline before re-publishing it
    /// with `IOStream.append`.
    ///
    /// Returns `nil` (rather than force-unwrapping) if CoreMedia refuses to
    /// read timing info or construct the retimed copy, so callers can skip
    /// a malformed frame instead of crashing a live broadcast — this is a
    /// defensive choice made without the ability to observe how often, if
    /// ever, that path is actually hit on a device.
    static func shifted(_ sampleBuffer: CMSampleBuffer, byMicroseconds microseconds: Int64) -> CMSampleBuffer? {
        var timingInfo = CMSampleTimingInfo()
        guard CMSampleBufferGetSampleTimingInfo(sampleBuffer, at: 0, timingInfoOut: &timingInfo) == noErr else {
            return nil
        }

        let offset = CMTime(value: microseconds, timescale: 1_000_000)

        if timingInfo.presentationTimeStamp.isValid {
            timingInfo.presentationTimeStamp = CMTimeAdd(timingInfo.presentationTimeStamp, offset)
        }
        if timingInfo.decodeTimeStamp.isValid {
            timingInfo.decodeTimeStamp = CMTimeAdd(timingInfo.decodeTimeStamp, offset)
        }

        var retimedBuffer: CMSampleBuffer?
        let status = CMSampleBufferCreateCopyWithNewTiming(
            allocator: kCFAllocatorDefault,
            sampleBuffer: sampleBuffer,
            sampleTimingEntryCount: 1,
            sampleTimingArray: &timingInfo,
            sampleBufferOut: &retimedBuffer
        )

        guard status == noErr else { return nil }
        return retimedBuffer
    }
}
