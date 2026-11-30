import XCTest
import CoreMedia
@testable import FloorballStreamer

/// Covers the cross-platform requirement Kari asked for directly: pressing
/// the replay button again while a replay (or an in-progress saved-replay
/// queue) is showing must stop it and cut back to live immediately, not
/// just once the current clip finishes. Android already has this
/// (StreamingViewModelTest.kt's `stopReplayAndReturnToLive stops a saved
/// replay mid-clip and returns to live` /
/// `onReplayButtonPressed stops an active replay instead of starting a new
/// one`); these two tests are this feature's iOS mirror, exercising the
/// real (never-compiled-or-run) Instant Replay implementation in
/// StreamingViewModel.swift/ReplayBuffer.swift/ReplayFrameRetiming.swift.
///
/// TIMING CAVEAT (read before trusting a timing-sensitive failure here):
/// unlike the Kotlin side (`StandardTestDispatcher` + `advanceTimeBy`,
/// giving exact virtual-time control), `playFramesLiveInternal` waits on
/// real `Task.sleep` against real wall-clock time, and this project has no
/// Swift equivalent of a virtual test scheduler wired in. These tests use
/// real (small) sleeps and a polling helper instead of exact time control,
/// which is inherently a little flaky in principle (a badly loaded CI
/// runner could in theory blow through a window) even though it is
/// expected to be reliable in practice at these margins. `DispatchQueue.
/// main.async` (inside `StreamingCoordinator`'s `connectionStatus`
/// forwarding) is also why `waitForLiveStatus()` polls rather than
/// asserting synchronously right after `session.onConnectionSuccess?()`.
///
/// STILL UNRUN: no Xcode/xcodebuild in this session — see project.yml's
/// FloorballStreamerTests target comment. `TestSampleBufferFactory`'s
/// CMSampleBuffer construction in particular has never been exercised
/// against a real CoreMedia runtime.
@MainActor
final class StreamingViewModelReplayTests: XCTestCase {
    private var tempDirectory: URL!
    private var configStore: FakeConfigurationStore!
    private var torneopalClient: FakeTorneopalClient!
    private var session: FakeHaishinKitSession!
    private var replayStore: FakeReplayStore!
    private var viewModel: StreamingViewModel!

    override func setUpWithError() throws {
        tempDirectory = FileManager.default.temporaryDirectory
            .appendingPathComponent("StreamingViewModelReplayTests-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tempDirectory, withIntermediateDirectories: true)

        configStore = FakeConfigurationStore()
        configStore.torneopalEnabled = false // isolates from unrelated async period-length/clock fetches at init time

        torneopalClient = FakeTorneopalClient()
        session = FakeHaishinKitSession()
        replayStore = FakeReplayStore()
        viewModel = StreamingViewModelTestFactory.makeViewModel(
            configStore: configStore,
            torneopalClient: torneopalClient,
            adTempDirectory: tempDirectory,
            makeSession: { [session] in session! },
            replayStore: replayStore
        )
    }

    override func tearDownWithError() throws {
        try? FileManager.default.removeItem(at: tempDirectory)
    }

    func test_stopReplayAndReturnToLive_stopsASavedReplayMidClip_andReturnsToLive() async throws {
        await waitForLiveStatus()

        // Five frames, 200ms apart — long enough to reliably observe
        // "started but not finished" partway through.
        let sampleBuffers = try (0..<5).map { index in
            try XCTUnwrap(TestSampleBufferFactory.make(presentationTimeUs: Int64(index) * 200_000))
        }
        let replay = SavedReplay(fileURL: tempDirectory.appendingPathComponent("clip.mp4"), durationMs: 800, label: "Replay 1")
        replayStore.loadReplayFramesResults[replay.id] = .success(sampleBuffers)

        viewModel.playSavedReplay(replay)

        // Past the 120ms pre-replay badge delay and into the clip, but well
        // before its ~800ms would finish on its own.
        try await Task.sleep(nanoseconds: 300_000_000)
        XCTAssertTrue(viewModel.replayJobActive, "replay should still be running at this point")
        XCTAssertTrue(viewModel.isReplaying)
        XCTAssertEqual(session.pauseCameraForReplayCallCount, 1)

        viewModel.stopReplayAndReturnToLive()
        await waitUntil(timeoutMs: 2_000) { !self.viewModel.replayJobActive }

        XCTAssertFalse(viewModel.isReplaying)
        XCTAssertFalse(viewModel.replayJobActive)
        XCTAssertEqual(viewModel.replayProgress, 0)
        XCTAssertEqual(session.resumeCameraAfterReplayCallCount, 1)
        XCTAssertGreaterThanOrEqual(session.publishedReplayFrames.count, 1)
        XCTAssertLessThan(session.publishedReplayFrames.count, sampleBuffers.count, "stopping mid-clip should not publish every buffered frame")
    }

    func test_onReplayButtonPressed_asksConfirmation_andConfirmingStopsTheReplay() async throws {
        await waitForLiveStatus()

        let sampleBuffers = try (0..<5).map { index in
            try XCTUnwrap(TestSampleBufferFactory.make(presentationTimeUs: Int64(index) * 200_000))
        }
        let replay = SavedReplay(fileURL: tempDirectory.appendingPathComponent("clip.mp4"), durationMs: 800, label: "Replay 1")
        replayStore.loadReplayFramesResults[replay.id] = .success(sampleBuffers)

        viewModel.playSavedReplay(replay)
        try await Task.sleep(nanoseconds: 300_000_000)
        XCTAssertTrue(viewModel.replayJobActive)

        // Second press while active must stop, not start a fresh replay —
        // a fresh one would need `replayBuffer` to hold footage, which it
        // never does in this test (the camera is fake and never adds
        // frames), so a wrongly-started fresh replay would show up here as
        // `errorMessage` getting set to the "not enough footage buffered"
        // message instead of the job simply stopping.
        viewModel.onReplayButtonPressed()
        // Asks first — the replay keeps playing until confirmed.
        XCTAssertTrue(viewModel.stopReplayConfirmationVisible)
        XCTAssertTrue(viewModel.replayJobActive)
        viewModel.confirmStopReplay()
        await waitUntil(timeoutMs: 2_000) { !self.viewModel.replayJobActive }

        XCTAssertFalse(viewModel.replayJobActive)
        XCTAssertFalse(viewModel.stopReplayConfirmationVisible)
        XCTAssertNil(viewModel.errorMessage)
    }

    // MARK: - Goal replay start delay

    func test_goalReplay_withStartDelay_waitsThenPlaysTheClipCapturedAtThePress() async throws {
        await waitForLiveStatus()
        configStore.autoReplayOnGoalEnabled = true
        configStore.goalReplayDelaySecondsValue = 1
        try feedLiveFrames(count: 5)

        viewModel.openGoalTracker()

        // Inside the 1s wait: countdown showing, job active (so the replay
        // button cancels), but nothing replayed yet — live is untouched.
        try await Task.sleep(nanoseconds: 300_000_000)
        XCTAssertEqual(viewModel.replayStartsInSeconds, 1)
        XCTAssertTrue(viewModel.replayJobActive)
        XCTAssertFalse(viewModel.isReplaying)
        XCTAssertEqual(session.pauseCameraForReplayCallCount, 0)
        XCTAssertTrue(session.publishedReplayFrames.isEmpty)

        // After the wait the clip captured at the press plays.
        await waitUntil(timeoutMs: 3_000) { !self.session.publishedReplayFrames.isEmpty }
        XCTAssertNil(viewModel.replayStartsInSeconds)
        XCTAssertEqual(session.pauseCameraForReplayCallCount, 1)
        XCTAssertNil(viewModel.errorMessage)
    }

    func test_goalReplay_withStartDelay_isCancelledByReplayButtonDuringTheWait() async throws {
        await waitForLiveStatus()
        configStore.autoReplayOnGoalEnabled = true
        configStore.goalReplayDelaySecondsValue = 2
        try feedLiveFrames(count: 5)

        viewModel.openGoalTracker()
        try await Task.sleep(nanoseconds: 300_000_000)
        XCTAssertTrue(viewModel.replayJobActive)

        viewModel.onReplayButtonPressed()
        XCTAssertTrue(viewModel.stopReplayConfirmationVisible)
        viewModel.confirmStopReplay()
        await waitUntil(timeoutMs: 1_000) { !self.viewModel.replayJobActive }

        XCTAssertFalse(viewModel.replayJobActive)
        XCTAssertNil(viewModel.replayStartsInSeconds)
        // Well past where the 2s wait would have ended — still nothing played.
        try await Task.sleep(nanoseconds: 2_200_000_000)
        XCTAssertEqual(session.pauseCameraForReplayCallCount, 0)
        XCTAssertTrue(session.publishedReplayFrames.isEmpty)
    }

    func test_goalButton_withAutoReplayOff_andSaveOnly_savesTheClipWithoutPlayingIt() async throws {
        await waitForLiveStatus()
        configStore.autoReplayOnGoalEnabled = false
        configStore.saveGoalReplayWithoutPlayingEnabled = true
        try feedLiveFrames(count: 5)

        viewModel.openGoalTracker()
        await waitUntil(timeoutMs: 2_000) { self.replayStore.saveReplayCallCount == 1 }

        XCTAssertEqual(replayStore.saveReplayCallCount, 1)
        XCTAssertEqual(replayStore.lastSavedFrames?.count, 5)
        XCTAssertFalse(viewModel.replayJobActive)
        XCTAssertFalse(viewModel.isReplaying)
        XCTAssertEqual(session.pauseCameraForReplayCallCount, 0)
        XCTAssertTrue(session.publishedReplayFrames.isEmpty)
    }

    func test_goalButton_withAutoReplayOff_andSaveOnlyOff_capturesNothing() async throws {
        await waitForLiveStatus()
        configStore.autoReplayOnGoalEnabled = false
        configStore.saveGoalReplayWithoutPlayingEnabled = false
        try feedLiveFrames(count: 5)

        viewModel.openGoalTracker()
        try await Task.sleep(nanoseconds: 300_000_000)

        XCTAssertEqual(replayStore.saveReplayCallCount, 0)
        XCTAssertFalse(viewModel.replayJobActive)
        XCTAssertTrue(session.publishedReplayFrames.isEmpty)
    }

    func test_dismissingStopReplayConfirmation_keepsTheReplayPlaying() async throws {
        await waitForLiveStatus()
        let sampleBuffers = try (0..<5).map { index in
            try XCTUnwrap(TestSampleBufferFactory.make(presentationTimeUs: Int64(index) * 200_000))
        }
        let replay = SavedReplay(fileURL: tempDirectory.appendingPathComponent("clip.mp4"), durationMs: 800, label: "Replay 1")
        replayStore.loadReplayFramesResults[replay.id] = .success(sampleBuffers)

        viewModel.playSavedReplay(replay)
        try await Task.sleep(nanoseconds: 300_000_000)

        viewModel.onReplayButtonPressed()
        viewModel.dismissStopReplayConfirmation()
        try await Task.sleep(nanoseconds: 100_000_000)

        XCTAssertFalse(viewModel.stopReplayConfirmationVisible)
        XCTAssertTrue(viewModel.replayJobActive)
        XCTAssertTrue(viewModel.isReplaying)
    }

    // MARK: - Helpers

    /// Pushes `count` fake camera frames, 200ms apart, through the session's
    /// capture callback into the view model's replay ring buffer.
    private func feedLiveFrames(count: Int) throws {
        for index in 0..<count {
            let buffer = try XCTUnwrap(TestSampleBufferFactory.make(presentationTimeUs: Int64(index) * 200_000))
            session.onVideoFrameCaptured?(buffer)
        }
    }

    private func waitForLiveStatus() async {
        session.onConnectionSuccess?()
        await waitUntil(timeoutMs: 2_000) { self.viewModel.status == .live }
    }

    private func waitUntil(timeoutMs: Int, _ condition: @escaping () -> Bool) async {
        let stepNs: UInt64 = 20_000_000
        var waitedMs = 0
        while !condition() && waitedMs < timeoutMs {
            try? await Task.sleep(nanoseconds: stepNs)
            waitedMs += 20
        }
    }
}
