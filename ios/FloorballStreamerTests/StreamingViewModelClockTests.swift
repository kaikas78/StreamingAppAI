import XCTest
@testable import FloorballStreamer

/// Covers the "clock-mechanics forward-only correction" and "goal-pause/
/// resume via only the two documented triggers" rows in
/// ios-phase4-swiftui-operator-ui.md's Testing Strategy table -- named
/// there as "mandatory before AC4.9 is considered met, not optional".
///
/// Drives `maybeApplyClockCorrection(newTime:newPeriod:forceExact:)` and
/// `operatorResumeClock()` directly against a `StreamingViewModel` built
/// entirely over fakes (`StreamingViewModelTestFactory`) -- no real camera,
/// no real Torneopal network calls -- so these are pure state-machine
/// assertions on the ported clock-correction/goal-pause logic itself,
/// independent of the async polling loops that normally drive it in the
/// running app.
///
/// Writing `test_goalPause_doesNotAutoResume_onAPeriodChange_evenPastBaseline`
/// below is what surfaced a real bug in `maybeResumeClockAfterGoal`: it
/// compared `newPeriod` against `currentScore.period`, which by that point
/// in the call had already been overwritten to `newPeriod` by
/// `maybeApplyClockCorrection`'s own `setScore` call -- making the "same
/// period" guard always true and letting a period change past the pre-goal
/// baseline wrongly auto-resume the clock. Fixed in StreamingViewModel.swift
/// by capturing the pause-time period separately (`goalPauseBaselinePeriod`)
/// instead of re-reading the (by-then-mutated) `currentScore.period`; see
/// that file's comments on `goalPauseBaselinePeriod` for the full story.
/// This is exactly the kind of defect this mandatory TDD pass exists to
/// catch, and it was caught before ever reaching a device.
///
/// STILL UNRUN: no Xcode/xcodebuild in this session -- see project.yml's
/// FloorballStreamerTests target comment. These are correctness assertions
/// about the ported Swift logic itself, not proof the file compiles.
@MainActor
final class StreamingViewModelClockTests: XCTestCase {
    private var tempDirectory: URL!
    private var configStore: FakeConfigurationStore!
    private var torneopalClient: FakeTorneopalClient!
    private var viewModel: StreamingViewModel!

    override func setUpWithError() throws {
        tempDirectory = FileManager.default.temporaryDirectory
            .appendingPathComponent("StreamingViewModelClockTests-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tempDirectory, withIntermediateDirectories: true)

        configStore = FakeConfigurationStore()
        // Disables the async Torneopal-driven clock correction that
        // `stopClock()` (called from `openGoalTracker()`) would otherwise
        // schedule as a background Task. It would fail harmlessly against
        // an unconfigured `FakeTorneopalClient` either way, but these tests
        // drive `maybeApplyClockCorrection`/`operatorResumeClock` directly
        // and assert synchronously right after, so there's no reason to
        // let an unrelated background Task exist at all.
        configStore.torneopalEnabled = false

        torneopalClient = FakeTorneopalClient()
        viewModel = StreamingViewModelTestFactory.makeViewModel(
            configStore: configStore,
            torneopalClient: torneopalClient,
            adTempDirectory: tempDirectory
        )
    }

    override func tearDownWithError() throws {
        try? FileManager.default.removeItem(at: tempDirectory)
    }

    // MARK: - Forward-only correction within a period

    func test_higherTimeWithinSamePeriod_isApplied() {
        viewModel.maybeApplyClockCorrection(newTime: 500, newPeriod: .inProgress(number: 1))
        XCTAssertEqual(viewModel.currentScore.gameTimeSeconds, 500)

        viewModel.maybeApplyClockCorrection(newTime: 520, newPeriod: .inProgress(number: 1))

        XCTAssertEqual(viewModel.currentScore.gameTimeSeconds, 520, "a later, higher time within the same period is always applied")
    }

    func test_lowerTimeWithinSamePeriod_isIgnored() {
        viewModel.maybeApplyClockCorrection(newTime: 500, newPeriod: .inProgress(number: 1))

        viewModel.maybeApplyClockCorrection(newTime: 300, newPeriod: .inProgress(number: 1))

        XCTAssertEqual(viewModel.currentScore.gameTimeSeconds, 500, "a lower time within the SAME period is ignored -- Torneopal's own feed can lag several seconds")
    }

    func test_equalTimeWithinSamePeriod_isIgnored() {
        viewModel.maybeApplyClockCorrection(newTime: 500, newPeriod: .inProgress(number: 1))

        viewModel.maybeApplyClockCorrection(newTime: 500, newPeriod: .inProgress(number: 1))

        XCTAssertEqual(viewModel.currentScore.gameTimeSeconds, 500, "the correction is strictly-forward: an equal time is not re-applied")
    }

    func test_periodChange_appliesInFull_evenWhenRawSecondsGoBackward() {
        viewModel.maybeApplyClockCorrection(newTime: 1150, newPeriod: .inProgress(number: 1))

        viewModel.maybeApplyClockCorrection(newTime: 5, newPeriod: .inProgress(number: 2))

        XCTAssertEqual(viewModel.currentScore.period, .inProgress(number: 2))
        XCTAssertEqual(viewModel.currentScore.gameTimeSeconds, 5, "a genuine period change is always applied in full, even though 5 < 1150 in raw seconds")
    }

    func test_forceExact_appliesEvenALowerTime_withinSamePeriod() {
        viewModel.maybeApplyClockCorrection(newTime: 500, newPeriod: .inProgress(number: 1))

        viewModel.maybeApplyClockCorrection(newTime: 100, newPeriod: .inProgress(number: 1), forceExact: true)

        XCTAssertEqual(viewModel.currentScore.gameTimeSeconds, 100, "forceExact is the operator's deliberate 'trust it now' reset and bypasses forward-only")
    }

    // MARK: - Goal-pause / resume (only the two documented triggers)

    func test_goalPause_doesNotAutoResume_whenPollJustSeesTheSamePeriodAndTimeAgain() {
        viewModel.maybeApplyClockCorrection(newTime: 500, newPeriod: .inProgress(number: 1))
        viewModel.openGoalTracker()
        XCTAssertTrue(viewModel.clockPausedForGoal)

        // Simulates a poll that simply observes the same in-progress period
        // and the same (un-advanced) time again -- must NOT resume.
        viewModel.maybeApplyClockCorrection(newTime: 500, newPeriod: .inProgress(number: 1))

        XCTAssertTrue(viewModel.clockPausedForGoal, "seeing the same period/time again must not resume the clock")
        XCTAssertFalse(viewModel.clockRunning)
    }

    func test_goalPause_autoResumes_onlyOnceTorneopalTimeAdvancesPastBaseline_inTheSamePeriod() {
        viewModel.maybeApplyClockCorrection(newTime: 500, newPeriod: .inProgress(number: 1))
        viewModel.openGoalTracker()
        XCTAssertTrue(viewModel.clockPausedForGoal)

        viewModel.maybeApplyClockCorrection(newTime: 501, newPeriod: .inProgress(number: 1))

        XCTAssertFalse(viewModel.clockPausedForGoal, "a fresh time past the pre-goal baseline, in the SAME period, is one of the two documented resume triggers")
        XCTAssertTrue(viewModel.clockRunning)
    }

    /// The test that caught the guard-always-true bug described in this
    /// file's header comment -- newTime (10) IS past the baseline (5), so
    /// before the fix this incorrectly auto-resumed the clock on a bare
    /// period change alone.
    func test_goalPause_doesNotAutoResume_onAPeriodChange_evenPastBaseline() {
        viewModel.maybeApplyClockCorrection(newTime: 5, newPeriod: .inProgress(number: 1))
        viewModel.openGoalTracker()
        XCTAssertTrue(viewModel.clockPausedForGoal)

        viewModel.maybeApplyClockCorrection(newTime: 10, newPeriod: .inProgress(number: 2))

        XCTAssertTrue(viewModel.clockPausedForGoal, "a period change is never one of the two documented resume triggers, regardless of the raw time")
        XCTAssertFalse(viewModel.clockRunning)
    }

    func test_goalPause_resumesViaOperatorResumeClock_withNoTorneopalUpdateAtAll() {
        viewModel.maybeApplyClockCorrection(newTime: 500, newPeriod: .inProgress(number: 1))
        viewModel.openGoalTracker()
        XCTAssertFalse(viewModel.clockRunning)

        viewModel.operatorResumeClock()

        XCTAssertTrue(viewModel.clockRunning, "the operator play-press is the other of the two documented resume triggers")
        // NOTE: `operatorResumeClock()` calls `startClock()` directly and,
        // unlike `maybeResumeClockAfterGoal`, does not clear
        // `clockPausedForGoal`/the baseline itself -- only the
        // Torneopal-time-past-baseline path does that. So this flag reads
        // `true` here even though the clock is now running via the OTHER
        // trigger. That appears to be a harmless staleness (nothing but
        // `maybeResumeClockAfterGoal` reads it besides a UI "paused for
        // goal" indicator, and the next goal/period cycle resets it), but
        // this session has no Android/Kotlin source alongside it to
        // confirm that's intentional parity rather than a second latent
        // bug -- documenting the current behavior here rather than
        // asserting it's correct.
        XCTAssertTrue(viewModel.clockPausedForGoal, "documents the current code's behavior -- see note above, worth double-checking against the Android source")
    }
}
