package com.example.salibandystreamingapp.infrastructure.torneopal

import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.MatchTeamSide
import com.example.salibandystreamingapp.domain.model.Period
import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.MatchDetailDto
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.MatchDetailResponse
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.MatchEventDto
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Focused tests for [TorneopalApiAdapter.getLastPenalty] — the penalty
 * banner's data source, read out of the same `getMatch` event log as goals.
 */
class TorneopalApiAdapterPenaltyTest {

    private lateinit var apiService: TorneopalApiService
    private lateinit var configurationPort: ConfigurationPort
    private lateinit var adapter: TorneopalApiAdapter

    private val gameId = GameId("951503")

    @BeforeEach
    fun setUp() {
        apiService = mockk()
        configurationPort = mockk()
        adapter = TorneopalApiAdapter(apiService, configurationPort)
    }

    @Test
    fun `returns null without calling the API when Torneopal is disabled`() = runTest {
        coEvery { configurationPort.isTorneopalEnabled() } returns false

        val result = adapter.getLastPenalty(gameId)

        assertTrue(result.isSuccess)
        assertNull(result.getOrNull())
        coVerify(exactly = 0) { apiService.getMatch(any()) }
    }

    @Test
    fun `returns null when the match has no penalty events yet`() = runTest {
        coEvery { configurationPort.isTorneopalEnabled() } returns true
        coEvery { apiService.getMatch(gameId.value) } returns MatchDetailResponse(
            match = MatchDetailDto(events = listOf(
                MatchEventDto(eventId = "1", code = "maali", playerName = "Scorer"),
                MatchEventDto(eventId = "2", code = "vaihto", playerName = "Someone"),
            ))
        )

        val result = adapter.getLastPenalty(gameId)

        assertTrue(result.isSuccess)
        assertNull(result.getOrNull())
    }

    @Test
    fun `returns null when the match body is missing`() = runTest {
        coEvery { configurationPort.isTorneopalEnabled() } returns true
        coEvery { apiService.getMatch(gameId.value) } returns MatchDetailResponse(match = null)

        val result = adapter.getLastPenalty(gameId)

        assertTrue(result.isSuccess)
        assertNull(result.getOrNull())
    }

    @Test
    fun `picks the most recent penalty out of a full event log`() = runTest {
        coEvery { configurationPort.isTorneopalEnabled() } returns true
        coEvery { apiService.getMatch(gameId.value) } returns MatchDetailResponse(
            match = MatchDetailDto(
                events = listOf(
                    MatchEventDto(
                        eventId = "20", code = "2min", team = "A",
                        playerName = "First Offender", shirtNumber = "9",
                        time = "1:10", period = "1",
                        codeFi = "2min (KAA)", descriptionText = "Kampitus",
                    ),
                    MatchEventDto(eventId = "21", code = "maali", team = "B", playerName = "Scorer"),
                    MatchEventDto(
                        eventId = "22", code = "2min", team = "B",
                        playerName = "Hokkanen Oliver", shirtNumber = "6",
                        time = "12:05", period = "2",
                        codeFi = "2min (MRK)", descriptionText = "Mailarike",
                    ),
                    MatchEventDto(eventId = "23", code = "torjunta", playerName = "Goalie"),
                )
            )
        )

        val penalty = adapter.getLastPenalty(gameId).getOrNull()

        assertEquals("22", penalty?.eventId)
        assertEquals("Hokkanen Oliver", penalty?.player?.name)
        assertEquals(6, penalty?.player?.number)
        assertEquals("2min (MRK)", penalty?.reasonCode)
        assertEquals("Mailarike", penalty?.reasonText)
        assertEquals(MatchTeamSide.AWAY, penalty?.penalizedTeam)
        assertEquals(Period.InProgress(2), penalty?.period)
        assertEquals(12 * 60 + 5, penalty?.gameTimeSeconds)
    }

    @Test
    fun `returns failure when the API throws`() = runTest {
        coEvery { configurationPort.isTorneopalEnabled() } returns true
        coEvery { apiService.getMatch(gameId.value) } throws RuntimeException("network error")

        val result = adapter.getLastPenalty(gameId)

        assertTrue(result.isFailure)
        assertEquals("network error", result.exceptionOrNull()?.message)
    }
}
