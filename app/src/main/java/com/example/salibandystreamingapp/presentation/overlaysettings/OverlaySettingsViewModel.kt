package com.example.salibandystreamingapp.presentation.overlaysettings

import android.content.Context
import android.content.Intent
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.salibandystreamingapp.domain.model.Advertisement
import com.example.salibandystreamingapp.domain.model.OverlayConfig
import com.example.salibandystreamingapp.domain.port.inbound.ConfigureOverlayUseCase
import com.example.salibandystreamingapp.domain.port.inbound.ManageAdvertisementsUseCase
import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class OverlaySettingsViewModel @Inject constructor(
    private val configureOverlayUseCase: ConfigureOverlayUseCase,
    private val manageAdvertisementsUseCase: ManageAdvertisementsUseCase,
    private val configurationPort: ConfigurationPort
) : ViewModel() {

    private val _uiState = MutableStateFlow(OverlaySettingsUiState())
    val uiState: StateFlow<OverlaySettingsUiState> = _uiState.asStateFlow()

    init { loadSettings() }

    fun loadSettings() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val config = configurationPort.getDefaultOverlayConfig()
            val autoReplayOnGoal = configurationPort.isAutoReplayOnGoalEnabled()
            val goalReplayDelaySeconds = configurationPort.getGoalReplayDelaySeconds()
            val saveGoalReplayWithoutPlaying = configurationPort.isSaveGoalReplayWithoutPlayingEnabled()
            val eventPollIntervalSeconds = configurationPort.getEventPollIntervalSeconds()
            val clockSyncIntervalSeconds = configurationPort.getClockSyncIntervalSeconds()
            val goalEventMatchMaxAttempts = configurationPort.getGoalEventMatchMaxAttempts()
            val goalEventMatchRetryDelaySeconds = configurationPort.getGoalEventMatchRetryDelaySeconds()
            val goalPollMaxAttempts = configurationPort.getGoalPollMaxAttempts()
            val goalPollIntervalSeconds = configurationPort.getGoalPollIntervalSeconds()
            manageAdvertisementsUseCase.getAll()
                .onSuccess { ads ->
                    _uiState.update {
                        it.copy(
                            config = config,
                            advertisements = ads,
                            autoReplayOnGoalEnabled = autoReplayOnGoal,
                            goalReplayDelaySeconds = goalReplayDelaySeconds,
                            saveGoalReplayWithoutPlaying = saveGoalReplayWithoutPlaying,
                            eventPollIntervalSeconds = eventPollIntervalSeconds,
                            clockSyncIntervalSeconds = clockSyncIntervalSeconds,
                            goalEventMatchMaxAttempts = goalEventMatchMaxAttempts,
                            goalEventMatchRetryDelaySeconds = goalEventMatchRetryDelaySeconds,
                            goalPollMaxAttempts = goalPollMaxAttempts,
                            goalPollIntervalSeconds = goalPollIntervalSeconds,
                            isLoading = false,
                        )
                    }
                }
                .onFailure {
                    _uiState.update {
                        it.copy(
                            config = config,
                            autoReplayOnGoalEnabled = autoReplayOnGoal,
                            goalReplayDelaySeconds = goalReplayDelaySeconds,
                            saveGoalReplayWithoutPlaying = saveGoalReplayWithoutPlaying,
                            eventPollIntervalSeconds = eventPollIntervalSeconds,
                            clockSyncIntervalSeconds = clockSyncIntervalSeconds,
                            goalEventMatchMaxAttempts = goalEventMatchMaxAttempts,
                            goalEventMatchRetryDelaySeconds = goalEventMatchRetryDelaySeconds,
                            goalPollMaxAttempts = goalPollMaxAttempts,
                            goalPollIntervalSeconds = goalPollIntervalSeconds,
                            isLoading = false,
                        )
                    }
                }
        }
    }

    fun updateConfig(config: OverlayConfig) {
        viewModelScope.launch {
            configureOverlayUseCase.execute("current", config)
                .onSuccess { _uiState.update { it.copy(config = config) } }
        }
    }

    /**
     * Turns auto-replay-on-goal-panel-open on/off. Persisted immediately so it
     * can be changed mid-game — [StreamingViewModel] re-reads this setting
     * fresh each time the goal panel is opened rather than caching it.
     */
    fun setAutoReplayOnGoalEnabled(enabled: Boolean) {
        viewModelScope.launch {
            configurationPort.setAutoReplayOnGoalEnabled(enabled)
            _uiState.update { it.copy(autoReplayOnGoalEnabled = enabled) }
        }
    }

    /**
     * Only applies while auto replay on goal is off: the goal button then
     * saves the goal clip to Saved Replays without playing it. Persisted
     * immediately and re-read by [StreamingViewModel] on every goal press.
     */
    fun setSaveGoalReplayWithoutPlayingEnabled(enabled: Boolean) {
        viewModelScope.launch {
            configurationPort.setSaveGoalReplayWithoutPlayingEnabled(enabled)
            _uiState.update { it.copy(saveGoalReplayWithoutPlaying = enabled) }
        }
    }

    /**
     * Seconds (0–20) to wait after the goal button press before the automatic
     * goal replay starts — see ConfigurationPort.getGoalReplayDelaySeconds.
     * Persisted immediately; [StreamingViewModel] re-reads it on every goal
     * press, so a mid-game change applies to the very next goal.
     */
    fun setGoalReplayDelaySeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 20)
        // The slider reports many float changes per drag — only persist when
        // the whole-second value actually changes.
        if (clamped == _uiState.value.goalReplayDelaySeconds) return
        _uiState.update { it.copy(goalReplayDelaySeconds = clamped) }
        viewModelScope.launch {
            configurationPort.setGoalReplayDelaySeconds(clamped)
        }
    }

    /**
     * How often (seconds) [StreamingViewModel.startScoreSync] polls
     * Torneopal for score/clock updates and automatic goal detection.
     * Persisted immediately so it can be changed mid-game — that poll loop
     * re-reads this fresh on every tick rather than caching it (same
     * pattern as [setAdRotationIntervalSeconds]), so a change here takes
     * effect on the live stream within one poll cycle, no stream
     * restart needed.
     *
     * Does not affect penalty ("jäähy") detection — penalties are never
     * polled automatically, only fetched on-demand from the penalty button,
     * since there's no lightweight score-like signal Torneopal exposes for
     * "a new penalty happened" the way a goal shows up as a score change.
     */
    /** Clamped 2-30s; re-read by StreamingViewModel's clock-sync loop on every tick. */
    fun setClockSyncIntervalSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(2, 30)
        viewModelScope.launch {
            configurationPort.setClockSyncIntervalSeconds(clamped)
            _uiState.update { it.copy(clockSyncIntervalSeconds = clamped) }
        }
    }

    fun setEventPollIntervalSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(10, 120)
        viewModelScope.launch {
            configurationPort.setEventPollIntervalSeconds(clamped)
            _uiState.update { it.copy(eventPollIntervalSeconds = clamped) }
        }
    }

    /**
     * How many times [StreamingViewModel.fetchGoalAndShowBanner] re-fetches
     * Torneopal's goal-event log while waiting for it to catch up to the
     * score already on the scoreboard, before giving up on showing a goal
     * banner for that goal at all. Persisted immediately, same pattern as
     * [setEventPollIntervalSeconds] — takes effect on the very next goal.
     */
    fun setGoalEventMatchMaxAttempts(attempts: Int) {
        val clamped = attempts.coerceIn(1, 10)
        viewModelScope.launch {
            configurationPort.setGoalEventMatchMaxAttempts(clamped)
            _uiState.update { it.copy(goalEventMatchMaxAttempts = clamped) }
        }
    }

    /** Delay in seconds between the retries counted by [setGoalEventMatchMaxAttempts]. */
    fun setGoalEventMatchRetryDelaySeconds(seconds: Int) {
        val clamped = seconds.coerceIn(1, 15)
        viewModelScope.launch {
            configurationPort.setGoalEventMatchRetryDelaySeconds(clamped)
            _uiState.update { it.copy(goalEventMatchRetryDelaySeconds = clamped) }
        }
    }

    /**
     * How many times the ⚽/goal button's bounded catch-up poll
     * ([StreamingViewModel.toggleGoalDetailPoll]) checks Torneopal before
     * giving up on ever seeing the score move past its baseline. Persisted
     * immediately; only affects a poll started after the change.
     */
    fun setGoalPollMaxAttempts(attempts: Int) {
        val clamped = attempts.coerceIn(1, 120)
        viewModelScope.launch {
            configurationPort.setGoalPollMaxAttempts(clamped)
            _uiState.update { it.copy(goalPollMaxAttempts = clamped) }
        }
    }

    /** How often, in seconds, the ⚽/goal button's catch-up poll checks Torneopal. */
    fun setGoalPollIntervalSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(1, 30)
        viewModelScope.launch {
            configurationPort.setGoalPollIntervalSeconds(clamped)
            _uiState.update { it.copy(goalPollIntervalSeconds = clamped) }
        }
    }

    fun addAdvertisement(ad: Advertisement) {
        viewModelScope.launch {
            manageAdvertisementsUseCase.add(ad).onSuccess { loadSettings() }
        }
    }

    fun removeAdvertisement(adId: String) {
        viewModelScope.launch {
            manageAdvertisementsUseCase.remove(adId).onSuccess { loadSettings() }
        }
    }

    /**
     * How long (seconds) the automatic ad-rotation slideshow shows each ad
     * before advancing to the next one — see [OverlayConfig.adRotationIntervalSeconds].
     * [StreamingViewModel] re-reads this fresh on every rotation tick, so a
     * change here takes effect on the live stream within a second or two,
     * with no need to stop/restart the stream.
     */
    fun setAdRotationIntervalSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(1, 3600)
        updateConfig(_uiState.value.config.copy(adRotationIntervalSeconds = clamped))
    }

    /**
     * Flips whether [ad] participates in the automatic ad-rotation slideshow
     * (Overlay Settings → Advertisements → "Auto-rotate ads during stream").
     * An ad can stay saved and available for manual selection from the
     * streaming screen's ad picker without being cycled into the automatic
     * rotation — useful when only some of the configured ads should play
     * unattended.
     */
    fun toggleAdRotationInclude(ad: Advertisement) {
        viewModelScope.launch {
            manageAdvertisementsUseCase.add(ad.copy(includeInRotation = !ad.includeInRotation))
                .onSuccess { loadSettings() }
        }
    }

    /**
     * Imports one or more advertisement files picked from the phone (image or
     * PDF) — the same capability the pre-stream "Advertisements" setup screen
     * already has, now also available from mid-stream Overlay Settings so an
     * operator doesn't have to stop the stream, go back, and start over just
     * to add a sponsor image. A multi-page PDF becomes one advertisement per
     * page, mirroring AdvertisementsViewModel.importFiles exactly (this is a
     * deliberate near-duplicate rather than a shared extraction, since the two
     * screens go through different use-case/port abstractions —
     * ManageAdvertisementsUseCase here vs. AssetStoragePort directly there —
     * and this is small enough that sharing isn't worth the coupling).
     */
    fun importFiles(uris: List<Uri>, context: Context) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            withContext(Dispatchers.IO) {
                for (uri in uris) {
                    val mimeType = context.contentResolver.getType(uri) ?: ""
                    when {
                        mimeType.startsWith("image/") -> {
                            try {
                                context.contentResolver.takePersistableUriPermission(
                                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                                )
                            } catch (_: Exception) {}
                            val name = resolveDisplayName(uri, context)
                            val ad = Advertisement(
                                id              = UUID.randomUUID().toString(),
                                name            = name,
                                sourceUri       = uri.toString(),
                                mediaType       = "IMAGE",
                                pageIndex       = 0,
                                durationSeconds = 30,
                                order           = _uiState.value.advertisements.size
                            )
                            manageAdvertisementsUseCase.add(ad)
                        }

                        mimeType == "application/pdf" -> {
                            try {
                                context.contentResolver.takePersistableUriPermission(
                                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                                )
                            } catch (_: Exception) {}
                            val baseName = resolveDisplayName(uri, context)
                            val pageCount = getPdfPageCount(uri, context)
                            val baseOrder = _uiState.value.advertisements.size
                            for (pageIndex in 0 until pageCount) {
                                val ad = Advertisement(
                                    id              = UUID.randomUUID().toString(),
                                    name            = if (pageCount > 1) "$baseName – sivu ${pageIndex + 1}" else baseName,
                                    sourceUri       = uri.toString(),
                                    mediaType       = "PDF_PAGE",
                                    pageIndex       = pageIndex,
                                    durationSeconds = 30,
                                    order           = baseOrder + pageIndex
                                )
                                manageAdvertisementsUseCase.add(ad)
                            }
                        }

                        mimeType.contains("presentationml") ||
                        mimeType.contains("powerpoint") ||
                        mimeType.contains("pptx") -> {
                            _uiState.update {
                                it.copy(errorMessage = "PowerPoint ei tueta — muunna PDF-muotoon")
                            }
                        }

                        else -> {
                            _uiState.update {
                                it.copy(errorMessage = "Tiedostotyyppiä ei tueta: $mimeType")
                            }
                        }
                    }
                }
            }
            loadSettings()
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    // ── Private helpers ───────────────────────────────────────────────────

    private fun resolveDisplayName(uri: Uri, context: Context): String {
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && nameIdx >= 0) cursor.getString(nameIdx) else null
            } ?: uri.lastPathSegment ?: "Mainos"
        } catch (_: Exception) {
            uri.lastPathSegment ?: "Mainos"
        }
    }

    private fun getPdfPageCount(uri: Uri, context: Context): Int {
        return try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                PdfRenderer(pfd).use { it.pageCount }
            } ?: 1
        } catch (_: Exception) {
            1
        }
    }
}
