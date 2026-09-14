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

}
