import Foundation
import CoreMedia
@testable import FloorballStreamer

/// In-memory `ReplayStoring` fake for unit tests — records call counts/
/// arguments and returns pre-configured `Result`s rather than touching
/// `AVAssetWriter`/`AVAssetReader` or the filesystem at all. Added for the
/// Instant Replay (Track B) TDD pass — mirrors `FakeHaishinKitSession`'s
/// existing role/header comment for the same reasons (no real
/// AVFoundation/HaishinKit work should happen during a test run).
final class FakeReplayStore: ReplayStoring {
    private(set) var saveReplayCallCount = 0
    private(set) var lastSavedFrames: [CMSampleBuffer]?
    private(set) var lastSavedLabel: String?
    private(set) var lastSavedPeriodNumber: Int?
    /// What `saveReplay` returns on its next call — defaults to a
    /// zero-frame failure so a test must opt in to a specific outcome
    /// rather than silently getting a made-up success.
    var saveReplayResult: Result<SavedReplay, Error> = .failure(FakeReplayStoreError.notConfigured)

    private(set) var deleteReplayCallCount = 0
    private(set) var lastDeletedReplay: SavedReplay?
    var deleteReplayResult: Result<Void, Error> = .success(())

    private(set) var clearAllCallCount = 0

    /// Keyed by replay id, so a test can configure different clips'
    /// `loadReplayFrames` outcomes independently — mirrors how
    /// `replayStoragePort.loadReplayPackets(replay)` is stubbed per-replay
    /// in StreamingViewModelTest.kt's own fixtures.
    var loadReplayFramesResults: [String: Result<[CMSampleBuffer], Error>] = [:]
    private(set) var loadedReplayIds: [String] = []

    func saveReplay(frames: [CMSampleBuffer], label: String, periodNumber: Int?) async -> Result<SavedReplay, Error> {
        saveReplayCallCount += 1
        lastSavedFrames = frames
        lastSavedLabel = label
        lastSavedPeriodNumber = periodNumber
        return saveReplayResult
    }

    func listReplays() -> Result<[SavedReplay], Error> {
        .success([])
    }

    func loadReplayFrames(_ replay: SavedReplay) async -> Result<[CMSampleBuffer], Error> {
        loadedReplayIds.append(replay.id)
        return loadReplayFramesResults[replay.id] ?? .failure(FakeReplayStoreError.notConfigured)
    }

    func deleteReplay(_ replay: SavedReplay) -> Result<Void, Error> {
        deleteReplayCallCount += 1
        lastDeletedReplay = replay
        return deleteReplayResult
    }

    func clearAll() {
        clearAllCallCount += 1
    }
}

enum FakeReplayStoreError: Error {
    /// Thrown when a test reads an outcome it never configured — a signal
    /// the test itself is missing a setup step, not a real storage error.
    case notConfigured
}
