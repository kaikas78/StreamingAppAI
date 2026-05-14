package com.example.salibandystreamingapp.domain.usecase

import app.cash.turbine.test
import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.Period
import com.example.salibandystreamingapp.domain.model.Score
import com.example.salibandystreamingapp.domain.port.outbound.GameDataPort
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class SyncScoreUseCaseTest {

    private lateinit var gameDataPort: GameDataPort
    private lateinit var useCase: SyncScoreUseCaseImpl

    private val gameId = GameId("test-game-123")
    private val initialScore = Score(
        homeGoals = 0,
        awayGoals = 1,
        period = Period.InProgress(1),
        gameTimeSeconds = 300,
        fetchedAt = System.currentTimeMillis()
    )

    @BeforeEach
    fun setUp() {
        gameDataPort = mockk()
        useCase = SyncScoreUseCaseImpl(gameDataPort)
    }

    @Test
    fun `should emit score on first poll`() = runTest {
        coEvery { gameDataPort.getLiveScore(gameId) } returns Result.success(initialScore)

        useCase.execute(gameId, intervalSeconds = 1).test {
            val first = awaitItem()
            assertEquals(0, first.homeGoals)
            assertEquals(1, first.awayGoals)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `should continue emitting on subsequent polls`() = runTest {
        val updatedScore = initialScore.copy(homeGoals = 1)
        var callCount = 0
        coEvery { gameDataPort.getLiveScore(gameId) } answers {
            callCount++
            if (callCount == 1) Result.success(initialScore)
            else Result.success(updatedScore)
        }

        useCase.execute(gameId, intervalSeconds = 1).test {
            val first = awaitItem()
            assertEquals(0, first.homeGoals)

            val second = awaitItem()
            assertEquals(1, second.homeGoals)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `should not cancel on single fetch error`() = runTest {
        var callCount = 0
        coEvery { gameDataPort.getLiveScore(gameId) } answers {
            callCount++
            if (callCount == 1) Result.failure(RuntimeException("Network error"))
            else Result.success(initialScore)
        }

        useCase.execute(gameId, intervalSeconds = 1).test {
            // First call fails silently, second succeeds
            val first = awaitItem()
            assertEquals(0, first.homeGoals)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
