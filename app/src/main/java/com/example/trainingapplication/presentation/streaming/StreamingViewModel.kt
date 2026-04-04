package com.example.trainingapplication.presentation.streaming

import android.view.Surface
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.trainingapplication.domain.model.Advertisement
import com.example.trainingapplication.domain.model.Game
import com.example.trainingapplication.domain.model.Period
import com.example.trainingapplication.domain.model.RtmpTarget
import com.example.trainingapplication.domain.model.Score
import com.example.trainingapplication.domain.model.StreamStatus
import com.example.trainingapplication.domain.model.GoalEvent
import com.example.trainingapplication.domain.port.inbound.FetchLastGoalUseCase
import com.example.trainingapplication.domain.port.inbound.StartStreamUseCase
import com.example.trainingapplication.domain.port.inbound.StopStreamUseCase
import com.example.trainingapplication.domain.port.inbound.SyncScoreUseCase
import com.example.trainingapplication.domain.port.inbound.UpdateScoreManuallyUseCase
import com.example.trainingapplication.domain.port.outbound.AssetStoragePort
import com.example.trainingapplication.domain.port.outbound.ConfigurationPort
import com.example.trainingapplication.domain.port.outbound.OverlayRendererPort
import com.example.trainingapplication.domain.port.outbound.StreamPublisherPort
import com.example.trainingapplication.domain.port.outbound.VideoCapturePort
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Duration the goal banner stays visible before auto-dismissing. */
private const val GOAL_BANNER_AUTO_DISMISS_MS = 30_000L

@HiltViewModel
class StreamingViewModel @Inject constructor(
    private val startStreamUseCase: StartStreamUseCase,
    private val stopStreamUseCase: StopStreamUseCase,
    private val syncScoreUseCase: SyncScoreUseCase,
    private val updateScoreManuallyUseCase: UpdateScoreManuallyUseCase,
    private val fetchLastGoalUseCase: FetchLastGoalUseCase,
    private val configurationPort: ConfigurationPort,
    private val streamPublisherPort: StreamPublisherPort,
    private val videoCapturePort: VideoCapturePort,
    private val overlayRendererPort: OverlayRendererPort,
    private val assetStoragePort: AssetStoragePort,
) : ViewModel() {

    private val _uiState = MutableStateFlow(StreamingUiState())
    val uiState: StateFlow<StreamingUiState> = _uiState.asStateFlow()

    /** Cancels the previous auto-dismiss timer whenever a new goal arrives. */
    private var goalDismissJob: Job? = null

    init {
        observeConnectionStatus()
        loadAds()
    }

    fun setGame(game: Game) {
        viewModelScope.launch {
            val torneopalEnabled        = configurationPort.isTorneopalEnabled()
            val homeLogoUrl             = configurationPort.getHomeTeamLogoUrl()
            val awayLogoUrl             = configurationPort.getAwayTeamLogoUrl()
            val scoreboardBgColor       = configurationPort.getScoreboardBgColor()
            val scoreboardTextColor     = configurationPort.getScoreboardTextColor()
            val goalNotificationEnabled = configurationPort.isGoalNotificationEnabled()
            val goalBannerBgColor       = configurationPort.getGoalBannerBgColor()
            val goalBannerTextColor     = configurationPort.getGoalBannerTextColor()
            _uiState.update {
                it.copy(
                    game                    = game,
                    torneopalEnabled        = torneopalEnabled,
                    currentScore            = if (!torneopalEnabled) zeroScore() else null,
                    homeTeamLogoUrl         = homeLogoUrl,
                    awayTeamLogoUrl         = awayLogoUrl,
                    scoreboardBgColor       = scoreboardBgColor,
                    scoreboardTextColor     = scoreboardTextColor,
                    goalNotificationEnabled = goalNotificationEnabled,
                    goalBannerBgColor       = goalBannerBgColor,
                    goalBannerTextColor     = goalBannerTextColor,
                )
            }
        }
    }

    fun startCameraPreview(surface: Surface) { videoCapturePort.startPreview(surface) }
    fun stopCameraPreview()                   { videoCapturePort.stopPreview() }

    // ── Manual score controls ─────────────────────────────────────────────

    fun incrementHomeScore() = adjustScore(homeDelta = +1)
    fun decrementHomeScore() = adjustScore(homeDelta = -1)
    fun incrementAwayScore() = adjustScore(awayDelta = +1)
    fun decrementAwayScore() = adjustScore(awayDelta = -1)

    private fun adjustScore(homeDelta: Int = 0, awayDelta: Int = 0) {
        val current = _uiState.value.currentScore ?: zeroScore()
        val updated = current.copy(
            homeGoals = (current.homeGoals + homeDelta).coerceAtLeast(0),
            awayGoals = (current.awayGoals + awayDelta).coerceAtLeast(0),
            fetchedAt = System.currentTimeMillis()
        )
        _uiState.update { it.copy(currentScore = updated) }
        val sessionId = _uiState.value.session?.id ?: return

        viewModelScope.launch {
            updateScoreManuallyUseCase.execute(sessionId, updated.homeGoals, updated.awayGoals)
        }

        // In manual mode Torneopal is off so there is no player data to fetch.
        // Still show the banner (without player info) when a goal is scored.
        val scored = homeDelta > 0 || awayDelta > 0
        if (scored && _uiState.value.goalNotificationEnabled) {
            showGoalBanner(null) // null = no player info available in manual mode
        }
    }

    // ── Advertisement overlay ─────────────────────────────────────────────

    /**
     * Select [ad] as the active advertisement without changing visibility.
     * If the ad is currently visible, switches the stream to the new ad immediately.
     */
    fun selectAd(ad: Advertisement) {
        val wasVisible = _uiState.value.adVisible
        _uiState.update { it.copy(selectedAd = ad) }
        if (wasVisible) showAd(ad) // keep the stream showing an ad, now the new one
    }

    /**
     * Toggle the selected advertisement on/off in the stream.
     * If no ad is selected yet, picks the first available one.
     */
    fun toggleAdVisibility() {
        val state = _uiState.value
        val ad = state.selectedAd ?: state.availableAds.firstOrNull() ?: return
        if (state.adVisible) hideAd() else showAd(ad)
    }

    // ── Goal banner ───────────────────────────────────────────────────────

    /** Manually dismiss the goal banner (operator tap on ✕). */
    fun dismissGoalBanner() {
        goalDismissJob?.cancel()
        _uiState.update { it.copy(goalBannerVisible = false) }
    }

    // ── Stream lifecycle ──────────────────────────────────────────────────

    fun startStream() {
        val game = _uiState.value.game ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val streamKey     = configurationPort.getYouTubeStreamKey() ?: ""
            val target        = RtmpTarget(url = "rtmp://a.rtmp.youtube.com/live2", streamKey = streamKey)
            val overlayConfig = configurationPort.getDefaultOverlayConfig()

            startStreamUseCase.execute(game, target, overlayConfig)
                .onSuccess { session ->
                    _uiState.update {
                        it.copy(session = session, streamStatus = StreamStatus.Connecting, isLoading = false)
                    }
                    if (_uiState.value.torneopalEnabled) startScoreSync(game)
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = error.message ?: "Failed to start stream")
                    }
                }
        }
    }

    fun stopStream() {
        val sessionId = _uiState.value.session?.id ?: return
        viewModelScope.launch {
            stopStreamUseCase.execute(sessionId)
                .onSuccess { _uiState.update { it.copy(streamStatus = StreamStatus.Stopped, session = null) } }
                .onFailure { error -> _uiState.update { it.copy(errorMessage = error.message) } }
        }
    }

    fun clearError() { _uiState.update { it.copy(errorMessage = null) } }

    fun toggleScoreboardExpanded() {
        _uiState.update { it.copy(scoreboardExpanded = !it.scoreboardExpanded) }
    }

    override fun onCleared() {
        super.onCleared()
        videoCapturePort.stopPreview()
    }

    // ── Private helpers ───────────────────────────────────────────────────

    /** Download [ad] image and push it to the GL overlay renderer. */
    private fun showAd(ad: Advertisement) {
        _uiState.update { it.copy(selectedAd = ad, adVisible = true, adLoading = true) }
        viewModelScope.launch(Dispatchers.IO) {
            overlayRendererPort.updateAdvertisement(ad)
            _uiState.update { it.copy(adLoading = false) }
        }
    }

    /** Remove the ad from the stream but keep it selected for quick re-activation. */
    private fun hideAd() {
        _uiState.update { it.copy(adVisible = false, adLoading = false) }
        viewModelScope.launch(Dispatchers.IO) {
            overlayRendererPort.updateAdvertisement(null)
        }
    }

    private fun loadAds() {
        viewModelScope.launch {
            assetStoragePort.getAdvertisements()
                .onSuccess { ads ->
                    _uiState.update { state ->
                        state.copy(
                            availableAds = ads,
                            // Auto-select the first ad so the toggle button is ready immediately
                            selectedAd = state.selectedAd ?: ads.firstOrNull()
                        )
                    }
                }
        }
    }

    private fun zeroScore() = Score(
        homeGoals = 0, awayGoals = 0,
        period = Period.NotStarted, gameTimeSeconds = 0,
        fetchedAt = System.currentTimeMillis()
    )

    private fun startScoreSync(game: Game) {
        syncScoreUseCase.execute(game.id, intervalSeconds = 30)
            .onEach { newScore ->
                val previousScore = _uiState.value.currentScore
                _uiState.update { it.copy(currentScore = newScore) }

                // Detect goal: either team's count increased
                val goalScored = previousScore != null &&
                    (newScore.homeGoals > previousScore.homeGoals ||
                     newScore.awayGoals > previousScore.awayGoals)

                if (goalScored && _uiState.value.goalNotificationEnabled) {
                    fetchGoalAndShowBanner(game)
                }
            }
            .catch { }
            .launchIn(viewModelScope)
    }

    /**
     * Fetch the latest goal event from Torneopal and show the banner.
     * Silently ignored on network failure — the score already updated.
     */
    private fun fetchGoalAndShowBanner(game: Game) {
        viewModelScope.launch {
            val goalResult = fetchLastGoalUseCase.execute(game.id)
            val goal = goalResult.getOrNull() // null on failure → show banner anyway
            showGoalBanner(goal)
        }
    }

    /**
     * Show the goal banner with [goal] data (may be null when Torneopal is off
     * or the fetch failed). Resets any running auto-dismiss timer.
     */
    private fun showGoalBanner(goal: GoalEvent?) {
        goalDismissJob?.cancel()
        _uiState.update { it.copy(lastGoalEvent = goal, goalBannerVisible = true) }
        goalDismissJob = viewModelScope.launch {
            delay(GOAL_BANNER_AUTO_DISMISS_MS)
            _uiState.update { it.copy(goalBannerVisible = false) }
        }
    }

    private fun observeConnectionStatus() {
        streamPublisherPort.connectionStatus
            .onEach { status -> _uiState.update { it.copy(streamStatus = status) } }
            .catch { }
            .launchIn(viewModelScope)
    }
}
