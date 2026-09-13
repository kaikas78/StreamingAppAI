package com.example.salibandystreamingapp.infrastructure.torneopal

import com.example.salibandystreamingapp.domain.model.TeamId
import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.RosterPlayerDto
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.TeamDetailResponse
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.TeamRosterDto
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Focused tests for [TorneopalApiAdapter.getTeamRoster] — the "load player list from
 * Torneopal" capability. Existing games/score/goals behavior is covered elsewhere.
 */
class TorneopalApiAdapterRosterTest {

    private lateinit var apiService: TorneopalApiService
    private lateinit var configurationPort: ConfigurationPort
    private lateinit var adapter: TorneopalApiAdapter

    private val teamId = TeamId("team-1")

    @BeforeEach
    fun setUp() {
        apiService = mockk()
        configurationPort = mockk()
        adapter = TorneopalApiAdapter(apiService, configurationPort)
    }

    @Test
    fun `returns mock roster when Torneopal is disabled`() = runTest {
        coEvery { configurationPort.isTorneopalEnabled() } returns false

        val result = adapter.getTeamRoster(teamId)

        assertTrue(result.isSuccess)
        assertTrue(result.getOrNull()?.isNotEmpty() == true)
    }

    @Test
    fun `maps API response to players when Torneopal is enabled`() = runTest {
        coEvery { configurationPort.isTorneopalEnabled() } returns true
        coEvery { apiService.getTeam(teamId.value) } returns TeamDetailResponse(
            team = TeamRosterDto(
                id = teamId.value,
                name = "Classic Helsinki",
                players = listOf(
                    RosterPlayerDto(firstName = "Mikko", lastName = "Mäkinen", shirtNumber = "7")
                )
            )
        )

        val result = adapter.getTeamRoster(teamId)

        assertTrue(result.isSuccess)
        assertEquals(1, result.getOrNull()?.size)
        assertEquals(7, result.getOrNull()?.first()?.number)
        assertEquals("Mikko Mäkinen", result.getOrNull()?.first()?.name)
    }

    @Test
    fun `returns failure when API returns null body`() = runTest {
        coEvery { configurationPort.isTorneopalEnabled() } returns true
        coEvery { apiService.getTeam(teamId.value) } returns null

        val result = adapter.getTeamRoster(teamId)

        assertTrue(result.isFailure)
    }

    @Test
    fun `returns failure when API throws`() = runTest {
        coEvery { configurationPort.isTorneopalEnabled() } returns true
        coEvery { apiService.getTeam(teamId.value) } throws RuntimeException("network error")

        val result = adapter.getTeamRoster(teamId)

        assertTrue(result.isFailure)
        assertEquals("network error", result.exceptionOrNull()?.message)
    }

    @Test
    fun `falls back to the key-less call when the keyed call is rejected (opponent team)`() = runTest {
        // Our api_key is club-scoped and Torneopal rejects it for another
        // club's team_id (an opponent) — confirmed by live testing, this is
        // exactly the "still fails" bug report for opponent roster fetches.
        // The public results site fetches opponent rosters with no api_key
        // at all, so getTeamRoster should fall back to that key-less call
        // rather than surfacing the keyed rejection as a final failure.
        coEvery { configurationPort.isTorneopalEnabled() } returns true
        coEvery { apiService.getTeam(teamId.value) } throws RuntimeException(
            "Torneopal did not return usable data for this request — this usually " +
                "means the team_id isn't accessible with this api_key"
        )
        coEvery { apiService.getTeamNoAuth(teamId.value) } returns TeamDetailResponse(
            team = TeamRosterDto(
                id = teamId.value,
                name = "Opponent Team",
                players = listOf(
                    RosterPlayerDto(firstName = "Ville", lastName = "Virtanen", shirtNumber = "15")
                )
            )
        )

        val result = adapter.getTeamRoster(teamId)

        assertTrue(result.isSuccess)
        assertEquals(1, result.getOrNull()?.size)
        assertEquals(15, result.getOrNull()?.first()?.number)
        assertEquals("Ville Virtanen", result.getOrNull()?.first()?.name)
    }

    @Test
    fun `returns the original keyed failure when both the keyed and key-less calls fail`() = runTest {
        coEvery { configurationPort.isTorneopalEnabled() } returns true
        coEvery { apiService.getTeam(teamId.value) } throws RuntimeException("keyed error")
        coEvery { apiService.getTeamNoAuth(teamId.value) } throws RuntimeException("no-auth error")

        val result = adapter.getTeamRoster(teamId)

        assertTrue(result.isFailure)
        assertEquals("keyed error", result.exceptionOrNull()?.message)
    }
}
