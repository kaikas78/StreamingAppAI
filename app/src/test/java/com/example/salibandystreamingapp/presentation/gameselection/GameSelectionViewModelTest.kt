package com.example.salibandystreamingapp.presentation.gameselection

import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.Player
import com.example.salibandystreamingapp.domain.model.Team
import com.example.salibandystreamingapp.domain.model.TeamId
import com.example.salibandystreamingapp.domain.port.inbound.FetchTeamRosterUseCase
import com.example.salibandystreamingapp.domain.port.inbound.SelectGameUseCase
import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import com.example.salibandystreamingapp.infrastructure.storage.db.SavedTeamDao
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GameSelectionViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var selectGameUseCase: SelectGameUseCase
    private lateinit var fetchTeamRosterUseCase: FetchTeamRosterUseCase
    private lateinit var configurationPort: ConfigurationPort
    private lateinit var savedTeamDao: SavedTeamDao
    private lateinit var viewModel: GameSelectionViewModel

    private val homeTeamId = TeamId("home-1")
    private val awayTeamId = TeamId("away-1")
    private val game = Game(
        id = GameId("game-1"),
        homeTeam = Team(homeTeamId, "Classic Helsinki", "CLA", null),
        awayTeam = Team(awayTeamId, "SB-Pro Tampere", "SBP", null),
        scheduledStart = System.currentTimeMillis(),
        venue = "Helsinki Ice Hall",
        tournamentName = "Salibandyliiga"
    )

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        selectGameUseCase = mockk {
            coEvery { execute() } returns Result.success(listOf(game))
        }
        fetchTeamRosterUseCase = mockk()
        configurationPort = mockk(relaxed = true) {
            coEvery { isTorneopalEnabled() } returns true
        }
        savedTeamDao = mockk {
            coEvery { getAll() } returns flowOf(emptyList())
        }
        viewModel = GameSelectionViewModel(
            selectGameUseCase, fetchTeamRosterUseCase, configurationPort, savedTeamDao
        )
        testDispatcher.scheduler.advanceUntilIdle()
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `fetchHomeRosterFromTorneopal fills home roster CSV on success`() = runTest {
        coEvery { fetchTeamRosterUseCase.execute(homeTeamId) } returns
            Result.success(listOf(Player(7, "Mikko Mäkinen"), Player(15, "Ville Virtanen")))

        viewModel.fetchHomeRosterFromTorneopal(homeTeamId)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("7,Mikko Mäkinen\n15,Ville Virtanen", viewModel.fetchedHomeRosterCsv.value?.csv)
        assertEquals(RosterFetchState.Idle, viewModel.rosterFetchState.value)
    }

    @Test
    fun `fetchAwayRosterFromTorneopal only updates away roster`() = runTest {
        coEvery { fetchTeamRosterUseCase.execute(awayTeamId) } returns
            Result.success(listOf(Player(9, "Ari Aaltonen")))

        viewModel.fetchAwayRosterFromTorneopal(awayTeamId)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("9,Ari Aaltonen", viewModel.fetchedAwayRosterCsv.value?.csv)
        assertEquals(null, viewModel.fetchedHomeRosterCsv.value)
    }

    @Test
    fun `fetch failure surfaces an error state and leaves roster unset`() = runTest {
        coEvery { fetchTeamRosterUseCase.execute(homeTeamId) } returns
            Result.failure(RuntimeException("network error"))

        viewModel.fetchHomeRosterFromTorneopal(homeTeamId)
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(viewModel.rosterFetchState.value is RosterFetchState.Error)
        assertEquals(
            "network error",
            (viewModel.rosterFetchState.value as RosterFetchState.Error).message
        )
        assertEquals(null, viewModel.fetchedHomeRosterCsv.value)
    }
}
