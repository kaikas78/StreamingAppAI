package com.example.salibandystreamingapp.domain.usecase

import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.OverlayConfig
import com.example.salibandystreamingapp.domain.model.RtmpTarget
import com.example.salibandystreamingapp.domain.model.StreamStatus
import com.example.salibandystreamingapp.domain.model.Team
import com.example.salibandystreamingapp.domain.model.TeamId
import com.example.salibandystreamingapp.domain.port.outbound.StreamPublisherPort
import com.example.salibandystreamingapp.domain.port.outbound.VideoEncoderPort
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class StartStreamUseCaseTest {

    private lateinit var videoEncoderPort: VideoEncoderPort
    private lateinit var streamPublisherPort: StreamPublisherPort
    private lateinit var useCase: StartStreamUseCaseImpl

    private val game = Game(
        id = GameId("game-1"),
        homeTeam = Team(TeamId("t1"), "Home Team", "HOM", null),
        awayTeam = Team(TeamId("t2"), "Away Team", "AWY", null),
        scheduledStart = System.currentTimeMillis(),
        venue = "Test Arena",
        tournamentName = "Test League"
    )
    private val target = RtmpTarget("rtmp://a.rtmp.youtube.com/live2", "test-stream-key")
    private val config = OverlayConfig()

    @BeforeEach
    fun setUp() {
        videoEncoderPort = mockk(relaxed = true)
        streamPublisherPort = mockk(relaxed = true) {
            coEvery { connectionStatus } returns emptyFlow()
        }
        useCase = StartStreamUseCaseImpl(videoEncoderPort, streamPublisherPort)
    }

    @Test
    fun `should return StreamSession with Connecting status on success`() = runTest {
        coEvery { streamPublisherPort.connect(target) } returns Result.success(Unit)

        val result = useCase.execute(game, target, config)

        assertTrue(result.isSuccess)
        val session = result.getOrNull()!!
        assertEquals(StreamStatus.Connecting, session.status)
        assertEquals(game, session.game)
        assertEquals(target, session.target)
    }

    @Test
    fun `should call encoder configure and start before connect`() = runTest {
        coEvery { streamPublisherPort.connect(target) } returns Result.success(Unit)

        useCase.execute(game, target, config)

        verify { videoEncoderPort.configure(any()) }
        verify { videoEncoderPort.start() }
        coVerify { streamPublisherPort.connect(target) }
    }

    @Test
    fun `should return failure and stop encoder if RTMP connect fails`() = runTest {
        coEvery { streamPublisherPort.connect(target) } returns
            Result.failure(RuntimeException("RTMP connection refused"))

        val result = useCase.execute(game, target, config)

        assertTrue(result.isFailure)
        verify { videoEncoderPort.stop() }
    }
}
