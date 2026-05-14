package com.example.salibandystreamingapp.presentation.streaming

import android.view.Surface
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.salibandystreamingapp.domain.model.Advertisement
import com.example.salibandystreamingapp.domain.model.EncoderConfig
import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.Period
import com.example.salibandystreamingapp.domain.model.RtmpTarget
import com.example.salibandystreamingapp.domain.model.Score
import com.example.salibandystreamingapp.domain.model.ScoreboardState
import com.example.salibandystreamingapp.domain.model.StreamStatus
import com.example.salibandystreamingapp.domain.model.GoalEvent
import com.example.salibandystreamingapp.domain.port.inbound.FetchLastGoalUseCase
import com.example.salibandystreamingapp.domain.port.inbound.StartStreamUseCase
import com.example.salibandystreamingapp.domain.port.inbound.StopStreamUseCase
import com.example.salibandystreamingapp.domain.port.inbound.SyncScoreUseCase
import com.example.salibandystreamingapp.domain.port.inbound.UpdateScoreManuallyUseCase
import com.example.salibandystreamingapp.domain.port.outbound.AssetStoragePort
import com.example.salibandystreamingapp.domain.port.outbound.AudioEncoderPort
import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import com.example.salibandystreamingapp.domain.port.outbound.OverlayRendererPort
import com.example.salibandystreamingapp.domain.port.outbound.StreamPublisherPort
import com.example.salibandystreamingapp.domain.port.outbound.VideoCapturePort
import com.example.salibandystreamingapp.domain.port.outbound.VideoEncoderPort
import com.example.salibandystreamingapp.domain.model.Player
import com.example.salibandystreamingapp.infrastructure.streaming.ReplayBuffer
import com.example.salibandystreamingapp.presentation.streaming.GoalSelectionStep
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
/** Fallback used before the setting is loaded. */
private const val GOAL_BANNER_DEFAULT_DISMISS_MS = 15_000L

/** How long to wait for the RTMP handshake before giving up. */
private const val CONNECTION_TIMEOUT_MS = 20_000L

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
    private val videoEncoderPort: VideoEncoderPort,
    private val audioEncoderPort: AudioEncoderPort,
    private val overlayRendererPort: OverlayRendererPort,
    private val assetStoragePort: AssetStoragePort,
) : ViewModel() {

    private val _uiState = MutableStateFlow(StreamingUiState())
    val uiState: StateFlow<StreamingUiState> = _uiState.asStateFlow()

    /** Cancels the previous auto-dismiss timer whenever a new goal arrives. */
    private var goalDismissJob: Job? = null

    /** Cancels itself when the RTMP connection succeeds or explicitly fails. */
    private var connectionTimeoutJob: Job? = null

    /** Cancels the running replay and resumes live publishing. */
    private var replayJob: Job? = null

    /** Ticks the game clock every second while the period is in progress. */
    private var clockJob: Job? = null

    /**
     * Ring buffer that holds the last [replayDurationSeconds] (max 20 s) of
     * encoded packets. Fed from both the video and audio encoder flows while
     * the stream is live.
     */
    private val replayBuffer = ReplayBuffer(maxDurationMs = 20_000L)

    /**
     * Set to true while a replay is playing back so the live packet forwarders
     * skip publishing to RTMP (packets still accumulate in the buffer).
     */
    @Volatile private var isReplayingFlag = false

    /**
     * The preview [Surface] from the UI [SurfaceView].
     * Stored so we can restart the camera with the correct targets after
     * the stream starts (adds encoder surface) or stops (preview-only again).
     */
    private var previewSurface: Surface? = null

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
            val replayDuration    = configurationPort.getReplayDurationSeconds()
            val maxRoundMinutes   = configurationPort.getMaxRoundTimeMinutes()
            val roundVisible       = configurationPort.isRoundDisplayVisible()
            val clockVis           = configurationPort.isClockVisible()
            val homeRoster         = parseRosterCsv(configurationPort.getHomeTeamRosterCsv())
            val awayRoster         = parseRosterCsv(configurationPort.getAwayTeamRosterCsv())
            val bannerDurationMs   = configurationPort.getGoalBannerDurationSeconds() * 1_000L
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
                    replayDurationSeconds   = replayDuration,
                    maxRoundTimeSeconds     = maxRoundMinutes * 60,
                    roundDisplayVisible     = roundVisible,
                    clockVisible            = clockVis,
                    homeRoster             = homeRoster,
                    awayRoster             = awayRoster,
                    goalBannerDurationMs   = bannerDurationMs,
                )
            }
        }
    }

    // ── Camera preview ────────────────────────────────────────────────────

    fun startCameraPreview(surface: Surface) {
        previewSurface = surface
        videoCapturePort.startPreview(surface)  // single surface = preview-only
    }

    fun stopCameraPreview() {
        videoCapturePort.stopPreview()
    }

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

        // Keep the encoded stream's scoreboard in sync with the manual adjustment.
        _uiState.value.game?.let { game -> pushScoreboardOverlay(game, updated) }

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

    fun selectAd(ad: Advertisement) {
        val wasVisible = _uiState.value.adVisible
        _uiState.update { it.copy(selectedAd = ad) }
        if (wasVisible) showAd(ad)
    }

    fun toggleAdVisibility() {
        val state = _uiState.value
        val ad = state.selectedAd ?: state.availableAds.firstOrNull() ?: return
        if (state.adVisible) hideAd() else showAd(ad)
    }

    // ── Goal banner ───────────────────────────────────────────────────────

    fun dismissGoalBanner() {
        goalDismissJob?.cancel()
        _uiState.update { it.copy(goalBannerVisible = false) }
        overlayRendererPort.updateGoalBanner(null)
    }

    // ── Stream lifecycle ──────────────────────────────────────────────────

    fun startStream() {
        val game = _uiState.value.game ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }

            // Validate stream key before even attempting RTMP connection.
            val streamKey = configurationPort.getYouTubeStreamKey().orEmpty()
            if (streamKey.isBlank()) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "YouTube stream key is not set. Add it in Settings before going live."
                    )
                }
                return@launch
            }

            val target = RtmpTarget(url = "rtmp://a.rtmp.youtube.com/live2", streamKey = streamKey)
            val overlayConfig = configurationPort.getDefaultOverlayConfig()

            startStreamUseCase.execute(game, target, overlayConfig)
                .onSuccess { session ->
                    _uiState.update {
                        it.copy(session = session, streamStatus = StreamStatus.Connecting, isLoading = false)
                    }

                    // Start a timeout watchdog: if the RTMP handshake hasn't completed
                    // within CONNECTION_TIMEOUT_MS, surface an actionable error message
                    // instead of leaving the user stuck on "Connecting to YouTube...".
                    connectionTimeoutJob?.cancel()
                    connectionTimeoutJob = launch {
                        delay(CONNECTION_TIMEOUT_MS)
                        if (_uiState.value.streamStatus is StreamStatus.Connecting) {
                            streamPublisherPort.disconnect()
                            val msg = "Connection timed out. Check your stream key is correct " +
                                "and that your YouTube live stream is active in YouTube Studio."
                            _uiState.update {
                                it.copy(
                                    streamStatus = StreamStatus.Error(msg, 0),
                                    errorMessage = msg
                                )
                            }
                        }
                    }

                    // ── Wire the camera → GL compositor → encoder → RTMP pipeline ──
                    // The GL compositor sits between the camera and the encoder so it
                    // can composite the scoreboard and advertisement overlays into every
                    // frame before it reaches MediaCodec — that is why overlays appear
                    // in the YouTube stream but not in a direct camera→encoder path.
                    //
                    // IMPORTANT: This block is wrapped in runCatching so that any GL
                    // initialisation failure (EGL setup error, shader compile failure,
                    // rotation-query exception, etc.) cannot abort the lambda and
                    // prevent the audio/video flow subscriptions below from running.
                    // If the compositor fails the camera falls back to feeding the
                    // encoder directly (no overlays) so the stream still reaches YouTube.
                    val encoderSurface = videoEncoderPort.getInputSurface()
                    val preview        = previewSurface
                    if (encoderSurface != null && preview != null) {
                        val glSetupOk = runCatching {
                            val cfg             = EncoderConfig()
                            val rotationDegrees = videoCapturePort.getVideoRotationDegrees()
                            // initialize() blocks briefly on the GL thread; use IO to avoid
                            // blocking the Main dispatcher.
                            withContext(Dispatchers.IO) {
                                overlayRendererPort.initialize(
                                    encoderSurface,
                                    cfg.resolution.width,
                                    cfg.resolution.height,
                                    rotationDegrees
                                )
                            }
                            // Camera targets the compositor's SurfaceTexture, NOT the encoder
                            // surface directly.  The compositor renders every camera frame
                            // (plus overlays) into the EGLSurface backed by the encoder.
                            val overlayCameraSurface = overlayRendererPort.getCameraInputSurface()
                            videoCapturePort.stopPreview()
                            videoCapturePort.startPreview(listOf(preview, overlayCameraSurface))

                            // Push the initial scoreboard so it appears from the first frame.
                            val st    = _uiState.value
                            val game2 = st.game
                            val score = st.currentScore
                            if (game2 != null && score != null) {
                                overlayRendererPort.updateScoreboard(
                                    ScoreboardState(
                                        homeTeam            = game2.homeTeam,
                                        awayTeam            = game2.awayTeam,
                                        score               = score,
                                        currentAdIndex      = 0,
                                        ads                 = st.availableAds,
                                        roundDisplayVisible = st.roundDisplayVisible,
                                        clockVisible        = st.clockVisible,
                                    )
                                )
                            }
                        }.isSuccess

                        // Fallback: if GL compositor setup failed, route camera directly
                        // to the encoder surface so frames still flow to MediaCodec
                        // (overlays will be absent but the stream will be live).
                        if (!glSetupOk) {
                            videoCapturePort.stopPreview()
                            videoCapturePort.startPreview(listOf(preview, encoderSurface))
                        }
                    }

                    // Forward SPS/PPS to the RTMP client (required before any video frames).
                    videoEncoderPort.videoInfo
                        .onEach { (sps, pps) -> streamPublisherPort.setVideoInfo(sps, pps) }
                        .catch { }
                        .launchIn(viewModelScope)

                    // Forward every encoded video packet to the RTMP publisher AND
                    // feed the replay ring buffer. Skip publishing during replay so
                    // only the buffered (restamped) frames reach YouTube.
                    videoEncoderPort.encodedPackets
                        .onEach { packet ->
                            replayBuffer.add(packet)
                            if (!isReplayingFlag) streamPublisherPort.publish(packet)
                        }
                        .catch { }
                        .launchIn(viewModelScope)

                    // ── Audio pipeline ───────────────────────────────────────
                    audioEncoderPort.start()

                    audioEncoderPort.audioInfo
                        .onEach { (sampleRate, isStereo) ->
                            streamPublisherPort.setAudioInfo(sampleRate, isStereo)
                        }
                        .catch { }
                        .launchIn(viewModelScope)

                    // Feed audio packets into the replay buffer and gate during replay.
                    audioEncoderPort.encodedPackets
                        .onEach { packet ->
                            replayBuffer.add(packet)
                            if (!isReplayingFlag) streamPublisherPort.publish(packet)
                        }
                        .catch { }
                        .launchIn(viewModelScope)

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
                .onSuccess {
                    stopClock()
                    replayJob?.cancel()
                    replayJob = null
                    isReplayingFlag = false
                    replayBuffer.clear()
                    audioEncoderPort.stop()
                    overlayRendererPort.release()
                    _uiState.update { it.copy(streamStatus = StreamStatus.Stopped, session = null, isReplaying = false) }
                    // Encoder is now stopped; restart camera with preview surface only
                    // so the operator can see a live view while the stream is down.
                    previewSurface?.let { videoCapturePort.startPreview(it) }
                }
                .onFailure { error -> _uiState.update { it.copy(errorMessage = error.message) } }
        }
    }

    fun clearError() { _uiState.update { it.copy(errorMessage = null) } }

    // ── Game clock ────────────────────────────────────────────────────────

    /** Start the clock if stopped, stop it if running. */
    fun toggleClock() {
        if (_uiState.value.clockRunning) stopClock() else startClock()
    }

    private fun startClock() {
        if (clockJob?.isActive == true) return
        _uiState.update { it.copy(clockRunning = true) }
        clockJob = viewModelScope.launch {
            while (true) {
                delay(1_000L)
                val state   = _uiState.value
                val score   = state.currentScore ?: break
                val maxTime = state.maxRoundTimeSeconds
                if (score.gameTimeSeconds >= maxTime) {
                    // Auto-stop at max round time
                    stopClock()
                    break
                }
                val updated = score.copy(
                    gameTimeSeconds = score.gameTimeSeconds + 1,
                    fetchedAt       = System.currentTimeMillis()
                )
                _uiState.update { it.copy(currentScore = updated) }
                state.game?.let { pushScoreboardOverlay(it, updated) }
            }
        }
    }

    private fun stopClock() {
        clockJob?.cancel()
        clockJob = null
        _uiState.update { it.copy(clockRunning = false) }
    }

    /**
     * Directly set the game clock to [seconds] (clamped to 0..maxRoundTimeSeconds).
     * The clock keeps whatever running/stopped state it was already in.
     */
    fun setClockTime(seconds: Int) {
        val state   = _uiState.value
        val current = state.currentScore ?: return
        val clamped = seconds.coerceIn(0, state.maxRoundTimeSeconds)
        val updated = current.copy(gameTimeSeconds = clamped, fetchedAt = System.currentTimeMillis())
        _uiState.update { it.copy(currentScore = updated) }
        state.game?.let { pushScoreboardOverlay(it, updated) }
    }

    // ── Period (erä) controls ─────────────────────────────────────────────

    fun incrementPeriod() = changePeriod(delta = +1)
    fun decrementPeriod() = changePeriod(delta = -1)

    private fun changePeriod(delta: Int) {
        val current = _uiState.value.currentScore ?: return
        val currentNumber = when (val p = current.period) {
            is Period.InProgress -> p.number
            is Period.NotStarted -> 0
            else                 -> 1
        }
        val newNumber = (currentNumber + delta).coerceAtLeast(1)
        val updated   = current.copy(
            period          = Period.InProgress(newNumber),
            gameTimeSeconds = 0,
            fetchedAt       = System.currentTimeMillis()
        )
        // Changing the period resets and stops the clock so the operator
        // can review before pressing start.
        stopClock()
        _uiState.update { it.copy(currentScore = updated) }
        _uiState.value.game?.let { pushScoreboardOverlay(it, updated) }
    }

    // ── Goal tracker ──────────────────────────────────────────────────────

    fun toggleGoalTracker() {
        val expanded = !_uiState.value.goalTrackerExpanded
        _uiState.update {
            it.copy(
                goalTrackerExpanded = expanded,
                // Reset selection state when collapsing
                goalSelectionStep   = if (expanded) GoalSelectionStep.SELECTING_SCORER else GoalSelectionStep.IDLE,
                pendingGoalScorer   = null,
            )
        }
    }

    fun cancelGoalSelection() {
        _uiState.update {
            it.copy(
                goalSelectionStep = GoalSelectionStep.IDLE,
                pendingGoalScorer = null,
                goalTrackerExpanded = false,
            )
        }
    }

    /** Step 1: operator taps a player as the scorer. */
    fun selectGoalScorer(player: Player) {
        _uiState.update {
            it.copy(
                pendingGoalScorer = player,
                goalSelectionStep = GoalSelectionStep.SELECTING_PASSER,
            )
        }
    }

    /** Step 2a: operator taps a player as the passer. */
    fun selectGoalPasser(passer: Player) = submitGoal(passer)

    /** Step 2b: operator taps "no passer". */
    fun noGoalPasser() = submitGoal(null)

    private fun submitGoal(passer: Player?) {
        val scorer = _uiState.value.pendingGoalScorer ?: return
        val score  = _uiState.value.currentScore

        val goalEvent = GoalEvent(
            scorer          = scorer,
            assist          = passer,
            homeGoals       = score?.homeGoals ?: 0,
            awayGoals       = score?.awayGoals ?: 0,
            period          = score?.period ?: Period.NotStarted,
            gameTimeSeconds = score?.gameTimeSeconds ?: 0,
        )

        // Show the banner and collapse the tracker
        showGoalBanner(goalEvent)
        _uiState.update {
            it.copy(
                goalSelectionStep   = GoalSelectionStep.IDLE,
                pendingGoalScorer   = null,
                goalTrackerExpanded = false,
            )
        }
    }

    /**
     * Parse a roster CSV string into a sorted list of [Player].
     * Each non-blank line must be "number,name". Lines that can't be parsed are skipped.
     */
    private fun parseRosterCsv(csv: String): List<Player> =
        csv.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { line ->
                val idx = line.indexOf(',')
                if (idx < 1) return@mapNotNull null
                val number = line.substring(0, idx).trim().toIntOrNull() ?: return@mapNotNull null
                val name   = line.substring(idx + 1).trim().ifEmpty { return@mapNotNull null }
                Player(number, name)
            }
            .sortedBy { it.number }

    /**
     * Trigger an instant replay. Takes a snapshot of the last [replayDurationSeconds]
     * from the ring buffer, gates live publishing, and resends the buffered packets
     * with timestamps shifted to continue from the last live frame — so YouTube
     * sees an unbroken, monotonically-increasing timestamp sequence.
     *
     * Live frames keep accumulating in the buffer during playback, so
     * another replay can be triggered immediately after this one finishes.
     */
    fun triggerReplay() {
        if (isReplayingFlag) return
        if (_uiState.value.streamStatus !is StreamStatus.Live) return

        val durationMs = _uiState.value.replayDurationSeconds * 1_000L
        val packets    = replayBuffer.snapshot(durationMs)
        if (packets.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Not enough footage buffered yet — wait a few more seconds.") }
            return
        }

        replayJob?.cancel()
        replayJob = viewModelScope.launch {
            isReplayingFlag = true
            _uiState.update { it.copy(isReplaying = true, replayProgress = 0f) }

            // Restamp: shift all packets so the first one follows the last live frame.
            // ONE_FRAME_US (≈33 ms at 30 fps) keeps the timeline gap natural.
            val ONE_FRAME_US    = 33_333L
            val firstPacketUs   = packets.first().timestampUs
            // lastLiveTimestampUs = the latest video packet the encoder has produced.
            // We approximate it from the buffer's most recent video packet.
            val lastLiveUs      = replayBuffer.snapshot(0L).lastOrNull()?.timestampUs
                ?: packets.last().timestampUs
            val timestampOffset = lastLiveUs - firstPacketUs + ONE_FRAME_US

            val totalDurationUs = packets.last().timestampUs - firstPacketUs
            var prevOriginalUs  = firstPacketUs

            for (packet in packets) {
                // Delay proportional to the gap between consecutive packet timestamps
                // so the replay plays back at the original recorded speed.
                val gapUs = (packet.timestampUs - prevOriginalUs).coerceAtLeast(0L)
                if (gapUs > 0L) delay(gapUs / 1_000L)
                prevOriginalUs = packet.timestampUs

                val restamped = packet.copy(timestampUs = packet.timestampUs + timestampOffset)
                streamPublisherPort.publish(restamped)

                // Update progress for the UI indicator.
                val elapsedUs   = (packet.timestampUs - firstPacketUs).toFloat()
                val progressVal = if (totalDurationUs > 0) (elapsedUs / totalDurationUs).coerceIn(0f, 1f) else 1f
                _uiState.update { it.copy(replayProgress = progressVal) }
            }

            isReplayingFlag = false
            _uiState.update { it.copy(isReplaying = false, replayProgress = 0f) }
        }
    }

    fun toggleScoreboardExpanded() {
        _uiState.update { it.copy(scoreboardExpanded = !it.scoreboardExpanded) }
    }

    /**
     * Called by the UI whenever the operator drags the scoreboard chip.
     * [normX] and [normY] are the top-left corner of the chip expressed as fractions
     * of the phone-screen container (0..1). The GL compositor maps these to stream
     * coordinates so the scoreboard moves in the YouTube stream as well.
     */
    fun onScoreboardMoved(normX: Float, normY: Float) {
        overlayRendererPort.updateScoreboardPosition(normX, normY)
    }

    override fun onCleared() {
        super.onCleared()
        videoCapturePort.stopPreview()
        audioEncoderPort.stop()        // safety net: release mic if stream was never stopped
        overlayRendererPort.release()  // safety net: release GL resources if not already done
    }

    // ── Private helpers ───────────────────────────────────────────────────

    private fun showAd(ad: Advertisement) {
        _uiState.update { it.copy(selectedAd = ad, adVisible = true, adLoading = true) }
        viewModelScope.launch(Dispatchers.IO) {
            overlayRendererPort.updateAdvertisement(ad)
            _uiState.update { it.copy(adLoading = false) }
        }
    }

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
                            selectedAd   = state.selectedAd ?: ads.firstOrNull()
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
                pushScoreboardOverlay(game, newScore)

                // If Torneopal reports the game is now InProgress and the local
                // clock is not yet running, start it so it ticks smoothly between
                // API polls (the API corrects the time every 30 s).
                if (newScore.period is Period.InProgress && !_uiState.value.clockRunning) {
                    startClock()
                }
                // If Torneopal reports the game is not in progress, stop the clock.
                if (newScore.period !is Period.InProgress && _uiState.value.clockRunning) {
                    stopClock()
                }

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
     * Forwards the current game + score to the GL compositor so the scoreboard
     * texture in the encoded stream stays in sync with the UI.
     */
    private fun pushScoreboardOverlay(game: Game, score: Score) {
        val st = _uiState.value
        overlayRendererPort.updateScoreboard(
            ScoreboardState(
                homeTeam            = game.homeTeam,
                awayTeam            = game.awayTeam,
                score               = score,
                currentAdIndex      = 0,
                ads                 = st.availableAds,
                roundDisplayVisible = st.roundDisplayVisible,
                clockVisible        = st.clockVisible,
            )
        )
    }

    private fun fetchGoalAndShowBanner(game: Game) {
        viewModelScope.launch {
            val goalResult = fetchLastGoalUseCase.execute(game.id)
            val goal = goalResult.getOrNull()
            showGoalBanner(goal)
        }
    }

    private fun showGoalBanner(goal: GoalEvent?) {
        goalDismissJob?.cancel()
        _uiState.update { it.copy(lastGoalEvent = goal, goalBannerVisible = true) }
        // Push to the GL stream overlay (null-safe: no banner if goal is null)
        if (goal != null) overlayRendererPort.updateGoalBanner(goal)
        val dismissAfterMs = _uiState.value.goalBannerDurationMs
            .takeIf { it > 0 } ?: GOAL_BANNER_DEFAULT_DISMISS_MS
        goalDismissJob = viewModelScope.launch {
            delay(dismissAfterMs)
            _uiState.update { it.copy(goalBannerVisible = false) }
            overlayRendererPort.updateGoalBanner(null)   // hide from stream when auto-dismissed
        }
    }

    private fun observeConnectionStatus() {
        streamPublisherPort.connectionStatus
            .onEach { status ->
                _uiState.update { it.copy(streamStatus = status) }
                when (status) {
                    is StreamStatus.Live -> {
                        // Connection established — kill the timeout watchdog.
                        connectionTimeoutJob?.cancel()
                        connectionTimeoutJob = null
                    }
                    is StreamStatus.Error -> {
                        // Connection failed — kill the timeout watchdog and surface the
                        // RTMP error reason as a snackbar so it isn't silently swallowed.
                        connectionTimeoutJob?.cancel()
                        connectionTimeoutJob = null
                        _uiState.update { it.copy(errorMessage = status.message) }
                    }
                    is StreamStatus.Stopped -> {
                        connectionTimeoutJob?.cancel()
                        connectionTimeoutJob = null
                    }
                    else -> Unit
                }
            }
            .catch { }
            .launchIn(viewModelScope)
    }
}
