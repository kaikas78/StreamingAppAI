import CoreMedia

/// Ring buffer of raw (pre-encode) video `CMSampleBuffer`s captured from the
/// live camera feed — fills the same role as `ReplayBuffer.kt`, but at a
/// different, HaishinKit-appropriate layer. See this file's ARCHITECTURAL
/// DIFFERENCE note below before changing `maxDurationSeconds`.
///
/// Tap point (confirmed real, version-matched API — fetched 2026-09-25 from
/// docs.haishinkit.com/swift/1.9.2/Protocols/IOStreamDelegate.html):
/// `IOStreamDelegate.stream(_:track:didInput:)` fires once per captured
/// video frame, as a `CMSampleBuffer`, BEFORE HaishinKit's own encoder runs
/// — see `RTMPPublisher.swift`'s `onVideoFrameCaptured` wiring. Buffered
/// frames are later re-published via the confirmed real
/// `IOStream.append(_ sampleBuffer: CMSampleBuffer, track: UInt8)` API
/// (same doc site, `Classes/IOStream.html`) — the exact mechanism
/// HaishinKit's own ReplayKit broadcast-extension example
/// (`Examples/iOS/Screencast/SampleHandler.swift` on GitHub) uses to feed
/// frames that never came from a live `AVCaptureDevice` at all, which is
/// what confirms `append` re-encodes and publishes a manually-supplied
/// sample exactly as it would a live one.
///
/// ARCHITECTURAL DIFFERENCE FROM ANDROID (read before changing capacity):
/// Android's `ReplayBuffer.kt` buffers already-ENCODED H.264 packets — a
/// few KB each — because its own hand-rolled `MediaCodec` pipeline exposes
/// them directly (see `RtmpStreamAdapter.kt`). HaishinKit owns
/// capture+encode+publish end-to-end (`RTMPPublisher.swift`'s header), and
/// the only per-frame tap point this project found real, documented
/// evidence for is BEFORE encoding — raw, uncompressed frames. A single
/// uncompressed 1080p frame is on the order of 3 MB, so a 10s buffer at
/// 30 fps is roughly 900 MB. This is a REAL, disclosed resource risk, not
/// an oversight: `maxDurationSeconds` below deliberately caps well under
/// the 5-20s range `ConfigurationStore.replayDurationSeconds()` otherwise
/// allows (that range was written for Android's cheap-to-buffer design).
/// Kari should profile actual device memory before trusting the higher end
/// of that range on iOS — lowering iOS's own effective ceiling further, or
/// downscaling buffered frames, is a reasonable follow-up once this can
/// run on a real device. Nothing here has ever executed against real
/// camera frames.
final class ReplayBuffer {
    struct Frame {
        let sampleBuffer: CMSampleBuffer
        /// `sampleBuffer`'s presentation timestamp, in microseconds —
        /// mirrors `EncodedPacket.timestampUs` on Android. Cached at
        /// insert time so trimming/snapshotting never re-reads the buffer.
        let presentationTimeUs: Int64
    }

    /// Hard ceiling regardless of what Settings requests — see this
    /// class's header note on raw-frame memory cost. 12s of 1080p30 raw
    /// video is already on the order of 1 GB; this is a deliberately
    /// conservative starting point for a feature that has never run on a
    /// device.
    static let maxDurationSeconds = 12

    private let queue = DispatchQueue(label: "com.example.salibandystreamingapp.ReplayBuffer")
    private var frames: [Frame] = []

    /// True while a replay is publishing frames live — `add(_:)` drops
    /// incoming frames instead of buffering them while this is set,
    /// mirroring `isReplayingFlag`'s gate on `ReplayBuffer.add` in
    /// StreamingViewModel.kt. Deliberately kept HERE rather than on
    /// `StreamingViewModel` itself: `coordinator.onVideoFrameCaptured`
    /// (the caller of `add(_:)`) almost certainly fires on a capture/
    /// session queue, not the main actor `StreamingViewModel` is isolated
    /// to (standard AVFoundation delegate behavior) — putting the flag
    /// behind THIS class's own `queue`, which every `add(_:)` call already
    /// serializes through, gets thread-safety for free instead of needing
    /// a separate synchronization mechanism on the view model side.
    private var isPaused = false

    /// True while a delayed goal replay is waiting to start (see
    /// `StreamingViewModel.triggerReplay(startDelaySeconds:)`). Its clip was
    /// already snapshotted at the goal press, so buffering more raw frames
    /// during the wait would only hold a SECOND copy's worth of memory
    /// (up to ~1 GB more at 1080p — see the header note) for nothing: the
    /// replay button cancels rather than starts a replay during the wait,
    /// and buffering pauses during playback anyway. While holding, `add(_:)`
    /// only tracks the newest frame's timestamp (`lastSeenPresentationTimeUs`)
    /// — that must stay fresh, because it is the live-timeline anchor the
    /// replay is retimed onto once the wait ends.
    private var isHoldingForPendingReplay = false

    /// Presentation timestamp of the newest live frame `add(_:)` accepted,
    /// whether it was stored or (while holding) only observed.
    private var lastSeenPresentationTimeUs: Int64?

    /// Enter/leave hold mode — see `isHoldingForPendingReplay`. Entering
    /// also drops the already-buffered frames: the pending replay's own
    /// snapshot keeps the ones it needs alive. Idempotent — safe to call
    /// repeatedly (the countdown loop re-asserts it every tick).
    func setHoldingForPendingReplay(_ holding: Bool) {
        queue.sync {
            if holding && !isHoldingForPendingReplay { frames.removeAll() }
            isHoldingForPendingReplay = holding
        }
    }

    /// Call before publishing buffered/saved frames live, and again once
    /// the replay ends — see `isPaused`'s doc comment above.
    func setPaused(_ paused: Bool) {
        queue.sync { isPaused = paused }
    }

    /// The most recently buffered live frame's presentation timestamp, in
    /// microseconds — `nil` if nothing has been buffered yet. Used as the
    /// live-timeline anchor when retiming a replay (fresh snapshot or
    /// saved clip) so it continues seamlessly from the last real live
    /// frame, mirroring `lastLiveVideoTimestampUs` in
    /// StreamingViewModel.kt.
    var lastPresentationTimeUs: Int64? {
        queue.sync { lastSeenPresentationTimeUs ?? frames.last?.presentationTimeUs }
    }

    /// Call from `onVideoFrameCaptured` for every live video frame. Evicts
    /// anything older than `maxDurationSeconds` relative to this frame.
    /// A no-op while `isPaused` — see that property's doc comment.
    func add(_ sampleBuffer: CMSampleBuffer) {
        let ptsUs = ReplayFrameRetiming.presentationTimeMicroseconds(of: sampleBuffer)
        let cutoff = ptsUs - Int64(Self.maxDurationSeconds) * 1_000_000
        queue.sync {
            guard !isPaused else { return }
            lastSeenPresentationTimeUs = ptsUs
            guard !isHoldingForPendingReplay else { return }
            frames.append(Frame(sampleBuffer: sampleBuffer, presentationTimeUs: ptsUs))
            frames.removeAll { $0.presentationTimeUs < cutoff }
        }
    }

    /// Returns the buffered frames from the last `durationSeconds`
    /// (clamped to `maxDurationSeconds`), oldest first — mirrors
    /// `ReplayBuffer.kt`'s `snapshot(durationMs)`.
    func snapshot(durationSeconds: Int) -> [Frame] {
        queue.sync {
            guard let lastUs = frames.last?.presentationTimeUs else { return [] }
            let clampedSeconds = min(durationSeconds, Self.maxDurationSeconds)
            let cutoff = lastUs - Int64(clampedSeconds) * 1_000_000
            return frames.filter { $0.presentationTimeUs >= cutoff }
        }
    }

    /// Call when a stream ends — prevents stale frames from a previous
    /// session bleeding into the next one's buffer.
    func clear() {
        queue.sync {
            frames.removeAll()
            lastSeenPresentationTimeUs = nil
            isHoldingForPendingReplay = false
        }
    }
}
