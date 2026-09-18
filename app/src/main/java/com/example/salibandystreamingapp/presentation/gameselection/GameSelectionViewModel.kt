package com.example.salibandystreamingapp.presentation.gameselection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.SavedTeam
import com.example.salibandystreamingapp.domain.model.Team
import com.example.salibandystreamingapp.domain.model.TeamId
import com.example.salibandystreamingapp.domain.port.inbound.FetchTeamRosterUseCase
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
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

/** Result of fetching a roster from Torneopal for a single field (home or away). */
data class FetchedRoster(val csv: String, val requestId: Long = System.nanoTime())

/** UI-visible state for the "Hae Torneopalista" roster fetch action. */
sealed class RosterFetchState {
    object Idle : RosterFetchState()
    object Loading : RosterFetchState()
    data class Error(val message: String) : RosterFetchState()
}

@HiltViewModel
class GameSelectionViewModel @Inject constructor(
    private val selectGameUseCase: SelectGameUseCase,
    private val fetchTeamRosterUseCase: FetchTeamRosterUseCase,
    private val configurationPort: ConfigurationPort,
    private val savedTeamDao: SavedTeamDao
) : ViewModel() {

    private val _uiState = MutableStateFlow<GameSelectionUiState>(GameSelectionUiState.Loading)
    val uiState: StateFlow<GameSelectionUiState> = _uiState.asStateFlow()

    private val _torneopalEnabled = MutableStateFlow(true)
    val torneopalEnabled: StateFlow<Boolean> = _torneopalEnabled.asStateFlow()

    /**
     * The day currently being browsed for Torneopal games — defaults to
     * today. Changed via [selectDate]/[goToPreviousDay]/[goToNextDay]/
     * [goToToday] so the operator can look ahead to a future day's schedule
     * (and set up teams/rosters for that game in advance) when nothing is
     * scheduled today yet.
     */
    private val _selectedDate = MutableStateFlow(LocalDate.now())
    val selectedDate: StateFlow<LocalDate> = _selectedDate.asStateFlow()

    /** Pre-loaded logo URLs from settings — used to pre-fill the manual entry form. */
    private val _savedHomeLogoUrl = MutableStateFlow("")
    val savedHomeLogoUrl: StateFlow<String> = _savedHomeLogoUrl.asStateFlow()

    private val _savedAwayLogoUrl = MutableStateFlow("")
    val savedAwayLogoUrl: StateFlow<String> = _savedAwayLogoUrl.asStateFlow()

    /** Pre-loaded default team background colors — pre-fill the color pickers on the start page. */
    private val _savedHomeBgColor = MutableStateFlow("")
    val savedHomeBgColor: StateFlow<String> = _savedHomeBgColor.asStateFlow()

    private val _savedAwayBgColor = MutableStateFlow("")
    val savedAwayBgColor: StateFlow<String> = _savedAwayBgColor.asStateFlow()

    /** Pre-loaded roster CSVs — pre-fill the roster fields on the start page. */
    private val _savedHomeRosterCsv = MutableStateFlow("")
    val savedHomeRosterCsv: StateFlow<String> = _savedHomeRosterCsv.asStateFlow()

    private val _savedAwayRosterCsv = MutableStateFlow("")
    val savedAwayRosterCsv: StateFlow<String> = _savedAwayRosterCsv.asStateFlow()

    /** Loading/error state for the "Hae Torneopalista" roster fetch buttons. */
    private val _rosterFetchState = MutableStateFlow<RosterFetchState>(RosterFetchState.Idle)
    val rosterFetchState: StateFlow<RosterFetchState> = _rosterFetchState.asStateFlow()

    /** Emits a new value each time a home/away roster fetch from Torneopal succeeds. */
    private val _fetchedHomeRosterCsv = MutableStateFlow<FetchedRoster?>(null)
    val fetchedHomeRosterCsv: StateFlow<FetchedRoster?> = _fetchedHomeRosterCsv.asStateFlow()

    private val _fetchedAwayRosterCsv = MutableStateFlow<FetchedRoster?>(null)
    val fetchedAwayRosterCsv: StateFlow<FetchedRoster?> = _fetchedAwayRosterCsv.asStateFlow()

    /** All persisted teams, ordered alphabetically, available for prefill. */
    val savedTeams: StateFlow<List<SavedTeam>> = savedTeamDao.getAll()
        .map { list ->
            list.map { e ->
                SavedTeam(
                    id         = e.id,
                    name       = e.name,
                    shortName  = e.shortName,
                    logoUri    = e.logoUri,
                    rosterCsv  = e.rosterCsv,
                    bgColorHex = e.bgColorHex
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
            _savedHomeBgColor.value    = configurationPort.getHomeTeamBgColor()
            _savedAwayBgColor.value    = configurationPort.getAwayTeamBgColor()
            _savedHomeRosterCsv.value  = configurationPort.getHomeTeamRosterCsv()
            _savedAwayRosterCsv.value  = configurationPort.getAwayTeamRosterCsv()
            _uiState.value = GameSelectionUiState.Loading
            // Reloading "today" keeps using execute() (rather than
            // executeForDate(LocalDate.now())) so this stays exactly the
            // plain today-only call it always was; only browsing to a
            // different day switches to the date-parameterised call.
            val date = _selectedDate.value
            val result = if (date == LocalDate.now()) {
                selectGameUseCase.execute()
            } else {
                selectGameUseCase.executeForDate(date)
            }
            result
                .onSuccess { games -> _uiState.value = GameSelectionUiState.Success(games) }
                .onFailure { error ->
                    _uiState.value = GameSelectionUiState.Error(error.message ?: "Failed to load games")
                }
        }
    }

    /**
     * Switch which day's Torneopal schedule is shown and reload it. Used by
     * the day-stepper controls on the game list so the operator can browse
     * ahead to a future day (e.g. when nothing is scheduled today) and start
     * setting up teams/rosters for that game early.
     */
    fun selectDate(date: LocalDate) {
        _selectedDate.value = date
        loadGames()
    }

    /** Step back one day. Never goes earlier than today — past games aren't
     *  useful for advance team/roster setup. */
    fun goToPreviousDay() {
        val previous = _selectedDate.value.minusDays(1)
        if (!previous.isBefore(LocalDate.now())) selectDate(previous)
    }

    /** Step forward one day. */
    fun goToNextDay() {
        selectDate(_selectedDate.value.plusDays(1))
    }

    /** Jump back to today. */
    fun goToToday() {
        selectDate(LocalDate.now())
    }

    /** Save rosters to DataStore so StreamingViewModel can load them when the game starts. */
    fun saveRosters(homeCsv: String, awayCsv: String) {
        viewModelScope.launch {
            configurationPort.saveHomeTeamRosterCsv(homeCsv)
            configurationPort.saveAwayTeamRosterCsv(awayCsv)
        }
    }

    /** Fetch [teamId]'s roster from Torneopal and expose it as CSV for the home roster field. */
    fun fetchHomeRosterFromTorneopal(teamId: TeamId) = fetchRosterFromTorneopal(teamId, isHome = true)

    /** Fetch [teamId]'s roster from Torneopal and expose it as CSV for the away roster field. */
    fun fetchAwayRosterFromTorneopal(teamId: TeamId) = fetchRosterFromTorneopal(teamId, isHome = false)

    private fun fetchRosterFromTorneopal(teamId: TeamId, isHome: Boolean) {
        viewModelScope.launch {
            _rosterFetchState.value = RosterFetchState.Loading
            fetchTeamRosterUseCase.execute(teamId)
                .onSuccess { players ->
                    val csv = players.joinToString("\n") { "${it.number},${it.name}" }
                    if (isHome) {
                        _fetchedHomeRosterCsv.value = FetchedRoster(csv)
                    } else {
                        _fetchedAwayRosterCsv.value = FetchedRoster(csv)
                    }
                    _rosterFetchState.value = RosterFetchState.Idle
                }
                .onFailure { error ->
                    if (isHome) {
                        _rosterFetchState.value =
                            RosterFetchState.Error(error.message ?: "Kokoonpanon haku Torneopalista epäonnistui")
                    } else {
                        // Opponent-roster fetches routinely fail here — our
                        // api_key only authorizes our own club's teams, and
                        // Torneopal's Cloudflare edge protection blocks any
                        // key-less fallback outright (see
                        // TorneopalApiAdapter.getTeamRoster's KDoc — there is
                        // no automatic path to another club's roster via this
                        // API). Rather than leaving the operator with an
                        // empty away-roster field and a blocking error, drop
                        // in one placeholder player so the game can still be
                        // started; the operator can retype the real names
                        // and numbers over it once they have them.
                        _fetchedAwayRosterCsv.value = FetchedRoster(DEFAULT_OPPONENT_ROSTER_CSV)
                        _rosterFetchState.value = RosterFetchState.Error(
                            (error.message ?: "Vierasjoukkueen kokoonpanon haku Torneopalista epäonnistui") +
                                " — käytetään oletuskokoonpanoa (0, Jane Doe), muokkaa tarvittaessa."
                        )
                    }
                }
        }
    }

    private companion object {
        /** Placeholder away-roster row used when Torneopal can't return an opponent's real roster. */
        const val DEFAULT_OPPONENT_ROSTER_CSV = "0,Jane Doe"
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
        rosterCsv: String,
        bgColorHex: String = ""
    ) {
        viewModelScope.launch {
            savedTeamDao.upsert(
                SavedTeamEntity(
                    id         = id ?: UUID.randomUUID().toString(),
                    name       = name.trim(),
                    shortName  = shortName.trim().ifBlank { name.trim().take(8) },
                    logoUri    = logoUri.trim(),
                    rosterCsv  = rosterCsv,
                    bgColorHex = bgColorHex.trim()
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
        homeShortName: String = "",
        awayShortName: String = "",
        homeLogoUrl: String,
        awayLogoUrl: String,
        homeBgColor: String = "",
        awayBgColor: String = "",
    ): Game = Game(
        id             = GameId(UUID.randomUUID().toString()),
        homeTeam       = Team(
            id         = TeamId(""),
            name       = homeName,
            shortName  = homeShortName.ifBlank { homeName },
            logoUri    = homeLogoUrl.ifBlank { null },
            bgColorHex = homeBgColor.ifBlank { null },
        ),
        awayTeam       = Team(
            id         = TeamId(""),
            name       = awayName,
            shortName  = awayShortName.ifBlank { awayName },
            logoUri    = awayLogoUrl.ifBlank { null },
            bgColorHex = awayBgColor.ifBlank { null },
        ),
        scheduledStart = System.currentTimeMillis(),
        venue          = "",
        tournamentName = ""
    )
}
