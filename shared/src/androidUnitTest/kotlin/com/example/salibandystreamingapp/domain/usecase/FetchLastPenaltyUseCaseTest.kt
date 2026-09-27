package com.example.salibandystreamingapp.domain.usecase

import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.MatchTeamSide
import com.example.salibandystreamingapp.domain.model.PenaltyEvent
import com.example.salibandystreamingapp.domain.model.Period
import com.example.salibandystreamingapp.domain.model.Player
import com.example.salibandystreamingapp.domain.port.outbound.GameDataPort
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class FetchLastPenaltyUseCaseTest {

    private lateinit var gameDataPort: GameDataPort
    private lateinit var useCase: FetchLastPenaltyUseCaseImpl

    private val gameId = GameId("game-1")
    private val penalty = PenaltyEvent(
        player = Player(6, "Hokkanen Oliver"),
        reasonCode = "2min (MRK)",
        reasonText = "Mailarike",
        penalizedTeam = MatchTeamSide.HOME,
        period = Period.InProgress(2),
        gameTimeSeconds = 125,
        eventId = "e-1",
    )

    @BeforeEach
    fun setUp() {
        gameDataPort = mockk()
        useCase = FetchLastPenaltyUseCaseImpl(gameDataPort)
    }

    @Test
    fun `should return the port's last penalty`() = runTest {
        coEvery { gameDataPort.getLastPenalty(gameId) } returns Result.success(penalty)

        val result = useCase.execute(gameId)

        assertTrue(result.isSuccess)
        assertEquals(penalty, result.getOrNull())
    }

    @Test
    fun `should return null when there is no penalty yet`() = runTest {
        coEvery { gameDataPort.getLastPenalty(gameId) } returns Result.success(null)

        val result = useCase.execute(gameId)

        assertTrue(result.isSuccess)
        assertNull(result.getOrNull())
    }

    @Test
    fun `should propagate port failure`() = runTest {
        coEvery { gameDataPort.getLastPenalty(gameId) } returns Result.failure(RuntimeException("boom"))

        val result = useCase.execute(gameId)

        assertTrue(result.isFailure)
        assertEquals("boom", result.exceptionOrNull()?.message)
    }
}
