package com.example.salibandystreamingapp.presentation.streaming

import app.cash.turbine.test
import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.OverlayConfig
import com.example.salibandystreamingapp.domain.model.RtmpTarget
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
import com.example.salibandystreamingapp.infrastructure.storage.db.SavedTeamDao
import com.example.salibandystreamingapp.domain.port.outbound.StreamPublisherPort
import com.example.salibandystreamingapp.domain.port.outbound.VideoCapturePort
import com.example.salibandystreamingapp.domain.port.outbound.VideoEncoderPort
import com.example.salibandystreamingapp.domain.port.outbound.YouTubeApiPort
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StreamingViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var startStreamUseCase: StartStreamUseCase
    private lateinit var stopStreamUseCase: StopStreamUseCase
    private lateinit var syncScoreUseCase: SyncScoreUseCase
    private lateinit var updateScoreManuallyUseCase: UpdateScoreManuallyUseCase
    private lateinit var fetchLastGoalUseCase: FetchLastGoalUseCase
    private lateinit var fetchLastPenaltyUseCase: FetchLastPenaltyUseCase
    private lateinit var fetchPeriodLengthUseCase: FetchPeriodLengthUseCase
    private lateinit var configurationPort: ConfigurationPort
    private lateinit var youTubeApiPort: YouTubeApiPort
    private lateinit var streamPublisherPort: StreamPublisherPort
    private lateinit var videoCapturePort: VideoCapturePort
    private lateinit var videoEncoderPort: VideoEncoderPort
    private lateinit var audioEncoderPort: AudioEncoderPort
    private lateinit var overlayRendererPort: OverlayRendererPort
    private lateinit var assetStoragePort: AssetStoragePort
    private lateinit var replayStoragePort: ReplayStoragePort
    private lateinit var savedTeamDao: SavedTeamDao
    private lateinit var viewModel: StreamingViewModel

    private val game = Game(
        id = GameId("game-1"),
        homeTeam = Team(TeamId("t1"), "Home Team", "HOM", null),
        awayTeam = Team(TeamId("t2"), "Away Team", "AWY", null),
        scheduledStart = System.currentTimeMillis(),
        venue = "Test Arena",
        tournamentName = "Test League"
    )
    private val target = RtmpTarget("rtmp://a.rtmp.youtube.com/live2", "stream-key")
    private val session = StreamSession(
        id = "session-1",
        game = game,
        target = target,
        status = StreamStatus.Connecting,
        startedAt = System.currentTimeMillis(),
        overlayConfig = OverlayConfig()
    )

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        startStreamUseCase         = mockk()
        stopStreamUseCase          = mockk()
        syncScoreUseCase           = mockk {
            coEvery { execute(any(), any()) } returns emptyFlow()
            // startScoreSync (StreamingViewModel) now polls via
            // executeWithDynamicInterval (re-reads the poll interval fresh
            // on every tick from ConfigurationPort) rather than execute() —
            // stub it the same way (an immediately-completing empty Flow) or
            // every startStream() call in these tests hits an unstubbed
            // strict-mock call.
            every { executeWithDynamicInterval(any(), any()) } returns emptyFlow()
        }
        updateScoreManuallyUseCase = mockk()
        fetchLastGoalUseCase       = mockk {
            coEvery { execute(any()) } returns Result.success(null)
        }
        fetchLastPenaltyUseCase    = mockk {
            coEvery { execute(any()) } returns Result.success(null)
        }
        fetchPeriodLengthUseCase   = mockk {
            coEvery { execute(any()) } returns Result.success(null)
        }
        // relaxed = true lets unconfigured suspend methods return sensible defaults
        // (false for Boolean, "" for String, etc.) without explicit stubs for every call.
        configurationPort = mockk(relaxed = true) {
            coEvery { getYouTubeStreamKey() }     returns "stream-key"
            coEvery { getDefaultOverlayConfig() } returns OverlayConfig()
        }
        youTubeApiPort      = mockk(relaxed = true)
        streamPublisherPort = mockk {
            coEvery { connectionStatus } returns MutableStateFlow(StreamStatus.Idle)
        }
        videoCapturePort    = mockk(relaxed = true)
        videoEncoderPort    = mockk(relaxed = true) {
            every { videoInfo }      returns emptyFlow()
            every { encodedPackets } returns emptyFlow()
            every { getInputSurface() } returns null
        }
        audioEncoderPort    = mockk(relaxed = true) {
            every { audioInfo }      returns emptyFlow()
            every { encodedPackets } returns emptyFlow()
        }
        overlayRendererPort = mockk(relaxed = true)
        assetStoragePort    = mockk {
            coEvery { getAdvertisements() } returns Result.success(emptyList())
        }
        replayStoragePort   = mockk(relaxed = true)
        // getAll() backs StreamingViewModel's observeSavedTeams(); stub it explicitly
        // (rather than relying on relaxed-mock defaults for a Flow-returning function)
        // so the "known teams" list is just empty in tests, same as everything else here.
        savedTeamDao = mockk(relaxed = true) {
            every { getAll() } returns emptyFlow()
        }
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
    }

    @Test
    fun `initial state is Idle`() = runTest {
        assertEquals(StreamStatus.Idle, viewModel.uiState.value.streamStatus)
        assertNull(viewModel.uiState.value.session)
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun `setGame updates game in state`() = runTest {
        viewModel.setGame(game)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(game, viewModel.uiState.value.game)
    }

    @Test
    fun `startStream transitions to Connecting on success`() = runTest {
        coEvery { startStreamUseCase.execute(game, any(), any()) } returns Result.success(session)
        viewModel.setGame(game)
        testDispatcher.scheduler.advanceUntilIdle()

        viewModel.uiState.test {
            val initial = awaitItem()
            assertEquals(StreamStatus.Idle, initial.streamStatus)

            viewModel.startStream()
            testDispatcher.scheduler.advanceUntilIdle()

            val loading = awaitItem()
            // After loading, session should be set
            val connected = awaitItem()
            assertNotNull(connected.session)
            assertEquals(StreamStatus.Connecting, connected.streamStatus)
            assertFalse(connected.isLoading)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `startStream sets errorMessage on failure`() = runTest {
        coEvery { startStreamUseCase.execute(game, any(), any()) } returns
            Result.failure(RuntimeException("RTMP failed"))
        viewModel.setGame(game)
        testDispatcher.scheduler.advanceUntilIdle()
        viewModel.startStream()
        testDispatcher.scheduler.advanceUntilIdle()

        val state = viewModel.uiState.value
        assertNotNull(state.errorMessage)
        assertFalse(state.isLoading)
    }
}
