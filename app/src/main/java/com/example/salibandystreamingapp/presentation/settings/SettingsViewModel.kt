package com.example.salibandystreamingapp.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.salibandystreamingapp.domain.model.CameraOption
import com.example.salibandystreamingapp.domain.model.CameraSource
import com.example.salibandystreamingapp.domain.model.SavedStreamKey
import com.example.salibandystreamingapp.domain.model.YouTubeBroadcast
import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import com.example.salibandystreamingapp.domain.port.outbound.VideoCapturePort
import com.example.salibandystreamingapp.domain.port.outbound.YouTubeApiPort
import com.example.salibandystreamingapp.infrastructure.storage.db.SavedStreamKeyDao
import com.example.salibandystreamingapp.infrastructure.storage.db.SavedStreamKeyEntity
import com.example.salibandystreamingapp.infrastructure.youtube.OAuthStateManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class SettingsUiState(
    val youtubeStreamKey: String = "",
    val newStreamKeyName: String = "",
    val torneopalApiKey: String = "",
    val torneopalEnabled: Boolean = true,
    /** Torneopal `team_id` for this club's own team, e.g. "4758" — required so the game list can find your matches. */
    val torneopalTeamId: String = "",
    // Scoreboard appearance
    val homeTeamLogoUrl: String = "",
    val awayTeamLogoUrl: String = "",
    val scoreboardBgColor: String = "#CC000000",
    val scoreboardTextColor: String = "#FFFFFFFF",
    // Goal notification banner
    val goalNotificationEnabled: Boolean = true,
    val goalBannerBgColor: String = "#CC000000",
    val goalBannerTextColor: String = "#FFFFFFFF",
    val goalBannerDurationSeconds: Int = 15,
    // Game clock
    val maxRoundTimeMinutes: Int = 20,
    val roundDisplayVisible: Boolean = true,
    val clockVisible: Boolean = true,
    // Replay
    val replayDurationSeconds: Int = 10,
    // Player rosters (CSV: "number,name" per line)
    val homeTeamRosterCsv: String = "",
    val awayTeamRosterCsv: String = "",
    // Camera
    val cameraSource: CameraSource = CameraSource.AUTO,
    /** Cameras Camera2 currently reports as present — refreshed via [SettingsViewModel.refreshAvailableCameras]. */
    val availableCameras: List<CameraOption> = emptyList(),
    val isSaved: Boolean = false,
    // YouTube OAuth2
    val youtubeOAuthClientId: String = "",
    val isYouTubeConnected: Boolean = false,
    val isLoadingBroadcasts: Boolean = false,
    val youtubeBroadcasts: List<YouTubeBroadcast> = emptyList(),
    val youtubeBroadcastsError: String? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val configurationPort: ConfigurationPort,
    private val videoCapturePort: VideoCapturePort,
    private val youTubeApiPort: YouTubeApiPort,
    private val oAuthStateManager: OAuthStateManager,
    private val savedStreamKeyDao: SavedStreamKeyDao
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    /** All named stream keys the operator has saved, ordered alphabetically. */
    val savedStreamKeys: StateFlow<List<SavedStreamKey>> = savedStreamKeyDao.getAll()
        .map { list -> list.map { SavedStreamKey(id = it.id, name = it.name, key = it.key) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        loadSettings()
        refreshAvailableCameras()
        observeOAuthCallback()
        autoSaveOnChange()
    }

    /**
     * Re-scans Camera2's camera list. Call this when the Settings screen
     * becomes visible (e.g. after plugging in a USB camera) to pick it up
     * without restarting the app — the initial load in [init] only catches
     * whatever was connected when the screen was first opened.
     */
    fun refreshAvailableCameras() {
        _uiState.update { it.copy(availableCameras = videoCapturePort.getAvailableCameras()) }
    }

    /**
     * Watches the [isSaved] flag. Whenever it flips to false (the user changed
     * something), waits 500 ms for further changes to settle, then persists
     * automatically. This makes every slider drag and toggle durable across
     * app restarts without requiring an explicit "Save" tap.
     */
    private fun autoSaveOnChange() {
        _uiState
            .map { it.isSaved }
            .distinctUntilChanged()
            .filter { isSaved -> !isSaved }
            .debounce(500)
            .onEach { saveSettings() }
            .catch { }
            .launchIn(viewModelScope)
    }

    private fun loadSettings() {
        viewModelScope.launch {
            val accessToken = configurationPort.getYouTubeAccessToken()
            _uiState.update {
                it.copy(
                    youtubeStreamKey        = configurationPort.getYouTubeStreamKey() ?: "",
                    torneopalApiKey         = configurationPort.getTorneopalApiKey() ?: "",
                    torneopalEnabled        = configurationPort.isTorneopalEnabled(),
                    torneopalTeamId         = configurationPort.getTorneopalTeamId() ?: "",
                    homeTeamLogoUrl         = configurationPort.getHomeTeamLogoUrl(),
                    awayTeamLogoUrl         = configurationPort.getAwayTeamLogoUrl(),
                    scoreboardBgColor       = configurationPort.getScoreboardBgColor(),
                    scoreboardTextColor     = configurationPort.getScoreboardTextColor(),
                    goalNotificationEnabled    = configurationPort.isGoalNotificationEnabled(),
                    goalBannerBgColor          = configurationPort.getGoalBannerBgColor(),
                    goalBannerTextColor        = configurationPort.getGoalBannerTextColor(),
                    goalBannerDurationSeconds  = configurationPort.getGoalBannerDurationSeconds().coerceIn(5, 20),
                    maxRoundTimeMinutes     = configurationPort.getMaxRoundTimeMinutes(),
                    roundDisplayVisible     = configurationPort.isRoundDisplayVisible(),
                    clockVisible            = configurationPort.isClockVisible(),
                    replayDurationSeconds   = configurationPort.getReplayDurationSeconds(),
                    homeTeamRosterCsv      = configurationPort.getHomeTeamRosterCsv(),
                    awayTeamRosterCsv      = configurationPort.getAwayTeamRosterCsv(),
                    cameraSource           = configurationPort.getCameraSource(),
                    youtubeOAuthClientId   = configurationPort.getYouTubeOAuthClientId(),
                    isYouTubeConnected     = accessToken.isNotBlank(),
                )
            }
            // If already connected, load broadcasts immediately.
            if (accessToken.isNotBlank()) {
                loadBroadcasts(accessToken)
            }
        }
    }

    /**
     * Observe the global OAuth callback flow. When [OAuthStateManager] receives
     * an auth code from the Chrome Custom Tab redirect, exchange it for tokens
     * and then load the user's scheduled broadcasts.
     */
    private fun observeOAuthCallback() {
        oAuthStateManager.authCodeFlow
            .onEach { code ->
                val verifier  = oAuthStateManager.consumeCodeVerifier() ?: return@onEach
                val clientId  = _uiState.value.youtubeOAuthClientId
                if (clientId.isBlank()) return@onEach

                youTubeApiPort.exchangeCodeForTokens(code, verifier, clientId)
                    .onSuccess { (access, refresh) ->
                        configurationPort.saveYouTubeAccessToken(access)
                        if (refresh.isNotBlank()) configurationPort.saveYouTubeRefreshToken(refresh)
                        _uiState.update { it.copy(isYouTubeConnected = true) }
                        loadBroadcasts(access)
                    }
                    .onFailure { error ->
                        _uiState.update { it.copy(youtubeBroadcastsError = "Auth failed: ${error.message}") }
                    }
            }
            .catch { }
            .launchIn(viewModelScope)
    }

    /**
     * Build the Google OAuth2 URL and return it so the composable can open a
     * Chrome Custom Tab. Stores the PKCE code verifier in [OAuthStateManager]
     * for later use during the token exchange.
     */
    fun buildOAuthUrl(): String? {
        val clientId = _uiState.value.youtubeOAuthClientId.trim()
        if (clientId.isBlank()) return null
        val verifier   = oAuthStateManager.generateAndStoreCodeVerifier()
        val challenge  = oAuthStateManager.buildCodeChallenge(verifier)
        return youTubeApiPort.buildAuthUrl(clientId, challenge)
    }

    /** Reload the broadcast list (e.g. on user pull-to-refresh). */
    fun refreshBroadcasts() {
        viewModelScope.launch {
            var accessToken = configurationPort.getYouTubeAccessToken()
            if (accessToken.isBlank()) return@launch

            // Attempt a token refresh if the token might have expired.
            val refreshToken = configurationPort.getYouTubeRefreshToken()
            val clientId     = configurationPort.getYouTubeOAuthClientId()
            if (refreshToken.isNotBlank() && clientId.isNotBlank()) {
                youTubeApiPort.refreshAccessToken(refreshToken, clientId)
                    .onSuccess { newToken ->
                        configurationPort.saveYouTubeAccessToken(newToken)
                        accessToken = newToken
                    }
            }
            loadBroadcasts(accessToken)
        }
    }

    /**
     * Select a broadcast: save its stream key to settings and update the UI.
     * The stream key is then used the next time the user presses "Start Stream."
     */
    fun selectBroadcast(broadcast: YouTubeBroadcast) {
        viewModelScope.launch {
            configurationPort.saveYouTubeStreamKey(broadcast.streamKey)
            configurationPort.saveYouTubeBroadcastId(broadcast.id)
            _uiState.update { it.copy(youtubeStreamKey = broadcast.streamKey, isSaved = false) }
        }
    }

    /** Activate a previously saved named key as the current YouTube stream key. */
    fun selectSavedStreamKey(entry: SavedStreamKey) {
        viewModelScope.launch {
            configurationPort.saveYouTubeStreamKey(entry.key)
            _uiState.update { it.copy(youtubeStreamKey = entry.key, isSaved = false) }
        }
    }

    /** Remove a saved named key. Has no effect on whichever key is currently active. */
    fun deleteSavedStreamKey(id: String) {
        viewModelScope.launch { savedStreamKeyDao.deleteById(id) }
    }

    fun onNewStreamKeyNameChange(name: String) {
        _uiState.update { it.copy(newStreamKeyName = name) }
    }

    /**
     * Save the value currently in the Stream Key field under [name] so it can be
     * quickly re-selected later. If the current key value already matches a saved
     * entry, that entry is renamed/updated in place instead of creating a duplicate.
     */
    fun saveCurrentStreamKeyAs(name: String) {
        val trimmedName = name.trim()
        val key = _uiState.value.youtubeStreamKey.trim()
        if (trimmedName.isBlank() || key.isBlank()) return
        viewModelScope.launch {
            val existingId = savedStreamKeys.value.firstOrNull { it.key == key }?.id
            savedStreamKeyDao.upsert(
                SavedStreamKeyEntity(
                    id   = existingId ?: UUID.randomUUID().toString(),
                    name = trimmedName,
                    key  = key
                )
            )
        }
        _uiState.update { it.copy(newStreamKeyName = "") }
    }

    /** Remove stored YouTube tokens and clear the connected state. */
    fun disconnectYouTube() {
        viewModelScope.launch {
            configurationPort.clearYouTubeTokens()
            _uiState.update {
                it.copy(
                    isYouTubeConnected = false,
                    youtubeBroadcasts  = emptyList(),
                    youtubeBroadcastsError = null
                )
            }
        }
    }

    private suspend fun loadBroadcasts(accessToken: String) {
        _uiState.update { it.copy(isLoadingBroadcasts = true, youtubeBroadcastsError = null) }
        youTubeApiPort.getUpcomingBroadcasts(accessToken)
            .onSuccess { broadcasts ->
                _uiState.update {
                    it.copy(isLoadingBroadcasts = false, youtubeBroadcasts = broadcasts)
                }
            }
            .onFailure { error ->
                _uiState.update {
                    it.copy(
                        isLoadingBroadcasts = false,
                        youtubeBroadcastsError = error.message ?: "Failed to load broadcasts"
                    )
                }
            }
    }

    fun onYoutubeOAuthClientIdChange(id: String) {
        _uiState.update { it.copy(youtubeOAuthClientId = id, isSaved = false) }
    }

    fun onYoutubeStreamKeyChange(key: String)            { _uiState.update { it.copy(youtubeStreamKey = key, isSaved = false) } }
    fun onTorneopalApiKeyChange(key: String)              { _uiState.update { it.copy(torneopalApiKey = key, isSaved = false) } }
    fun onTorneopalEnabledChange(enabled: Boolean)        { _uiState.update { it.copy(torneopalEnabled = enabled, isSaved = false) } }
    fun onTorneopalTeamIdChange(teamId: String)           { _uiState.update { it.copy(torneopalTeamId = teamId, isSaved = false) } }
    fun onHomeTeamLogoUrlChange(url: String)              { _uiState.update { it.copy(homeTeamLogoUrl = url, isSaved = false) } }
    fun onAwayTeamLogoUrlChange(url: String)              { _uiState.update { it.copy(awayTeamLogoUrl = url, isSaved = false) } }
    fun onScoreboardBgColorChange(color: String)          { _uiState.update { it.copy(scoreboardBgColor = color, isSaved = false) } }
    fun onScoreboardTextColorChange(color: String)        { _uiState.update { it.copy(scoreboardTextColor = color, isSaved = false) } }
    fun onGoalNotificationEnabledChange(enabled: Boolean) { _uiState.update { it.copy(goalNotificationEnabled = enabled, isSaved = false) } }
    fun onGoalBannerBgColorChange(color: String)          { _uiState.update { it.copy(goalBannerBgColor = color, isSaved = false) } }
    fun onGoalBannerTextColorChange(color: String)        { _uiState.update { it.copy(goalBannerTextColor = color, isSaved = false) } }
    fun onGoalBannerDurationChange(seconds: Int)          { _uiState.update { it.copy(goalBannerDurationSeconds = seconds, isSaved = false) } }
    fun onMaxRoundTimeChange(minutes: Int)                { _uiState.update { it.copy(maxRoundTimeMinutes = minutes, isSaved = false) } }
    fun onRoundDisplayVisibleChange(visible: Boolean)     { _uiState.update { it.copy(roundDisplayVisible = visible, isSaved = false) } }
    fun onClockVisibleChange(visible: Boolean)            { _uiState.update { it.copy(clockVisible = visible, isSaved = false) } }
    fun onReplayDurationChange(seconds: Int)              { _uiState.update { it.copy(replayDurationSeconds = seconds, isSaved = false) } }
    fun onHomeTeamRosterCsvChange(csv: String)            { _uiState.update { it.copy(homeTeamRosterCsv = csv, isSaved = false) } }
    fun onAwayTeamRosterCsvChange(csv: String)            { _uiState.update { it.copy(awayTeamRosterCsv = csv, isSaved = false) } }
    fun onCameraSourceChange(source: CameraSource)        { _uiState.update { it.copy(cameraSource = source, isSaved = false) } }

    fun saveSettings() {
        viewModelScope.launch {
            with(_uiState.value) {
                configurationPort.saveYouTubeStreamKey(youtubeStreamKey)
                configurationPort.saveTorneopalApiKey(torneopalApiKey)
                configurationPort.setTorneopalEnabled(torneopalEnabled)
                configurationPort.saveTorneopalTeamId(torneopalTeamId)
                configurationPort.saveHomeTeamLogoUrl(homeTeamLogoUrl)
                configurationPort.saveAwayTeamLogoUrl(awayTeamLogoUrl)
                configurationPort.saveScoreboardBgColor(scoreboardBgColor)
                configurationPort.saveScoreboardTextColor(scoreboardTextColor)
                configurationPort.setGoalNotificationEnabled(goalNotificationEnabled)
                configurationPort.saveGoalBannerBgColor(goalBannerBgColor)
                configurationPort.saveGoalBannerTextColor(goalBannerTextColor)
                configurationPort.saveGoalBannerDurationSeconds(goalBannerDurationSeconds)
                configurationPort.saveMaxRoundTimeMinutes(maxRoundTimeMinutes)
                configurationPort.setRoundDisplayVisible(roundDisplayVisible)
                configurationPort.setClockVisible(clockVisible)
                configurationPort.saveReplayDurationSeconds(replayDurationSeconds)
                configurationPort.saveHomeTeamRosterCsv(homeTeamRosterCsv)
                configurationPort.saveAwayTeamRosterCsv(awayTeamRosterCsv)
                configurationPort.setCameraSource(cameraSource)
                configurationPort.saveYouTubeOAuthClientId(youtubeOAuthClientId)
            }
            _uiState.update { it.copy(isSaved = true) }
        }
    }
}
