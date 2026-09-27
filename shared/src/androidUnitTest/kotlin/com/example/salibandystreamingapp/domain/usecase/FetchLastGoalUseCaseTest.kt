package com.example.salibandystreamingapp.domain.usecase

import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.GoalEvent
import com.example.salibandystreamingapp.domain.model.MatchTeamSide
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

class FetchLastGoalUseCaseTest {

    private lateinit var gameDataPort: GameDataPort
    private lateinit var useCase: FetchLastGoalUseCaseImpl

    private val gameId = GameId("game-1")
    private val goal = GoalEvent(
        scorer = Player(12, "Halonen Silja"),
        assist = Player(52, "Haaponiemi Sofia"),
        homeGoals = 1,
        awayGoals = 1,
        period = Period.InProgress(1),
        gameTimeSeconds = 231,
        scoringTeam = MatchTeamSide.HOME,
    )

    @BeforeEach
    fun setUp() {
        gameDataPort = mockk()
        useCase = FetchLastGoalUseCaseImpl(gameDataPort)
    }

    @Test
    fun `should return the port's last goal`() = runTest {
        coEvery { gameDataPort.getLastGoal(gameId) } returns Result.success(goal)

        val result = useCase.execute(gameId)

        assertTrue(result.isSuccess)
        assertEquals(goal, result.getOrNull())
    }

    @Test
    fun `should return null when no goal has been scored`() = runTest {
        coEvery { gameDataPort.getLastGoal(gameId) } returns Result.success(null)

        assertNull(useCase.execute(gameId).getOrNull())
    }

    @Test
    fun `should propagate port failure`() = runTest {
        coEvery { gameDataPort.getLastGoal(gameId) } returns Result.failure(RuntimeException("boom"))

        val result = useCase.execute(gameId)

        assertTrue(result.isFailure)
        assertEquals("boom", result.exceptionOrNull()?.message)
    }
}
