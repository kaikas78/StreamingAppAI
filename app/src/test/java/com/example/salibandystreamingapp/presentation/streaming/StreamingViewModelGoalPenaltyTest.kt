package com.example.salibandystreamingapp.presentation.streaming

import android.util.Log
import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.GoalEvent
import com.example.salibandystreamingapp.domain.model.MatchTeamSide
import com.example.salibandystreamingapp.domain.model.OverlayConfig
import com.example.salibandystreamingapp.domain.model.PenaltyEvent
import com.example.salibandystreamingapp.domain.model.Period
import com.example.salibandystreamingapp.domain.model.Player
import com.example.salibandystreamingapp.domain.model.RtmpTarget
import com.example.salibandystreamingapp.domain.model.Score
import com.example.salibandystreamingapp.domain.model.StreamSession
import com.example.salibandystreamingapp.domain.model.StreamStatus
import com.example.salibandystreamingapp.domain.model.Team
import com.example.salibandystreamingapp.domain.model.TeamId
import com.example.salibandystreamingapp.domain.port.inbound.FetchLastGoalUseCase
import com.example.salibandystreamingapp.domain.port.inbound.FetchLastPenaltyUseCase
import com.example.salibandystreamingapp.domain.port.inbound.FetchPeriodLengthUseCase
import com.example.salibandystreamingapp.domain.port.inbound.StartStreamUseCase
import com.example.salibandystreamingapp.domain.port.inbound.StopStreamUseCase
import com.example.salibandystreamingapp.domain.port.inbound.SyncScoreUseCase
import com.example.salibandystreamingapp.domain.port.inbound.UpdateScoreManuallyUseCase
import com.example.salibandystreamingapp.domain.port.outbound.AssetStoragePort
import com.example.salibandystreamingapp.domain.port.outbound.AudioEncoderPort
import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import com.example.salibandystreamingapp.domain.port.outbound.OverlayRendererPort
import com.example.salibandystreamingapp.domain.port.outbound.ReplayStoragePort
import com.example.salibandystreamingapp.domain.port.outbound.StreamPublisherPort
import com.example.salibandystreamingapp.domain.port.outbound.VideoCapturePort
import com.example.salibandystreamingapp.domain.port.outbound.VideoEncoderPort
import com.example.salibandystreamingapp.domain.port.outbound.YouTubeApiPort
import com.example.salibandystreamingapp.infrastructure.storage.db.SavedTeamDao
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/**
 * Goal and penalty ("jäähy") notification flows in [StreamingViewModel]:
 *  - manual (Torneopal disabled) pickers,
 *  - the Torneopal-mode ⚽ / penalty buttons, which start a bounded poll
 *    that waits for NEW data instead of re-showing the previous event,
 *  - automatic detection on every score-sync tick while streaming,
 *  - the "once shown, never shown again" rule for penalties,
 *  - banner auto-dismiss / manual dismiss.
 *
 * Banner visibility on the encoded stream is asserted through
 * [OverlayRendererPort.updateGoalBanner]/[OverlayRendererPort.updatePenaltyBanner]
 * calls, since the UI-state `*BannerVisible` flags flip back to false once
 * the auto-dismiss timer runs.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StreamingViewModelGoalPenaltyTest {

    private val testDispatcher = StandardTestDispatcher()
    private val scheduler get() = testDispatcher.scheduler

    private lateinit var startStreamUseCase: StartStreamUseCase
    private lateinit var syncScoreUseCase: SyncScoreUseCase
    private lateinit var updateScoreManuallyUseCase: UpdateScoreManuallyUseCase
    private lateinit var fetchLastGoalUseCase: FetchLastGoalUseCase
    private lateinit var fetchLastPenaltyUseCase: FetchLastPenaltyUseCase
    private lateinit var configurationPort: ConfigurationPort
    private lateinit var overlayRendererPort: OverlayRendererPort
    private lateinit var viewModel: StreamingViewModel

    /** What Torneopal currently reports as the latest penalty / goal. Tests mutate these. */
    private var latestPenalty: PenaltyEvent? = null
    private var latestGoal: GoalEvent? = null

    /** Score-sync ticks while streaming (startScoreSync). */
    private lateinit var syncTicks: MutableSharedFlow<Score>

    private val game = Game(
        id = GameId("game-1"),
        homeTeam = Team(TeamId("t1"), "Home Team", "HOM", null),
        awayTeam = Team(TeamId("t2"), "Away Team", "AWY", null),
        scheduledStart = 0L,
        venue = "Test Arena",
        tournamentName = "Test League"
    )
    private val session = StreamSession(
        id = "session-1",
        game = game,
        target = RtmpTarget("rtmp://a.rtmp.youtube.com/live2", "stream-key"),
        status = StreamStatus.Connecting,
        startedAt = 0L,
        overlayConfig = OverlayConfig()
    )

    private val homePlayer = Player(7, "Mäkinen")
    private val homePasser = Player(15, "Virtanen")
    private val awayPlayer = Player(6, "Hokkanen Oliver")

    private fun penalty(id: String, side: MatchTeamSide = MatchTeamSide.AWAY, player: Player = awayPlayer) =
        PenaltyEvent(
            player = player,
            reasonCode = "2min (MRK)",
            reasonText = "Mailarike",
            penalizedTeam = side,
            period = Period.InProgress(1),
            gameTimeSeconds = 300,
            eventId = id,
        )

    private fun goal(home: Int, away: Int, side: MatchTeamSide = MatchTeamSide.HOME) = GoalEvent(
        scorer = homePlayer,
        assist = homePasser,
        homeGoals = home,
        awayGoals = away,
        period = Period.InProgress(1),
        gameTimeSeconds = 120,
        scoringTeam = side,
    )

    /** Period.NotStarted keeps startScoreSync from auto-starting the ticking clock. */
    private fun score(home: Int, away: Int) = Score(home, away, Period.NotStarted, 0, 0L)

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockkStatic(Log::class)
        every { Log.d(any(), any()) } returns 0
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.w(any(), any<String>(), any()) } returns 0
        every { Log.e(any(), any()) } returns 0
        every { Log.e(any(), any(), any()) } returns 0
        every { Log.i(any(), any()) } returns 0

        latestPenalty = null
        latestGoal = null
        syncTicks = MutableSharedFlow(extraBufferCapacity = 16)

        startStreamUseCase = mockk { coEvery { execute(any(), any(), any()) } returns Result.success(session) }
        syncScoreUseCase = mockk {
            coEvery { execute(any(), any()) } returns emptyFlow()
            every { executeWithDynamicInterval(any(), any()) } returns syncTicks
            coEvery { fetchOnce(any()) } returns Result.failure(IllegalStateException("not used"))
        }
        updateScoreManuallyUseCase = mockk(relaxed = true)
        fetchLastGoalUseCase = mockk { coEvery { execute(any()) } answers { Result.success(latestGoal) } }
        fetchLastPenaltyUseCase = mockk { coEvery { execute(any()) } answers { Result.success(latestPenalty) } }
        val fetchPeriodLengthUseCase: FetchPeriodLengthUseCase = mockk {
            coEvery { execute(any()) } returns Result.success(null)
        }
        configurationPort = mockk(relaxed = true) {
            coEvery { getYouTubeStreamKey() } returns "stream-key"
            coEvery { getDefaultOverlayConfig() } returns OverlayConfig()
            coEvery { isTorneopalEnabled() } returns true
            coEvery { isGoalNotificationEnabled() } returns true
            coEvery { isPenaltyNotificationEnabled() } returns true
            coEvery { isAutoReplayOnGoalEnabled() } returns false
            coEvery { getGoalBannerDurationSeconds() } returns 15
            coEvery { getGoalPollMaxAttempts() } returns 3
            coEvery { getGoalPollIntervalSeconds() } returns 5
            coEvery { getGoalEventMatchMaxAttempts() } returns 2
            coEvery { getGoalEventMatchRetryDelaySeconds() } returns 1
            coEvery { getHomeTeamRosterCsv() } returns ""
            coEvery { getAwayTeamRosterCsv() } returns ""
        }
        val streamPublisherPort: StreamPublisherPort = mockk(relaxed = true) {
            coEvery { connectionStatus } returns MutableStateFlow<StreamStatus>(StreamStatus.Idle)
        }
        val videoEncoderPort: VideoEncoderPort = mockk(relaxed = true) {
            every { videoInfo } returns emptyFlow()
            every { encodedPackets } returns emptyFlow()
            every { getInputSurface() } returns null
        }
        val audioEncoderPort: AudioEncoderPort = mockk(relaxed = true) {
            every { audioInfo } returns emptyFlow()
            every { encodedPackets } returns emptyFlow()
        }
        overlayRendererPort = mockk(relaxed = true)
        val assetStoragePort: AssetStoragePort = mockk {
            coEvery { getAdvertisements() } returns Result.success(emptyList())
        }
        val savedTeamDao: SavedTeamDao = mockk(relaxed = true) { every { getAll() } returns emptyFlow() }
        val stopStreamUseCase: StopStreamUseCase = mockk(relaxed = true)
        val youTubeApiPort: YouTubeApiPort = mockk(relaxed = true)
        val videoCapturePort: VideoCapturePort = mockk(relaxed = true)
        val replayStoragePort: ReplayStoragePort = mockk(relaxed = true)

        viewModel = StreamingViewModel(
            startStreamUseCase, stopStreamUseCase, syncScoreUseCase,
            updateScoreManuallyUseCase, fetchLastGoalUseCase, fetchLastPenaltyUseCase, fetchPeriodLengthUseCase,
            configurationPort,
            youTubeApiPort, streamPublisherPort, videoCapturePort, videoEncoderPort,
            audioEncoderPort, overlayRendererPort, assetStoragePort, replayStoragePort,
            savedTeamDao
        )
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkStatic(Log::class)
    }

    private fun useManualMode() {
        coEvery { configurationPort.isTorneopalEnabled() } returns false
    }

    private fun loadGame() {
        viewModel.setGame(game)
        scheduler.runCurrent()
    }

    /**
     * Advances virtual time by [ms] and runs everything due. Never use
     * advanceUntilIdle() here: StreamingViewModel's init starts endless
     * `while (true) { delay(..) }` loops (stream-health and ad-rotation
     * watchdogs), so the scheduler is never idle and it would hang.
     */
    private fun advance(ms: Long) {
        scheduler.advanceTimeBy(ms)
        scheduler.runCurrent()
    }

    /** Starts streaming so startScoreSync collects [syncTicks]. */
    private fun startStreaming() {
        viewModel.startStream()
        scheduler.runCurrent()
    }

    private fun tick(score: Score) {
        assertTrue(syncTicks.tryEmit(score))
        scheduler.runCurrent()
    }

    private val state get() = viewModel.uiState.value

    // ══════════════════════════════════════════════════════════════════════
    // PENALTY
    // ══════════════════════════════════════════════════════════════════════

    @Nested
    inner class PenaltyButtonTorneopal {

        @Test
        fun `pressing the button does not re-show the penalty that already existed`() = runTest {
            latestPenalty = penalty("old")
            loadGame()

            viewModel.togglePenaltyTracker()
            advance(60_000)

            verify(exactly = 0) { overlayRendererPort.updatePenaltyBanner(penalty("old"), any()) }
            assertFalse(state.penaltyBannerVisible)
            assertFalse(state.penaltyPollActive)
        }

        @Test
        fun `pressing the button polls and shows the new penalty once Torneopal has it`() = runTest {
            latestPenalty = penalty("old")
            loadGame()

            viewModel.togglePenaltyTracker()
            scheduler.runCurrent()
            assertTrue(state.penaltyPollActive)
            verify(exactly = 0) { overlayRendererPort.updatePenaltyBanner(isNull<PenaltyEvent>(inverse = true), any()) }

            // Torneopal catches up before the next poll attempt (5 s interval).
            latestPenalty = penalty("new")
            advance(5_001)

            verify(exactly = 1) { overlayRendererPort.updatePenaltyBanner(penalty("new"), "AWY") }
            assertTrue(state.penaltyBannerVisible)
            assertEquals(penalty("new"), state.lastPenaltyEvent)
            assertEquals("AWY", state.penaltyTeamShortName)
            assertFalse(state.penaltyPollActive)
        }

        @Test
        fun `penalty shown once is not shown again by a second button press`() = runTest {
            loadGame()
            viewModel.togglePenaltyTracker()
            scheduler.runCurrent()
            latestPenalty = penalty("p1")
            advance(5_001)
            verify(exactly = 1) { overlayRendererPort.updatePenaltyBanner(penalty("p1"), any()) }

            viewModel.togglePenaltyTracker()
            advance(60_000)

            verify(exactly = 1) { overlayRendererPort.updatePenaltyBanner(penalty("p1"), any()) }
        }

        @Test
        fun `a penalty already in Torneopal when the game is loaded is baselined immediately`() = runTest {
            latestPenalty = penalty("pre-existing")
            loadGame()
            // Nothing new ever arrives.
            viewModel.togglePenaltyTracker()
            advance(60_000)

            // setGame seeds + each poll attempt reads; still never shown.
            coVerify(atLeast = 2) { fetchLastPenaltyUseCase.execute(game.id) }
            verify(exactly = 0) { overlayRendererPort.updatePenaltyBanner(isNull<PenaltyEvent>(inverse = true), any()) }
        }

        @Test
        fun `poll gives up after the configured number of attempts`() = runTest {
            coEvery { configurationPort.getGoalPollMaxAttempts() } returns 4
            loadGame()
            val readsAfterSetGame = 1   // baseline seeding in setGame

            viewModel.togglePenaltyTracker()
            advance(60_000)

            coVerify(exactly = readsAfterSetGame + 4) { fetchLastPenaltyUseCase.execute(game.id) }
            assertFalse(state.penaltyPollActive)
        }

        @Test
        fun `pressing the button again while polling cancels the poll`() = runTest {
            loadGame()
            viewModel.togglePenaltyTracker()
            scheduler.runCurrent()
            assertTrue(state.penaltyPollActive)

            viewModel.togglePenaltyTracker()
            scheduler.runCurrent()
            assertFalse(state.penaltyPollActive)

            // A penalty arriving after cancelling is not picked up by the (cancelled) poll.
            latestPenalty = penalty("late")
            advance(60_000)
            verify(exactly = 0) { overlayRendererPort.updatePenaltyBanner(isNull<PenaltyEvent>(inverse = true), any()) }
        }

        @Test
        fun `a penalty without a Torneopal event id is never auto-shown`() = runTest {
            loadGame()
            viewModel.togglePenaltyTracker()
            scheduler.runCurrent()
            latestPenalty = penalty("")
            advance(60_000)

            verify(exactly = 0) { overlayRendererPort.updatePenaltyBanner(isNull<PenaltyEvent>(inverse = true), any()) }
        }

        @Test
        fun `a failing Torneopal fetch does not show anything and ends the poll`() = runTest {
            coEvery { fetchLastPenaltyUseCase.execute(any()) } returns Result.failure(RuntimeException("offline"))
            loadGame()

            viewModel.togglePenaltyTracker()
            advance(60_000)

            verify(exactly = 0) { overlayRendererPort.updatePenaltyBanner(isNull<PenaltyEvent>(inverse = true), any()) }
            assertFalse(state.penaltyPollActive)
        }

        @Test
        fun `the Torneopal button never opens the manual picker`() = runTest {
            loadGame()
            viewModel.togglePenaltyTracker()
            scheduler.runCurrent()

            assertFalse(state.penaltyTrackerExpanded)
        }
    }

    @Nested
    inner class PenaltyAutoDetection {

        @Test
        fun `the penalty already present when tracking starts is not shown`() = runTest {
            latestPenalty = penalty("old")
            loadGame()
            startStreaming()

            tick(score(0, 0))
            tick(score(0, 0))

            verify(exactly = 0) { overlayRendererPort.updatePenaltyBanner(isNull<PenaltyEvent>(inverse = true), any()) }
        }

        @Test
        fun `a new penalty on a sync tick is shown exactly once`() = runTest {
            latestPenalty = penalty("old")
            loadGame()
            startStreaming()
            tick(score(0, 0))

            latestPenalty = penalty("new", side = MatchTeamSide.HOME)
            tick(score(0, 0))
            tick(score(0, 0))
            tick(score(0, 0))

            verify(exactly = 1) { overlayRendererPort.updatePenaltyBanner(penalty("new", MatchTeamSide.HOME), "HOM") }
        }

        @Test
        fun `consecutive different penalties are each shown once`() = runTest {
            loadGame()
            startStreaming()
            tick(score(0, 0))

            latestPenalty = penalty("p1")
            tick(score(0, 0))
            latestPenalty = penalty("p2")
            tick(score(0, 0))
            tick(score(0, 0))

            verify(exactly = 1) { overlayRendererPort.updatePenaltyBanner(penalty("p1"), any()) }
            verify(exactly = 1) { overlayRendererPort.updatePenaltyBanner(penalty("p2"), any()) }
        }

        @Test
        fun `an older penalty that comes back as latest is not shown again`() = runTest {
            loadGame()
            startStreaming()
            latestPenalty = penalty("p1"); tick(score(0, 0))
            latestPenalty = penalty("p2"); tick(score(0, 0))
            // e.g. p2 removed/corrected in Torneopal → p1 is "latest" again
            latestPenalty = penalty("p1"); tick(score(0, 0))

            verify(exactly = 1) { overlayRendererPort.updatePenaltyBanner(penalty("p1"), any()) }
        }

        @Test
        fun `penalty shown by auto-detection is not re-shown by the button`() = runTest {
            loadGame()
            startStreaming()
            latestPenalty = penalty("auto")
            tick(score(0, 0))
            verify(exactly = 1) { overlayRendererPort.updatePenaltyBanner(penalty("auto"), any()) }

            viewModel.togglePenaltyTracker()
            advance(16_000)

            verify(exactly = 1) { overlayRendererPort.updatePenaltyBanner(penalty("auto"), any()) }
        }

        @Test
        fun `auto-detection finding the new penalty ends a running button poll`() = runTest {
            loadGame()
            startStreaming()
            viewModel.togglePenaltyTracker()
            scheduler.runCurrent()
            assertTrue(state.penaltyPollActive)

            latestPenalty = penalty("found-by-sync")
            tick(score(0, 0))

            assertFalse(state.penaltyPollActive)
            advance(16_000)
            verify(exactly = 1) { overlayRendererPort.updatePenaltyBanner(penalty("found-by-sync"), any()) }
        }

        @Test
        fun `no automatic penalty banner when penalty notifications are disabled`() = runTest {
            coEvery { configurationPort.isPenaltyNotificationEnabled() } returns false
            loadGame()
            startStreaming()
            tick(score(0, 0))
            latestPenalty = penalty("p1")
            tick(score(0, 0))

            verify(exactly = 0) { overlayRendererPort.updatePenaltyBanner(isNull<PenaltyEvent>(inverse = true), any()) }
        }

        @Test
        fun `loading a new game forgets which penalties were shown`() = runTest {
            loadGame()
            startStreaming()
            latestPenalty = penalty("p1")
            tick(score(0, 0))
            verify(exactly = 1) { overlayRendererPort.updatePenaltyBanner(penalty("p1"), any()) }

            // New game: its pre-existing latest penalty becomes the new baseline…
            latestPenalty = penalty("g2-old")
            loadGame()
            tick(score(0, 0))
            verify(exactly = 0) { overlayRendererPort.updatePenaltyBanner(penalty("g2-old"), any()) }

            // …and genuinely new penalties still show.
            latestPenalty = penalty("g2-new")
            tick(score(0, 0))
            verify(exactly = 1) { overlayRendererPort.updatePenaltyBanner(penalty("g2-new"), any()) }
        }
    }

    @Nested
    inner class PenaltyManualMode {

        @BeforeEach
        fun manual() = useManualMode()

        @Test
        fun `penalty button opens the picker instead of polling Torneopal`() = runTest {
            loadGame()
            viewModel.togglePenaltyTracker()
            scheduler.runCurrent()

            assertTrue(state.penaltyTrackerExpanded)
            assertFalse(state.penaltyPollActive)
            coVerify(exactly = 0) { fetchLastPenaltyUseCase.execute(any()) }
        }

        @Test
        fun `pressing the button again closes the picker`() = runTest {
            loadGame()
            viewModel.togglePenaltyTracker()
            viewModel.togglePenaltyTracker()

            assertFalse(state.penaltyTrackerExpanded)
        }

        @Test
        fun `selecting a player shows the banner with that player and the team short name`() = runTest {
            loadGame()
            viewModel.togglePenaltyTracker()

            viewModel.selectPenaltyPlayer(homePlayer, isHome = true)
            scheduler.runCurrent()

            assertFalse(state.penaltyTrackerExpanded)
            assertTrue(state.penaltyBannerVisible)
            assertEquals(homePlayer, state.lastPenaltyEvent?.player)
            assertEquals(MatchTeamSide.HOME, state.lastPenaltyEvent?.penalizedTeam)
            assertEquals("HOM", state.penaltyTeamShortName)
            verify(exactly = 1) {
                overlayRendererPort.updatePenaltyBanner(match { it.player == homePlayer }, "HOM")
            }
        }

        @Test
        fun `away team selection resolves the away short name`() = runTest {
            loadGame()
            viewModel.togglePenaltyTracker()
            viewModel.selectPenaltyPlayer(awayPlayer, isHome = false)
            scheduler.runCurrent()

            assertEquals("AWY", state.penaltyTeamShortName)
            assertEquals(MatchTeamSide.AWAY, state.lastPenaltyEvent?.penalizedTeam)
        }

        @Test
        fun `unknown player shows the phone banner but pushes nothing to the stream overlay`() = runTest {
            loadGame()
            viewModel.togglePenaltyTracker()
            viewModel.selectPenaltyPlayer(null, isHome = true)
            scheduler.runCurrent()

            assertTrue(state.penaltyBannerVisible)
            assertNull(state.lastPenaltyEvent)
            verify(exactly = 0) { overlayRendererPort.updatePenaltyBanner(isNull<PenaltyEvent>(inverse = true), any()) }
        }

        @Test
        fun `cancel closes the picker without a banner`() = runTest {
            loadGame()
            viewModel.togglePenaltyTracker()
            viewModel.cancelPenaltySelection()
            scheduler.runCurrent()

            assertFalse(state.penaltyTrackerExpanded)
            assertFalse(state.penaltyBannerVisible)
        }
    }

    @Nested
    inner class PenaltyBannerLifetime {

        @BeforeEach
        fun manual() = useManualMode()

        @Test
        fun `banner auto-dismisses after the configured duration`() = runTest {
            loadGame()
            viewModel.selectPenaltyPlayer(awayPlayer, isHome = false)
            scheduler.runCurrent()
            assertTrue(state.penaltyBannerVisible)

            advance(14_000)
            assertTrue(state.penaltyBannerVisible)

            advance(1_500)
            assertFalse(state.penaltyBannerVisible)
            verify { overlayRendererPort.updatePenaltyBanner(null, any()) }
        }

        @Test
        fun `dismiss hides the banner immediately`() = runTest {
            loadGame()
            viewModel.selectPenaltyPlayer(awayPlayer, isHome = false)
            scheduler.runCurrent()

            viewModel.dismissPenaltyBanner()

            assertFalse(state.penaltyBannerVisible)
            verify { overlayRendererPort.updatePenaltyBanner(null, any()) }
        }

        @Test
        fun `a second penalty restarts the dismiss timer`() = runTest {
            loadGame()
            viewModel.selectPenaltyPlayer(awayPlayer, isHome = false)
            advance(10_000)
            viewModel.selectPenaltyPlayer(homePlayer, isHome = true)
            advance(10_000)

            // 20 s after the first, but only 10 s after the second → still visible.
            assertTrue(state.penaltyBannerVisible)
            assertEquals(homePlayer, state.lastPenaltyEvent?.player)
        }
    }

    // ══════════════════════════════════════════════════════════════════════
    // GOAL
    // ══════════════════════════════════════════════════════════════════════

    @Nested
    inner class GoalManualMode {

        @BeforeEach
        fun manual() = useManualMode()

        @Test
        fun `goal button opens the scorer picker and stops the clock`() = runTest {
            loadGame()
            viewModel.toggleGoalTracker()
            scheduler.runCurrent()

            assertTrue(state.goalTrackerExpanded)
            assertEquals(GoalSelectionStep.SELECTING_SCORER, state.goalSelectionStep)
            assertFalse(state.clockRunning)
            assertFalse(state.goalPollActive)
        }

        @Test
        fun `selecting a scorer moves to the passer step for that team`() = runTest {
            loadGame()
            viewModel.toggleGoalTracker()
            viewModel.selectGoalScorer(homePlayer, isHome = true)

            assertEquals(GoalSelectionStep.SELECTING_PASSER, state.goalSelectionStep)
            assertEquals(homePlayer, state.pendingGoalScorer)
            assertEquals(true, state.pendingGoalIsHome)
        }

        @Test
        fun `selecting a passer shows the banner with scorer and assist`() = runTest {
            loadGame()
            viewModel.toggleGoalTracker()
            viewModel.selectGoalScorer(homePlayer, isHome = true)
            viewModel.selectGoalPasser(homePasser)
            scheduler.runCurrent()

            assertFalse(state.goalTrackerExpanded)
            assertEquals(GoalSelectionStep.IDLE, state.goalSelectionStep)
            assertTrue(state.goalBannerVisible)
            assertEquals(homePlayer, state.lastGoalEvent?.scorer)
            assertEquals(homePasser, state.lastGoalEvent?.assist)
            verify(exactly = 1) { overlayRendererPort.updateGoalBanner(match { it.assist == homePasser }, any()) }
        }

        @Test
        fun `no passer shows the banner without an assist`() = runTest {
            loadGame()
            viewModel.toggleGoalTracker()
            viewModel.selectGoalScorer(homePlayer, isHome = true)
            viewModel.noGoalPasser()
            scheduler.runCurrent()

            assertTrue(state.goalBannerVisible)
            assertEquals(homePlayer, state.lastGoalEvent?.scorer)
            assertNull(state.lastGoalEvent?.assist)
        }

        @Test
        fun `unknown scorer shows a generic banner and pushes nothing to the stream overlay`() = runTest {
            loadGame()
            viewModel.toggleGoalTracker()
            viewModel.selectUnknownGoalScorer(isHome = false)
            scheduler.runCurrent()

            assertTrue(state.goalBannerVisible)
            assertNull(state.lastGoalEvent)
            verify(exactly = 0) { overlayRendererPort.updateGoalBanner(isNull<GoalEvent>(inverse = true), any()) }
        }

        @Test
        fun `goal score is deferred until the clock is restarted`() = runTest {
            loadGame()
            viewModel.toggleGoalTracker()
            viewModel.selectGoalScorer(homePlayer, isHome = true)
            viewModel.noGoalPasser()
            scheduler.runCurrent()

            assertEquals(0, state.currentScore?.homeGoals)
            assertEquals(true, state.pendingScoreIsHome)

            viewModel.toggleClock()   // play resumes
            scheduler.runCurrent()

            assertEquals(1, state.currentScore?.homeGoals)
            assertEquals(0, state.currentScore?.awayGoals)
            assertNull(state.pendingScoreIsHome)
            viewModel.toggleClock()   // stop the ticker again
        }

        @Test
        fun `cancel closes the picker and clears pending selection`() = runTest {
            loadGame()
            viewModel.toggleGoalTracker()
            viewModel.selectGoalScorer(homePlayer, isHome = true)
            viewModel.cancelGoalSelection()
            scheduler.runCurrent()

            assertFalse(state.goalTrackerExpanded)
            assertEquals(GoalSelectionStep.IDLE, state.goalSelectionStep)
            assertNull(state.pendingGoalScorer)
            assertNull(state.pendingGoalIsHome)
            assertFalse(state.goalBannerVisible)
        }

        @Test
        fun `pressing the goal button again closes the picker`() = runTest {
            loadGame()
            viewModel.toggleGoalTracker()
            viewModel.toggleGoalTracker()

            assertFalse(state.goalTrackerExpanded)
        }

        @Test
        fun `no banner when goal notifications are disabled`() = runTest {
            coEvery { configurationPort.isGoalNotificationEnabled() } returns false
            loadGame()
            viewModel.toggleGoalTracker()
            viewModel.selectGoalScorer(homePlayer, isHome = true)
            viewModel.noGoalPasser()
            scheduler.runCurrent()

            assertFalse(state.goalBannerVisible)
            verify(exactly = 0) { overlayRendererPort.updateGoalBanner(isNull<GoalEvent>(inverse = true), any()) }
        }

        @Test
        fun `manual score cannot go below zero`() = runTest {
            loadGame()
            viewModel.decrementHomeScore()
            viewModel.incrementAwayScore()

            assertEquals(0, state.currentScore?.homeGoals)
            assertEquals(1, state.currentScore?.awayGoals)
        }
    }

    @Nested
    inner class GoalButtonTorneopal {

        @Test
        fun `goal button starts the detail poll and pauses the clock for the goal`() = runTest {
            coEvery { syncScoreUseCase.execute(any(), any()) } returns MutableSharedFlow<Score>()   // Torneopal not caught up yet
            loadGame()
            viewModel.toggleGoalTracker()
            scheduler.runCurrent()

            assertTrue(state.goalPollActive)
            assertTrue(state.clockPausedForGoal)
            assertFalse(state.clockRunning)
            assertFalse(state.goalTrackerExpanded)
        }

        @Test
        fun `poll shows the new goal once Torneopal's score and event log catch up`() = runTest {
            coEvery { syncScoreUseCase.execute(any(), any()) } returns flowOf(score(0, 0), score(1, 0))
            latestGoal = goal(1, 0)
            loadGame()

            viewModel.toggleGoalTracker()
            scheduler.runCurrent()

            verify(exactly = 1) { overlayRendererPort.updateGoalBanner(goal(1, 0), "HOM") }
            assertEquals(goal(1, 0), state.lastGoalEvent)
            assertEquals("HOM", state.goalScoringTeamShortName)
            assertFalse(state.goalPollActive)
        }

        @Test
        fun `previous goal in the event log is not shown for the new score`() = runTest {
            coEvery { syncScoreUseCase.execute(any(), any()) } returns flowOf(score(2, 0))
            latestGoal = goal(1, 0)   // event log still ends on the previous goal
            loadGame()

            viewModel.toggleGoalTracker()
            advance(10_000)

            verify(exactly = 0) { overlayRendererPort.updateGoalBanner(isNull<GoalEvent>(inverse = true), any()) }
            coVerify(exactly = 2) { fetchLastGoalUseCase.execute(game.id) }   // getGoalEventMatchMaxAttempts
        }

        @Test
        fun `event log catching up on a retry shows the goal`() = runTest {
            coEvery { syncScoreUseCase.execute(any(), any()) } returns flowOf(score(0, 1))
            latestGoal = null
            loadGame()

            viewModel.toggleGoalTracker()
            scheduler.runCurrent()
            latestGoal = goal(0, 1, MatchTeamSide.AWAY)
            scheduler.advanceTimeBy(1_001)   // getGoalEventMatchRetryDelaySeconds
            scheduler.runCurrent()

            verify(exactly = 1) { overlayRendererPort.updateGoalBanner(goal(0, 1, MatchTeamSide.AWAY), "AWY") }
        }

        @Test
        fun `poll without a score change shows nothing`() = runTest {
            coEvery { syncScoreUseCase.execute(any(), any()) } returns flowOf(score(0, 0), score(0, 0))
            latestGoal = goal(1, 0)
            loadGame()

            viewModel.toggleGoalTracker()
            scheduler.runCurrent()

            verify(exactly = 0) { overlayRendererPort.updateGoalBanner(isNull<GoalEvent>(inverse = true), any()) }
            assertFalse(state.goalPollActive)
            // Giving up on the scorer lookup does NOT resume the clock.
            assertTrue(state.clockPausedForGoal)
        }

        @Test
        fun `pressing the goal button again cancels the poll but keeps the clock paused`() = runTest {
            coEvery { syncScoreUseCase.execute(any(), any()) } returns MutableSharedFlow<Score>()
            loadGame()
            viewModel.toggleGoalTracker()
            scheduler.runCurrent()
            assertTrue(state.goalPollActive)

            viewModel.toggleGoalTracker()
            scheduler.runCurrent()

            assertFalse(state.goalPollActive)
            assertTrue(state.clockPausedForGoal)
        }
    }

    @Nested
    inner class GoalAutoDetection {

        @Test
        fun `score increase on a sync tick shows the goal banner`() = runTest {
            latestGoal = goal(1, 0)
            loadGame()
            startStreaming()

            tick(score(1, 0))

            verify(exactly = 1) { overlayRendererPort.updateGoalBanner(goal(1, 0), "HOM") }
            assertEquals(1, state.currentScore?.homeGoals)
        }

        @Test
        fun `unchanged score on later ticks does not show the goal again`() = runTest {
            latestGoal = goal(1, 0)
            loadGame()
            startStreaming()

            tick(score(1, 0))
            tick(score(1, 0))
            tick(score(1, 0))

            verify(exactly = 1) { overlayRendererPort.updateGoalBanner(isNull<GoalEvent>(inverse = true), any()) }
        }

        @Test
        fun `each new goal is shown once`() = runTest {
            loadGame()
            startStreaming()

            latestGoal = goal(1, 0); tick(score(1, 0))
            latestGoal = goal(1, 1, MatchTeamSide.AWAY); tick(score(1, 1))
            tick(score(1, 1))

            verify(exactly = 1) { overlayRendererPort.updateGoalBanner(goal(1, 0), "HOM") }
            verify(exactly = 1) { overlayRendererPort.updateGoalBanner(goal(1, 1, MatchTeamSide.AWAY), "AWY") }
        }

        @Test
        fun `score decrease (correction) does not show a banner`() = runTest {
            latestGoal = goal(1, 0)
            loadGame()
            startStreaming()
            tick(score(1, 0))

            tick(score(0, 0))

            verify(exactly = 1) { overlayRendererPort.updateGoalBanner(isNull<GoalEvent>(inverse = true), any()) }
            assertEquals(0, state.currentScore?.homeGoals)
        }

        @Test
        fun `no goal banner when goal notifications are disabled`() = runTest {
            coEvery { configurationPort.isGoalNotificationEnabled() } returns false
            latestGoal = goal(1, 0)
            loadGame()
            startStreaming()

            tick(score(1, 0))

            verify(exactly = 0) { overlayRendererPort.updateGoalBanner(isNull<GoalEvent>(inverse = true), any()) }
            assertEquals(1, state.currentScore?.homeGoals)
        }

        @Test
        fun `ticks are ignored while manual score override is on`() = runTest {
            latestGoal = goal(1, 0)
            loadGame()
            startStreaming()
            viewModel.toggleManualScoreOverride()
            scheduler.runCurrent()

            tick(score(1, 0))

            verify(exactly = 0) { overlayRendererPort.updateGoalBanner(isNull<GoalEvent>(inverse = true), any()) }
            assertEquals(0, state.currentScore?.homeGoals)
        }
    }

    @Nested
    inner class GoalBannerLifetime {

        @BeforeEach
        fun manual() = useManualMode()

        @Test
        fun `goal banner auto-dismisses after the configured duration`() = runTest {
            loadGame()
            viewModel.selectGoalScorer(homePlayer, isHome = true)
            viewModel.noGoalPasser()
            scheduler.runCurrent()
            assertTrue(state.goalBannerVisible)

            advance(15_500)

            assertFalse(state.goalBannerVisible)
            verify { overlayRendererPort.updateGoalBanner(null, any()) }
        }

        @Test
        fun `dismiss hides the goal banner immediately`() = runTest {
            loadGame()
            viewModel.selectGoalScorer(homePlayer, isHome = true)
            viewModel.noGoalPasser()
            scheduler.runCurrent()

            viewModel.dismissGoalBanner()

            assertFalse(state.goalBannerVisible)
            verify { overlayRendererPort.updateGoalBanner(null, any()) }
        }
    }

    // ══════════════════════════════════════════════════════════════════════
    // OFFICIAL CLOCK SYNC (Torneopal getScore: time + running state)
    // ══════════════════════════════════════════════════════════════════════

    @Nested
    inner class OfficialClockSync {
        private fun official(time: Int, running: Boolean, period: Int = 1) =
            Score(0, 0, Period.InProgress(period), time, 0L, clockRunning = running)

        @Test
        fun `local clock starts and stops with the official timer and is pulled back`() = runTest {
            loadGame()
            startStreaming()

            tick(official(100, running = true))
            assertTrue(state.clockRunning)
            assertEquals(100, state.currentScore?.gameTimeSeconds)

            advance(10_000) // local clock ticks on to ~110
            // Scorekeeper stopped the clock at 1:44 — the local clock must
            // stop and come back, not keep the ~6 s it ran past the stoppage.
            tick(official(104, running = false))
            assertFalse(state.clockRunning)
            assertEquals(104, state.currentScore?.gameTimeSeconds)

            tick(official(104, running = true))
            assertTrue(state.clockRunning)
        }

        @Test
        fun `differences under the threshold are left alone`() = runTest {
            loadGame()
            startStreaming()
            tick(official(100, running = true))
            advance(5_000) // local ~105
            val local = state.currentScore!!.gameTimeSeconds
            tick(official(local + 1, running = true))
            assertEquals(local, state.currentScore?.gameTimeSeconds)
        }

        @Test
        fun `an operator pause is not overridden by a running official timer`() = runTest {
            loadGame()
            startStreaming()
            tick(official(100, running = true))
            viewModel.toggleClock() // operator pauses
            assertFalse(state.clockRunning)

            tick(official(200, running = true))
            assertFalse(state.clockRunning)
            assertEquals(100, state.currentScore?.gameTimeSeconds)
        }
    }
}
