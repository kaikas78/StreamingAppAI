package com.example.salibandystreamingapp.presentation.streaming

import app.cash.turbine.test
import android.view.Surface
import com.example.salibandystreamingapp.domain.model.CameraSource
import com.example.salibandystreamingapp.domain.model.EncodedPacket
import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.OverlayConfig
import com.example.salibandystreamingapp.domain.model.RtmpTarget
import com.example.salibandystreamingapp.domain.model.SavedReplay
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
import io.mockk.verify
import io.mockk.verifyOrder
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
import org.junit.jupiter.api.Assertions.assertTrue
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
    private lateinit var connectionStatusFlow: MutableStateFlow<StreamStatus>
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
        connectionStatusFlow = MutableStateFlow(StreamStatus.Idle)
        streamPublisherPort = mockk(relaxed = true) {
            coEvery { connectionStatus } returns connectionStatusFlow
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

    private val samplePeriod1Replay = SavedReplay(
        id = "r1", filePath = "/tmp/r1.mp4", createdAtMs = 0L, durationMs = 800L,
        label = "Replay 1", periodNumber = 1,
    )

    /** Five video packets 200ms apart, spanning 800ms — enough for a mid-clip stop to be observable. */
    private val fivePacketClip = listOf(
        EncodedPacket(ByteArray(0), timestampUs = 0L,       isKeyFrame = true,  isVideo = true),
        EncodedPacket(ByteArray(0), timestampUs = 200_000L, isKeyFrame = false, isVideo = true),
        EncodedPacket(ByteArray(0), timestampUs = 400_000L, isKeyFrame = false, isVideo = true),
        EncodedPacket(ByteArray(0), timestampUs = 600_000L, isKeyFrame = false, isVideo = true),
        EncodedPacket(ByteArray(0), timestampUs = 800_000L, isKeyFrame = false, isVideo = true),
    )

    @Test
    fun `stopReplayAndReturnToLive stops a saved replay mid-clip and returns to live`() = runTest {
        connectionStatusFlow.value = StreamStatus.Live
        testDispatcher.scheduler.advanceUntilIdle()
        coEvery { replayStoragePort.loadReplayPackets(samplePeriod1Replay) } returns
            Result.success(fivePacketClip)

        viewModel.playSavedReplay(samplePeriod1Replay)
        // Advance past the 120ms pre-roll (see playPacketsLiveInternal) and the
        // first packet (timestamp 0, no wait needed), landing inside the delay()
        // before the SECOND packet — i.e. genuinely mid-clip, not before it starts.
        testDispatcher.scheduler.advanceTimeBy(150)
        testDispatcher.scheduler.runCurrent()
        assertTrue(viewModel.uiState.value.replayJobActive)

        viewModel.stopReplayAndReturnToLive()
        testDispatcher.scheduler.advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isReplaying)
        assertFalse(viewModel.uiState.value.replayJobActive)
        assertEquals(0f, viewModel.uiState.value.replayProgress)
        // Cut short mid-clip — some packets went out, but not all five.
        verify(atLeast = 1) { streamPublisherPort.publish(any()) }
        verify(atMost = 3) { streamPublisherPort.publish(any()) }
    }

    @Test
    fun `onReplayButtonPressed during a replay asks for confirmation, and confirming stops it`() = runTest {
        connectionStatusFlow.value = StreamStatus.Live
        testDispatcher.scheduler.advanceUntilIdle()
        coEvery { replayStoragePort.loadReplayPackets(samplePeriod1Replay) } returns
            Result.success(fivePacketClip)

        viewModel.playSavedReplay(samplePeriod1Replay)
        testDispatcher.scheduler.advanceTimeBy(150)
        testDispatcher.scheduler.runCurrent()
        assertTrue(viewModel.uiState.value.replayJobActive)

        // Same button, pressed again mid-playback — asks first; the replay
        // keeps going until confirmed (and never starts a second replay).
        viewModel.onReplayButtonPressed()
        testDispatcher.scheduler.runCurrent()
        assertTrue(viewModel.uiState.value.stopReplayConfirmationVisible)
        assertTrue(viewModel.uiState.value.replayJobActive)

        viewModel.confirmStopReplay()
        testDispatcher.scheduler.advanceUntilIdle()
        assertFalse(viewModel.uiState.value.stopReplayConfirmationVisible)

        assertFalse(viewModel.uiState.value.isReplaying)
        assertFalse(viewModel.uiState.value.replayJobActive)
        verify(atMost = 3) { streamPublisherPort.publish(any()) }
    }

    @Test
    fun `switching camera while live re-syncs the stream rotation to the new camera`() = runTest {
        // Regression: USB camera (0°) → rear camera (90°) mid-stream left the
        // GL compositor on 0°, so YouTube got a sideways, stretched picture
        // while the phone preview looked fine.
        connectionStatusFlow.value = StreamStatus.Live
        advanceShort()
        val surface = mockk<Surface>(relaxed = true)
        viewModel.startCameraPreview(surface)
        advanceShort()

        every { videoCapturePort.getVideoRotationDegrees() } returns 90
        viewModel.switchCameraSource(CameraSource.BUILT_IN_BACK)
        advanceShort()

        verifyOrder {
            videoCapturePort.setCameraSource(CameraSource.BUILT_IN_BACK)
            videoCapturePort.startPreview(any<List<Surface>>())
            overlayRendererPort.updateVideoRotation(90)
        }
    }

    @Test
    fun `dismissing the stop-replay confirmation keeps the replay playing`() = runTest {
        connectionStatusFlow.value = StreamStatus.Live
        testDispatcher.scheduler.advanceUntilIdle()
        coEvery { replayStoragePort.loadReplayPackets(samplePeriod1Replay) } returns
            Result.success(fivePacketClip)

        viewModel.playSavedReplay(samplePeriod1Replay)
        testDispatcher.scheduler.advanceTimeBy(150)
        testDispatcher.scheduler.runCurrent()

        viewModel.onReplayButtonPressed()
        testDispatcher.scheduler.runCurrent()
        viewModel.dismissStopReplayConfirmation()
        testDispatcher.scheduler.advanceTimeBy(100)
        testDispatcher.scheduler.runCurrent()

        assertFalse(viewModel.uiState.value.stopReplayConfirmationVisible)
        assertTrue(viewModel.uiState.value.replayJobActive)
        assertTrue(viewModel.uiState.value.isReplaying)
    }

    /** advanceUntilIdle() can hang on the ViewModel's endless watchdog loops; step a little instead. */
    private fun advanceShort() {
        testDispatcher.scheduler.advanceTimeBy(100)
        testDispatcher.scheduler.runCurrent()
    }
}
