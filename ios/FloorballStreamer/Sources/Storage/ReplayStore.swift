import Foundation
import AVFoundation
import CoreMedia

/// Port of `MediaMuxerReplayStorage.kt` / `ReplayStoragePort.kt` — persists
/// instant-replay clips to their own file on local storage and reads them
/// back out for re-publishing. The STORAGE MECHANISM had to change from
/// Android's: `ReplayStoragePort` muxes already-encoded H.264
/// `EncodedPacket`s directly into an MP4 container via `MediaMuxer`, using
/// raw NAL bytes it already has in hand. This class instead buffers raw,
/// pre-encode `CMSampleBuffer`s (see `ReplayBuffer.swift`'s header for why),
/// so writing one to disk means asking `AVAssetWriter` to encode it, and
/// reading one back means asking `AVAssetReader` to decode it back into
/// `CMSampleBuffer`s — both standard, well-documented AVFoundation APIs
/// (`AVAssetWriter`/`AVAssetWriterInput`/`AVAssetReader`/
/// `AVAssetReaderTrackOutput`), not HaishinKit-specific ones, so confidence
/// here is closer to `ReplayFrameRetiming`'s than to `RTMPPublisher`'s.
/// Still: never compiled or run against a real `CMSampleBuffer` stream.
///
/// Metadata storage mirrors `AdvertisementStore`'s existing pattern exactly
/// (a single JSON index file in the Documents directory) rather than
/// inventing a new one — see that file for the precedent this follows.
protocol ReplayStoring: AnyObject {
    /// Muxes `frames` into a new MP4 file and returns its metadata. Frames
    /// must be in presentation order; this does NOT retime them first (that
    /// happens only when a clip is later played back live — see
    /// `ReplayFrameRetiming` — a saved file keeps its own original,
    /// as-captured timestamps, exactly like Android's saved replay files do).
    func saveReplay(frames: [CMSampleBuffer], label: String, periodNumber: Int?) async -> Result<SavedReplay, Error>

    /// All replays saved so far this app session, most recent first —
    /// mirrors `ReplayStoragePort.listReplays()`.
    func listReplays() -> Result<[SavedReplay], Error>

    /// Reads `replay`'s video track back out as `CMSampleBuffer`s, in their
    /// original captured order and timestamps, ready for
    /// `StreamingViewModel` to retime and publish live exactly like a fresh
    /// `ReplayBuffer` snapshot.
    func loadReplayFrames(_ replay: SavedReplay) async -> Result<[CMSampleBuffer], Error>

    /// Deletes one saved replay's file and removes it from the index.
    func deleteReplay(_ replay: SavedReplay) -> Result<Void, Error>

    /// Deletes every saved replay — call when a new stream session starts,
    /// mirroring `ReplayStoragePort.clearAll()`.
    func clearAll()
}

final class ReplayStore: ReplayStoring {
    private let directory: URL
    private let indexURL: URL
    private let queue = DispatchQueue(label: "ReplayStore")

    /// Matches `EncoderConfig.kt`'s default resolution
    /// (`VideoResolution.FHD_1080P`) — same constant `StreamingCoordinator`
    /// already hardcodes for the overlay compositor's canvas size, so a
    /// saved clip's encoded resolution matches what the live encoder itself
    /// produces.
    private static let width = 1920
    private static let height = 1080

    init(directory: URL? = nil) {
        let dir = directory ?? FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        self.directory = dir
        self.indexURL = dir.appendingPathComponent("replays_index.json")
    }

    func saveReplay(frames: [CMSampleBuffer], label: String, periodNumber: Int?) async -> Result<SavedReplay, Error> {
        guard let first = frames.first else {
            return .failure(ReplayStoreError.noFrames)
        }

        let fileURL = directory.appendingPathComponent("replay_\(UUID().uuidString).mp4")
        // AVAssetWriter refuses to overwrite an existing file at its `url`.
        try? FileManager.default.removeItem(at: fileURL)

        do {
            let writer = try AVAssetWriter(outputURL: fileURL, fileType: .mp4)

            guard let formatDescription = CMSampleBufferGetFormatDescription(first) else {
                return .failure(ReplayStoreError.invalidFormat)
            }
            let outputSettings: [String: Any] = [
                AVVideoCodecKey: AVVideoCodecType.h264,
                AVVideoWidthKey: Self.width,
                AVVideoHeightKey: Self.height,
            ]
            let input = AVAssetWriterInput(mediaType: .video, outputSettings: outputSettings, sourceFormatHint: formatDescription)
            input.expectsMediaDataInRealTime = false
            guard writer.canAdd(input) else {
                return .failure(ReplayStoreError.cannotConfigureWriter)
            }
            writer.add(input)

            let firstPts = CMSampleBufferGetPresentationTimeStamp(first)
            writer.startWriting()
            writer.startSession(atSourceTime: firstPts)

            // AVAssetWriterInput.append must be called only when
            // isReadyForMoreMediaData is true; since expectsMediaDataInRealTime
            // is false and nothing else is competing for the writer, draining
            // frames in a synchronous loop (rather than the
            // requestMediaDataWhenReady callback API meant for live capture)
            // is the simpler, documented approach for writing an already-
            // in-memory clip like this one.
            for frame in frames {
                while !input.isReadyForMoreMediaData {
                    try await Task.sleep(nanoseconds: 1_000_000)
                }
                input.append(frame)
            }

            input.markAsFinished()
            await writer.finishWriting()

            guard writer.status == .completed else {
                try? FileManager.default.removeItem(at: fileURL)
                return .failure(writer.error ?? ReplayStoreError.writeFailed)
            }

            let lastPts = CMSampleBufferGetPresentationTimeStamp(frames.last!)
            let durationMs = Int(CMTimeGetSeconds(CMTimeSubtract(lastPts, firstPts)) * 1000)

            let saved = SavedReplay(fileURL: fileURL, durationMs: max(durationMs, 0), label: label, periodNumber: periodNumber)
            let indexResult = appendToIndex(saved)
            switch indexResult {
            case .success:
                return .success(saved)
            case .failure(let error):
                // The clip file itself is fine — only the metadata index
                // failed to update. Surface the failure (mirrors Android's
                // ReplayStoragePort.saveReplay returning Result<SavedReplay>
                // as a single all-or-nothing outcome) rather than returning
                // a SavedReplay the panel can't actually list/reload later.
                try? FileManager.default.removeItem(at: fileURL)
                return .failure(error)
            }
        } catch {
            try? FileManager.default.removeItem(at: fileURL)
            return .failure(error)
        }
    }

    func listReplays() -> Result<[SavedReplay], Error> {
        queue.sync {
            do {
                return .success(try readIndex().sorted { $0.createdAt > $1.createdAt })
            } catch {
                return .failure(error)
            }
        }
    }

    func loadReplayFrames(_ replay: SavedReplay) async -> Result<[CMSampleBuffer], Error> {
        guard FileManager.default.fileExists(atPath: replay.fileURL.path) else {
            return .failure(ReplayStoreError.fileNotFound)
        }

        let asset = AVURLAsset(url: replay.fileURL)
        do {
            guard let track = try await asset.loadTracks(withMediaType: .video).first else {
                return .failure(ReplayStoreError.invalidFormat)
            }

            let reader = try AVAssetReader(asset: asset)
            let output = AVAssetReaderTrackOutput(track: track, outputSettings: nil)
            output.alwaysCopiesSampleData = false
            guard reader.canAdd(output) else {
                return .failure(ReplayStoreError.cannotConfigureWriter)
            }
            reader.add(output)
            reader.startReading()

            var frames: [CMSampleBuffer] = []
            while let sampleBuffer = output.copyNextSampleBuffer() {
                frames.append(sampleBuffer)
            }

            if reader.status == .failed {
                return .failure(reader.error ?? ReplayStoreError.readFailed)
            }
            return .success(frames)
        } catch {
            return .failure(error)
        }
    }

    func deleteReplay(_ replay: SavedReplay) -> Result<Void, Error> {
        queue.sync {
            do {
                try? FileManager.default.removeItem(at: replay.fileURL)
                var all = try readIndex()
                all.removeAll { $0.id == replay.id }
                try writeIndex(all)
                return .success(())
            } catch {
                return .failure(error)
            }
        }
    }

    func clearAll() {
        queue.sync {
            let all = (try? readIndex()) ?? []
            for replay in all {
                try? FileManager.default.removeItem(at: replay.fileURL)
            }
            try? writeIndex([])
        }
    }

    // MARK: - Private

    private func appendToIndex(_ replay: SavedReplay) -> Result<Void, Error> {
        queue.sync {
            do {
                var all = (try? readIndex()) ?? []
                all.append(replay)
                try writeIndex(all)
                return .success(())
            } catch {
                return .failure(error)
            }
        }
    }

    private func readIndex() throws -> [SavedReplay] {
        guard FileManager.default.fileExists(atPath: indexURL.path) else { return [] }
        let data = try Data(contentsOf: indexURL)
        if data.isEmpty { return [] }
        return try JSONDecoder().decode([SavedReplayCodable].self, from: data).map { $0.toSavedReplay() }
    }

    private func writeIndex(_ replays: [SavedReplay]) throws {
        let data = try JSONEncoder().encode(replays.map(SavedReplayCodable.init))
        try data.write(to: indexURL, options: .atomic)
    }
}

/// `SavedReplay` (StreamingDomainModels.swift) has no `Codable`
/// conformance of its own — mirrors `AdvertisementStore`'s approach of
/// retroactively conforming a Phase-earlier type, except `SavedReplay`'s
/// `fileURL`/`Date` fields need explicit key mapping rather than pure
/// synthesis, so a small private Codable mirror struct is used instead of
/// an `extension SavedReplay: Codable {}` — keeps this file's
/// (de)serialization detail out of the shared domain model.
private struct SavedReplayCodable: Codable {
    let id: String
    let fileURL: URL
    let createdAt: Date
    let durationMs: Int
    let label: String
    let periodNumber: Int?

    init(_ replay: SavedReplay) {
        id = replay.id
        fileURL = replay.fileURL
        createdAt = replay.createdAt
        durationMs = replay.durationMs
        label = replay.label
        periodNumber = replay.periodNumber
    }

    func toSavedReplay() -> SavedReplay {
        SavedReplay(id: id, fileURL: fileURL, createdAt: createdAt, durationMs: durationMs, label: label, periodNumber: periodNumber)
    }
}

enum ReplayStoreError: Error {
    case noFrames
    case invalidFormat
    case cannotConfigureWriter
    case writeFailed
    case readFailed
    case fileNotFound
}
