import XCTest
@testable import FloorballStreamer

/// Covers the "goal-banner retry-until-matches" row in
/// ios-phase4-swiftui-operator-ui.md's Testing Strategy table -- named
/// there as "mandatory before AC4.9 is considered met, not optional".
///
/// Drives `fetchGoalAndShowBanner(newHomeGoals:newAwayGoals:)` (now
/// internal, widened from `private` specifically as a test seam) directly
/// against a `StreamingViewModel` built over fakes
/// (`StreamingViewModelTestFactory`), scripting `FakeTorneopalClient.
/// lastGoalResults` to return a non-matching (or absent) event on early
/// attempts and a matching one later -- the exact transient-inconsistency
/// scenario this retry loop exists to paper over (Torneopal's live-score
/// endpoint and event log update independently, per this method's own doc
/// comment in StreamingViewModel.swift).
///
/// TIMING NOTE: `fetchGoalAndShowBanner`'s retry delay
/// (`configStore.goalEventMatchRetryDelaySeconds()`, clamped to 1...15) is
/// not mocked out -- there's no injectable clock/delay seam for it, and
/// adding one wasn't part of what this phase's spec asked for. Tests below
/// that exercise more than one attempt therefore take a real ~1 second
/// each (the minimum allowed delay) rather than running instantly; kept
/// deliberately to `goalEventMatchMaxAttempts = 2` per such test to bound
/// that cost.
///
/// STILL UNRUN: no Xcode/xcodebuild in this session -- see project.yml's
/// FloorballStreamerTests target comment. These are correctness assertions
/// about the ported Swift logic itself, not proof the file compiles, and
/// not proof `async` XCTest methods behave as expected in this project's
/// specific toolchain version, which nothing in this session can pin down.
@MainActor
final class StreamingViewModelGoalBannerTests: XCTestCase {
    private var tempDirectory: URL!
    private var configStore: FakeConfigurationStore!
    private var torneopalClient: FakeTorneopalClient!
    private var viewModel: StreamingViewModel!

    override func setUpWithError() throws {
        tempDirectory = FileManager.default.temporaryDirectory
            .appendingPathComponent("StreamingViewModelGoalBannerTests-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tempDirectory, withIntermediateDirectories: true)

        configStore = FakeConfigurationStore()
        configStore.torneopalEnabled = false // isolates from unrelated async period-length/clock fetches at init/pause time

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

    private func makeGoalEvent(homeGoals: Int, awayGoals: Int) -> GoalEvent {
        GoalEvent(
            scorer: Player(number: 10, name: "Test Scorer"),
            assist: nil,
            homeGoals: homeGoals,
            awayGoals: awayGoals,
            period: .inProgress(number: 1),
            gameTimeSeconds: 500,
            scoringTeam: .home
        )
    }

    func test_matchesOnFirstAttempt_showsBannerImmediately() async {
        let event = makeGoalEvent(homeGoals: 1, awayGoals: 0)
        torneopalClient.lastGoalResults = [event]

        await viewModel.fetchGoalAndShowBanner(newHomeGoals: 1, newAwayGoals: 0)

        XCTAssertEqual(viewModel.lastGoalEvent, event)
        XCTAssertTrue(viewModel.goalBannerVisible)
        XCTAssertEqual(torneopalClient.lastGoalCallCount, 1, "no retry needed when the first attempt already matches")
    }

    func test_retriesPastANilEvent_thenMatches() async {
        let event = makeGoalEvent(homeGoals: 2, awayGoals: 1)
        // First attempt: the event log hasn't caught up to the live-score
        // bump yet (nil). Second attempt: it has, and matches.
        torneopalClient.lastGoalResults = [nil, event]
        configStore.goalMatchMaxAttempts = 2
        configStore.goalMatchRetryDelaySeconds = 1

        await viewModel.fetchGoalAndShowBanner(newHomeGoals: 2, newAwayGoals: 1)

        XCTAssertEqual(viewModel.lastGoalEvent, event)
        XCTAssertTrue(viewModel.goalBannerVisible)
        XCTAssertEqual(torneopalClient.lastGoalCallCount, 2)
    }

    func test_retriesPastAStaleMismatchedEvent_thenMatches() async {
        let staleEvent = makeGoalEvent(homeGoals: 1, awayGoals: 0) // an older, already-shown goal
        let freshEvent = makeGoalEvent(homeGoals: 2, awayGoals: 0)
        torneopalClient.lastGoalResults = [staleEvent, freshEvent]
        configStore.goalMatchMaxAttempts = 2
        configStore.goalMatchRetryDelaySeconds = 1

        await viewModel.fetchGoalAndShowBanner(newHomeGoals: 2, newAwayGoals: 0)

        XCTAssertEqual(viewModel.lastGoalEvent, freshEvent, "must not settle for an event whose score doesn't match the score bump that triggered this fetch")
        XCTAssertEqual(torneopalClient.lastGoalCallCount, 2)
    }

    func test_givesUpSilently_whenItNeverMatchesWithinMaxAttempts() async {
        // Never matches (2,1) -- repeats this same stale event every attempt.
        torneopalClient.lastGoalResults = [makeGoalEvent(homeGoals: 1, awayGoals: 0)]
        configStore.goalMatchMaxAttempts = 2
        configStore.goalMatchRetryDelaySeconds = 1

        await viewModel.fetchGoalAndShowBanner(newHomeGoals: 2, newAwayGoals: 1)

        XCTAssertNil(viewModel.lastGoalEvent, "gives up silently -- the scoreboard itself is unaffected by the banner never appearing")
        XCTAssertFalse(viewModel.goalBannerVisible)
        XCTAssertEqual(torneopalClient.lastGoalCallCount, 2, "stops at the configured max attempts, no more")
    }
}
