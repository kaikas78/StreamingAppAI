package com.example.salibandystreamingapp.presentation.gameselection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.SavedTeam
import com.example.salibandystreamingapp.domain.model.Team
import com.example.salibandystreamingapp.domain.model.TeamId
import com.example.salibandystreamingapp.domain.port.inbound.SelectGameUseCase
import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import com.example.salibandystreamingapp.infrastructure.storage.db.SavedTeamDao
import com.example.salibandystreamingapp.infrastructure.storage.db.SavedTeamEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class GameSelectionViewModel @Inject constructor(
    private val selectGameUseCase: SelectGameUseCase,
    private val configurationPort: ConfigurationPort,
    private val savedTeamDao: SavedTeamDao
) : ViewModel() {

    private val _uiState = MutableStateFlow<GameSelectionUiState>(GameSelectionUiState.Loading)
    val uiState: StateFlow<GameSelectionUiState> = _uiState.asStateFlow()

    private val _torneopalEnabled = MutableStateFlow(true)
    val torneopalEnabled: StateFlow<Boolean> = _torneopalEnabled.asStateFlow()

    /** Pre-loaded logo URLs from settings — used to pre-fill the manual entry form. */
    private val _savedHomeLogoUrl = MutableStateFlow("")
    val savedHomeLogoUrl: StateFlow<String> = _savedHomeLogoUrl.asStateFlow()

    private val _savedAwayLogoUrl = MutableStateFlow("")
    val savedAwayLogoUrl: StateFlow<String> = _savedAwayLogoUrl.asStateFlow()

    /** Pre-loaded roster CSVs — pre-fill the roster fields on the start page. */
    private val _savedHomeRosterCsv = MutableStateFlow("")
    val savedHomeRosterCsv: StateFlow<String> = _savedHomeRosterCsv.asStateFlow()

    private val _savedAwayRosterCsv = MutableStateFlow("")
    val savedAwayRosterCsv: StateFlow<String> = _savedAwayRosterCsv.asStateFlow()

    /** All persisted teams, ordered alphabetically, available for prefill. */
    val savedTeams: StateFlow<List<SavedTeam>> = savedTeamDao.getAll()
        .map { list ->
            list.map { e ->
                SavedTeam(
                    id        = e.id,
                    name      = e.name,
                    shortName = e.shortName,
                    logoUri   = e.logoUri,
                    rosterCsv = e.rosterCsv
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init { loadGames() }

    fun loadGames() {
        viewModelScope.launch {
            _torneopalEnabled.value    = configurationPort.isTorneopalEnabled()
            _savedHomeLogoUrl.value    = configurationPort.getHomeTeamLogoUrl()
            _savedAwayLogoUrl.value    = configurationPort.getAwayTeamLogoUrl()
            _savedHomeRosterCsv.value  = configurationPort.getHomeTeamRosterCsv()
            _savedAwayRosterCsv.value  = configurationPort.getAwayTeamRosterCsv()
            _uiState.value = GameSelectionUiState.Loading
            selectGameUseCase.execute()
                .onSuccess { games -> _uiState.value = GameSelectionUiState.Success(games) }
                .onFailure { error ->
                    _uiState.value = GameSelectionUiState.Error(error.message ?: "Failed to load games")
                }
        }
    }

    /** Save rosters to DataStore so StreamingViewModel can load them when the game starts. */
    fun saveRosters(homeCsv: String, awayCsv: String) {
        viewModelScope.launch {
            configurationPort.saveHomeTeamRosterCsv(homeCsv)
            configurationPort.saveAwayTeamRosterCsv(awayCsv)
        }
    }

    /**
     * Persist a team to the local database. If a team with the same name already exists
     * it is replaced (upsert by matching id or creating a new one).
     */
    fun saveTeam(
        id: String?,
        name: String,
        shortName: String,
        logoUri: String,
        rosterCsv: String
    ) {
        viewModelScope.launch {
            savedTeamDao.upsert(
                SavedTeamEntity(
                    id        = id ?: UUID.randomUUID().toString(),
                    name      = name.trim(),
                    shortName = shortName.trim().ifBlank { name.trim().take(4) },
                    logoUri   = logoUri.trim(),
                    rosterCsv = rosterCsv
                )
            )
        }
    }

    /** Remove a team from the local database. */
    fun deleteTeam(id: String) {
        viewModelScope.launch { savedTeamDao.deleteById(id) }
    }

    /**
     * Build a [Game] from manually entered values (used when Torneopal is disabled).
     * [homeLogoUrl] and [awayLogoUrl] are optional — pass blank to omit.
     */
    fun createManualGame(
        homeName: String,
        awayName: String,
        homeLogoUrl: String,
        awayLogoUrl: String,
    ): Game = Game(
        id             = GameId(UUID.randomUUID().toString()),
        homeTeam       = Team(
            id        = TeamId(""),
            name      = homeName,
            shortName = homeName,
            logoUri   = homeLogoUrl.ifBlank { null },
        ),
        awayTeam       = Team(
            id        = TeamId(""),
            name      = awayName,
            shortName = awayName,
            logoUri   = awayLogoUrl.ifBlank { null },
        ),
        scheduledStart = System.currentTimeMillis(),
        venue          = "",
        tournamentName = ""
    )
}
