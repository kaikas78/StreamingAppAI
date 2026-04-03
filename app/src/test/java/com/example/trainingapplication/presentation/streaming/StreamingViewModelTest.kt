package com.example.trainingapplication.presentation.streaming

import app.cash.turbine.test
import com.example.trainingapplication.domain.model.Game
import com.example.trainingapplication.domain.model.GameId
import com.example.trainingapplication.domain.model.OverlayConfig
import com.example.trainingapplication.domain.model.RtmpTarget
import com.example.trainingapplication.domain.model.StreamSession
import com.example.trainingapplication.domain.model.StreamStatus
import com.example.trainingapplication.domain.model.Team
import com.example.trainingapplication.domain.model.TeamId
import com.example.trainingapplication.domain.port.inbound.StartStreamUseCase
import com.example.trainingapplication.domain.port.inbound.StopStreamUseCase
import com.example.trainingapplication.domain.port.inbound.SyncScoreUseCase
import com.example.trainingapplication.domain.port.inbound.UpdateScoreManuallyUseCase
import com.example.trainingapplication.domain.port.outbound.ConfigurationPort
import com.example.trainingapplication.domain.port.outbound.StreamPublisherPort
import io.mockk.coEvery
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
    private lateinit var configurationPort: ConfigurationPort
    private lateinit var streamPublisherPort: StreamPublisherPort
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
        startStreamUseCase = mockk()
        stopStreamUseCase = mockk()
        syncScoreUseCase = mockk { coEvery { execute(any(), any()) } returns emptyFlow() }
        updateScoreManuallyUseCase = mockk()
        configurationPort = mockk {
            coEvery { getYouTubeStreamKey() } returns "stream-key"
            coEvery { getDefaultOverlayConfig() } returns OverlayConfig()
        }
        streamPublisherPort = mockk {
            coEvery { connectionStatus } returns MutableStateFlow(StreamStatus.Idle)
        }
        viewModel = StreamingViewModel(
            startStreamUseCase, stopStreamUseCase, syncScoreUseCase,
            updateScoreManuallyUseCase, configurationPort, streamPublisherPort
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
        assertEquals(game, viewModel.uiState.value.game)
    }

    @Test
    fun `startStream transitions to Connecting on success`() = runTest {
        coEvery { startStreamUseCase.execute(game, any(), any()) } returns Result.success(session)
        viewModel.setGame(game)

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
        viewModel.startStream()
        testDispatcher.scheduler.advanceUntilIdle()

        val state = viewModel.uiState.value
        assertNotNull(state.errorMessage)
        assertFalse(state.isLoading)
    }
}
