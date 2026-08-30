package com.example.salibandystreamingapp.domain.usecase

import com.example.salibandystreamingapp.domain.model.Player
import com.example.salibandystreamingapp.domain.model.TeamId
import com.example.salibandystreamingapp.domain.port.outbound.GameDataPort
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class FetchTeamRosterUseCaseTest {

    private lateinit var gameDataPort: GameDataPort
    private lateinit var useCase: FetchTeamRosterUseCaseImpl

    private val teamId = TeamId("team-1")
    private val roster = listOf(Player(7, "Mikko Mäkinen"), Player(15, "Ville Virtanen"))

    @BeforeEach
    fun setUp() {
        gameDataPort = mockk()
        useCase = FetchTeamRosterUseCaseImpl(gameDataPort)
    }

    @Test
    fun `should return roster on success`() = runTest {
        coEvery { gameDataPort.getTeamRoster(teamId) } returns Result.success(roster)

        val result = useCase.execute(teamId)

        assertTrue(result.isSuccess)
        assertEquals(roster, result.getOrNull())
    }

    @Test
    fun `should return failure on port error`() = runTest {
        coEvery { gameDataPort.getTeamRoster(teamId) } returns
            Result.failure(RuntimeException("API unavailable"))

        val result = useCase.execute(teamId)

        assertTrue(result.isFailure)
        assertEquals("API unavailable", result.exceptionOrNull()?.message)
    }

    @Test
    fun `should return empty list when team has no players`() = runTest {
        coEvery { gameDataPort.getTeamRoster(teamId) } returns Result.success(emptyList())

        val result = useCase.execute(teamId)

        assertTrue(result.isSuccess)
        assertTrue(result.getOrNull()?.isEmpty() == true)
    }
}
