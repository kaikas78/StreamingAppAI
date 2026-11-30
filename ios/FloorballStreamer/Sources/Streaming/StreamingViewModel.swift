import Foundation
import Combine
import CoreMedia

/// The operator console's state machine — mirrors `StreamingViewModel.kt`'s
/// behavior (not its Compose/Android-specific plumbing). This is the
/// highest-value, highest-"a naive port gets this wrong" part of Phase 4
/// per the research behind ios-phase4-swiftui-operator-ui.md: the clock
/// anti-regression correction, goal-pause/resume semantics, deferred
/// manual-mode score application, and retry-until-matches goal banners are
/// all implemented test-case-for-test-case from the documented Android
/// mechanics, not simplified away (see that spec's AC4.9).
///
/// CONCURRENCY CAVEAT: this file uses Swift structured concurrency
/// (`Task`, `async`/`await`) extensively, inside a `@MainActor`-isolated
/// class. The actor-isolation rules for unstructured `Task { }` blocks
/// created from `@MainActor` methods are subtle even with a compiler at
/// hand; with none available in this session, treat every `Task { }` body
/// here as "intended to run against this instance's state on the main
/// actor" rather than as compiler-verified — the same standing caveat this
/// project has applied to every unbuilt file since Phase 1.
@MainActor
final class StreamingViewModel: ObservableObject {
    // MARK: - Identity & connection

    @Published private(set) var game: Game
    @Published private(set) var status: StreamConnectionStatus = .idle
    @Published private(set) var isManualStop = false
    @Published private(set) var reconnectAttempt = 0
    @Published var errorMessage: String?

    /// Public so the View can bind camera preview / zoom / mic controls
    /// directly (`coordinator.previewStream`, `.zoomFactor`, `.micMuted`,
    /// `.cameraSource`) without this view model re-publishing duplicates.
    let coordinator: StreamingCoordinator

    /// Read fresh from `configStore` on every access rather than cached,
    /// matching `GameSelectionViewModel.onAppear()`'s own "re-read the same
    /// setting, no live-update mechanism" pattern (see that file). Lets
    /// `StreamingView` branch its manual-vs-Torneopal UI (which controls
    /// show, whether ⚽/⚠️ open a picker or trigger a catch-up poll) without
    /// this view model re-publishing a duplicate of a setting Settings
    /// already owns.
    var isTorneopalEnabled: Bool { configStore.isTorneopalEnabled() }

    // MARK: - Score & clock

    @Published private(set) var currentScore = Score(homeGoals: 0, awayGoals: 0, period: .notStarted, gameTimeSeconds: 0, fetchedAt: 0)
    @Published var manualScoreOverrideEnabled = false
    @Published var manualClockOverrideEnabled = false
    @Published private(set) var clockRunning = false
    @Published private(set) var clockPausedForGoal = false
    @Published var maxRoundTimeSeconds: Int
    @Published var roundDisplayVisible: Bool
    @Published var clockVisible: Bool
    @Published var showTotalGameClock: Bool
    private var clockOperatorPaused = false
    private var goalPauseBaselineSeconds: Int?
    /// The period `currentScore.period` was in when `openGoalTracker()`
    /// captured the baseline above. BUG FOUND VIA TDD (Phase 4's mandatory
    /// goal-pause/resume unit tests, see StreamingViewModelClockTests.swift):
    /// `maybeResumeClockAfterGoal` used to compare `newPeriod` against
    /// `currentScore.period` directly, but by the time it runs,
    /// `maybeApplyClockCorrection` has ALREADY written `newPeriod` into
    /// `currentScore.period` via `setScore` -- making `newPeriod ==
    /// currentScore.period` true on every call, period-change or not. That
    /// silently defeated the "only within the SAME period" half of this
    /// method's own doc comment: a period change arriving while paused for
    /// a goal, with a raw time past the baseline, would incorrectly
    /// auto-resume the clock. Comparing against this separately-captured,
    /// never-mutated-by-setScore snapshot instead of `currentScore.period`
    /// fixes that.
    private var goalPauseBaselinePeriod: Period?

    // MARK: - Scoreboard appearance / position

    @Published var scoreboardBgColor: String
    @Published var scoreboardTextColor: String
    @Published var scoreClockBgColor: String
    @Published private(set) var scoreboardNormX: Float = 0.02
    @Published private(set) var scoreboardNormY: Float = 0.02
    @Published var scoreboardExpanded = false
    @Published var editingTeamIsHome: Bool?

    // MARK: - Advertisements

    @Published private(set) var availableAds: [Advertisement] = []
    @Published private(set) var selectedAd: Advertisement?
    @Published private(set) var adVisible = false
    @Published private(set) var adRotationActive = false

    // MARK: - Goal banner / tracker

    @Published private(set) var lastGoalEvent: GoalEvent?
    @Published private(set) var goalBannerVisible = false
    @Published var goalNotificationEnabled: Bool
    @Published var goalBannerBgColor: String
    @Published var goalBannerTextColor: String
    @Published var goalBannerDurationMs: Int
    @Published var goalTrackerExpanded = false
    @Published private(set) var goalSelectionStep: GoalSelectionStep = .idle
    @Published private(set) var pendingGoalScorer: Player?
    @Published private(set) var goalPollActive = false
    private var pendingGoalIsHome: Bool?
    private var pendingScoreIsHome: Bool?

    // MARK: - Penalty banner / tracker

    @Published private(set) var lastPenaltyEvent: PenaltyEvent?
    @Published private(set) var penaltyBannerVisible = false
    @Published var penaltyNotificationEnabled: Bool
    @Published var penaltyTrackerExpanded = false
    private var lastAutoNotifiedPenaltyEventId: String?

    // MARK: - Rosters

    @Published private(set) var homeRoster: [Player] = []
    @Published private(set) var awayRoster: [Player] = []

    // MARK: - Instant Replay (Track B — real implementation. See
    // specs/features/ios-phase4-swiftui-operator-ui.md's Track B section,
    // and ReplayBuffer.swift/ReplayFrameRetiming.swift/ReplayStore.swift's
    // headers for the confidence/risk caveats this whole feature rests on.
    // Never compiled or run against a real camera/encoder.)

    @Published private(set) var isReplaying = false
    @Published private(set) var replayProgress: Float = 0
    /// True while a replay (a single clip, or an in-progress "play all"/
    /// "play period" queue) is running — distinct from `isReplaying`
    /// itself so a multi-clip queue reads as "busy" for the whole queue,
    /// not just the individual clip currently on screen. Mirrors
    /// `StreamingUiState.replayJobActive` on Android exactly, including
    /// its role as the replay button's toggle condition
    /// (`onReplayButtonPressed` below).
    @Published private(set) var replayJobActive = false
    /// Whole seconds left before a delayed goal replay starts, or nil when
    /// no replay is waiting. `replayJobActive` is already true during the
    /// wait, so tapping the replay button cancels it. Mirrors
    /// `StreamingUiState.replayStartsInSeconds` on Android.
    @Published private(set) var replayStartsInSeconds: Int?
    /// True while the "stop replay and return to live?" confirmation is
    /// shown — opened by tapping the replay button during an active replay,
    /// closed automatically if the replay ends first. Mirrors
    /// `StreamingUiState.stopReplayConfirmationVisible` on Android.
    @Published private(set) var stopReplayConfirmationVisible = false
    @Published private(set) var savedReplays: [SavedReplay] = []
    @Published var savedReplaysExpanded = false

    // MARK: - Private

    private let torneopalClient: TorneopalClientProtocol
    private let configStore: ConfigurationStore
    private let dataApiClient: YouTubeDataApiClient
    private let adsViewModel: AdvertisementsViewModel
    private var cancellables = Set<AnyCancellable>()

    private var scoreSyncTask: Task<Void, Never>?
    private var clockTask: Task<Void, Never>?
    private var connectionTimeoutTask: Task<Void, Never>?
    private var reconnectTask: Task<Void, Never>?
    private var goLiveTask: Task<Void, Never>?
    private var goalPollTask: Task<Void, Never>?
    private var adRotationTask: Task<Void, Never>?
    private var replayTask: Task<Void, Never>?

    /// Raw-frame ring buffer fed by every `coordinator.onVideoFrameCaptured`
    /// call (wired in `init` below) — see its own header for the
    /// architectural difference from Android's encoded-packet buffer.
    private let replayBuffer = ReplayBuffer()
    private let replayStore: ReplayStoring

    /// Set when the operator presses the replay button again while a
    /// replay is already showing — checked once per frame in
    /// `playFramesLiveInternal`'s publish loop (so a stop lands within
    /// about one video frame) and once per clip in `playReplayQueue` (so a
    /// queue stops between clips too). Reset at the start of every fresh
    /// `triggerReplay`/`playSavedReplay`/`playReplayQueue` call. Mirrors
    /// `stopReplayRequested` in StreamingViewModel.kt — that one is
    /// `@Volatile` because Kotlin coroutines legitimately check it from a
    /// different dispatcher than the one that sets it; this class is
    /// `@MainActor`-isolated and every read/write of this property happens
    /// from `@MainActor` code (unlike `ReplayBuffer.isPaused`, which is
    /// deliberately read from a non-main-actor capture callback — see that
    /// property's own comment), so a plain `Bool` is safe here without an
    /// equivalent caveat.
    private var stopReplayRequested = false

    /// Bumped every time a new `replayTask` starts. A superseded task is
    /// only cancelled and its `defer` runs later — after the new task has
    /// already set `replayJobActive` — so each task clears that flag only
    /// if it is still the newest. Matters most for a delayed goal replay
    /// being replaced mid-wait. Mirrors `replayJobGeneration` in
    /// StreamingViewModel.kt.
    private var replayJobGeneration = 0

    // Constants mirrored from StreamingViewModel.kt.
    private static let reconnectInitialDelayMs: UInt64 = 3_000
    private static let reconnectMaxDelayMs: UInt64 = 30_000
    private static let connectionTimeoutMs: UInt64 = 20_000
    private static let liveTransitionInitialDelayMs: UInt64 = 5_000
    private static let liveTransitionMaxAttempts = 6
    private static let adRotationCheckIntervalMs: UInt64 = 1_000
    private static let rtmpIngestUrl = "rtmp://a.rtmp.youtube.com/live2"
    /// One frame at 30fps, in microseconds — mirrors StreamingViewModel.kt's
    /// `ONE_FRAME_US` local constant in `playPacketsLiveInternal`.
    private static let oneFrameUs: Int64 = 33_333

    /// `replayStore` defaults to a real `ReplayStore()` (writing to the
    /// app's Documents directory) so every existing call site
    /// (`StreamingView.swift`'s `StreamingViewModel(...)` construction)
    /// needs no edit — mirrors this initializer's existing
    /// `StreamingCoordinator`-is-always-passed-explicitly-but-others-
    /// aren't asymmetry; tests inject a fake instead (see
    /// `StreamingViewModelTestFactory`).
    init(game: Game, coordinator: StreamingCoordinator, torneopalClient: TorneopalClientProtocol, configStore: ConfigurationStore, dataApiClient: YouTubeDataApiClient, adsViewModel: AdvertisementsViewModel, replayStore: ReplayStoring = ReplayStore()) {
        self.game = game
        self.coordinator = coordinator
        self.torneopalClient = torneopalClient
        self.configStore = configStore
        self.dataApiClient = dataApiClient
        self.adsViewModel = adsViewModel
        self.replayStore = replayStore

        maxRoundTimeSeconds = configStore.maxRoundTimeMinutes() * 60
        roundDisplayVisible = configStore.isRoundDisplayVisible()
        clockVisible = configStore.isClockVisible()
        showTotalGameClock = configStore.isTotalGameClockDisplayEnabled()
        scoreboardBgColor = configStore.scoreboardBgColor()
        scoreboardTextColor = configStore.scoreboardTextColor()
        scoreClockBgColor = configStore.scoreClockBgColor()
        goalNotificationEnabled = configStore.isGoalNotificationEnabled()
        goalBannerBgColor = configStore.goalBannerBgColor()
        goalBannerTextColor = configStore.goalBannerTextColor()
        goalBannerDurationMs = configStore.goalBannerDurationSeconds().clamped(to: 5...20) * 1000
        penaltyNotificationEnabled = configStore.isPenaltyNotificationEnabled()

        coordinator.$status
            .receive(on: DispatchQueue.main)
            .sink { [weak self] newStatus in self?.handleConnectionStatus(newStatus) }
            .store(in: &cancellables)

        adsViewModel.$ads
            .receive(on: DispatchQueue.main)
            .sink { [weak self] ads in self?.availableAds = ads }
            .store(in: &cancellables)

        // Fresh game — any replays saved by a previous game (or a previous
        // run of the app, since ReplayStore's default persists to the real
        // Documents directory like AdvertisementStore) shouldn't linger in
        // this one's Saved Replays panel. Mirrors StreamingViewModel.kt's
        // identical comment in its own setGame flow.
        replayStore.clearAll()
        // Feeds every raw captured video frame into the ring buffer — see
        // ReplayBuffer.swift's header for why this taps RAW frames rather
        // than encoded packets. Wired here (rather than left for
        // `startStream()`) so buffering starts as soon as the always-on
        // preview does, matching Android's buffer, which likewise fills
        // continuously once capture begins, live or not.
        coordinator.onVideoFrameCaptured = { [weak self] sampleBuffer in
            self?.replayBuffer.add(sampleBuffer)
        }

        loadRostersFromCsv()
        coordinator.startPreview()
        if configStore.isTorneopalEnabled() {
            Task { await self.fetchPeriodLength() }
        }
    }

    func onDisappear() {
        scoreSyncTask?.cancel()
        clockTask?.cancel()
        connectionTimeoutTask?.cancel()
        reconnectTask?.cancel()
        goLiveTask?.cancel()
        goalPollTask?.cancel()
        adRotationTask?.cancel()
        coordinator.stopStream()
    }

    // MARK: - Start / stop / reconnect (AC4.7)

    func startStream() {
        guard let streamKey = configStore.youTubeStreamKey(), !streamKey.isEmpty else {
            errorMessage = "No stream key configured — set it in Settings."
            return
        }
        isManualStop = false
        reconnectAttempt = 0
        coordinator.startStream(url: Self.rtmpIngestUrl, streamKey: streamKey)
        armConnectionTimeoutWatchdog()
    }

    func stopStream() {
        isManualStop = true
        reconnectTask?.cancel()
        goLiveTask?.cancel()
        connectionTimeoutTask?.cancel()
        scoreSyncTask?.cancel()
        stopClock()
        // Instant Replay cleanup — mirrors StreamingViewModel.kt's
        // stopStream() cleanup block exactly (cancel job, reset flags,
        // clear the buffer so stale frames from this session never bleed
        // into the next one).
        replayTask?.cancel()
        replayTask = nil
        stopReplayRequested = false
        replayBuffer.setPaused(false)
        replayBuffer.clear()
        isReplaying = false
        replayProgress = 0
        replayJobActive = false
        replayStartsInSeconds = nil
        stopReplayConfirmationVisible = false
        coordinator.stopStream()
        coordinator.startPreview() // resume idle preview, matching Android's "camera preview restarts" behavior
    }

    private func handleConnectionStatus(_ newStatus: StreamConnectionStatus) {
        status = newStatus
        switch newStatus {
        case .live:
            connectionTimeoutTask?.cancel()
            reconnectTask?.cancel()
            reconnectAttempt = 0
            armGoLiveTransition()
            if configStore.isTorneopalEnabled() {
                startScoreSync()
            }
        case .error(let message):
            errorMessage = message
            if !isManualStop { scheduleReconnect() }
        case .stopped:
            if !isManualStop { scheduleReconnect() }
        case .connecting, .idle:
            break
        }
    }

    private func armConnectionTimeoutWatchdog() {
        connectionTimeoutTask?.cancel()
        connectionTimeoutTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: Self.connectionTimeoutMs * 1_000_000)
            guard let self, !Task.isCancelled else { return }
            guard case .connecting = self.status else { return }
            self.errorMessage = "Connection timed out. Check your stream key is correct and that your YouTube live stream is active in YouTube Studio."
            self.coordinator.stopStream()
            if !self.isManualStop { self.scheduleReconnect() }
        }
    }

    private func scheduleReconnect() {
        reconnectTask?.cancel()
        reconnectAttempt += 1
        let exponent = min(max(0, reconnectAttempt - 1), 10)
        let delayMs = min(Self.reconnectInitialDelayMs * UInt64(1 << exponent), Self.reconnectMaxDelayMs)
        status = .connecting // show Connecting immediately, matching Android — the delay isn't visible as "Error"/"Stopped"
        reconnectTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: delayMs * 1_000_000)
            guard let self, !Task.isCancelled, !self.isManualStop else { return }
            self.startStream()
        }
    }

    // MARK: - YouTube "Go Live" auto-transition

    private func armGoLiveTransition() {
        goLiveTask?.cancel()
        guard let broadcastId = configStore.youTubeBroadcastId(), !broadcastId.isEmpty else { return }
        goLiveTask = Task { [weak self] in
            guard let self else { return }
            try? await Task.sleep(nanoseconds: Self.liveTransitionInitialDelayMs * 1_000_000)
            var delayMs = Self.liveTransitionInitialDelayMs
            var refreshedTokenOnce = false
            for attempt in 1...Self.liveTransitionMaxAttempts {
                if Task.isCancelled { return }
                do {
                    try await self.dataApiClient.transitionBroadcastToLive(accessToken: self.configStore.youTubeAccessToken(), broadcastId: broadcastId)
                    return
                } catch {
                    if !refreshedTokenOnce {
                        refreshedTokenOnce = true
                        if let refreshed = try? await YouTubeOAuthClient().refreshAccessToken(refreshToken: self.configStore.youTubeRefreshToken(), clientId: self.configStore.youTubeOAuthClientId()) {
                            self.configStore.saveYouTubeAccessToken(refreshed)
                        }
                    }
                    if attempt == Self.liveTransitionMaxAttempts {
                        self.errorMessage = "Stream is live on YouTube but the broadcast didn't switch to \"Live\" automatically. Go live manually in YouTube Studio."
                        return
                    }
                    try? await Task.sleep(nanoseconds: delayMs * 1_000_000)
                    delayMs = min(delayMs * 2, 20_000)
                }
            }
        }
    }

    // MARK: - Score sync (AC4.9)

    private func startScoreSync() {
        scoreSyncTask?.cancel()
        scoreSyncTask = Task { [weak self] in
            guard let self else { return }
            while !Task.isCancelled {
                await self.pollScoreOnce()
                let interval = self.configStore.eventPollIntervalSeconds().clamped(to: 10...120)
                try? await Task.sleep(nanoseconds: UInt64(interval) * 1_000_000_000)
            }
        }
    }

    private func pollScoreOnce() async {
        guard let teamId = configStore.torneopalTeamId(), !teamId.isEmpty else { return }
        guard let score = try? await torneopalClient.liveScore(gameId: game.id.value, teamId: teamId) else { return }

        let previousHome = currentScore.homeGoals
        let previousAway = currentScore.awayGoals

        if !manualScoreOverrideEnabled {
            let scoreIncreased = score.homeGoals > previousHome || score.awayGoals > previousAway
            setScore(homeGoals: score.homeGoals, awayGoals: score.awayGoals)
            if scoreIncreased {
                await fetchGoalAndShowBanner(newHomeGoals: score.homeGoals, newAwayGoals: score.awayGoals)
            }
        }

        if !manualClockOverrideEnabled {
            maybeApplyClockCorrection(newTime: score.gameTimeSeconds, newPeriod: score.period)
        }

        if configStore.isPenaltyNotificationEnabled() {
            await checkForNewPenalty()
        }

        pushScoreboardOverlay()
    }

    /// Retries the full match-event-log fetch until it matches the score
    /// already shown — Torneopal's live-score endpoint and event log
    /// update independently and can be transiently inconsistent. Silently
    /// skipped (scoreboard itself unaffected) if it never matches within
    /// the configured attempts.
    func fetchGoalAndShowBanner(newHomeGoals: Int, newAwayGoals: Int) async {
        let maxAttempts = configStore.goalEventMatchMaxAttempts().clamped(to: 1...10)
        let delaySeconds = configStore.goalEventMatchRetryDelaySeconds().clamped(to: 1...15)
        for attempt in 1...maxAttempts {
            if let event = try? await torneopalClient.lastGoal(gameId: game.id.value), let event,
               event.homeGoals == newHomeGoals, event.awayGoals == newAwayGoals {
                showGoalBanner(event)
                return
            }
            if attempt < maxAttempts {
                try? await Task.sleep(nanoseconds: UInt64(delaySeconds) * 1_000_000_000)
            }
        }
    }

    private func checkForNewPenalty() async {
        guard let event = try? await torneopalClient.lastPenalty(gameId: game.id.value), let event else { return }
        guard event.eventId != lastAutoNotifiedPenaltyEventId else { return }
        // First check after setGame() only seeds the baseline silently —
        // never shows a banner for a pre-existing penalty, matching Android.
        let isFirstCheck = lastAutoNotifiedPenaltyEventId == nil
        lastAutoNotifiedPenaltyEventId = event.eventId
        guard !isFirstCheck else { return }
        showPenaltyBanner(event)
    }

    /// On-demand penalty fetch (⚠️ button, Torneopal mode).
    func fetchLastPenaltyOnDemand() {
        Task { [weak self] in
            guard let self, let event = try? await self.torneopalClient.lastPenalty(gameId: self.game.id.value), let event else { return }
            self.lastAutoNotifiedPenaltyEventId = event.eventId
            self.showPenaltyBanner(event)
        }
    }

    /// ⚽-button catch-up poll under Torneopal (auto or manual-score-override):
    /// does NOT open the manual picker — starts a bounded background poll
    /// watching for the score to move past the pre-goal baseline, then
    /// fetches the real scorer/assist. Tapping ⚽ again while active cancels
    /// the poll (not the clock pause).
    func toggleGoalDetailPoll() {
        if goalPollActive {
            goalPollTask?.cancel()
            goalPollActive = false
            return
        }

        // Same "a goal just happened" operator intent as the normal goal
        // tracker, so trigger the instant replay the same way it does.
        // Mirrors StreamingViewModel.kt's identical comment/behavior at
        // this exact call site.
        triggerGoalReplay()

        guard let teamId = configStore.torneopalTeamId(), !teamId.isEmpty else { return }
        goalPollActive = true
        let baselineHome = currentScore.homeGoals
        let baselineAway = currentScore.awayGoals
        let maxAttempts = configStore.goalPollMaxAttempts().clamped(to: 1...120)
        let interval = configStore.goalPollIntervalSeconds().clamped(to: 1...30)
        goalPollTask = Task { [weak self] in
            guard let self else { return }
            for _ in 1...maxAttempts {
                if Task.isCancelled { return }
                if let score = try? await self.torneopalClient.liveScore(gameId: self.game.id.value, teamId: teamId),
                   score.homeGoals > baselineHome || score.awayGoals > baselineAway {
                    self.setScore(homeGoals: score.homeGoals, awayGoals: score.awayGoals)
                    await self.fetchGoalAndShowBanner(newHomeGoals: score.homeGoals, newAwayGoals: score.awayGoals)
                    self.goalPollActive = false
                    return
                }
                try? await Task.sleep(nanoseconds: UInt64(interval) * 1_000_000_000)
            }
            self.goalPollActive = false
        }
    }

    // MARK: - Clock mechanics (AC4.9)

    func startClock() {
        guard !clockRunning else { return }
        clockRunning = true
        clockOperatorPaused = false
        applyPendingGoalIfNeeded() // manual-mode deferred score application
        clockTask?.cancel()
        clockTask = Task { [weak self] in
            while let self, !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 1_000_000_000)
                guard !Task.isCancelled else { return }
                await MainActor.run { self.tickClock() }
            }
        }
    }

    func operatorPauseClock() {
        clockOperatorPaused = true
        stopClock()
    }

    func operatorResumeClock() {
        startClock()
    }

    private func stopClock() {
        clockRunning = false
        clockTask?.cancel()
        clockTask = nil
        if configStore.isTorneopalEnabled() && !manualClockOverrideEnabled {
            Task { [weak self] in await self?.correctClockNowFromTorneopal() }
        }
    }

    private func tickClock() {
        guard clockRunning else { return }
        let next = currentScore.gameTimeSeconds + 1
        setScore(gameTimeSeconds: min(next, maxRoundTimeSeconds))
        if next >= maxRoundTimeSeconds {
            stopClock()
        }
        pushScoreboardOverlay()
    }

    private func correctClockNowFromTorneopal() async {
        guard let teamId = configStore.torneopalTeamId(), !teamId.isEmpty else { return }
        guard let score = try? await torneopalClient.liveScore(gameId: game.id.value, teamId: teamId) else { return }
        maybeApplyClockCorrection(newTime: score.gameTimeSeconds, newPeriod: score.period)
        pushScoreboardOverlay()
    }

    /// Forward-only within a period (a lower Torneopal time is ignored —
    /// its own feed can lag several seconds); a correction is only ever
    /// taken forward, EXCEPT on a genuine period change (always applied in
    /// full) or when `forceExact` is set (operator explicitly turning
    /// manual-clock-override back off — a deliberate "trust it now" reset).
    func maybeApplyClockCorrection(newTime: Int, newPeriod: Period, forceExact: Bool = false) {
        let periodChanged = newPeriod != currentScore.period
        if forceExact || periodChanged {
            setScore(period: newPeriod, gameTimeSeconds: newTime)
        } else if newTime > currentScore.gameTimeSeconds {
            setScore(gameTimeSeconds: newTime)
        }
        maybeResumeClockAfterGoal(newTime: newTime, newPeriod: newPeriod)
    }

    /// The clock, once paused for a goal, is ONLY resumable two ways: an
    /// operator play-press, or noticing a FRESH Torneopal time (not the
    /// possibly-ignored corrected value above — the raw feed) in the SAME
    /// period that has advanced past the pre-goal baseline. Nothing else
    /// auto-resumes it — not a poll simply seeing `InProgress` again.
    private func maybeResumeClockAfterGoal(newTime: Int, newPeriod: Period) {
        guard clockPausedForGoal, let baseline = goalPauseBaselineSeconds, let baselinePeriod = goalPauseBaselinePeriod else { return }
        guard newPeriod == baselinePeriod, newTime > baseline else { return }
        clockPausedForGoal = false
        goalPauseBaselineSeconds = nil
        goalPauseBaselinePeriod = nil
        startClock()
    }

    func setClockTime(totalSeconds: Int) {
        // Rolls over into subsequent periods if beyond the current era's
        // length, matching Android (does not clamp).
        var remaining = totalSeconds
        var periodNumber = currentPeriodNumber()
        while remaining >= maxRoundTimeSeconds && maxRoundTimeSeconds > 0 {
            remaining -= maxRoundTimeSeconds
            periodNumber += 1
        }
        setScore(period: .inProgress(number: periodNumber), gameTimeSeconds: remaining)
        pushScoreboardOverlay()
    }

    func setEraLengthMinutes(_ minutes: Int) {
        let clamped = minutes.clamped(to: 1...90)
        maxRoundTimeSeconds = clamped * 60
        configStore.saveMaxRoundTimeMinutes(clamped.clamped(to: 10...25))
        pushScoreboardOverlay()
    }

    private func currentPeriodNumber() -> Int {
        if case .inProgress(let number) = currentScore.period { return number }
        return 1
    }

    private func fetchPeriodLength() async {
        guard let teamId = configStore.torneopalTeamId(), !teamId.isEmpty else { return }
        _ = teamId // periodLengthSeconds takes only gameId, kept for readability
        guard let seconds = try? await torneopalClient.periodLengthSeconds(gameId: game.id.value), let seconds, seconds > 0 else { return }
        maxRoundTimeSeconds = seconds
        configStore.saveMaxRoundTimeMinutes((seconds / 60).clamped(to: 10...25))
    }

    // MARK: - Goal tracking (manual entry, Torneopal disabled)

    func openGoalTracker() {
        goalPauseBaselineSeconds = currentScore.gameTimeSeconds
        goalPauseBaselinePeriod = currentScore.period
        clockPausedForGoal = true
        stopClock()
        goalTrackerExpanded = true

        // Auto-start an instant replay the moment the goal panel opens, if
        // the operator has enabled it in Overlay Settings. Re-read the
        // setting fresh on every open (rather than caching it) so a change
        // made mid-game takes effect immediately. Mirrors
        // StreamingViewModel.kt's identical comment/behavior at this exact
        // call site.
        triggerGoalReplay()
    }

    func startManualGoalEntry(isHome: Bool) {
        pendingGoalIsHome = isHome
        goalSelectionStep = .selectingScorer
    }

    func selectScorer(_ player: Player?) {
        pendingGoalScorer = player ?? Player(number: 0, name: "?")
        goalSelectionStep = .selectingPasser
    }

    /// Shows the banner immediately (with player info), but per AC4.9 the
    /// score itself stays PENDING until the clock next restarts —
    /// `applyPendingGoalIfNeeded()`, called from `startClock()`.
    func selectPasserAndSubmit(_ assist: Player?) {
        guard let isHome = pendingGoalIsHome, let scorer = pendingGoalScorer else { return }
        let newHome = currentScore.homeGoals + (isHome ? 1 : 0)
        let newAway = currentScore.awayGoals + (isHome ? 0 : 1)
        let event = GoalEvent(scorer: scorer, assist: assist, homeGoals: newHome, awayGoals: newAway, period: currentScore.period, gameTimeSeconds: currentScore.gameTimeSeconds, scoringTeam: isHome ? .home : .away)
        pendingScoreIsHome = isHome
        showGoalBanner(event)
        cancelGoalEntry()
    }

    func cancelGoalEntry() {
        goalSelectionStep = .idle
        pendingGoalScorer = nil
        pendingGoalIsHome = nil
        goalTrackerExpanded = false
    }

    private func applyPendingGoalIfNeeded() {
        guard let isHome = pendingScoreIsHome else { return }
        if isHome {
            setScore(homeGoals: currentScore.homeGoals + 1)
        } else {
            setScore(awayGoals: currentScore.awayGoals + 1)
        }
        pendingScoreIsHome = nil
        pushScoreboardOverlay()
    }

    func openPenaltyTracker() {
        penaltyTrackerExpanded = true
    }

    /// Single-step, one player, no passer — a penalty involves only one player.
    func submitManualPenalty(isHome: Bool, player: Player) {
        let event = PenaltyEvent(player: player, reasonCode: "", reasonText: "", penalizedTeam: isHome ? .home : .away, period: currentScore.period, gameTimeSeconds: currentScore.gameTimeSeconds)
        showPenaltyBanner(event)
        penaltyTrackerExpanded = false
    }

    /// Manual score adjustment (+/- buttons). Treated as LOCAL state only
    /// for Track A — see ios-phase4-swiftui-operator-ui.md's Proposed
    /// Change #3 on why a guessed Torneopal write call would have no
    /// evidentiary basis.
    func adjustScore(homeDelta: Int = 0, awayDelta: Int = 0) {
        setScore(homeGoals: max(0, currentScore.homeGoals + homeDelta), awayGoals: max(0, currentScore.awayGoals + awayDelta))
        pushScoreboardOverlay()
    }

    private func showGoalBanner(_ event: GoalEvent) {
        lastGoalEvent = event
        guard goalNotificationEnabled else { return }
        goalBannerVisible = true
        coordinator.updateGoalBanner(event, scoringTeamShortName: shortName(for: event.scoringTeam))
        let durationMs = goalBannerDurationMs
        Task { [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(durationMs) * 1_000_000)
            self?.goalBannerVisible = false
            self?.coordinator.updateGoalBanner(nil)
        }
    }

    private func showPenaltyBanner(_ event: PenaltyEvent) {
        lastPenaltyEvent = event
        guard penaltyNotificationEnabled else { return }
        penaltyBannerVisible = true
        coordinator.updatePenaltyBanner(event, penalizedTeamShortName: shortName(for: event.penalizedTeam))
        let durationMs = goalBannerDurationMs // penalty reuses the goal banner's duration, matching Android
        Task { [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(durationMs) * 1_000_000)
            self?.penaltyBannerVisible = false
            self?.coordinator.updatePenaltyBanner(nil)
        }
    }

    private func shortName(for side: MatchTeamSide?) -> String? {
        switch side {
        case .home: return game.homeTeam.shortName
        case .away: return game.awayTeam.shortName
        case nil: return nil
        }
    }

    // MARK: - Advertisements (AC4.10)

    func showAd(_ ad: Advertisement?) {
        selectedAd = ad
        adVisible = ad != nil
        coordinator.updateAdvertisement(ad)
    }

    func toggleSelectedAdVisible() {
        adVisible.toggle()
        coordinator.updateAdvertisement(adVisible ? selectedAd : nil)
    }

    func toggleAdRotation() {
        if adRotationActive {
            adRotationTask?.cancel()
            adRotationActive = false
            return
        }
        guard availableAds.filter({ $0.includeInRotation }).count >= 2 else { return }
        adRotationActive = true
        adRotationTask = Task { [weak self] in
            guard let self else { return }
            var index = 0
            var elapsedMs: UInt64 = 0
            while !Task.isCancelled {
                let eligible = self.availableAds.filter { $0.includeInRotation }
                let config = self.configStore.defaultOverlayConfig()
                guard config.advertisementsEnabled, eligible.count >= 2 else {
                    self.adRotationActive = false
                    return
                }
                let intervalMs = UInt64(config.adRotationIntervalSeconds.clamped(to: 1...3600)) * 1_000
                if elapsedMs >= intervalMs {
                    index = (index + 1) % eligible.count
                    self.showAd(eligible[index])
                    elapsedMs = 0
                }
                try? await Task.sleep(nanoseconds: Self.adRotationCheckIntervalMs * 1_000_000)
                elapsedMs += Self.adRotationCheckIntervalMs
            }
        }
    }

    // MARK: - Live scoreboard editing (AC4.7-adjacent, §5h in the research)

    func updateScoreboardPosition(normX: Float, normY: Float) {
        scoreboardNormX = normX
        scoreboardNormY = normY
        coordinator.updateScoreboardPosition(normX: normX, normY: normY)
    }

    func updateTeamName(isHome: Bool, name: String, shortName: String) {
        let resolved = shortName.trimmingCharacters(in: .whitespaces).isEmpty ? String(name.trimmingCharacters(in: .whitespaces).prefix(8)) : shortName
        applyTeamUpdate(isHome: isHome) { Team(id: $0.id, name: name, shortName: resolved, logoUri: $0.logoUri, bgColorHex: $0.bgColorHex) }
    }

    func updateTeamColor(isHome: Bool, hex: String) {
        applyTeamUpdate(isHome: isHome) { Team(id: $0.id, name: $0.name, shortName: $0.shortName, logoUri: $0.logoUri, bgColorHex: hex) }
    }

    func updateTeamLogo(isHome: Bool, logoPath: String) {
        applyTeamUpdate(isHome: isHome) { Team(id: $0.id, name: $0.name, shortName: $0.shortName, logoUri: logoPath, bgColorHex: $0.bgColorHex) }
    }

    /// Swaps in an entirely different saved team — the only edit path that
    /// also changes the roster mid-stream (so the goal-scorer picker stays
    /// consistent), matching Android's "Team-name-edit dialog" pick-a-
    /// saved-team option.
    func swapTeam(isHome: Bool, savedTeam: SavedTeam) {
        applyTeamUpdate(isHome: isHome) { _ in
            Team(id: TeamId(value: savedTeam.id), name: savedTeam.name, shortName: savedTeam.shortName, logoUri: savedTeam.logoUri, bgColorHex: savedTeam.bgColorHex.isEmpty ? nil : savedTeam.bgColorHex)
        }
        if isHome { homeRoster = Self.parseRosterCsv(savedTeam.rosterCsv) } else { awayRoster = Self.parseRosterCsv(savedTeam.rosterCsv) }
    }

    func updateScoreClockColor(_ hex: String) {
        scoreClockBgColor = hex
        pushScoreboardOverlay()
    }

    private func applyTeamUpdate(isHome: Bool, _ transform: (Team) -> Team) {
        if isHome {
            game = game.withHomeTeam(transform(game.homeTeam))
        } else {
            game = game.withAwayTeam(transform(game.awayTeam))
        }
        pushScoreboardOverlay()
    }

    // MARK: - Overlay push

    private func pushScoreboardOverlay() {
        let state = ScoreboardState(
            homeTeam: game.homeTeam,
            awayTeam: game.awayTeam,
            score: currentScore,
            currentAdIndex: 0,
            ads: availableAds,
            roundDisplayVisible: roundDisplayVisible,
            clockVisible: clockVisible,
            showTotalGameClock: showTotalGameClock,
            maxRoundTimeSeconds: maxRoundTimeSeconds,
            bgColorHex: scoreboardBgColor,
            textColorHex: scoreboardTextColor,
            scoreClockBgColorHex: scoreClockBgColor.isEmpty ? nil : scoreClockBgColor
        )
        coordinator.updateScoreboard(state)
    }

    private func setScore(homeGoals: Int? = nil, awayGoals: Int? = nil, period: Period? = nil, gameTimeSeconds: Int? = nil) {
        currentScore = Score(
            homeGoals: homeGoals ?? currentScore.homeGoals,
            awayGoals: awayGoals ?? currentScore.awayGoals,
            period: period ?? currentScore.period,
            gameTimeSeconds: gameTimeSeconds ?? currentScore.gameTimeSeconds,
            fetchedAt: Int64(Date().timeIntervalSince1970 * 1000)
        )
    }

    // MARK: - Rosters

    private func loadRostersFromCsv() {
        homeRoster = Self.parseRosterCsv(configStore.homeTeamRosterCsv())
        awayRoster = Self.parseRosterCsv(configStore.awayTeamRosterCsv())
    }

    private static func parseRosterCsv(_ csv: String) -> [Player] {
        csv.split(separator: "\n").compactMap { line in
            let parts = line.split(separator: ",", maxSplits: 1)
            guard parts.count == 2, let number = Int(parts[0].trimmingCharacters(in: .whitespaces)) else { return nil }
            return Player(number: number, name: String(parts[1]).trimmingCharacters(in: .whitespaces))
        }
    }

    // MARK: - Instant Replay (Track B — real implementation)
    //
    // Structurally mirrors StreamingViewModel.kt's replay section
    // (onReplayButtonPressed through saveReplayToFile) with the mechanism
    // swapped for HaishinKit's raw-frame/detach-camera model — see
    // ReplayBuffer.swift's ARCHITECTURAL DIFFERENCE note for why. Never
    // compiled or run.

    /// Read fresh from `configStore` on every access — same pattern as
    /// `isTorneopalEnabled` above.
    var replayDurationSeconds: Int { configStore.replayDurationSeconds() }

    /// Bound to the main replay button: starts a fresh instant replay, or —
    /// while a replay (single clip, an in-progress "play all"/"play period"
    /// queue, or a delayed goal replay counting down) is active — asks for
    /// confirmation before stopping it and returning to live. The replay
    /// keeps playing while the question is open. Mirrors
    /// `onReplayButtonPressed` in StreamingViewModel.kt.
    func onReplayButtonPressed() {
        if replayJobActive {
            stopReplayConfirmationVisible = true
        } else {
            triggerReplay()
        }
    }

    /// "Stop replay" in the confirmation opened by `onReplayButtonPressed`.
    func confirmStopReplay() {
        stopReplayConfirmationVisible = false
        stopReplayAndReturnToLive()
    }

    /// "Keep playing" / dismiss — the replay just continues.
    func dismissStopReplayConfirmation() {
        stopReplayConfirmationVisible = false
    }

    /// Stops any in-progress replay and hands control back to the live
    /// feed as soon as possible, without waiting for the current clip or
    /// the rest of a queue to finish. No-op if nothing is currently
    /// replaying. Mirrors `stopReplayAndReturnToLive` in
    /// StreamingViewModel.kt.
    func stopReplayAndReturnToLive() {
        guard replayJobActive else { return }
        stopReplayRequested = true
    }

    /// Takes a snapshot of the last `replayDurationSeconds` from the ring
    /// buffer, detaches the live camera, and republishes the buffered
    /// frames with timestamps shifted to continue the live timeline. Live
    /// frames keep accumulating in the buffer during playback (buffering
    /// only pauses once the camera itself is actually detached, inside
    /// `playFramesLiveInternal`), so another replay can be triggered
    /// immediately after this one finishes. The captured clip is also
    /// muxed into its own file in the background (`saveReplayToFile`) so
    /// it can be shown again later via `playSavedReplay`. Mirrors
    /// `triggerReplay` in StreamingViewModel.kt.
    ///
    /// `startDelaySeconds` postpones only the START of playback: the clip
    /// is still snapshotted right now (the seconds before this call), the
    /// live feed keeps going during the wait, then the clip plays. The
    /// snapshot has to happen up front — the ring buffer only reaches back
    /// `ReplayBuffer.maxDurationSeconds`, so snapshotting after the wait
    /// would lose the moment being replayed.
    func triggerReplay(startDelaySeconds: Int = 0) {
        guard !isReplaying else { return }
        guard status == .live else { return }

        let durationSeconds = replayDurationSeconds
        let frames = replayBuffer.snapshot(durationSeconds: durationSeconds)
        guard !frames.isEmpty else {
            errorMessage = "Not enough footage buffered yet — wait a few more seconds."
            return
        }

        saveReplayToFile(frames)
        runReplayTask(frames: frames, capUs: Int64(durationSeconds) * 1_000_000, startDelaySeconds: startDelaySeconds)
    }

    /// Goal-button replay: if auto-replay-on-goal is enabled, snapshots the
    /// replay now and starts it after the configured goal replay delay
    /// (0-20s, Overlay Settings) so viewers see some live celebration
    /// first. Both settings are re-read fresh on every press. Mirrors
    /// `triggerGoalReplay` in StreamingViewModel.kt.
    private func triggerGoalReplay() {
        guard configStore.isAutoReplayOnGoalEnabled() else {
            // Auto replay off: optionally still capture the goal clip into
            // Saved Replays (not played) for the operator to start manually.
            if configStore.isSaveGoalReplayWithoutPlayingEnabled() {
                saveGoalReplayWithoutPlaying()
            }
            return
        }
        triggerReplay(startDelaySeconds: configStore.goalReplayDelaySeconds().clamped(to: 0...20))
    }

    /// Plays a clip previously written by `saveReplayToFile` back into the
    /// live stream, through the exact same gating/handoff sequence
    /// `triggerReplay` uses for a fresh buffer snapshot — only the frame
    /// source differs. Meant to be called from the Saved Replays panel,
    /// typically during an intermission. Mirrors `playSavedReplay` in
    /// StreamingViewModel.kt.
    func playSavedReplay(_ replay: SavedReplay) {
        guard !isReplaying else { return }
        guard status == .live else { return }

        replayTask?.cancel()
        stopReplayRequested = false
        replayJobActive = true
        replayJobGeneration += 1
        let generation = replayJobGeneration
        replayTask = Task { [weak self] in
            guard let self else { return }
            defer {
                if generation == self.replayJobGeneration {
                    self.replayJobActive = false
                    self.stopReplayConfirmationVisible = false
                }
            }
            let result = await self.replayStore.loadReplayFrames(replay)
            guard case .success(let sampleBuffers) = result, !sampleBuffers.isEmpty else {
                self.errorMessage = "Could not load saved replay \"\(replay.label)\"."
                return
            }
            // The file on disk already IS exactly the captured clip — no
            // further trimming needed, so cap far beyond its real length.
            await self.playFramesLiveInternal(Self.asReplayFrames(sampleBuffers), capUs: .max)
        }
    }

    /// Plays every saved replay into the live stream back-to-back, oldest
    /// first — e.g. to fill an intermission with the game's highlights in
    /// order. Mirrors `playAllSavedReplays` in StreamingViewModel.kt.
    func playAllSavedReplays() {
        guard !isReplaying else { return }
        guard status == .live else { return }
        playReplayQueue(savedReplays.sorted { $0.createdAt < $1.createdAt })
    }

    /// Same as `playAllSavedReplays`, but limited to clips captured during
    /// `periodNumber`. Clips with no known period are never included.
    /// Mirrors `playAllSavedReplaysForPeriod` in StreamingViewModel.kt.
    func playAllSavedReplaysForPeriod(_ periodNumber: Int) {
        guard !isReplaying else { return }
        guard status == .live else { return }
        let queue = savedReplays
            .filter { $0.periodNumber == periodNumber }
            .sorted { $0.createdAt < $1.createdAt }
        playReplayQueue(queue)
    }

    /// Deletes a saved replay's file and removes it from the Saved Replays
    /// list. Leaves the list untouched on failure. Mirrors
    /// `deleteSavedReplay` in StreamingViewModel.kt.
    func deleteSavedReplay(_ replay: SavedReplay) {
        if case .success = replayStore.deleteReplay(replay) {
            savedReplays.removeAll { $0.id == replay.id }
        }
    }

    /// Shows/hides the Saved Replays panel. Mirrors `toggleSavedReplaysPanel`
    /// in StreamingViewModel.kt.
    func toggleSavedReplaysPanel() {
        savedReplaysExpanded.toggle()
    }

    /// Shared queue-runner for `playAllSavedReplays` and
    /// `playAllSavedReplaysForPeriod`. Stops early if the stream drops
    /// mid-sequence, and skips (rather than aborts the whole run for) any
    /// individual clip that fails to load. Mirrors `playReplayQueue` in
    /// StreamingViewModel.kt.
    private func playReplayQueue(_ queue: [SavedReplay]) {
        guard !queue.isEmpty else { return }

        replayTask?.cancel()
        stopReplayRequested = false
        replayJobActive = true
        replayJobGeneration += 1
        let generation = replayJobGeneration
        replayTask = Task { [weak self] in
            guard let self else { return }
            defer {
                if generation == self.replayJobGeneration {
                    self.replayJobActive = false
                    self.stopReplayConfirmationVisible = false
                }
            }
            for replay in queue {
                // Checked before starting each clip so a stop pressed
                // during the brief post-clip badge delay (see
                // playFramesLiveInternal) still keeps the rest of the
                // queue from playing.
                if self.stopReplayRequested { break }
                guard self.status == .live else { break }
                let result = await self.replayStore.loadReplayFrames(replay)
                guard case .success(let sampleBuffers) = result, !sampleBuffers.isEmpty else {
                    self.errorMessage = "Skipped \"\(replay.label)\" — could not load it."
                    continue
                }
                await self.playFramesLiveInternal(Self.asReplayFrames(sampleBuffers), capUs: .max)
            }
        }
    }

    /// Cancels any in-flight replay and starts `playFramesLiveInternal` for
    /// `frames`. Mirrors `playPacketsLive` in StreamingViewModel.kt.
    private func runReplayTask(frames: [ReplayBuffer.Frame], capUs: Int64, startDelaySeconds: Int = 0) {
        replayTask?.cancel()
        stopReplayRequested = false
        replayJobActive = true
        replayJobGeneration += 1
        let generation = replayJobGeneration
        replayTask = Task { [weak self] in
            guard let self else { return }
            defer {
                if generation == self.replayJobGeneration {
                    self.replayJobActive = false
                    self.stopReplayConfirmationVisible = false
                }
            }
            if startDelaySeconds > 0 {
                guard await self.awaitReplayStartDelay(seconds: startDelaySeconds) else { return }
            }
            await self.playFramesLiveInternal(frames, capUs: capUs)
        }
    }

    /// Snapshots the last `replayDurationSeconds` and saves it to Saved
    /// Replays WITHOUT playing it — the goal button's "save only" mode. The
    /// operator starts it later from the Saved Replays panel
    /// (`playSavedReplay`). Unlike Android, skipped while a replay is
    /// playing or a delayed one is waiting: iOS's ring buffer stops
    /// storing frames then, so a snapshot would not be the footage before
    /// this press. Mirrors `saveGoalReplayWithoutPlaying` in
    /// StreamingViewModel.kt.
    private func saveGoalReplayWithoutPlaying() {
        guard status == .live else { return }
        guard !isReplaying, replayStartsInSeconds == nil else {
            errorMessage = "A replay is running — goal clip not saved."
            return
        }
        let frames = replayBuffer.snapshot(durationSeconds: replayDurationSeconds)
        guard !frames.isEmpty else {
            errorMessage = "Not enough footage buffered yet — goal clip not saved."
            return
        }
        saveReplayToFile(frames)
    }

    /// Waits `seconds` before a delayed goal replay starts, publishing a
    /// whole-second countdown in `replayStartsInSeconds` for the replay
    /// button. The live feed is never gated during the wait, and the ring
    /// buffer is put in hold mode (see `ReplayBuffer.setHoldingForPendingReplay`)
    /// so it doesn't buffer a second clip's worth of raw frames while the
    /// already-snapshotted one waits. Returns false (skip the replay) if
    /// the task was cancelled, the operator tapped the replay button
    /// meanwhile, or the stream is no longer live. Mirrors
    /// `awaitReplayStartDelay` in StreamingViewModel.kt.
    private func awaitReplayStartDelay(seconds: Int) async -> Bool {
        replayBuffer.setHoldingForPendingReplay(true)
        defer {
            replayBuffer.setHoldingForPendingReplay(false)
            replayStartsInSeconds = nil
        }
        let tickMs: Int64 = 100
        var remainingMs = Int64(seconds) * 1_000
        while remainingMs > 0 {
            if Task.isCancelled || stopReplayRequested || status != .live { return false }
            // Re-asserted every tick: a superseded (cancelled) pending
            // replay's own `defer` may have just switched hold mode off.
            replayBuffer.setHoldingForPendingReplay(true)
            let secondsLeft = Int((remainingMs + 999) / 1_000)
            if replayStartsInSeconds != secondsLeft { replayStartsInSeconds = secondsLeft }
            let step = min(tickMs, remainingMs)
            try? await Task.sleep(nanoseconds: UInt64(step) * 1_000_000)
            remainingMs -= step
        }
        return !Task.isCancelled && !stopReplayRequested && status == .live
    }

    /// Core replay playback loop, shared by `triggerReplay` (a fresh
    /// buffer snapshot) and `playSavedReplay`/`playReplayQueue` (frames
    /// loaded back from a saved file). Mirrors `playPacketsLiveInternal`
    /// in StreamingViewModel.kt structurally; the mechanism is swapped for
    /// HaishinKit's model — there is no separate "gate the live forwarder,
    /// but still publish replay packets through the same publisher" step:
    /// `coordinator.pauseCameraForReplay()` IS the gate, and
    /// `coordinator.publishReplayFrame` IS the replay publish, both going
    /// through the exact same `IOStream` pipeline live capture would have
    /// used.
    private func playFramesLiveInternal(_ frames: [ReplayBuffer.Frame], capUs: Int64) async {
        guard let first = frames.first, let last = frames.last else { return }

        let firstUs = first.presentationTimeUs
        let lastUs = last.presentationTimeUs
        let clipDurationUs = max(lastUs - firstUs, 1)
        // Anchor on the ring buffer's own last-known LIVE timestamp (kept
        // fresh by every `onVideoFrameCaptured` call up to this instant) —
        // NOT this clip's own `lastUs` — so a saved-replay clip's
        // far-in-the-past timestamps still land just after "now" on the
        // live timeline. Mirrors `lastLiveVideoTimestampUs`'s role in
        // StreamingViewModel.kt's identical comment.
        let anchorUs = replayBuffer.lastPresentationTimeUs ?? firstUs
        let videoOffsetUs = anchorUs - firstUs + Self.oneFrameUs

        // Show the REPLAY badge in the live feed BEFORE gating the camera,
        // so it actually reaches YouTube on a few real live frames first —
        // mirrors playPacketsLiveInternal's identical ordering/reasoning.
        coordinator.updateReplayIndicator(true)
        try? await Task.sleep(nanoseconds: 120_000_000)
        guard !Task.isCancelled else {
            coordinator.updateReplayIndicator(false)
            return
        }

        // Gate live video — immediately followed by the first replay frame.
        replayBuffer.setPaused(true)
        coordinator.pauseCameraForReplay()
        isReplaying = true
        replayProgress = 0

        let replayStartNs = DispatchTime.now().uptimeNanoseconds
        for frame in frames {
            if Task.isCancelled { break }
            let offsetUs = frame.presentationTimeUs - firstUs
            if offsetUs > capUs { break } // hard duration cap
            // Operator pressed the replay button again to stop and return
            // to live — checked before this frame's own wait/publish so a
            // stop lands within about one video frame of being pressed.
            if stopReplayRequested { break }

            let targetNs = offsetUs * 1_000
            let elapsedNs = Int64(DispatchTime.now().uptimeNanoseconds - replayStartNs)
            let waitNs = targetNs - elapsedNs
            if waitNs > 0 {
                try? await Task.sleep(nanoseconds: UInt64(waitNs))
                if Task.isCancelled { break }
            }

            if let shifted = ReplayFrameRetiming.shifted(frame.sampleBuffer, byMicroseconds: videoOffsetUs) {
                coordinator.publishReplayFrame(shifted)
            }

            replayProgress = min(max(Float(offsetUs) / Float(clipDurationUs), 0), 1)
        }

        // Handoff back to live: reattaching the camera resumes live
        // capture/encode/publish through the exact same call
        // `switchCamera` already uses — see
        // `RTMPPublisher.resumeCameraAfterReplay`'s doc comment for why no
        // separate manual keyframe-request step is needed here, unlike
        // Android's `videoEncoderPort.requestKeyFrame()` +
        // `streamPublisherPort.armKeyFrameGate()` pair.
        coordinator.resumeCameraAfterReplay()
        replayBuffer.setPaused(false)
        isReplaying = false
        replayProgress = 0
        // Keep the badge visible briefly so viewers can see when replay
        // ends — skipped when the operator explicitly asked to stop and
        // get back to live right away.
        if !stopReplayRequested {
            try? await Task.sleep(nanoseconds: 2_000_000_000)
        }
        coordinator.updateReplayIndicator(false)
    }

    /// Muxes `frames` into their own MP4 file in the background — this
    /// runs independently of `playFramesLiveInternal`, so it never delays
    /// or blocks the live replay itself — and adds the result to
    /// `savedReplays` so it shows up in the Saved Replays panel. Does
    /// nothing visible if saving fails (e.g. disk full); the live replay
    /// the operator actually asked for still played either way. Mirrors
    /// `saveReplayToFile` in StreamingViewModel.kt.
    private func saveReplayToFile(_ frames: [ReplayBuffer.Frame]) {
        let sampleBuffers = frames.map(\.sampleBuffer)
        let label = "Replay \(savedReplays.count + 1)"
        // Tag the clip with the period (erä) it was captured in, so the
        // Saved Replays panel can group clips by period — nil when the
        // clock isn't currently in a numbered period. Mirrors Android's
        // identical `(currentScore?.period as? Period.InProgress)?.number`
        // tagging.
        var periodNumber: Int?
        if case .inProgress(let number) = currentScore.period {
            periodNumber = number
        }
        Task { [weak self] in
            guard let self else { return }
            let result = await self.replayStore.saveReplay(frames: sampleBuffers, label: label, periodNumber: periodNumber)
            if case .success(let saved) = result {
                self.savedReplays.insert(saved, at: 0)
            }
        }
    }

    /// `ReplayStore.loadReplayFrames` returns plain `CMSampleBuffer`s (a
    /// saved clip's own metadata is enough to read it back; no separate
    /// `ReplayBuffer.Frame` wrapper is persisted) — this re-derives each
    /// buffer's presentation timestamp so `playFramesLiveInternal` can
    /// treat a saved clip identically to a fresh ring-buffer snapshot.
    private static func asReplayFrames(_ sampleBuffers: [CMSampleBuffer]) -> [ReplayBuffer.Frame] {
        sampleBuffers.map { buffer in
            ReplayBuffer.Frame(sampleBuffer: buffer, presentationTimeUs: ReplayFrameRetiming.presentationTimeMicroseconds(of: buffer))
        }
    }

}
