package com.example.salibandystreamingapp.infrastructure.torneopal

import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.MatchDetailDto
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.MatchDetailResponse
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.MatchEventDto
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Focused tests for [TorneopalApiAdapter.getLastGoal] — the goal-scorer
 * banner's data source. There is no dedicated "goals" endpoint on the real
 * Torneopal API (see [TorneopalApiService.getMatch]'s KDoc); goal events are
 * found inside a match's full event log, so these tests exercise that
 * find-the-last-"maali"-and-its-"syotto" logic against event shapes taken
 * from a real match (September 2026 live testing).
 */
class TorneopalApiAdapterGoalTest {

    private lateinit var apiService: TorneopalApiService
    private lateinit var configurationPort: ConfigurationPort
    private lateinit var adapter: TorneopalApiAdapter

    private val gameId = GameId("934643")

    @BeforeEach
    fun setUp() {
        apiService = mockk()
        configurationPort = mockk()
        adapter = TorneopalApiAdapter(apiService, configurationPort)
    }

    @Test
    fun `returns null when Torneopal is disabled`() = runTest {
        coEvery { configurationPort.isTorneopalEnabled() } returns false

        val result = adapter.getLastGoal(gameId)

        assertTrue(result.isSuccess)
        assertNull(result.getOrNull())
    }

    @Test
    fun `returns null when the match has no goal events yet`() = runTest {
        coEvery { configurationPort.isTorneopalEnabled() } returns true
        coEvery { apiService.getMatch(gameId.value) } returns MatchDetailResponse(
            match = MatchDetailDto(events = listOf(
                MatchEventDto(eventId = "1", code = "vaihto", playerName = "Someone"),
            ))
        )

        val result = adapter.getLastGoal(gameId)

        assertTrue(result.isSuccess)
        assertNull(result.getOrNull())
    }

    @Test
    fun `picks the most recent goal and its connected assist out of a full event log`() = runTest {
        // Mirrors a real match's event log: substitutions and other events
        // interleaved with two goals, the second one assisted.
        coEvery { configurationPort.isTorneopalEnabled() } returns true
        coEvery { apiService.getMatch(gameId.value) } returns MatchDetailResponse(
            match = MatchDetailDto(
                events = listOf(
                    MatchEventDto(eventId = "10", code = "vaihto", playerName = "Bench Player"),
                    MatchEventDto(
                        eventId = "11", code = "maali", team = "B",
                        playerName = "Niskanen Matilda", shirtNumber = "4",
                        time = "0:20", period = "1", scoreA = "0", scoreB = "1",
                    ),
                    MatchEventDto(eventId = "12", code = "torjunta", playerName = "Goalie"),
                    MatchEventDto(
                        eventId = "13", code = "maali", team = "A",
                        playerName = "Halonen Silja", shirtNumber = "12",
                        time = "3:51", period = "1", scoreA = "1", scoreB = "1",
                    ),
                    MatchEventDto(
                        eventId = "14", code = "syotto", team = "A",
                        playerName = "Haaponiemi Sofia", shirtNumber = "52",
                        time = "3:51", period = "1", connectedEventId = "13",
                        scoreA = "1", scoreB = "1",
                    ),
                )
            )
        )

        val result = adapter.getLastGoal(gameId)

        assertTrue(result.isSuccess)
        val goal = result.getOrNull()
        assertEquals("Halonen Silja", goal?.scorer?.name)
        assertEquals(12, goal?.scorer?.number)
        assertEquals("Haaponiemi Sofia", goal?.assist?.name)
        assertEquals(1, goal?.homeGoals)
        assertEquals(1, goal?.awayGoals)
    }

    @Test
    fun `returns failure when the API throws`() = runTest {
        coEvery { configurationPort.isTorneopalEnabled() } returns true
        coEvery { apiService.getMatch(gameId.value) } throws RuntimeException("network error")

        val result = adapter.getLastGoal(gameId)

        assertTrue(result.isFailure)
        assertEquals("network error", result.exceptionOrNull()?.message)
    }
}
