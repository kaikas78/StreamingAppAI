package com.example.salibandystreamingapp.domain.usecase

import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.Team
import com.example.salibandystreamingapp.domain.model.TeamId
import com.example.salibandystreamingapp.domain.port.outbound.GameDataPort
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class SelectGameUseCaseTest {

    private lateinit var gameDataPort: GameDataPort
    private lateinit var useCase: SelectGameUseCaseImpl

    private val sampleGame = Game(
        id = GameId("game-1"),
        homeTeam = Team(TeamId("team-1"), "Helsinki Floorball Team", "HFT", null),
        awayTeam = Team(TeamId("team-2"), "Espoo Eagles", "ESE", null),
        scheduledStart = System.currentTimeMillis(),
        venue = "Helsinki Arena",
        tournamentName = "SM-liiga"
    )

    @BeforeEach
    fun setUp() {
        gameDataPort = mockk()
        useCase = SelectGameUseCaseImpl(gameDataPort)
    }

    @Test
    fun `should return mapped game list on success`() = runTest {
        coEvery { gameDataPort.getUpcomingGames() } returns Result.success(listOf(sampleGame))

        val result = useCase.execute()

        assertTrue(result.isSuccess)
        assertEquals(1, result.getOrNull()?.size)
        assertEquals("game-1", result.getOrNull()?.first()?.id?.value)
    }

    @Test
    fun `should return failure on port error`() = runTest {
        coEvery { gameDataPort.getUpcomingGames() } returns
            Result.failure(RuntimeException("API unavailable"))

        val result = useCase.execute()

        assertTrue(result.isFailure)
        assertEquals("API unavailable", result.exceptionOrNull()?.message)
    }

    @Test
    fun `should return empty list when no games available`() = runTest {
        coEvery { gameDataPort.getUpcomingGames() } returns Result.success(emptyList())

        val result = useCase.execute()

        assertTrue(result.isSuccess)
        assertTrue(result.getOrNull()?.isEmpty() == true)
    }
}
