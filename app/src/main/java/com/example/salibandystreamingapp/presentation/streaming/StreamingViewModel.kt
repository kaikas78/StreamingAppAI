package com.example.salibandystreamingapp.presentation.streaming

import android.util.Log
import android.view.Surface
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.salibandystreamingapp.domain.model.Advertisement
import com.example.salibandystreamingapp.domain.model.CameraSource
import com.example.salibandystreamingapp.domain.model.EncodedPacket
import com.example.salibandystreamingapp.domain.model.EncoderConfig
import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.SavedReplay
import com.example.salibandystreamingapp.domain.model.SavedTeam
import com.example.salibandystreamingapp.domain.model.Team
import com.example.salibandystreamingapp.domain.model.Period
import com.example.salibandystreamingapp.domain.model.RtmpTarget
import com.example.salibandystreamingapp.domain.model.Score
import com.example.salibandystreamingapp.domain.model.ScoreboardState
import com.example.salibandystreamingapp.domain.model.StreamStatus
import com.example.salibandystreamingapp.domain.model.GoalEvent
import com.example.salibandystreamingapp.domain.model.PenaltyEvent
import com.example.salibandystreamingapp.domain.model.MatchTeamSide
import com.example.salibandystreamingapp.domain.port.inbound.FetchLastGoalUseCase
import com.example.salibandystreamingapp.domain.port.inbound.FetchLastPenaltyUseCase
import com.example.salibandystreamingapp.domain.port.inbound.FetchPeriodLengthUseCase
import com.example.salibandystreamingapp.domain.port.inbound.StartStreamUseCase
import com.example.salibandystreamingapp.domain.port.inbound.StopStreamUseCase
import com.example.salibandystreamingapp.domain.port.inbound.SyncScoreUseCase
import com.example.salibandystreamingapp.domain.port.inbound.UpdateScoreManuallyUseCase
import com.example.salibandystreamingapp.domain.port.outbound.AssetStoragePort
import com.example.salibandystreamingapp.domain.port.outbound.AudioEncoderPort
import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import com.example.salibandystreamingapp.domain.port.outbound.OverlayRendererPort
import com.example.salibandystreamingapp.domain.port.outbound.ReplayStoragePort
import com.example.salibandystreamingapp.infrastructure.storage.db.SavedTeamDao
import com.example.salibandystreamingapp.domain.port.outbound.StreamPublisherPort
import com.example.salibandystreamingapp.domain.port.outbound.VideoCapturePort
import com.example.salibandystreamingapp.domain.port.outbound.VideoEncoderPort
import com.example.salibandystreamingapp.domain.port.outbound.YouTubeApiPort
import com.example.salibandystreamingapp.domain.model.Player
import com.example.salibandystreamingapp.infrastructure.streaming.ReplayBuffer
import com.example.salibandystreamingapp.presentation.panorama.PanoramaSession
import com.example.salibandystreamingapp.presentation.streaming.GoalSelectionStep
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Duration the goal banner stays visible before auto-dismissing. */
/** Fallback used before the setting is loaded. */
private const val GOAL_BANNER_DEFAULT_DISMISS_MS = 15_000L
private const val PENALTY_BANNER_DEFAULT_DISMISS_MS = 15_000L

/** How long to wait for the RTMP handshake before giving up. */
private const val CONNECTION_TIMEOUT_MS = 20_000L

/** First reconnect attempt fires after this delay. */
private const val RECONNECT_INITIAL_DELAY_MS = 3_000L

/** Reconnect delay is doubled on each failure up to this cap. */
private const val RECONNECT_MAX_DELAY_MS = 30_000L

/** How often the stream-health watchdog checks for a silent stall. */
private const val STREAM_HEALTH_CHECK_INTERVAL_MS = 4_000L

/**
 * If no video packet has actually been published for this long while the
 * connection status still claims [StreamStatus.Live], treat it as a silent
 * stall (camera/encoder/GL stuck) rather than a real RTMP-level problem —
 * those already go through observeConnectionStatus()'s Error/Stopped
 * handling. Generous relative to the normal 1-per-second-or-faster video
 * packet cadence so a brief GC pause or a slow frame never false-positives.
 */
private const val STREAM_STALL_THRESHOLD_MS = 10_000L

/**
 * After the cheap recovery (restart camera capture) is attempted, give it
 * this long to actually get packets flowing again before escalating to a
 * full RTMP reconnect, and before considering another recovery attempt.
 */
private const val STREAM_STALL_RECOVERY_GRACE_MS = 8_000L

/** How often the automatic ad-rotation slideshow checks whether it's time
 *  to advance to the next ad — see observeAdRotation(). Coarser than the
 *  actual per-ad duration (which is normally several seconds) is fine; this
 *  just bounds how late an advance can fire relative to the configured time. */
private const val AD_ROTATION_CHECK_INTERVAL_MS = 1_000L

/**
 * The bounded post-goal Torneopal detail poll's attempt count/interval
 * (toggleGoalDetailPoll) and the goal-event-log retry count/delay
 * (fetchGoalAndShowBanner) all used to be fixed constants here. They're now
 * operator-configurable from Overlay Settings → Goal detection, re-read
 * fresh from [ConfigurationPort] at the point each poll/retry loop starts
 * rather than cached — see ConfigurationPort.getGoalPollMaxAttempts,
 * getGoalPollIntervalSeconds, getGoalEventMatchMaxAttempts and
 * getGoalEventMatchRetryDelaySeconds for the defaults and valid ranges.
 */

@HiltViewModel
class StreamingViewModel @Inject constructor(
    private val startStreamUseCase: StartStreamUseCase,
    private val stopStreamUseCase: StopStreamUseCase,
    private val syncScoreUseCase: SyncScoreUseCase,
    private val updateScoreManuallyUseCase: UpdateScoreManuallyUseCase,
    private val fetchLastGoalUseCase: FetchLastGoalUseCase,
    private val fetchLastPenaltyUseCase: FetchLastPenaltyUseCase,
    private val fetchPeriodLengthUseCase: FetchPeriodLengthUseCase,
    private val configurationPort: ConfigurationPort,
    private val youTubeApiPort: YouTubeApiPort,
    private val streamPublisherPort: StreamPublisherPort,
    private val videoCapturePort: VideoCapturePort,
    private val videoEncoderPort: VideoEncoderPort,
    private val audioEncoderPort: AudioEncoderPort,
    private val overlayRendererPort: OverlayRendererPort,
    private val assetStoragePort: AssetStoragePort,
    private val replayStoragePort: ReplayStoragePort,
    private val savedTeamDao: SavedTeamDao,
    // StreamingAppAI: two-phone panorama (specs/features/panorama-virtual-camera.md).
    // Nullable with a default so existing tests that construct this ViewModel
    // positionally keep compiling; Hilt always supplies the real singleton.
    private val panoramaSession: PanoramaSession? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(StreamingUiState())
    val uiState: StateFlow<StreamingUiState> = _uiState.asStateFlow()

    /** Cancels the previous auto-dismiss timer whenever a new goal arrives. */
    private var goalDismissJob: Job? = null
    private var penaltyDismissJob: Job? = null
    /**
     * Torneopal event_ids of every penalty already handled for the current
     * game — either shown as a banner, or silently taken as the baseline
     * (the penalty that already existed when tracking started, see
     * [ensurePenaltyBaseline]). A penalty whose id is in here is never shown
     * again, from auto-detection OR the penalty button — the same "once
     * shown, never again" rule goals get for free from their score delta.
     */
    private val handledPenaltyEventIds = mutableSetOf<String>()
    /** True once [handledPenaltyEventIds] has been seeded for this game. */
    private var penaltyBaselineSeeded = false
    /** Bounded poll started from the penalty button — see [togglePenaltyDetailPoll]. */
    private var penaltyPollJob: Job? = null

    /** Cancels itself when the RTMP connection succeeds or explicitly fails. */
    private var connectionTimeoutJob: Job? = null

    /** Cancels the running replay and resumes live publishing. */
    private var replayJob: Job? = null

    /**
     * False while a live session is active; true when the user explicitly
     * stops the stream.  Used to suppress auto-reconnect during manual stop.
     */
    @Volatile private var isManualStop = true

    /** The RTMP endpoint of the active (or most recent) stream session. */
    private var activeRtmpTarget: RtmpTarget? = null

    /** Pending reconnect attempt — cancelled on manual stop or on new connection. */
    private var reconnectJob: Job? = null

    /**
     * The in-flight [tryGoLiveOnYouTube] retry loop, if any. It runs for up to
     * ~80s independently of [sessionJob], so without tracking it here a stop
     * pressed mid-retry leaves it alive: stopStream() completes the broadcast,
     * then this stray coroutine wakes up from its own delay and calls
     * transitionBroadcastToLive(), flipping the just-ended broadcast back to
     * "live" on YouTube even though the app has already disconnected.
     * Cancelled on manual stop and superseded (not stacked) on every
     * reconnect, since each one re-triggers a fresh StreamStatus.Live.
     */
    private var goLiveJob: Job? = null

    /**
     * Cancels all per-session flow subscriptions (video/audio encoder packets,
     * SPS/PPS forwarding, score sync) when the stream is stopped or restarted.
     * Without this, each [startStream] call stacks an additional subscriber on
     * top of the previous ones, resulting in duplicate RTMP packet delivery.
     */
    private var sessionJob: Job? = null

    /**
     * Current reconnect back-off delay.  Starts at [RECONNECT_INITIAL_DELAY_MS],
     * doubles on every failed attempt, and is capped at [RECONNECT_MAX_DELAY_MS].
     * Reset to the initial value whenever the stream reaches [StreamStatus.Live].
     */
    private var reconnectDelayMs = RECONNECT_INITIAL_DELAY_MS

    /** Ticks the game clock every second while the period is in progress. */
    private var clockJob: Job? = null

    /** Animates zoom from its current value to a target ratio. Cancelled on direct pinch input. */
    private var zoomJob: Job? = null

    /**
     * Bounded background poll started from the goal (⚽) button while
     * [StreamingUiState.manualScoreOverrideEnabled] is on — tries to pick up
     * the real scorer/assist from Torneopal once its data catches up.
     * Cancelled on completion, timeout, or a second tap of the ⚽ button.
     */
    private var goalPollJob: Job? = null

    /**
     * The game clock's `gameTimeSeconds` at the moment it was stopped for a
     * goal (see toggleGoalDetailPoll) — the baseline
     * [maybeResumeClockAfterGoal] compares fresh Torneopal polls against to
     * notice when real play has resumed. Null whenever
     * [StreamingUiState.clockPausedForGoal] is false.
     */
    private var goalPauseBaselineSeconds: Int? = null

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
     * Set to true when the operator presses the replay button again while a
     * replay (single clip, or an in-progress "play all"/"play period" queue)
     * is already playing, asking to stop it and return to live right away
     * instead of waiting for the rest of the clip/queue to play out — e.g.
     * play resumes sooner than expected during what was meant to be an
     * intermission reel. Checked once per packet in
     * [playPacketsLiveInternal]'s send loop (so a stop lands within about
     * one video frame) and once per clip in [playReplayQueue] (so a queue
     * doesn't start its next clip after this). Reset to false at the start
     * of every fresh [playPacketsLive]/[playSavedReplay]/[playReplayQueue]
     * call, so a stale request never affects the next replay.
     */
    @Volatile private var stopReplayRequested = false

    /**
     * Bumped every time a new [replayJob] starts. A superseded job is only
     * cancelled, and its `finally` runs later — after the new job already set
     * [StreamingUiState.replayJobActive] — so each job clears that flag only
     * if it is still the newest one. Matters most for a delayed goal replay
     * (see [triggerGoalReplay]) being replaced by another replay mid-wait.
     * Main-thread only.
     */
    private var replayJobGeneration = 0

    /**
     * The (unshifted) encoder timestamp of the most recent VIDEO packet actually
     * published to the RTMP stream. Used as the anchor point for shifting a
     * replay clip's timestamps so it continues the live timeline seamlessly —
     * see [playPacketsLiveInternal]. This is deliberately NOT derived from the
     * clip's own timestamps: a clip loaded from a saved-replay file (played
     * back much later, e.g. during an intermission) carries timestamps from
     * whenever it was originally captured, which can be far behind where the
     * live encoder clock has since advanced to. Anchoring on this field instead
     * of the clip's own last timestamp keeps the RTMP timestamp sequence
     * monotonically increasing no matter how old the clip is — sending a
     * packet with a timestamp lower than one already published stalls the
     * stream on the viewer's end (YouTube's player just spins).
     */
    @Volatile private var lastLiveVideoTimestampUs = 0L

    // ── Stream-health watchdog state ────────────────────────────────────
    // Wall-clock (not encoder-PTS) time of the last video packet actually
    // handed to the RTMP publisher, and the last time an automatic recovery
    // was attempted — see observeStreamHealth().
    @Volatile private var lastVideoPacketWallClockMs = 0L
    private var lastStallRecoveryAtMs = 0L

    /** Wall-clock time the currently-shown ad was put on screen — either by
     *  the operator (manual selection / show toggle) or by the automatic
     *  rotation advancing — see observeAdRotation() and showAd(). */
    private var lastAdRotationAtMs = 0L

    /**
     * The preview [Surface] from the UI [SurfaceView].
     * Stored so we can restart the camera with the correct targets after
     * the stream starts (adds encoder surface) or stops (preview-only again).
     */
    private var previewSurface: Surface? = null

    init {
        observeConnectionStatus()
        observeStreamHealth()
        observeAdRotation()
        loadAds()
        observeSavedTeams()
    }

    /**
     * Keeps [StreamingUiState.savedTeams] in sync with the "saved teams" Room
     * table — the same store the pre-stream setup screen writes to — so the
     * live team-name-correction dialog can offer "pick a known team instead"
     * without needing its own separate storage.
     */
    private fun observeSavedTeams() {
        savedTeamDao.getAll()
            .onEach { entities ->
                val teams = entities.map { e ->
                    SavedTeam(
                        id         = e.id,
                        name       = e.name,
                        shortName  = e.shortName,
                        logoUri    = e.logoUri,
                        rosterCsv  = e.rosterCsv,
                        bgColorHex = e.bgColorHex,
                    )
                }
                _uiState.update { it.copy(savedTeams = teams) }
            }
            .catch { }
            .launchIn(viewModelScope)
    }

    fun setGame(game: Game) {
        viewModelScope.launch {
            val torneopalEnabled        = configurationPort.isTorneopalEnabled()
            // Prefer the logo that was actually picked/fetched for THIS game
            // (game.homeTeam.logoUri / awayTeam.logoUri — set on the game
            // setup screen, or from the Torneopal API). The configurationPort
            // value is a separate, independently-persisted "last used" logo
            // URL that only changes via the Settings screen or the in-game
            // "pick a saved team" editor, so it was going stale/blank across
            // different games and silently overriding — i.e. hiding — the
            // logo that belongs to the team actually selected for this game.
            // It's kept only as a fallback for a game with no logo of its own.
            val homeLogoUrl             = game.homeTeam.logoUri?.takeIf { it.isNotBlank() }
                ?: configurationPort.getHomeTeamLogoUrl()
            val awayLogoUrl             = game.awayTeam.logoUri?.takeIf { it.isNotBlank() }
                ?: configurationPort.getAwayTeamLogoUrl()
            val scoreboardBgColor       = configurationPort.getScoreboardBgColor()
            val scoreboardTextColor     = configurationPort.getScoreboardTextColor()
            // Same fallback pattern as the logo URLs above: prefer a color
            // already set on this game's own team (manual setup, or a saved
            // team picked for it); fall back to the Settings-level default
            // otherwise. Merged into the Team objects themselves (not just a
            // side-channel uiState field) so the stream overlay — which reads
            // game.homeTeam/awayTeam directly — actually sees it.
            val homeBgColorHex         = game.homeTeam.bgColorHex?.takeIf { it.isNotBlank() }
                ?: configurationPort.getHomeTeamBgColor().ifBlank { null }
            val awayBgColorHex         = game.awayTeam.bgColorHex?.takeIf { it.isNotBlank() }
                ?: configurationPort.getAwayTeamBgColor().ifBlank { null }
            val scoreClockBgColor      = configurationPort.getScoreClockBgColor()
            // Same merge as bgColorHex above, and for the same reason: the
            // stream overlay (pushScoreboardOverlay) reads game.homeTeam/
            // awayTeam directly, NOT the homeTeamLogoUrl/awayTeamLogoUrl
            // uiState fields above — those only ever fed the phone-side
            // Compose preview. A game with no logo of its own therefore
            // showed the resolved fallback logo on the phone but never in
            // the actual YouTube stream. Merging the already-resolved
            // homeLogoUrl/awayLogoUrl (own logo, else the Settings default)
            // into the Team objects themselves fixes that for both.
            val resolvedGame           = game.copy(
                homeTeam = game.homeTeam.copy(logoUri = homeLogoUrl.ifBlank { null }, bgColorHex = homeBgColorHex),
                awayTeam = game.awayTeam.copy(logoUri = awayLogoUrl.ifBlank { null }, bgColorHex = awayBgColorHex)
            )
            // Diagnostic: pins down exactly what setGame() resolved for each
            // team's logo, and whether it came from the game itself or the
            // Settings-level fallback, without needing to guess from Coil's
            // (often uninformative) error state.
            Log.d(
                "StreamingViewModel",
                "setGame: home logoUri(own)=\"${game.homeTeam.logoUri}\" -> resolved=\"$homeLogoUrl\"; " +
                    "away logoUri(own)=\"${game.awayTeam.logoUri}\" -> resolved=\"$awayLogoUrl\""
            )
            val goalNotificationEnabled = configurationPort.isGoalNotificationEnabled()
            val goalBannerBgColor       = configurationPort.getGoalBannerBgColor()
            val goalBannerTextColor     = configurationPort.getGoalBannerTextColor()
            val penaltyNotificationEnabled = configurationPort.isPenaltyNotificationEnabled()
            val replayDuration    = configurationPort.getReplayDurationSeconds()
            val maxRoundMinutes   = configurationPort.getMaxRoundTimeMinutes()
            val roundVisible       = configurationPort.isRoundDisplayVisible()
            val clockVis           = configurationPort.isClockVisible()
            val showTotalClock     = configurationPort.isTotalGameClockDisplayEnabled()
            val homeRoster         = parseRosterCsv(configurationPort.getHomeTeamRosterCsv())
            val awayRoster         = parseRosterCsv(configurationPort.getAwayTeamRosterCsv())
            val bannerDurationMs   = configurationPort.getGoalBannerDurationSeconds() * 1_000L
            // Fresh game — any replays saved by a previous game shouldn't linger
            // in this one's Saved Replays panel.
            replayStoragePort.clearAll()
            // Fresh game — forget whatever penalty auto-detection last saw
            // (see checkForNewPenalty). Without this, the first penalty
            // check against a NEW game would compare against a stale event
            // id from the PREVIOUS game and could either miss that game's
            // very first penalty (different id space, so it's "different"
            // and would actually still notify — the real risk is the
            // reverse: a leftover id that happens to collide) or, more
            // likely, just never establish a proper baseline for this game.
            penaltyPollJob?.cancel()
            penaltyPollJob = null
            handledPenaltyEventIds.clear()
            penaltyBaselineSeeded = false
            // Seed right away so a penalty the operator is waiting for with
            // the button isn't mistaken for the pre-existing baseline.
            if (torneopalEnabled) viewModelScope.launch { ensurePenaltyBaseline(resolvedGame) }
            _uiState.update {
                it.copy(
                    game                    = resolvedGame,
                    savedReplays            = emptyList(),
                    torneopalEnabled        = torneopalEnabled,
                    // Always start at 0–0 / 0:00, even when Torneopal is
                    // enabled: the scoreboard used to stay hidden entirely
                    // until the first successful Torneopal poll landed (and
                    // never at all if that poll kept failing). Starting from
                    // a known default means the scoreboard is on screen from
                    // the first frame; the sync loop below then corrects it
                    // from Torneopal as soon as data is available.
                    currentScore            = zeroScore(),
                    homeTeamLogoUrl         = homeLogoUrl,
                    awayTeamLogoUrl         = awayLogoUrl,
                    scoreboardBgColor       = scoreboardBgColor,
                    scoreboardTextColor     = scoreboardTextColor,
                    scoreClockBgColor       = scoreClockBgColor,
                    goalNotificationEnabled = goalNotificationEnabled,
                    goalBannerBgColor       = goalBannerBgColor,
                    goalBannerTextColor     = goalBannerTextColor,
                    penaltyNotificationEnabled = penaltyNotificationEnabled,
                    replayDurationSeconds   = replayDuration,
                    maxRoundTimeSeconds     = maxRoundMinutes * 60,
                    roundDisplayVisible     = roundVisible,
                    clockVisible            = clockVis,
                    showTotalGameClock      = showTotalClock,
                    homeRoster             = homeRoster,
                    awayRoster             = awayRoster,
                    goalBannerDurationMs   = bannerDurationMs,
                )
            }
            // Once Torneopal updates are active for this game, prefer its
            // own reported period length over whatever max-round-time was
            // last configured manually — see applyPeriodLengthFromTorneopal.
            if (torneopalEnabled) {
                applyPeriodLengthFromTorneopal(game.id)
            }
        }
    }

    /**
     * Overrides [StreamingUiState.maxRoundTimeSeconds] (and persists it via
     * [ConfigurationPort.saveMaxRoundTimeMinutes], the same setter the
     * Settings screen's slider and [setMaxRoundTimeMinutes] use) with the
     * real period length Torneopal reports for [gameId], when it reports
     * one. Called once, right after [setGame] loads the configured default —
     * a competition's actual period length (e.g. 15 minutes for some youth
     * age groups) can differ from that default, and this makes the running
     * clock and total-game-time conversion (see [StreamingUiState.maxRoundTimeSeconds]'s
     * KDoc) match the real match instead of a manually-typed guess.
     *
     * Silently does nothing on failure or when Torneopal has no value for
     * this match (disabled integration, or the field genuinely missing) —
     * the configured default from [setGame] is left standing either way.
     * The operator can still override the result afterward from Settings
     * or the live clock-length control, exactly as before; this only
     * changes what the value starts at once Torneopal is driving the game.
     */
    private suspend fun applyPeriodLengthFromTorneopal(gameId: GameId) {
        val periodLengthSeconds = fetchPeriodLengthUseCase.execute(gameId).getOrNull() ?: return
        if (periodLengthSeconds <= 0) return
        _uiState.update { it.copy(maxRoundTimeSeconds = periodLengthSeconds) }
        configurationPort.saveMaxRoundTimeMinutes((periodLengthSeconds / 60).coerceAtLeast(1))
    }

    // ── Camera preview ────────────────────────────────────────────────────

    fun startCameraPreview(surface: Surface) {
        previewSurface = surface
        viewModelScope.launch {
            // Apply the operator's camera source preference (built-in vs.
            // external/USB) before the first open — setCameraSource() only
            // takes effect on the next startPreview() call, so this must run
            // before it, not after.
            // Panorama with the action camera over HDMI needs the USB (capture adapter) camera.
            val source = panoramaSession?.requiredCameraSource() ?: configurationPort.getCameraSource()
            videoCapturePort.setCameraSource(source)
            // Initialise max zoom from camera hardware on first open.
            val maxZoom = videoCapturePort.getMaxZoomRatio()
            _uiState.update { it.copy(maxZoomRatio = maxZoom, cameraSource = source) }
            // This surface can be a freshly rebound one — e.g. after a
            // device rotation recreates the SurfaceView — while a stream is
            // still Live underneath. If we always reopened in single-surface
            // (preview-only) mode here, we'd orphan the GL compositor's
            // encoder-input surface and silently freeze the stream's video
            // feed. Mirror switchCameraSource()'s restart logic: rebuild the
            // dual-surface pipeline when Live, otherwise preview-only.
            if (_uiState.value.streamStatus is StreamStatus.Live) {
                startCameraIntoCompositor(surface)
            } else {
                videoCapturePort.startPreview(surface)  // single surface = preview-only
            }
            refreshAvailableCameras()
        }
    }

    fun stopCameraPreview() {
        videoCapturePort.stopPreview()
    }

    /**
     * Refreshes which cameras (built-in lenses + any connected external/USB
     * camera) are currently detected. Call this whenever the camera picker
     * panel opens — e.g. so plugging in a USB camera after the stream
     * already started is picked up without restarting anything.
     */
    fun refreshAvailableCameras() {
        _uiState.update { it.copy(availableCameras = videoCapturePort.getAvailableCameras()) }
    }

    fun toggleCameraPicker() {
        val expanding = !_uiState.value.cameraPickerExpanded
        _uiState.update { it.copy(cameraPickerExpanded = expanding) }
        if (expanding) refreshAvailableCameras()
    }

    /**
     * Mutes/unmutes the microphone from the top bar's mic button. Works
     * whether or not the stream is live yet — the flag is just remembered
     * and applied the moment [AudioEncoderPort.start] actually begins
     * capturing (see [startStream]). See [AudioEncoderPort.setMuted]'s KDoc
     * for why muting substitutes silence rather than stopping or gating the
     * audio track: YouTube flags a stream whose audio track goes silent
     * outright, the same reason live audio is never gated during a replay.
     */
    fun toggleMicMuted() {
        val muted = !_uiState.value.micMuted
        _uiState.update { it.copy(micMuted = muted) }
        audioEncoderPort.setMuted(muted)
    }

    /**
     * Switch to [source] immediately — including while the stream is Live,
     * with no need to stop streaming first. Also persists the choice to
     * Settings, so it's remembered as the default for the next stream too.
     *
     * Restarts camera capture the same way the stream-health watchdog's
     * automatic stall recovery does (see [observeStreamHealth]): stop, then
     * re-open onto whichever surfaces the current mode needs — just the
     * preview surface if not yet streaming, or the preview *and* the GL
     * compositor's input surface if [StreamStatus.Live]. This is a brief
     * (sub-second) hiccup in the camera feed, not a disconnect — the RTMP
     * connection itself is never touched.
     *
     * The previous zoom ratio is reset to 1.0 rather than carried over,
     * since it may be meaningless (or simply out of range) for a different
     * camera/lens.
     */
    fun switchCameraSource(source: CameraSource) {
        viewModelScope.launch {
            configurationPort.setCameraSource(source)
            videoCapturePort.setCameraSource(source)
            _uiState.update { it.copy(cameraSource = source, cameraPickerExpanded = false) }

            val surface = previewSurface
            if (surface != null) {
                runCatching {
                    videoCapturePort.stopPreview()
                    if (_uiState.value.streamStatus is StreamStatus.Live) {
                        startCameraIntoCompositor(surface)
                    } else {
                        videoCapturePort.startPreview(surface)
                    }
                }.onFailure { e ->
                    Log.w("StreamingViewModel", "switchCameraSource restart failed", e)
                }
            }

            val maxZoom = videoCapturePort.getMaxZoomRatio()
            _uiState.update { it.copy(maxZoomRatio = maxZoom, zoomRatio = 1.0f) }
            videoCapturePort.setZoomRatio(1.0f)

            refreshAvailableCameras()
        }
    }

    /**
     * (Re)opens the camera onto the preview AND the GL compositor's input
     * surface (the Live pipeline), then re-syncs the compositor's rotation to
     * whichever camera is now active. Every Live camera restart must go
     * through here: the compositor's rotation was set once at stream start
     * for the camera in use then, and different cameras need different
     * rotations (USB = 0°, typical rear lens = 90°). Without the re-sync,
     * switching e.g. USB → rear camera mid-stream sent YouTube a picture
     * turned 90° and stretched while the phone preview still looked fine.
     *
     * The rotation is read AFTER startPreview() because that call is where
     * the capture adapter decides between the USB camera and Camera2.
     */
    private fun startCameraIntoCompositor(previewSurface: Surface) {
        val overlayCameraSurface = overlayRendererPort.getCameraInputSurface()
        videoCapturePort.startPreview(listOf(previewSurface, overlayCameraSurface))
        overlayRendererPort.updateVideoRotation(videoCapturePort.getVideoRotationDegrees())
    }

    /**
     * Set the camera zoom ratio. [ratio] is clamped to [1.0, maxZoomRatio] before
     * being forwarded to the hardware; the UI state is updated immediately so the
     * zoom indicator responds without a round-trip.
     */
    fun setZoom(ratio: Float) {
        // Cancel any in-progress smooth animation — direct pinch input takes over immediately.
        zoomJob?.cancel()
        zoomJob = null
        val clamped = ratio.coerceIn(1.0f, _uiState.value.maxZoomRatio.coerceAtLeast(1.0f))
        _uiState.update { it.copy(zoomRatio = clamped) }
        videoCapturePort.setZoomRatio(clamped)
    }

    /**
     * Animate zoom from the current ratio to [targetRatio] over ~300 ms at ~60 fps
     * using an ease-out curve so the motion decelerates naturally.
     * Called by the +/− buttons; pinch gestures call [setZoom] directly (which
     * cancels this animation immediately so they never conflict).
     */
    fun smoothZoomTo(targetRatio: Float) {
        val clamped = targetRatio.coerceIn(1.0f, _uiState.value.maxZoomRatio.coerceAtLeast(1.0f))
        val start   = _uiState.value.zoomRatio
        if (start == clamped) return
        zoomJob?.cancel()
        zoomJob = viewModelScope.launch {
            val durationMs = 300L
            val frameMs    = 16L          // ~60 fps
            val steps      = (durationMs / frameMs).toInt()
            repeat(steps) { i ->
                val t     = (i + 1).toFloat() / steps
                val eased = 1f - (1f - t) * (1f - t)   // ease-out quadratic
                val value = start + (clamped - start) * eased
                _uiState.update { it.copy(zoomRatio = value) }
                videoCapturePort.setZoomRatio(value)
                delay(frameMs)
            }
            // Final snap to exact target value
            _uiState.update { it.copy(zoomRatio = clamped) }
            videoCapturePort.setZoomRatio(clamped)
        }
    }

    // ── Manual score controls ─────────────────────────────────────────────

    fun incrementHomeScore() = adjustScore(homeDelta = +1)
    fun decrementHomeScore() = adjustScore(homeDelta = -1)
    fun incrementAwayScore() = adjustScore(awayDelta = +1)
    fun decrementAwayScore() = adjustScore(awayDelta = -1)

    /**
     * @param suppressBanner When true the goal banner is not shown by this call.
     *   Used by [submitGoalInternal] which shows its own banner with player info.
     */
    private fun adjustScore(homeDelta: Int = 0, awayDelta: Int = 0, suppressBanner: Boolean = false) {
        val current = _uiState.value.currentScore ?: zeroScore()
        val updated = current.copy(
            homeGoals = (current.homeGoals + homeDelta).coerceAtLeast(0),
            awayGoals = (current.awayGoals + awayDelta).coerceAtLeast(0),
            fetchedAt = System.currentTimeMillis()
        )
        // A manual score adjustment discards any deferred goal — it would double-count.
        _uiState.update { it.copy(currentScore = updated, pendingScoreIsHome = null) }
        val sessionId = _uiState.value.session?.id ?: return

        // Keep the encoded stream's scoreboard in sync with the manual adjustment.
        _uiState.value.game?.let { game -> pushScoreboardOverlay(game, updated) }

        viewModelScope.launch {
            updateScoreManuallyUseCase.execute(sessionId, updated.homeGoals, updated.awayGoals)
        }

        // In manual mode Torneopal is off so there is no player data to fetch.
        // Still show the banner (without player info) when a goal is scored — unless
        // the caller (e.g. submitGoalInternal) will show its own banner instead.
        val scored = homeDelta > 0 || awayDelta > 0
        if (scored && !suppressBanner && _uiState.value.goalNotificationEnabled) {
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

    /**
     * Explicit start/stop for the automatic ad-rotation slideshow — see
     * [observeAdRotation]. Starting it shows the currently-selected ad (or
     * the first rotation-eligible one if nothing sensible is selected) and
     * makes the overlay visible if it wasn't already; by default (never
     * started, or stopped again) the ad overlay just displays whichever
     * single ad is selected rather than cycling on its own. A no-op if fewer
     * than two saved ads are flagged [Advertisement.includeInRotation] —
     * there is nothing to rotate between.
     */
    fun toggleAdRotation() {
        val state = _uiState.value
        if (state.adRotationActive) {
            _uiState.update { it.copy(adRotationActive = false) }
            return
        }
        val rotationAds = state.availableAds.filter { it.includeInRotation }
        if (rotationAds.size < 2) return
        _uiState.update { it.copy(adRotationActive = true) }
        val startAd = state.selectedAd?.takeIf { it.includeInRotation } ?: rotationAds.first()
        showAd(startAd)
    }

    // ── Goal banner ───────────────────────────────────────────────────────

    fun dismissGoalBanner() {
        goalDismissJob?.cancel()
        _uiState.update { it.copy(goalBannerVisible = false) }
        overlayRendererPort.updateGoalBanner(null)
    }

    // ── Penalty banner ───────────────────────────────────────────────────

    /**
     * Fetches the most recent penalty for the current game and shows the
     * banner, if one is found. This is the Torneopal-enabled path for the
     * penalty button — see [togglePenaltyTracker] — used as an on-demand
     * "pull it now" alongside the automatic detection in
     * [checkForNewPenalty]/[startScoreSync], for when the operator wants the
     * latest penalty right away rather than waiting for the next poll tick.
     */
    fun fetchLastPenaltyAndShowBanner() {
        togglePenaltyDetailPoll()
    }

    /**
     * Torneopal-mode penalty button: starts (or, if already running, cancels)
     * a bounded background poll that waits for a NEW penalty to appear in
     * Torneopal's event log — one whose event_id hasn't already been shown
     * or baselined ([handledPenaltyEventIds]). Mirrors [toggleGoalDetailPoll]:
     * the operator taps the button when they see the penalty happen, which is
     * usually before Torneopal has it, so showing "the last penalty" right
     * away would just re-show the previous, already-announced one.
     *
     * Uses the same attempt count / interval as the goal detail poll
     * (ConfigurationPort.getGoalPollMaxAttempts / getGoalPollIntervalSeconds).
     */
    private fun togglePenaltyDetailPoll() {
        val game = _uiState.value.game ?: return

        if (_uiState.value.penaltyPollActive) {
            penaltyPollJob?.cancel()
            penaltyPollJob = null
            _uiState.update { it.copy(penaltyPollActive = false) }
            return
        }

        _uiState.update { it.copy(penaltyPollActive = true) }
        penaltyPollJob = viewModelScope.launch {
            try {
                ensurePenaltyBaseline(game)
                val intervalMs  = configurationPort.getGoalPollIntervalSeconds() * 1_000L
                val maxAttempts = configurationPort.getGoalPollMaxAttempts()
                repeat(maxAttempts) { attempt ->
                    if (attempt > 0) delay(intervalMs)
                    val penalty = fetchLastPenaltyUseCase.execute(game.id).getOrNull()
                    if (penalty != null && markPenaltyHandledIfNew(penalty)) {
                        showPenaltyBanner(penalty)
                        return@launch
                    }
                }
            } finally {
                _uiState.update { it.copy(penaltyPollActive = false) }
            }
        }
    }

    /**
     * Seeds [handledPenaltyEventIds] with whatever penalty Torneopal already
     * reports as the latest one, WITHOUT showing it, the first time penalty
     * tracking runs for this game. Idempotent after the first success.
     */
    private suspend fun ensurePenaltyBaseline(game: Game) {
        if (penaltyBaselineSeeded) return
        val result = fetchLastPenaltyUseCase.execute(game.id)
        if (result.isFailure) return   // retry seeding on the next call
        result.getOrNull()?.eventId?.takeIf { it.isNotBlank() }?.let { handledPenaltyEventIds += it }
        penaltyBaselineSeeded = true
    }

    /**
     * Returns true (and records it) only for a penalty that has never been
     * shown or baselined for this game. Penalties with no event_id can't be
     * told apart from each other, so they're never auto-shown.
     */
    private fun markPenaltyHandledIfNew(penalty: PenaltyEvent): Boolean {
        if (penalty.eventId.isBlank()) return false
        return handledPenaltyEventIds.add(penalty.eventId)
    }

    fun dismissPenaltyBanner() {
        penaltyDismissJob?.cancel()
        _uiState.update { it.copy(penaltyBannerVisible = false) }
        overlayRendererPort.updatePenaltyBanner(null)
    }

    /**
     * Penalty ("jäähy") button behaviour, mirroring [toggleGoalTracker] —
     * see that function's KDoc for the full reasoning, repeated here only
     * where it differs:
     *
     * - Torneopal enabled: Torneopal itself is the source of truth for who
     *   was penalized, so this starts a bounded poll that waits for a NEW,
     *   not-yet-shown penalty ([togglePenaltyDetailPoll]) rather than opening
     *   the manual picker; tapping again while it runs cancels it. Automatic
     *   detection also runs independently on every sync tick (see
     *   [checkForNewPenalty]); both share [handledPenaltyEventIds], so a
     *   penalty is only ever shown once.
     * - Torneopal disabled: opens the manual picker ([StreamingUiState.penaltyTrackerExpanded]),
     *   a single-step version of the goal picker — one player, no passer,
     *   since a penalty only ever involves one player.
     */
    fun togglePenaltyTracker() {
        if (_uiState.value.torneopalEnabled) {
            fetchLastPenaltyAndShowBanner()
            return
        }
        if (_uiState.value.penaltyTrackerExpanded) {
            cancelPenaltySelection()
            return
        }
        val wasRunning = _uiState.value.clockRunning
        stopClock()
        _uiState.update {
            it.copy(
                penaltyTrackerExpanded = true,
                clockWasRunningBeforePenalty = wasRunning,
            )
        }
    }

    /** Close the penalty picker without recording anything, restoring the clock to its pre-open state. */
    fun cancelPenaltySelection() {
        val wasRunning = _uiState.value.clockWasRunningBeforePenalty
        _uiState.update {
            it.copy(
                penaltyTrackerExpanded = false,
                clockWasRunningBeforePenalty = false,
            )
        }
        if (wasRunning) startClock()
    }

    /**
     * Records a manually-entered penalty — a single step, unlike goal entry's
     * two-step scorer+passer flow, since a penalty only ever involves one
     * player. [player] is null for the "?" unknown-player slot (operator
     * knows which team but not which player); the banner then shows a
     * generic message with no player line, mirroring [selectUnknownGoalScorer].
     */
    fun selectPenaltyPlayer(player: Player?, isHome: Boolean) {
        val state = _uiState.value
        val score = state.currentScore

        val penaltyEvent = if (player != null) PenaltyEvent(
            player          = player,
            reasonCode      = "",
            reasonText      = "",
            penalizedTeam   = if (isHome) MatchTeamSide.HOME else MatchTeamSide.AWAY,
            period          = score?.period ?: Period.NotStarted,
            gameTimeSeconds = score?.gameTimeSeconds ?: 0,
        ) else null

        _uiState.update {
            it.copy(
                penaltyTrackerExpanded = false,
                clockWasRunningBeforePenalty = false,
            )
        }
        showPenaltyBanner(penaltyEvent)
        // Clock stays stopped — operator presses play when play resumes
        // (mirrors submitGoalInternal; a manually-entered penalty has no
        // Torneopal event_id, so it never affects the auto-detection
        // baseline in handledPenaltyEventIds).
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
            activeRtmpTarget  = target
            isManualStop      = false
            reconnectDelayMs  = RECONNECT_INITIAL_DELAY_MS
            // Reset so the health watchdog doesn't see a stale timestamp from
            // a previous session and immediately think this new one is stuck
            // before its first packet has even had a chance to arrive.
            lastVideoPacketWallClockMs = System.currentTimeMillis()
            lastStallRecoveryAtMs      = 0L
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
                            // Panorama setup chosen after the preview opened may need the USB
                            // (HDMI capture) camera — applies on the startPreview() below.
                            panoramaSession?.requiredCameraSource()?.let { videoCapturePort.setCameraSource(it) }
                            videoCapturePort.stopPreview()
                            videoCapturePort.startPreview(listOf(preview, overlayCameraSurface))
                            // Re-sync: rotationDegrees above was read before this
                            // startPreview(), i.e. before the capture adapter
                            // switched between USB and Camera2 for the current
                            // source — read it again now that it has.
                            overlayRendererPort.updateVideoRotation(videoCapturePort.getVideoRotationDegrees())

                            // Push the initial scoreboard so it appears from the first frame.
                            val st    = _uiState.value
                            val game2 = st.game
                            val score = st.currentScore
                            if (game2 != null && score != null) {
                                overlayRendererPort.updateScoreboard(
                                    ScoreboardState(
                                        homeTeam             = game2.homeTeam,
                                        awayTeam             = game2.awayTeam,
                                        score                = score,
                                        currentAdIndex       = 0,
                                        ads                  = st.availableAds,
                                        roundDisplayVisible  = st.roundDisplayVisible,
                                        clockVisible         = st.clockVisible,
                                        showTotalGameClock   = st.showTotalGameClock,
                                        maxRoundTimeSeconds  = st.maxRoundTimeSeconds,
                                        bgColorHex           = st.scoreboardBgColor,
                                        textColorHex         = st.scoreboardTextColor,
                                        scoreClockBgColorHex = st.scoreClockBgColor,
                                    )
                                )
                            }

                            // Re-push the advertisement if it was visible before stream
                            // start (or on a stream restart after release() cleared the
                            // GL state). Without this the phone shows the ad but the
                            // stream does not — the GL compositor resets showAd=false on
                            // every release(), so we must explicitly restore the state.
                            val currentAd = st.selectedAd
                            if (st.adVisible && currentAd != null) {
                                overlayRendererPort.updateAdvertisement(currentAd)
                            }

                            // Two-phone panorama: switch the compositor to stitched +
                            // AI-cropped output if the operator turned it on. Failure
                            // here just leaves the normal single-camera stream running.
                            runCatching { panoramaSession?.startIfEnabled() }
                                .onFailure { Log.w("StreamingViewModel", "Panorama start failed", it) }
                        }.isSuccess

                        // Fallback: if GL compositor setup failed, route camera directly
                        // to the encoder surface so frames still flow to MediaCodec
                        // (overlays will be absent but the stream will be live).
                        if (!glSetupOk) {
                            videoCapturePort.stopPreview()
                            videoCapturePort.startPreview(listOf(preview, encoderSurface))
                        }
                    }

                    // ── Per-session subscription scope ───────────────────────
                    // Each startStream() creates a fresh child Job so that
                    // stopStream() can cancel ALL of these subscriptions at once.
                    // Without this, every restart stacks another subscriber on top
                    // of the previous ones — resulting in duplicate packets being
                    // sent to RTMP (double bitrate, corrupted/missing stream).
                    sessionJob?.cancel()
                    val newSessionJob = Job()
                    sessionJob = newSessionJob
                    val sessionScope = CoroutineScope(viewModelScope.coroutineContext + newSessionJob)

                    // Forward SPS/PPS to the RTMP client (required before any video frames).
                    videoEncoderPort.videoInfo
                        .onEach { (sps, pps) -> streamPublisherPort.setVideoInfo(sps, pps) }
                        .catch { }
                        .launchIn(sessionScope)

                    // Forward every encoded video packet to the RTMP publisher AND
                    // feed the replay ring buffer. Skip publishing during replay so
                    // only the buffered (restamped) frames reach YouTube.
                    videoEncoderPort.encodedPackets
                        .onEach { packet ->
                            replayBuffer.add(packet)
                            if (!isReplayingFlag) {
                                streamPublisherPort.publish(packet)
                                lastLiveVideoTimestampUs = packet.timestampUs
                                lastVideoPacketWallClockMs = System.currentTimeMillis()
                            }
                        }
                        .catch { }
                        .launchIn(sessionScope)

                    // ── Audio pipeline ───────────────────────────────────────
                    audioEncoderPort.start()
                    audioEncoderPort.setMuted(_uiState.value.micMuted)

                    audioEncoderPort.audioInfo
                        .onEach { (sampleRate, isStereo) ->
                            streamPublisherPort.setAudioInfo(sampleRate, isStereo)
                        }
                        .catch { }
                        .launchIn(sessionScope)

                    // Audio always flows to the publisher — never gated.
                    // Gating audio during a video replay causes YouTube to flag
                    // "too low packets" because the audio track goes silent.
                    // The replay sends its own (pre-recorded) audio in a burst
                    // at the start, so live audio continuing in parallel is fine.
                    audioEncoderPort.encodedPackets
                        .onEach { packet ->
                            replayBuffer.add(packet)
                            streamPublisherPort.publish(packet)
                        }
                        .catch { }
                        .launchIn(sessionScope)

                    if (_uiState.value.torneopalEnabled) {
                        startScoreSync(game, sessionScope)
                        startClockSync(sessionScope)
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = error.message ?: "Failed to start stream")
                    }
                }
        }
    }

    fun stopStream() {
        // Disable auto-reconnect immediately, before the coroutine runs, so
        // the connectionStatus observer cannot schedule a reconnect in the gap
        // between now and when the coroutine reaches streamPublisherPort.disconnect().
        isManualStop = true
        reconnectJob?.cancel()
        reconnectJob = null
        // Cancel any in-flight "go live" retry loop so it can't fire a stray
        // transitionBroadcastToLive() after this stop's transitionBroadcastToComplete()
        // has already run — see goLiveJob's doc comment.
        goLiveJob?.cancel()
        goLiveJob = null
        // Cancel all per-session flow subscriptions immediately so no more packets
        // flow to the RTMP publisher after the user presses Stop.
        sessionJob?.cancel()
        sessionJob = null
        viewModelScope.launch {
            val sessionId = _uiState.value.session?.id
            // If there is a proper session, ask the use case to stop it cleanly.
            // If the session is missing (e.g. ViewModel was recreated after back navigation
            // while the RTMP publisher singleton is still connected), we still perform
            // the full hardware and state teardown so the UI can go live again.
            if (sessionId != null) {
                stopStreamUseCase.execute(sessionId)
                    .onFailure { error -> _uiState.update { it.copy(errorMessage = error.message) } }
            }
            // Always clean up regardless of session presence
            stopClock()
            replayJob?.cancel()
            replayJob = null
            isReplayingFlag = false
            stopReplayRequested = false
            replayBuffer.clear()
            audioEncoderPort.stop()
            // Stop the remote-camera decoder before its compositor surface goes away.
            panoramaSession?.stop()
            overlayRendererPort.release()
            streamPublisherPort.disconnect()
            connectionTimeoutJob?.cancel()
            connectionTimeoutJob = null
            _uiState.update {
                it.copy(
                    streamStatus       = StreamStatus.Idle,
                    session            = null,
                    isReplaying        = false,
                    replayJobActive    = false,
                    stopReplayConfirmationVisible = false,
                    clockRunning       = false,
                    pendingScoreIsHome = null,
                )
            }
            previewSurface?.let { videoCapturePort.startPreview(it) }
        }
    }

    fun clearError() { _uiState.update { it.copy(errorMessage = null) } }

    // ── Game clock ────────────────────────────────────────────────────────

    /**
     * Start the clock if stopped, stop it if running. Always available to
     * the operator now, even while Torneopal is driving the clock
     * automatically (see StreamingScreen's clockManuallyControllable) — the
     * operator's own pause is remembered via clockOperatorPaused so the
     * next automatic poll tick doesn't immediately start it back up
     * underneath them (see startScoreSync's auto-start check).
     */
    fun toggleClock() {
        if (_uiState.value.clockRunning) {
            _uiState.update { it.copy(clockOperatorPaused = true) }
            stopClock()
        } else {
            startClock()
        }
    }

    private fun startClock() {
        if (clockJob?.isActive == true) return
        // Apply any deferred goal score now — the operator restarted the clock,
        // meaning play has resumed, so the scoreboard should reflect the goal.
        val pendingIsHome = _uiState.value.pendingScoreIsHome
        if (pendingIsHome != null) {
            adjustScore(
                homeDelta      = if (pendingIsHome) 1 else 0,
                awayDelta      = if (!pendingIsHome) 1 else 0,
                suppressBanner = true,  // banner was already shown at goal-entry time
            )
            _uiState.update { it.copy(pendingScoreIsHome = null) }
        }
        // The clock actually starting is what "resumes" it after a goal —
        // whether the operator pressed play by hand or a fresh Torneopal
        // poll detected real play had resumed (see maybeResumeClockAfterGoal)
        // — so this is the one place clockPausedForGoal clears, regardless
        // of which of those triggered it.
        goalPauseBaselineSeconds = null
        // Starting the clock — by ANY path (operator's own play press, a
        // goal-pause resume, an automatic Torneopal-driven start) — is what
        // resolves an earlier operator pause too, same reasoning as
        // clockPausedForGoal clearing here regardless of what triggered it.
        _uiState.update { it.copy(clockRunning = true, clockPausedForGoal = false, clockOperatorPaused = false) }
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
        correctClockNowFromTorneopal()
    }

    /**
     * One-off, immediate game-clock correction from Torneopal, fired the
     * moment the clock stops (period end, operator pause, auto-stop at max
     * round time) rather than waiting for the next scheduled
     * [startScoreSync] poll tick — satisfies "poll the clock ... or when the
     * game clock is stopped" without waiting up to 30 s for it. A no-op
     * whenever Torneopal is disabled, the operator is on manual score or
     * manual clock override, or there's no game/score yet to correct.
     *
     * @param forceExact  When false (the default — used when [stopClock]
     *   fires this automatically on any clock stop, including an ordinary
     *   period-end auto-stop mid-broadcast), the same anti-regression rule
     *   as [maybeApplyClockCorrection] applies: within the same erä,
     *   Torneopal's own reported time can lag behind what's already
     *   showing, so a correction is only ever taken forward, never back —
     *   that lag would otherwise make the clock visibly "lose time" live on
     *   stream. When true (used when the operator explicitly turns manual
     *   clock override back OFF via [toggleManualClockOverride] — a
     *   deliberate "trust Torneopal now" action), Torneopal's exact value is
     *   applied regardless of direction: the whole point of that action is
     *   to fix whatever the local clock drifted to while on manual control,
     *   and it very often needs to move backward to do that (Torneopal
     *   being genuinely behind is not the same as Torneopal merely lagging
     *   by a few seconds), so silently refusing a legitimate correction
     *   because the local value happened to be higher defeats the button.
     */
    private fun correctClockNowFromTorneopal(forceExact: Boolean = false) {
        val state = _uiState.value
        if (!state.torneopalEnabled ||
            state.manualScoreOverrideEnabled ||
            state.manualClockOverrideEnabled ||
            // Don't bother correcting on the way down when the whole stream
            // is stopping (stopStream() also calls stopClock()) — only a
            // genuine in-game clock stop (period end, operator pause,
            // auto-stop at max time) needs this.
            state.streamStatus !is StreamStatus.Live
        ) return
        val game = state.game ?: return
        val current = state.currentScore ?: return
        viewModelScope.launch {
            syncScoreUseCase.fetchOnce(game.id)
                .onSuccess { fresh ->
                    // Only the clock value is corrected here — goals/period
                    // already came from the regular poll and manual controls;
                    // stomping them from a one-off fetch could race with an
                    // operator edit made in between.
                    val latest = _uiState.value.currentScore ?: current
                    val correctedTime = when {
                        forceExact -> fresh.gameTimeSeconds
                        fresh.period == latest.period -> maxOf(fresh.gameTimeSeconds, latest.gameTimeSeconds)
                        else -> fresh.gameTimeSeconds
                    }
                    val corrected = latest.copy(
                        gameTimeSeconds = correctedTime,
                        fetchedAt = System.currentTimeMillis()
                    )
                    _uiState.update { it.copy(currentScore = corrected) }
                    _uiState.value.game?.let { pushScoreboardOverlay(it, corrected) }
                }
                // Silently ignored — same as the regular poll's .catch{}: the
                // clock simply keeps its last known value until the next
                // successful correction.
        }
    }

    /**
     * One-off, immediate full score+clock refresh from Torneopal, fired the
     * moment the operator turns manual score override back OFF
     * ([toggleManualScoreOverride]) rather than waiting up to 30s for the
     * next [startScoreSync] poll tick. Unlike [correctClockNowFromTorneopal]
     * (which only ever touches the clock, to avoid racing an in-progress
     * manual edit), this applies the ENTIRE fresh score — goals, period AND
     * clock — since the operator has just explicitly declared Torneopal
     * trustworthy again; any local score/period entered under override is
     * meant to be superseded by it. A no-op whenever Torneopal is disabled
     * or the stream isn't live.
     */
    private fun correctScoreNowFromTorneopal() {
        val state = _uiState.value
        if (!state.torneopalEnabled || state.streamStatus !is StreamStatus.Live) return
        val game = state.game ?: return
        viewModelScope.launch {
            syncScoreUseCase.fetchOnce(game.id)
                .onSuccess { fresh ->
                    _uiState.update { it.copy(currentScore = fresh) }
                    _uiState.value.game?.let { pushScoreboardOverlay(it, fresh) }
                    // Same auto start/stop-on-period-state logic startScoreSync
                    // applies on every regular poll tick — including not
                    // auto-starting until a nonzero time is reported for a
                    // freshly-started period (see startScoreSync's comment).
                    if (fresh.period is Period.InProgress &&
                        fresh.gameTimeSeconds > 0 &&
                        !_uiState.value.clockRunning &&
                        !_uiState.value.clockOperatorPaused
                    ) {
                        startClock()
                    }
                    if (fresh.period !is Period.InProgress && _uiState.value.clockRunning) {
                        stopClock()
                    }
                }
                // Silently ignored, same as the regular poll — score/clock
                // simply keep their last known values until the next
                // successful sync.
        }
    }

    /**
     * Directly set the game clock to [seconds]. The clock keeps whatever
     * running/stopped state it was already in.
     *
     * If [seconds] runs past the current erä's length
     * ([StreamingUiState.maxRoundTimeSeconds]) the overflow is rolled into
     * the next erä(t) instead of being clamped to the current one's end —
     * typing e.g. 25:00 with 20-minute eräs becomes erä 2, 05:00 — so the
     * erä number is kept in sync with whatever time the operator enters,
     * the same way it would if the periods had actually elapsed.
     */
    fun setClockTime(seconds: Int) {
        val state    = _uiState.value
        val current  = state.currentScore ?: return
        val maxRound = state.maxRoundTimeSeconds

        if (maxRound <= 0 || seconds <= maxRound) {
            // Fits within the current erä — same clamp as before.
            val clamped = seconds.coerceIn(0, maxRound.coerceAtLeast(0))
            val updated = current.copy(gameTimeSeconds = clamped, fetchedAt = System.currentTimeMillis())
            _uiState.update { it.copy(currentScore = updated) }
            state.game?.let { pushScoreboardOverlay(it, updated) }
            return
        }

        val currentNumber = when (val p = current.period) {
            is Period.InProgress -> p.number
            is Period.NotStarted -> 0
            else                 -> 1
        }
        var periodNumber = currentNumber.coerceAtLeast(1)
        var remaining    = seconds
        while (remaining > maxRound) {
            remaining -= maxRound
            periodNumber++
        }
        val updated = current.copy(
            period          = Period.InProgress(periodNumber),
            gameTimeSeconds = remaining,
            fetchedAt       = System.currentTimeMillis()
        )
        _uiState.update { it.copy(currentScore = updated) }
        state.game?.let { pushScoreboardOverlay(it, updated) }
    }

    /**
     * Changes the erä length (previously only settable before a stream, in
     * Settings) while already live. Persisted via
     * [ConfigurationPort.saveMaxRoundTimeMinutes] the same way Settings does,
     * so it's remembered as the default for the next stream too — not just
     * a one-off override for the rest of this one.
     *
     * Deliberately does NOT touch the currently displayed clock time or erä
     * number — e.g. shortening a 20-minute erä to 5 for a sudden-death
     * overtime doesn't retroactively roll the already-elapsed periods
     * forward. It only changes when the clock's own tick loop
     * ([startClock]) next auto-stops, and what [setClockTime]'s erä-rollover
     * math uses from that point on.
     */
    fun setMaxRoundTimeMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(1, 90)
        _uiState.update { it.copy(maxRoundTimeSeconds = clamped * 60) }
        viewModelScope.launch { configurationPort.saveMaxRoundTimeMinutes(clamped) }
    }

    /**
     * Flips whether the on-screen clock (operator UI + broadcast overlay)
     * shows Torneopal's raw TOTAL elapsed time or resets to 0:00 each erä —
     * see [StreamingUiState.showTotalGameClock]. Purely a display switch:
     * [StreamingUiState.currentScore]'s gameTimeSeconds is never touched,
     * so this can be flipped mid-stream with no effect on clock
     * corrections, manual edits, or the auto-stop-at-max-round logic.
     */
    fun toggleShowTotalGameClock() {
        val enabled = !_uiState.value.showTotalGameClock
        _uiState.update { it.copy(showTotalGameClock = enabled) }
        _uiState.value.game?.let { game ->
            _uiState.value.currentScore?.let { score -> pushScoreboardOverlay(game, score) }
        }
        viewModelScope.launch { configurationPort.setTotalGameClockDisplayEnabled(enabled) }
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

    /**
     * Open or close the goal tracker chip.
     *
     * **Opening:** the game clock is stopped immediately so the recorded goal
     * time reflects the moment of the goal, not the moment the operator finished
     * the entry flow.  [clockWasRunningBeforeGoal] is saved so the clock can be
     * restored when the flow completes or is cancelled.
     *
     * **Closing without selecting:** delegates to [cancelGoalSelection] so the
     * clock is always restored.
     */
    fun toggleGoalTracker() {
        // Whenever Torneopal is enabled — whether the operator is on fully
        // automatic scoring or has switched on manual score override —
        // Torneopal itself is the source of truth for who actually scored,
        // so the operator should never have to pick a scorer by hand here.
        // The scorer/assist picker below is skipped entirely; the ⚽ button
        // instead starts/stops a bounded background poll that watches for
        // Torneopal's data to catch up and auto-fills the real scorer (and
        // assist, if any) as soon as it does. See toggleGoalDetailPoll().
        // Only when Torneopal is disabled entirely (no data to poll for) does
        // the manual picker below apply.
        if (_uiState.value.torneopalEnabled) {
            toggleGoalDetailPoll()
            return
        }
        if (_uiState.value.goalTrackerExpanded) {
            cancelGoalSelection()
            return
        }
        val wasRunning = _uiState.value.clockRunning
        stopClock()
        _uiState.update {
            it.copy(
                goalTrackerExpanded       = true,
                goalSelectionStep         = GoalSelectionStep.SELECTING_SCORER,
                pendingGoalScorer         = null,
                pendingGoalIsHome         = null,
                clockWasRunningBeforeGoal = wasRunning,
            )
        }
        // Auto-start an instant replay the moment the goal panel opens, if the
        // operator has enabled it in Overlay Settings (optionally after the
        // configured start delay — see triggerGoalReplay).
        triggerGoalReplay()
    }

    /**
     * Cancel goal entry and restore the clock to its pre-goal state.
     */
    fun cancelGoalSelection() {
        val wasRunning = _uiState.value.clockWasRunningBeforeGoal
        _uiState.update {
            it.copy(
                goalSelectionStep         = GoalSelectionStep.IDLE,
                pendingGoalScorer         = null,
                pendingGoalIsHome         = null,
                goalTrackerExpanded       = false,
                clockWasRunningBeforeGoal = false,
            )
        }
        if (wasRunning) startClock()
    }

    /**
     * Toggle the manual score override on/off. Only meaningful while
     * Torneopal is enabled ([StreamingUiState.torneopalEnabled]) — it lets
     * the operator fall back to fully manual scoring (the same +/- and
     * period controls used in non-Torneopal mode) for the rest of the
     * stream, for when the Torneopal connection is unreliable.
     *
     * Turning it OFF cancels any in-flight goal-detail poll immediately —
     * once Torneopal is trusted again there is no reason to keep waiting on
     * a poll that was started to work around it being untrusted.
     */
    fun toggleManualScoreOverride() {
        val turningOn = !_uiState.value.manualScoreOverrideEnabled
        if (!turningOn) {
            goalPollJob?.cancel()
            goalPollJob = null
        }
        _uiState.update {
            it.copy(
                manualScoreOverrideEnabled = turningOn,
                goalPollActive             = if (turningOn) it.goalPollActive else false,
            )
        }
        if (!turningOn) {
            // Operator just handed scoring back to Torneopal — pull a fresh
            // score immediately rather than waiting for the next scheduled
            // startScoreSync poll tick (up to 30s).
            correctScoreNowFromTorneopal()
        }
    }

    /**
     * Toggle the manual GAME CLOCK override on/off — independent of
     * [toggleManualScoreOverride]. Only meaningful while Torneopal is
     * enabled: when on, Torneopal's automatic clock corrections (the 60 s
     * poll-time correction and the immediate one on [stopClock]) are
     * skipped, and the clock only moves via the local start/stop/+/-
     * controls, while goals/score keep syncing from Torneopal as normal.
     * For when the Torneopal-reported clock is wrong or laggy but the score
     * itself is fine — no reason to also give up automatic scoring for that.
     */
    fun toggleManualClockOverride() {
        val turningOn = !_uiState.value.manualClockOverrideEnabled
        _uiState.update { it.copy(manualClockOverrideEnabled = turningOn) }
        if (!turningOn) {
            // Operator just handed the clock back to Torneopal — pull a
            // fresh time immediately rather than waiting for the next
            // scheduled startScoreSync poll tick (up to 30s) or the next
            // time the clock happens to stop. forceExact = true: this is a
            // deliberate resync, so apply Torneopal's value exactly, even
            // if that means moving the clock backward from whatever it
            // drifted to while on manual control.
            correctClockNowFromTorneopal(forceExact = true)
        }
    }

    /**
     * Torneopal-mode replacement for the manual scorer/assist picker — used
     * whenever Torneopal is enabled, whether the operator is on fully
     * automatic scoring or has switched on manual score override. Either
     * way Torneopal itself will report who scored, so tapping ⚽ does not
     * open the manual picker; it starts a bounded background poll of
     * Torneopal (reusing [syncScoreUseCase], the same one [startScoreSync]
     * uses, just on a much shorter interval) that watches for Torneopal's
     * own score to move past the score recorded when the goal happened. As
     * soon as it does — meaning Torneopal's data has caught up — the real
     * scorer/assist is fetched and shown via [fetchGoalAndShowBanner].
     *
     * Under manual score override, [startScoreSync]'s own goal detection is
     * paused (see its early-return guard), so this poll is the only way the
     * real scorer ever gets picked up. Under fully automatic Torneopal mode,
     * [startScoreSync] already detects and shows most goals on its own —
     * this poll exists for the case where the operator sees a goal happen
     * live and taps ⚽ before Torneopal's own event data has caught up.
     *
     * The poll gives up after ConfigurationPort.getGoalPollMaxAttempts() *
     * ConfigurationPort.getGoalPollIntervalSeconds() (2 minutes with the
     * defaults of 24 × 5 s, configurable from Overlay Settings → Goal
     * detection) if Torneopal never catches up, and can be cancelled early
     * by tapping the ⚽ button again while it is running. Instant replay is
     * triggered the same way it is for the manual picker — that behavior is
     * unchanged.
     */
    private fun toggleGoalDetailPoll() {
        val game = _uiState.value.game ?: return

        if (_uiState.value.goalPollActive) {
            // Cancels only the scorer/assist lookup — NOT the clock pause.
            // See toggleGoalDetailPoll's opening comment below: the clock
            // only ever resumes via a play press or a confirmed time
            // advance, never just because this poll was given up on.
            goalPollJob?.cancel()
            goalPollJob = null
            _uiState.update { it.copy(goalPollActive = false) }
            return
        }

        // Same "a goal just happened" operator intent as the normal goal
        // tracker, so trigger the instant replay the same way it does.
        triggerGoalReplay()

        // Stop the clock the instant the button is pressed — same as the
        // manual scorer picker does — so the recorded goal time reflects the
        // moment of the goal itself. Unlike the manual picker's clock, this
        // one does NOT auto-resume once the scorer/assist poll below ends —
        // finding out who scored has nothing to do with whether play has
        // actually restarted on the field. It only resumes two ways: the
        // operator presses play (see startClock, clockManuallyControllable
        // in StreamingScreen), or maybeResumeClockAfterGoal below notices
        // Torneopal's own reported time has moved past goalPauseBaselineSeconds
        // — i.e. genuinely caught up with play having resumed.
        stopClock()
        goalPauseBaselineSeconds = _uiState.value.currentScore?.gameTimeSeconds
        _uiState.update { it.copy(goalPollActive = true, clockPausedForGoal = true) }

        val goalsBaseline = _uiState.value.currentScore
        goalPollJob = viewModelScope.launch {
            val pollIntervalSeconds = configurationPort.getGoalPollIntervalSeconds()
            val pollMaxAttempts     = configurationPort.getGoalPollMaxAttempts()
            val caughtUp = syncScoreUseCase.execute(game.id, intervalSeconds = pollIntervalSeconds)
                .take(pollMaxAttempts)
                .onEach { polled -> maybeResumeClockAfterGoal(polled) }
                .catch { }
                .firstOrNull { polled ->
                    goalsBaseline == null ||
                        polled.homeGoals > goalsBaseline.homeGoals ||
                        polled.awayGoals > goalsBaseline.awayGoals
                }
            if (caughtUp != null) {
                fetchGoalAndShowBanner(game, caughtUp.homeGoals, caughtUp.awayGoals)
            }
            _uiState.update { it.copy(goalPollActive = false) }
        }
    }

    /**
     * Checks a freshly-polled Torneopal [score] against
     * [goalPauseBaselineSeconds] and starts the clock if it shows real play
     * has resumed — the game time (within the same erä) has moved past where
     * it was when the goal stopped the clock. Applies that fresh time to the
     * scoreboard first so the clock resumes ticking from Torneopal's actual
     * current time rather than the stale paused value. A no-op whenever the
     * clock isn't currently paused for a goal ([StreamingUiState.clockPausedForGoal]).
     * Called from both the 5 s goal-detail poll (for a fast resume once
     * someone actually restarts play) and the regular 30 s sync poll (as a
     * fallback in case the goal-detail poll already gave up by then).
     */
    private fun maybeResumeClockAfterGoal(score: Score) {
        val baseline = goalPauseBaselineSeconds ?: return
        if (!_uiState.value.clockPausedForGoal) return
        val current = _uiState.value.currentScore ?: return
        val samePeriod = score.period == current.period
        if (samePeriod && score.gameTimeSeconds > baseline) {
            val updated = current.copy(
                gameTimeSeconds = score.gameTimeSeconds,
                fetchedAt = System.currentTimeMillis()
            )
            _uiState.update { it.copy(currentScore = updated) }
            _uiState.value.game?.let { pushScoreboardOverlay(it, updated) }
            startClock()
        }
    }

    /**
     * Step 1: operator selects a known scorer.
     *
     * [isHome] is passed explicitly by the caller — which team's list the tap
     * came from — rather than derived by matching [player]'s shirt number
     * against [homeRoster]. Shirt numbers are only unique *within* a team, so
     * two players on opposite teams can share a number; deriving the team
     * from the number alone would misattribute the goal (and, downstream,
     * offer the wrong team's roster as passers) whenever that happens. The
     * passer step then only offers players from [isHome]'s roster, so the
     * both-same-team constraint is still enforced.
     */
    fun selectGoalScorer(player: Player, isHome: Boolean) {
        _uiState.update {
            it.copy(
                pendingGoalScorer = player,
                pendingGoalIsHome = isHome,
                goalSelectionStep = GoalSelectionStep.SELECTING_PASSER,
            )
        }
    }

    /**
     * Step 1 (unknown path): operator does not know the scorer but knows which
     * team scored.  Goal is submitted immediately with no scorer/passer info.
     */
    fun selectUnknownGoalScorer(isHome: Boolean) {
        submitGoalInternal(scorer = null, passer = null, isHome = isHome)
    }

    /** Step 2a: operator taps a passer (must be from the same team as the scorer). */
    fun selectGoalPasser(passer: Player) {
        val isHome = _uiState.value.pendingGoalIsHome ?: return
        submitGoalInternal(_uiState.value.pendingGoalScorer, passer, isHome)
    }

    /** Step 2b: operator confirms no passer. */
    fun noGoalPasser() {
        val isHome = _uiState.value.pendingGoalIsHome ?: return
        submitGoalInternal(_uiState.value.pendingGoalScorer, null, isHome)
    }

    /**
     * Finalise a goal entry:
     * 1. In manual mode (Torneopal disabled) increment the correct team's score.
     * 2. Show the goal banner if enabled.
     * 3. Leave the clock stopped — the operator must restart it manually when play resumes.
     */
    private fun submitGoalInternal(scorer: Player?, passer: Player?, isHome: Boolean) {
        val state         = _uiState.value
        val score         = state.currentScore

        // Build goal event (omitted when scorer is unknown — banner shows generic text).
        val goalEvent = if (scorer != null) GoalEvent(
            scorer          = scorer,
            assist          = passer,
            homeGoals       = score?.homeGoals ?: 0,
            awayGoals       = score?.awayGoals ?: 0,
            period          = score?.period ?: Period.NotStarted,
            gameTimeSeconds = score?.gameTimeSeconds ?: 0,
        ) else null

        // Collapse the tracker and store the pending score increment.
        // In manual mode the score is NOT applied yet — it is deferred until the
        // game clock is restarted so the scoreboard updates exactly when play resumes.
        // In Torneopal mode the API handles the score, so nothing is stored.
        _uiState.update {
            it.copy(
                goalSelectionStep         = GoalSelectionStep.IDLE,
                pendingGoalScorer         = null,
                pendingGoalIsHome         = null,
                goalTrackerExpanded       = false,
                clockWasRunningBeforeGoal = false,
                pendingScoreIsHome        = if (!state.torneopalEnabled) isHome else null,
            )
        }

        if (state.goalNotificationEnabled) {
            showGoalBanner(goalEvent)   // null goalEvent → banner without player info
        }
        // Clock stays stopped — operator presses play when the game resumes.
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
     * Bound to the main replay button: starts a fresh instant replay, or —
     * while a replay (single clip, an in-progress "play all"/"play period"
     * queue, or a delayed goal replay counting down) is active — asks for
     * confirmation before stopping it and returning to live
     * ([confirmStopReplay] / [dismissStopReplayConfirmation]). The same toggle-on-second-tap pattern the ⚽ button uses for
     * its scorer/assist poll (see [toggleGoalDetailPoll]).
     */
    fun onReplayButtonPressed() {
        if (_uiState.value.replayJobActive) {
            // Don't cut a replay short on a single (possibly accidental) tap —
            // ask first. The replay keeps playing while the dialog is open,
            // and the dialog closes by itself if the replay ends meanwhile.
            _uiState.update { it.copy(stopReplayConfirmationVisible = true) }
        } else {
            triggerReplay()
        }
    }

    /** "Stop replay" in the confirmation dialog opened by [onReplayButtonPressed]. */
    fun confirmStopReplay() {
        _uiState.update { it.copy(stopReplayConfirmationVisible = false) }
        stopReplayAndReturnToLive()
    }

    /** "Keep playing" / dismiss in the confirmation dialog — the replay just continues. */
    fun dismissStopReplayConfirmation() {
        _uiState.update { it.copy(stopReplayConfirmationVisible = false) }
    }

    /**
     * Stops any in-progress replay — a single instant or saved replay, or an
     * in-progress "play all"/"play period" queue — and hands control back to
     * the live feed as soon as possible, without waiting for the current
     * clip or the rest of the queue to finish.
     *
     * Meant for pressing the replay button again mid-playback: e.g. play on
     * the field resumes sooner than expected during what was meant to be an
     * intermission reel, and there simply isn't time left to show the rest.
     * A no-op if nothing is currently replaying.
     */
    fun stopReplayAndReturnToLive() {
        if (!_uiState.value.replayJobActive) return
        stopReplayRequested = true
    }

    /**
     * Trigger an instant replay. Takes a snapshot of the last [replayDurationSeconds]
     * from the ring buffer, gates live publishing, and resends the buffered packets
     * with timestamps shifted to continue from the last live frame — so YouTube
     * sees an unbroken, monotonically-increasing timestamp sequence.
     *
     * Live frames keep accumulating in the buffer during playback, so
     * another replay can be triggered immediately after this one finishes.
     *
     * The captured clip is also muxed into its own file in the background (see
     * [saveReplayToFile]) so it can be shown again later via [playSavedReplay] —
     * e.g. during an intermission — without needing to catch the moment live.
     *
     * [startDelayMs] postpones only the *start* of playback: the clip is still
     * captured from the buffer right now (the seconds leading up to this call),
     * the live feed keeps going during the wait, and the replay then plays.
     * Capturing up front matters — the ring buffer only holds 20 s, so waiting
     * up to 20 s before snapshotting would lose the moment being replayed.
     * While waiting, [StreamingUiState.replayJobActive] is already true, so
     * tapping the replay button cancels the pending replay.
     */
    fun triggerReplay(startDelayMs: Long = 0L) {
        if (isReplayingFlag) return
        if (_uiState.value.streamStatus !is StreamStatus.Live) return

        val durationMs = _uiState.value.replayDurationSeconds * 1_000L
        val packets    = replayBuffer.snapshot(durationMs)
        if (packets.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Not enough footage buffered yet — wait a few more seconds.") }
            return
        }

        val videoPackets = packets.filter { it.isVideo }
        if (videoPackets.isEmpty()) return

        saveReplayToFile(videoPackets)
        playPacketsLive(videoPackets, capUs = durationMs * 1_000L, startDelayMs = startDelayMs)
    }

    /**
     * Goal-button replay: if auto-replay-on-goal is enabled, captures the
     * replay now and starts it after the operator's configured goal replay
     * delay (0–20 s, Overlay Settings), so viewers see some live celebration
     * before the replay. Both settings are re-read fresh on every press
     * (instead of cached in uiState) so a change made mid-game — Overlay
     * Settings is reachable while streaming — applies to the next goal.
     */
    private fun triggerGoalReplay() {
        viewModelScope.launch {
            if (!configurationPort.isAutoReplayOnGoalEnabled()) {
                // Auto replay off: optionally still capture the goal clip into
                // Saved Replays (not played) for the operator to start manually.
                if (configurationPort.isSaveGoalReplayWithoutPlayingEnabled()) {
                    saveGoalReplayWithoutPlaying()
                }
                return@launch
            }
            val delaySeconds = configurationPort.getGoalReplayDelaySeconds().coerceIn(0, 20)
            triggerReplay(startDelayMs = delaySeconds * 1_000L)
        }
    }

    /**
     * Plays a clip previously written by [saveReplayToFile] back into the live
     * stream, through the exact same gating/handoff sequence [triggerReplay]
     * uses for a fresh buffer snapshot — only the packet source differs.
     * Meant to be called from the Saved Replays panel, typically during an
     * intermission.
     */
    fun playSavedReplay(replay: SavedReplay) {
        if (isReplayingFlag) return
        if (_uiState.value.streamStatus !is StreamStatus.Live) return

        replayJob?.cancel()
        stopReplayRequested = false
        _uiState.update { it.copy(replayJobActive = true) }
        val generation = ++replayJobGeneration
        replayJob = viewModelScope.launch {
            try {
                val videoPackets = replayStoragePort.loadReplayPackets(replay).getOrNull()
                if (videoPackets.isNullOrEmpty()) {
                    _uiState.update { it.copy(errorMessage = "Could not load saved replay \"${replay.label}\".") }
                    return@launch
                }
                // The file on disk already IS exactly the captured clip — no further
                // trimming needed, so cap far beyond its real length.
                playPacketsLiveInternal(videoPackets, capUs = Long.MAX_VALUE)
            } finally {
                if (generation == replayJobGeneration) _uiState.update { it.copy(replayJobActive = false, stopReplayConfirmationVisible = false) }
            }
        }
    }

    /**
     * Plays every saved replay into the live stream back-to-back, starting
     * with the oldest — e.g. to fill an intermission with the game's
     * highlights in order rather than picking clips one at a time. Runs the
     * same per-clip gating/handoff sequence as [playSavedReplay], just
     * chained: each clip (including its brief post-replay badge-visible
     * delay) fully finishes before the next one starts.
     *
     * Stops early if the stream drops mid-sequence rather than piling up
     * clips to send once it reconnects, and skips (rather than aborts the
     * whole run for) any individual clip that fails to load.
     */
    fun playAllSavedReplays() {
        if (isReplayingFlag) return
        if (_uiState.value.streamStatus !is StreamStatus.Live) return

        val queue = _uiState.value.savedReplays.sortedBy { it.createdAtMs }
        playReplayQueue(queue)
    }

    /**
     * Same as [playAllSavedReplays], but limited to the clips captured
     * during [periodNumber] — e.g. to fill just that intermission with the
     * period's own highlights instead of the whole game's reel. Clips with
     * no known period (see [SavedReplay.periodNumber]) are never included.
     */
    fun playAllSavedReplaysForPeriod(periodNumber: Int) {
        if (isReplayingFlag) return
        if (_uiState.value.streamStatus !is StreamStatus.Live) return

        val queue = _uiState.value.savedReplays
            .filter { it.periodNumber == periodNumber }
            .sortedBy { it.createdAtMs }
        playReplayQueue(queue)
    }

    /** Shared queue-runner for [playAllSavedReplays] and [playAllSavedReplaysForPeriod]. */
    private fun playReplayQueue(queue: List<SavedReplay>) {
        if (queue.isEmpty()) return

        replayJob?.cancel()
        stopReplayRequested = false
        _uiState.update { it.copy(replayJobActive = true) }
        val generation = ++replayJobGeneration
        replayJob = viewModelScope.launch {
            try {
                for (replay in queue) {
                    // Checked before starting each clip so a stop pressed during
                    // the brief post-clip badge delay (see playPacketsLiveInternal)
                    // still keeps the rest of the queue from playing.
                    if (stopReplayRequested) break
                    if (_uiState.value.streamStatus !is StreamStatus.Live) break
                    val videoPackets = replayStoragePort.loadReplayPackets(replay).getOrNull()
                    if (videoPackets.isNullOrEmpty()) {
                        _uiState.update { it.copy(errorMessage = "Skipped \"${replay.label}\" — could not load it.") }
                        continue
                    }
                    playPacketsLiveInternal(videoPackets, capUs = Long.MAX_VALUE)
                }
            } finally {
                if (generation == replayJobGeneration) _uiState.update { it.copy(replayJobActive = false, stopReplayConfirmationVisible = false) }
            }
        }
    }

    /** Cancels any in-flight replay and starts [playPacketsLiveInternal] for [videoPackets]. */
    private fun playPacketsLive(videoPackets: List<EncodedPacket>, capUs: Long, startDelayMs: Long = 0L) {
        replayJob?.cancel()
        stopReplayRequested = false
        _uiState.update { it.copy(replayJobActive = true) }
        val generation = ++replayJobGeneration
        replayJob = viewModelScope.launch {
            try {
                if (startDelayMs > 0L && !awaitReplayStartDelay(startDelayMs)) return@launch
                playPacketsLiveInternal(videoPackets, capUs)
            } finally {
                if (generation == replayJobGeneration) {
                    _uiState.update { it.copy(replayJobActive = false, replayStartsInSeconds = null, stopReplayConfirmationVisible = false) }
                }
            }
        }
    }

    /**
     * Captures the last [StreamingUiState.replayDurationSeconds] from the ring
     * buffer and saves it to Saved Replays WITHOUT playing it — the goal
     * button's "save only" mode (see
     * ConfigurationPort.isSaveGoalReplayWithoutPlayingEnabled). The operator
     * then starts it manually from the Saved Replays panel via
     * [playSavedReplay]. Allowed even while another replay is playing: on
     * Android the ring buffer keeps receiving live packets during playback,
     * so the snapshot is still the real live footage before the press.
     */
    private fun saveGoalReplayWithoutPlaying() {
        if (_uiState.value.streamStatus !is StreamStatus.Live) return
        val durationMs   = _uiState.value.replayDurationSeconds * 1_000L
        val videoPackets = replayBuffer.snapshot(durationMs).filter { it.isVideo }
        if (videoPackets.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Not enough footage buffered yet — goal clip not saved.") }
            return
        }
        saveReplayToFile(videoPackets)
    }

    /**
     * Waits [delayMs] before a delayed replay starts, publishing a whole-second
     * countdown in [StreamingUiState.replayStartsInSeconds] for the replay
     * button. The live feed is never gated during the wait.
     *
     * Returns false (replay should be skipped) if the operator tapped the
     * replay button meanwhile ([stopReplayRequested]) or the stream is no
     * longer live; true when it's time to play.
     */
    private suspend fun awaitReplayStartDelay(delayMs: Long): Boolean {
        val tickMs = 100L
        var remainingMs = delayMs
        try {
            while (remainingMs > 0L) {
                if (stopReplayRequested) return false
                if (_uiState.value.streamStatus !is StreamStatus.Live) return false
                val secondsLeft = ((remainingMs + 999L) / 1_000L).toInt()
                if (_uiState.value.replayStartsInSeconds != secondsLeft) {
                    _uiState.update { it.copy(replayStartsInSeconds = secondsLeft) }
                }
                val step = minOf(tickMs, remainingMs)
                delay(step)
                remainingMs -= step
            }
            return !stopReplayRequested && _uiState.value.streamStatus is StreamStatus.Live
        } finally {
            _uiState.update { it.copy(replayStartsInSeconds = null) }
        }
    }

    /**
     * Core replay playback loop, shared by [triggerReplay] (a fresh buffer
     * snapshot) and [playSavedReplay] (packets loaded back from a saved file).
     */
    private suspend fun playPacketsLiveInternal(videoPackets: List<EncodedPacket>, capUs: Long) {
        // ── Pre-compute everything before touching the live gate ─────────
        // Any work done AFTER isReplayingFlag = true creates a gap where no
        // video reaches YouTube. Prepare all values here first.
        val ONE_FRAME_US   = 33_333L
        val firstVideoUs   = videoPackets.first().timestampUs
        val lastVideoUs    = videoPackets.last().timestampUs
        val clipDurationUs = (lastVideoUs - firstVideoUs).coerceAtLeast(1L)
        // Shift replay timestamps to start ONE_FRAME after the last timestamp
        // actually published to the live stream. Anchoring on
        // lastLiveVideoTimestampUs (the real encoder clock) rather than this
        // clip's own lastVideoUs is what makes this work for a saved-replay
        // clip too: its timestamps start back near 0 (or wherever it was
        // captured), which by the time it's replayed during an intermission
        // is far behind the live encoder's current position. Using the clip's
        // own span there would send RTMP timestamps that jump backwards,
        // which is what was stalling playback (endless YouTube buffering).
        val videoOffset    = lastLiveVideoTimestampUs - firstVideoUs + ONE_FRAME_US

        // Show REPLAY badge in the live feed BEFORE gating it so the badge
        // actually reaches YouTube.  Pre-encoded replay packets don't pass
        // through the GL compositor, so the badge must be burned into a few
        // live frames first.  ~120 ms ≈ 3-4 frames at 30 fps.
        overlayRendererPort.updateReplayIndicator(true)
        delay(120)

        // Gate live video — immediately followed by the first replay packet.
        isReplayingFlag = true
        _uiState.update { it.copy(isReplaying = true, replayProgress = 0f) }

        // ── Send replay VIDEO only, wall-clock timed ──────────────────
        // Audio is NOT replayed from the buffer. Live mic audio already
        // flows through continuously (it is never gated), so the viewer
        // hears the commentator over the replay — standard sports practice.
        // Sending pre-recorded audio as a burst previously caused YouTube
        // to stall waiting for video to catch up to the advanced audio.
        val replayStartMs = System.currentTimeMillis()

        for (packet in videoPackets) {
            val packetOffsetUs = packet.timestampUs - firstVideoUs
            if (packetOffsetUs > capUs) break        // hard duration cap
            // Operator pressed the replay button again to stop and return to
            // live — see stopReplayRequested's doc comment. Checked before
            // this packet's own wait/publish so a stop lands within about
            // one video frame of being pressed.
            if (stopReplayRequested) break

            val targetMs  = packetOffsetUs / 1_000L
            val elapsedMs = System.currentTimeMillis() - replayStartMs
            val waitMs    = targetMs - elapsedMs
            if (waitMs > 0L) delay(waitMs)

            streamPublisherPort.publish(
                packet.copy(timestampUs = packet.timestampUs + videoOffset)
            )
            // The stall watchdog (observeStreamHealth()) only saw this field
            // updated from the live camera packet path, which is exactly what
            // gets gated off during a replay (see the encodedPackets forwarder
            // above) — so with a clip longer than STREAM_STALL_THRESHOLD_MS it
            // would read as "no video published" and force a camera
            // restart/RTMP reconnect mid-replay, even though replay video was
            // reaching the publisher the whole time. Update it here too so a
            // replay counts as live video for health-check purposes.
            lastVideoPacketWallClockMs = System.currentTimeMillis()

            val progress = (packetOffsetUs.toFloat() / clipDurationUs.toFloat()).coerceIn(0f, 1f)
            _uiState.update { it.copy(replayProgress = progress) }
        }

        // ── Handoff back to live ──────────────────────────────────────
        // 1. Ask the encoder to produce an IDR on the very next frame.
        //    Without this, YouTube stalls waiting for the next natural
        //    key-frame (up to KEY_FRAME_INTERVAL = 2 s away).
        videoEncoderPort.requestKeyFrame()
        // 2. Re-arm the publisher's IDR gate so it drops any delta frames
        //    that arrive before the requested IDR is ready.
        streamPublisherPort.armKeyFrameGate()
        // 3. Release the live video gate — the first IDR passes through;
        //    all preceding delta frames are silently discarded.
        isReplayingFlag = false
        _uiState.update { it.copy(isReplaying = false, replayProgress = 0f) }
        // Keep the badge visible briefly in the live stream so viewers can
        // see when replay ends (~2 s is enough to read it) — skipped when the
        // operator explicitly asked to stop and get back to live right away.
        if (!stopReplayRequested) delay(2000)
        overlayRendererPort.updateReplayIndicator(false)
    }

    /**
     * Muxes [videoPackets] into their own MP4 file in the background — this
     * runs independently of [playPacketsLiveInternal], so it never delays or
     * blocks the live replay itself — and adds the result to
     * [StreamingUiState.savedReplays] so it shows up in the Saved Replays
     * panel. Does nothing visible if saving fails (e.g. disk full); the live
     * replay the operator actually asked for still played either way.
     */
    private fun saveReplayToFile(videoPackets: List<EncodedPacket>) {
        viewModelScope.launch {
            val (sps, pps) = videoEncoderPort.videoInfo.first()
            // Matches what StartStreamUseCase always configures the encoder with.
            val resolution = EncoderConfig().resolution
            val label = "Replay ${_uiState.value.savedReplays.size + 1}"
            // Tag the clip with the period (erä) it was captured in, so the
            // Saved Replays panel can group clips by period and offer
            // "play all from this period" — null when the clock isn't
            // currently in a numbered period (e.g. before the game starts).
            val periodNumber = (_uiState.value.currentScore?.period as? Period.InProgress)?.number
            replayStoragePort.saveReplay(
                videoPackets, sps, pps, resolution.width, resolution.height, label, periodNumber
            )
                .onSuccess { saved ->
                    _uiState.update { it.copy(savedReplays = listOf(saved) + it.savedReplays) }
                }
        }
    }

    /**
     * Deletes a saved replay's file and removes it from the Saved Replays
     * list. Leaves the list untouched on failure (e.g. the file was already
     * gone) rather than optimistically dropping it, so the UI never shows a
     * "deleted" item that's actually still there.
     */
    fun deleteSavedReplay(replay: SavedReplay) {
        viewModelScope.launch {
            replayStoragePort.deleteReplay(replay)
                .onSuccess {
                    _uiState.update {
                        it.copy(savedReplays = it.savedReplays.filterNot { saved -> saved.id == replay.id })
                    }
                }
        }
    }

    /** Shows/hides the Saved Replays panel — e.g. during an intermission. */
    fun toggleSavedReplaysPanel() {
        _uiState.update { it.copy(savedReplaysExpanded = !it.savedReplaysExpanded) }
    }

    // ── Live team-name correction ─────────────────────────────────────────
    // Lets the operator fix a wrong team pick or a typo'd name on the
    // scoreboard without stopping the stream.

    /** Opens the rename dialog for the home (isHome=true) or away team. */
    fun openTeamNameEditor(isHome: Boolean) {
        _uiState.update { it.copy(editingTeamIsHome = isHome) }
    }

    fun closeTeamNameEditor() {
        _uiState.update { it.copy(editingTeamIsHome = null) }
    }

    /**
     * Corrects the name/short name of the currently live team. Updates the
     * on-screen scoreboard chip immediately and re-pushes the scoreboard
     * texture so the YouTube stream output reflects it too — the roster used
     * by the goal-scorer picker is left untouched (use
     * [selectStoredTeamForSide] when the roster also needs to change).
     */
    fun renameTeam(isHome: Boolean, name: String, shortName: String) {
        val current = _uiState.value.game ?: return
        val trimmedName  = name.trim()
        val trimmedShort = shortName.trim()
        if (trimmedName.isEmpty() || trimmedShort.isEmpty()) return

        val updatedGame = if (isHome) {
            current.copy(homeTeam = current.homeTeam.copy(name = trimmedName, shortName = trimmedShort))
        } else {
            current.copy(awayTeam = current.awayTeam.copy(name = trimmedName, shortName = trimmedShort))
        }
        _uiState.update { it.copy(game = updatedGame, editingTeamIsHome = null) }
        _uiState.value.currentScore?.let { score -> pushScoreboardOverlay(updatedGame, score) }
    }

    /**
     * Replaces the currently live team with a previously-saved one — name,
     * short name and logo — AND swaps in that saved team's roster so the
     * goal-scorer picker stays consistent with who's actually on the
     * scoreboard. The roster/logo are also persisted via [configurationPort]
     * so they're still there next time this side is set up, matching how the
     * pre-stream setup screen already stores them.
     */
    fun selectStoredTeamForSide(isHome: Boolean, saved: SavedTeam) {
        val current   = _uiState.value.game ?: return
        val roster    = parseRosterCsv(saved.rosterCsv)
        val logoUri   = saved.logoUri.ifBlank { null }
        val bgColorHex = saved.bgColorHex.ifBlank { null }

        val updatedGame = if (isHome) {
            current.copy(homeTeam = current.homeTeam.copy(
                name = saved.name, shortName = saved.shortName, logoUri = logoUri, bgColorHex = bgColorHex
            ))
        } else {
            current.copy(awayTeam = current.awayTeam.copy(
                name = saved.name, shortName = saved.shortName, logoUri = logoUri, bgColorHex = bgColorHex
            ))
        }

        viewModelScope.launch {
            if (isHome) {
                configurationPort.saveHomeTeamRosterCsv(saved.rosterCsv)
                configurationPort.saveHomeTeamLogoUrl(saved.logoUri)
                configurationPort.saveHomeTeamBgColor(saved.bgColorHex)
            } else {
                configurationPort.saveAwayTeamRosterCsv(saved.rosterCsv)
                configurationPort.saveAwayTeamLogoUrl(saved.logoUri)
                configurationPort.saveAwayTeamBgColor(saved.bgColorHex)
            }
        }

        _uiState.update {
            it.copy(
                game              = updatedGame,
                editingTeamIsHome = null,
                homeRoster        = if (isHome) roster else it.homeRoster,
                awayRoster        = if (!isHome) roster else it.awayRoster,
                homeTeamLogoUrl   = if (isHome) saved.logoUri else it.homeTeamLogoUrl,
                awayTeamLogoUrl   = if (!isHome) saved.logoUri else it.awayTeamLogoUrl,
            )
        }
        _uiState.value.currentScore?.let { score -> pushScoreboardOverlay(updatedGame, score) }
    }

    // ── Live scoreboard-zone background colors ──────────────────────────
    // Lets the operator set/change the background color behind each team's
    // logo+name, and separately behind the score+clock zone, without
    // stopping the stream. Colors are persisted via [configurationPort] as
    // the new default for this side/zone, matching how team corrections
    // above already persist.

    /**
     * Sets (or clears, with a blank [uriString]) the home/away team's logo,
     * picked fresh from the phone during the stream — the same operation
     * "pick a saved team" already does as a side effect, now available on
     * its own without swapping the whole team. Updates game.homeTeam/
     * awayTeam.logoUri directly (what the stream overlay reads), the
     * homeTeamLogoUrl/awayTeamLogoUrl uiState fields (what the phone
     * preview reads), and persists it as the new default for this side,
     * matching setTeamBgColor below.
     */
    fun setTeamLogo(isHome: Boolean, uriString: String) {
        val current = _uiState.value.game ?: return
        val resolved = uriString.ifBlank { null }

        val updatedGame = if (isHome) {
            current.copy(homeTeam = current.homeTeam.copy(logoUri = resolved))
        } else {
            current.copy(awayTeam = current.awayTeam.copy(logoUri = resolved))
        }

        viewModelScope.launch {
            if (isHome) configurationPort.saveHomeTeamLogoUrl(uriString)
            else configurationPort.saveAwayTeamLogoUrl(uriString)
        }

        _uiState.update {
            it.copy(
                game            = updatedGame,
                homeTeamLogoUrl = if (isHome) uriString else it.homeTeamLogoUrl,
                awayTeamLogoUrl = if (!isHome) uriString else it.awayTeamLogoUrl,
            )
        }
        _uiState.value.currentScore?.let { score -> pushScoreboardOverlay(updatedGame, score) }
    }

    /** Sets (or clears, with a blank [colorHex]) the home/away team's own scoreboard background color. */
    fun setTeamBgColor(isHome: Boolean, colorHex: String) {
        val current = _uiState.value.game ?: return
        val resolved = colorHex.ifBlank { null }

        val updatedGame = if (isHome) {
            current.copy(homeTeam = current.homeTeam.copy(bgColorHex = resolved))
        } else {
            current.copy(awayTeam = current.awayTeam.copy(bgColorHex = resolved))
        }

        viewModelScope.launch {
            if (isHome) configurationPort.saveHomeTeamBgColor(colorHex)
            else configurationPort.saveAwayTeamBgColor(colorHex)
        }

        _uiState.update { it.copy(game = updatedGame) }
        _uiState.value.currentScore?.let { score -> pushScoreboardOverlay(updatedGame, score) }
    }

    /** Sets (or clears, with a blank [colorHex]) the score-number + period/clock zone's background color. */
    fun setScoreClockBgColor(colorHex: String) {
        viewModelScope.launch { configurationPort.saveScoreClockBgColor(colorHex) }
        _uiState.update { it.copy(scoreClockBgColor = colorHex) }
        val game = _uiState.value.game ?: return
        _uiState.value.currentScore?.let { score -> pushScoreboardOverlay(game, score) }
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
        sessionJob?.cancel()
        sessionJob = null
        replayBuffer.clear()            // prevents stale packets from bleeding into next session
        videoCapturePort.stopPreview()
        audioEncoderPort.stop()
        panoramaSession?.stop()
        overlayRendererPort.release()
        viewModelScope.launch { streamPublisherPort.disconnect() }
    }

    // ── Private helpers ───────────────────────────────────────────────────

    private fun showAd(ad: Advertisement) {
        // Reset the rotation clock on every show — manual (operator picked/
        // toggled this ad) or automatic (observeAdRotation() advancing) — so
        // a manual pick always gets the full configured interval before the
        // automatic rotation (if enabled) advances again.
        lastAdRotationAtMs = System.currentTimeMillis()
        _uiState.update { it.copy(selectedAd = ad, adVisible = true, adLoading = true) }
        viewModelScope.launch(Dispatchers.IO) {
            overlayRendererPort.updateAdvertisement(ad)
            _uiState.update { it.copy(adLoading = false) }
        }
    }

    private fun hideAd() {
        // Hiding the overlay entirely also stops any active rotation — there
        // is nothing to cycle while nothing is shown, and leaving the flag
        // set would silently resume cycling next time the ad is shown again
        // without the operator explicitly restarting it.
        _uiState.update { it.copy(adVisible = false, adLoading = false, adRotationActive = false) }
        viewModelScope.launch(Dispatchers.IO) {
            overlayRendererPort.updateAdvertisement(null)
        }
    }

    private fun loadAds() {
        viewModelScope.launch {
            assetStoragePort.getAdvertisements()
                .onSuccess { ads ->
                    _uiState.update { state ->
                        // Re-resolve by id rather than only filling in when null, so
                        // an ad added/edited/removed elsewhere (e.g. the Overlay
                        // Settings dialog, which shares storage but not this
                        // ViewModel — see refreshAds()) is picked up even when a
                        // selection already exists: a stale selectedAd reference
                        // would otherwise keep showing outdated data (e.g. an
                        // includeInRotation flag toggled from Settings) or, if the
                        // ad was deleted, point at nothing in the new list at all.
                        val resolvedSelected = state.selectedAd
                            ?.let { sel -> ads.find { it.id == sel.id } }
                            ?: ads.firstOrNull()
                        state.copy(
                            availableAds = ads,
                            selectedAd   = resolvedSelected
                        )
                    }
                }
        }
    }

    /**
     * Re-reads the saved advertisement list from storage. The Overlay
     * Settings screen (a dialog destination layered on top of this one, see
     * MainActivity's NavHost) adds/edits/removes ads through its own
     * ViewModel and storage calls directly — it never touches this
     * ViewModel's state — so without this, an ad added mid-stream would not
     * appear in the streaming screen's ad picker until the app/session was
     * restarted. Called on every screen resume (see StreamingScreen's
     * lifecycle observer), which fires as soon as the Overlay Settings
     * dialog is dismissed.
     */
    fun refreshAds() = loadAds()

    private fun zeroScore() = Score(
        homeGoals = 0, awayGoals = 0,
        period = Period.NotStarted, gameTimeSeconds = 0,
        fetchedAt = System.currentTimeMillis()
    )

    /**
     * Polls Torneopal's `getLiveScore` for score/clock updates and automatic
     * goal detection, for as long as [scope] stays alive (cancelled together
     * with the rest of the streaming session when the stream stops/restarts
     * — see [startStream]'s `sessionScope`).
     *
     * Uses [SyncScoreUseCase.executeWithDynamicInterval] rather than
     * [SyncScoreUseCase.execute] so the poll interval
     * ([ConfigurationPort.getEventPollIntervalSeconds], configurable in
     * Overlay Settings) is re-read fresh before every tick instead of fixed
     * once when the Flow is created — the same "poll rather than schedule a
     * single delayed job" approach [observeAdRotation] uses, and for the
     * same reason: a change made mid-stream takes effect on the very next
     * tick, no stream restart needed. [toggleGoalDetailPoll]'s short,
     * bounded catch-up poll still uses fixed-interval [execute] as before —
     * it's intentionally NOT affected by this setting (see its own KDoc).
     */
    private fun startScoreSync(game: Game, scope: CoroutineScope = viewModelScope) {
        syncScoreUseCase.executeWithDynamicInterval(game.id) {
            configurationPort.getEventPollIntervalSeconds().coerceIn(10, 120)
        }
            .onEach { newScore ->
                // While the operator has manual score override active, ignore
                // Torneopal's automatic score/clock/goal-banner updates
                // entirely — the manual +/- and period controls are driving
                // the scoreboard instead. The goal-detail poll started from
                // the ⚽ button (toggleGoalDetailPoll) uses this same use
                // case independently to watch for Torneopal catching up.
                if (_uiState.value.manualScoreOverrideEnabled) return@onEach

                // Fallback resume check for a goal-paused clock: the
                // goal-detail poll (toggleGoalDetailPoll) already checks this
                // on every tick for a fast resume, but it gives up after
                // its configured attempt count (ConfigurationPort.getGoalPollMaxAttempts)
                // — this regular poll keeps checking for as long as the
                // clock stays paused afterward, using the fresh, unmerged
                // newScore (not mergedScore below, which may intentionally
                // be withholding Torneopal's time).
                maybeResumeClockAfterGoal(newScore)

                val previousScore = _uiState.value.currentScore
                // Goals/period always take Torneopal's fresh value so the
                // goal banner and period controls stay responsive. The game
                // clock is different: apply Torneopal's gameTimeSeconds here
                // only if due for a correction (see maybeApplyClockCorrection)
                // — otherwise keep whatever the locally-ticking clock already
                // has, so it doesn't visibly jump on every poll tick.
                val mergedScore = if (newScore.clockRunning != null) {
                    // Fresh official clock (getScore): let applyOfficialClock
                    // set time/period/running exactly, then take goals etc.
                    // from this poll on top of whatever clock that left.
                    applyOfficialClock(newScore)
                    val clockNow = _uiState.value.currentScore
                    newScore.copy(
                        period          = clockNow?.period ?: newScore.period,
                        gameTimeSeconds = clockNow?.gameTimeSeconds ?: newScore.gameTimeSeconds,
                    )
                } else {
                    maybeApplyClockCorrection(newScore, previousScore)
                }
                _uiState.update { it.copy(currentScore = mergedScore) }
                // Use the CURRENT game from uiState, not the [game] this sync
                // loop was launched with: the operator may have corrected a
                // team name via renameTeam()/selectStoredTeamForSide() after
                // the stream started, and this poll must not silently stamp
                // the old name back onto the live scoreboard overlay.
                pushScoreboardOverlay(_uiState.value.game ?: game, mergedScore)

                // If Torneopal reports the game is now InProgress and the local
                // clock is not yet running, start it so it ticks smoothly between
                // API polls (the API corrects the time on every tick). Skipped
                // while the clock is paused for a goal (toggleGoalDetailPoll,
                // StreamingUiState.clockPausedForGoal) — the period stays
                // InProgress straight through a goal stoppage, so this check
                // alone can't tell a real stoppage from ordinary play; only
                // maybeResumeClockAfterGoal (called above) or the operator's
                // own play press may resume the clock while that flag is set.
                // Also skipped at the very start of a period (gameTimeSeconds
                // still 0): Torneopal can mark a new erä InProgress before play
                // has actually resumed (changeover, faceoff not yet taken), so
                // wait for an update that reports real elapsed time (> 0) for
                // that period before auto-starting the local clock — otherwise
                // it would tick ahead of a game that hasn't restarted yet.
                if (newScore.clockRunning == null && // official running state unknown — heuristic start
                    mergedScore.period is Period.InProgress &&
                    mergedScore.gameTimeSeconds > 0 &&
                    !_uiState.value.clockRunning &&
                    !_uiState.value.clockPausedForGoal &&
                    // Respect an explicit operator pause pressed while
                    // automatic mode is active — see toggleClock/startClock
                    // and StreamingUiState.clockOperatorPaused's KDoc.
                    !_uiState.value.clockOperatorPaused
                ) {
                    startClock()
                }
                // If Torneopal reports the game is not in progress, stop the clock.
                if (mergedScore.period !is Period.InProgress && _uiState.value.clockRunning) {
                    stopClock()
                }

                val goalScored = previousScore != null &&
                    (mergedScore.homeGoals > previousScore.homeGoals ||
                     mergedScore.awayGoals > previousScore.awayGoals)

                if (goalScored && _uiState.value.goalNotificationEnabled) {
                    fetchGoalAndShowBanner(game, mergedScore.homeGoals, mergedScore.awayGoals)
                }

                // Auto-detect a new penalty the same way a new goal is
                // detected above — but since a penalty never changes the
                // score, there is no cheap delta to check on this
                // lightweight getLiveScore poll; checkForNewPenalty instead
                // fetches the full getMatch event log (the same one already
                // fetched for goal scorer/assist lookups) on every tick, so
                // this is deliberately heavier than goal detection. Gated by
                // ConfigurationPort.isPenaltyNotificationEnabled precisely
                // because of that extra cost — see its KDoc.
                if (_uiState.value.penaltyNotificationEnabled) {
                    checkForNewPenalty(game)
                }
            }
            .catch { }
            .launchIn(scope)
    }

    /**
     * Fast game-clock sync loop, alongside [startScoreSync]: every
     * [ConfigurationPort.getClockSyncIntervalSeconds] (default 5 s) fetches
     * Torneopal's uncached `getScore` and lets [applyOfficialClock] follow
     * the official timer — both its value and whether it is running.
     *
     * Why: the clock used to come only from `getMatches`, which Torneopal
     * caches for up to a minute, every 30 s, and could only ever move the
     * local clock forward. Between goals the local clock simply ticked on
     * its own, kept running through every stoppage the scorekeeper paused
     * for, and was never pulled back — so it drifted ahead until the next
     * event happened to refresh Torneopal's cached data.
     *
     * Skipped while Torneopal is off, either manual override is on, or the
     * stream isn't live. If `getScore` isn't available (adapter falls back
     * to `getMatches`, clockRunning == null) this loop changes nothing and
     * the old behaviour in [startScoreSync] remains.
     */
    private fun startClockSync(scope: CoroutineScope) {
        scope.launch {
            while (true) {
                delay(configurationPort.getClockSyncIntervalSeconds().coerceIn(2, 30) * 1_000L)
                val state = _uiState.value
                if (!state.torneopalEnabled ||
                    state.manualScoreOverrideEnabled ||
                    state.manualClockOverrideEnabled ||
                    state.streamStatus !is StreamStatus.Live
                ) continue
                val game = state.game ?: continue
                val fresh = runCatching { syncScoreUseCase.fetchOnce(game.id) }.getOrNull()?.getOrNull() ?: continue
                applyOfficialClock(fresh)
            }
        }
    }

    /**
     * Makes the local game clock follow the official Torneopal timer reported
     * in [fresh] (only when [Score.clockRunning] is known, i.e. it came from
     * uncached `getScore`):
     * - Time and erä are set to the official values whenever they differ by
     *   [CLOCK_RESYNC_THRESHOLD_SECONDS] or more — in EITHER direction. The
     *   old forward-only rule protected against stale cached data; this data
     *   is fresh, and a local clock that ran on through a stoppage has to be
     *   pulled back. Smaller differences are left alone so the display
     *   doesn't twitch every few seconds.
     * - The local clock starts when the official one runs and stops when it
     *   stops — so it pauses with the scorekeeper's clock instead of ticking
     *   through stoppages.
     *
     * Respected exceptions: manual score/clock override (no changes at all),
     * an operator pause (no changes until the operator starts the clock
     * again), and a goal pause (resumes only through
     * [maybeResumeClockAfterGoal], i.e. once the official time has moved past
     * the moment of the goal).
     */
    private fun applyOfficialClock(fresh: Score) {
        val running = fresh.clockRunning ?: return
        val state = _uiState.value
        if (state.manualScoreOverrideEnabled || state.manualClockOverrideEnabled || state.clockOperatorPaused) return
        if (state.currentScore == null) return

        maybeResumeClockAfterGoal(fresh)

        val latest = _uiState.value.currentScore ?: return
        val periodChanged = fresh.period != latest.period
        val drift = fresh.gameTimeSeconds - latest.gameTimeSeconds
        Log.d(
            "ClockSync",
            "official: period=${fresh.period} time=${fresh.gameTimeSeconds}s running=$running | " +
                "local: period=${latest.period} time=${latest.gameTimeSeconds}s running=${_uiState.value.clockRunning} drift=${drift}s"
        )
        if (periodChanged || abs(drift) >= CLOCK_RESYNC_THRESHOLD_SECONDS) {
            val corrected = latest.copy(
                period          = fresh.period,
                gameTimeSeconds = fresh.gameTimeSeconds,
                fetchedAt       = System.currentTimeMillis(),
            )
            _uiState.update { it.copy(currentScore = corrected) }
            _uiState.value.game?.let { pushScoreboardOverlay(it, corrected) }
        }

        val now = _uiState.value
        if (running) {
            if (!now.clockRunning && !now.clockPausedForGoal) startClock()
        } else if (now.clockRunning) {
            stopClock()
        }
    }

    /**
     * Decides whether [newScore]'s `gameTimeSeconds` should be applied on
     * this poll tick, or whether the locally-ticking clock value should be
     * kept instead.
     *
     * Applied on EVERY [startScoreSync] tick (every 30 s) whenever the
     * operator hasn't turned on [StreamingUiState.manualClockOverrideEnabled]
     * — this used to only correct once a minute, specifically to avoid
     * visibly snapping the clock backward on every poll, but that traded
     * accuracy for smoothness: the on-screen clock could sit up to a minute
     * behind Torneopal's own reported time before ever catching up. Now
     * that a correction can never move the time backward (see below), there
     * is nothing left for that throttle to protect against, so every tick
     * that shows Torneopal ahead of the local clock is applied immediately
     * — keeping the display within one 30 s poll of Torneopal instead of up
     * to two. Goals/period are always taken from [newScore] regardless.
     *
     * Torneopal's own reported live time can lag several seconds behind the
     * real elapsed time (their side has its own update cadence/latency we
     * don't control) — applying it verbatim would visibly snap the clock
     * BACKWARDS whenever that happens, which reads as the clock "losing
     * time" rather than being corrected. A real game clock only moves
     * forward within the same erä, so — while still in the SAME erä as
     * [previousScore] — a correction is only applied if it doesn't move the
     * time backward; a lower time is silently ignored in favour of
     * whatever's already showing. A genuine erä change is always applied in
     * full, since a lower time there is expected, not lag.
     */
    private fun maybeApplyClockCorrection(newScore: Score, previousScore: Score?): Score {
        // TEMP diagnostic logging — filter Logcat on tag "ClockSync" to see,
        // on every 30s poll, exactly what Torneopal reported vs what was
        // already showing and what this decided to do with it. Remove once
        // the "clock never updates from Torneopal" report is root-caused.
        Log.d(
            "ClockSync",
            "poll: torneopalPeriod=${newScore.period} torneopalTime=${newScore.gameTimeSeconds} " +
                "localPeriod=${previousScore?.period} localTime=${previousScore?.gameTimeSeconds} " +
                "manualClockOverride=${_uiState.value.manualClockOverrideEnabled}"
        )
        if (_uiState.value.manualClockOverrideEnabled) {
            Log.d("ClockSync", "-> ignored (manual clock override on)")
            return newScore.copy(gameTimeSeconds = previousScore?.gameTimeSeconds ?: newScore.gameTimeSeconds)
        }
        val samePeriod = previousScore != null && previousScore.period == newScore.period
        if (samePeriod && newScore.gameTimeSeconds < previousScore!!.gameTimeSeconds) {
            Log.d("ClockSync", "-> kept local (Torneopal behind, same period)")
            return newScore.copy(gameTimeSeconds = previousScore.gameTimeSeconds)
        }
        Log.d("ClockSync", "-> applied Torneopal's value (${newScore.gameTimeSeconds}s)")
        return newScore
    }

    /**
     * Forwards the current game + score to the GL compositor so the scoreboard
     * texture in the encoded stream stays in sync with the UI.
     */
    private fun pushScoreboardOverlay(game: Game, score: Score) {
        val st = _uiState.value
        overlayRendererPort.updateScoreboard(
            ScoreboardState(
                homeTeam             = game.homeTeam,
                awayTeam             = game.awayTeam,
                score                = score,
                currentAdIndex       = 0,
                ads                  = st.availableAds,
                roundDisplayVisible  = st.roundDisplayVisible,
                clockVisible         = st.clockVisible,
                showTotalGameClock   = st.showTotalGameClock,
                maxRoundTimeSeconds  = st.maxRoundTimeSeconds,
                bgColorHex           = st.scoreboardBgColor,
                textColorHex         = st.scoreboardTextColor,
                scoreClockBgColorHex = st.scoreClockBgColor,
            )
        )
    }

    /**
     * Fetches the latest goal event for [game] and shows it — but only once
     * the fetched event's own cumulative score ([GoalEvent.homeGoals]/
     * [GoalEvent.awayGoals]) actually matches [expectedHomeGoals]/
     * [expectedAwayGoals], the score the scoreboard was just updated to.
     * Torneopal updates its live-score endpoint and its full match-event
     * log (which this reads for scorer/assist/team) independently on their
     * backend, so the event log can briefly still end on the PREVIOUS goal
     * right after a score change — without this check the banner (scorer,
     * assist, and which team's name is shown) could come from that previous
     * goal while the score on screen is already for the new one. How many
     * times this retries, and how far apart, are operator-configurable —
     * see ConfigurationPort.getGoalEventMatchMaxAttempts and
     * getGoalEventMatchRetryDelaySeconds (Overlay Settings → Goal detection).
     */
    private fun fetchGoalAndShowBanner(game: Game, expectedHomeGoals: Int, expectedAwayGoals: Int) {
        viewModelScope.launch {
            val maxAttempts  = configurationPort.getGoalEventMatchMaxAttempts()
            val retryDelayMs = configurationPort.getGoalEventMatchRetryDelaySeconds() * 1_000L
            repeat(maxAttempts) { attempt ->
                val goal = fetchLastGoalUseCase.execute(game.id).getOrNull()
                val matchesCurrentScore = goal != null &&
                    goal.homeGoals == expectedHomeGoals &&
                    goal.awayGoals == expectedAwayGoals
                if (matchesCurrentScore) {
                    showGoalBanner(goal)
                    return@launch
                }
                if (attempt < maxAttempts - 1) delay(retryDelayMs)
            }
            // Event log never caught up to the score already on screen —
            // skip the banner rather than risk attributing the wrong
            // scorer/assist/team to this goal. The scoreboard itself
            // (driven purely by the score delta, not this event) is
            // unaffected either way.
            Log.w("StreamingViewModel", "Goal event log never matched score " +
                "$expectedHomeGoals-$expectedAwayGoals after $maxAttempts attempts — banner skipped")
        }
    }

    /**
     * Called on every [startScoreSync] poll tick (when
     * [StreamingUiState.penaltyNotificationEnabled] is on) to notice a new
     * penalty automatically, the same way a goal is noticed via a score
     * delta above. There's no lightweight equivalent for penalties, so this
     * fetches the same full `getMatch` event log [fetchGoalAndShowBanner]
     * fetches after a goal — except here it runs on every tick rather than
     * only when triggered.
     *
     * The first call after [setGame] (i.e. [penaltyBaselineSeeded] is still
     * false) only seeds the baseline silently — it does NOT show a
     * banner — so a penalty that happened before this stream/poll started
     * doesn't suddenly "appear" the moment auto-detection kicks in. This
     * mirrors goal detection's own baseline: it only reacts to a score
     * INCREASE from whatever was already loaded, never to a pre-existing
     * count.
     */
    private fun checkForNewPenalty(game: Game) {
        viewModelScope.launch {
            if (!penaltyBaselineSeeded) {
                ensurePenaltyBaseline(game)
                return@launch
            }
            val penalty = fetchLastPenaltyUseCase.execute(game.id).getOrNull() ?: return@launch
            if (!markPenaltyHandledIfNew(penalty)) return@launch
            // A button-started poll waiting for this same penalty is now moot.
            penaltyPollJob?.cancel()
            penaltyPollJob = null
            _uiState.update { it.copy(penaltyPollActive = false) }
            showPenaltyBanner(penalty)
        }
    }

    private fun showGoalBanner(goal: GoalEvent?) {
        goalDismissJob?.cancel()
        // GoalEvent only knows which SIDE scored (scoringTeam) — resolve it
        // against the currently loaded game's actual team short names here,
        // since that's the one place both are available together.
        val scoringTeamShortName = when (goal?.scoringTeam) {
            MatchTeamSide.HOME -> _uiState.value.game?.homeTeam?.shortName
            MatchTeamSide.AWAY -> _uiState.value.game?.awayTeam?.shortName
            null -> null
        }
        _uiState.update {
            it.copy(
                lastGoalEvent             = goal,
                goalScoringTeamShortName  = scoringTeamShortName,
                goalBannerVisible         = true,
            )
        }
        // Push to the GL stream overlay (null-safe: no banner if goal is null)
        if (goal != null) overlayRendererPort.updateGoalBanner(goal, scoringTeamShortName)
        val dismissAfterMs = _uiState.value.goalBannerDurationMs
            .takeIf { it > 0 } ?: GOAL_BANNER_DEFAULT_DISMISS_MS
        goalDismissJob = viewModelScope.launch {
            delay(dismissAfterMs)
            _uiState.update { it.copy(goalBannerVisible = false) }
            overlayRendererPort.updateGoalBanner(null)   // hide from stream when auto-dismissed
        }
    }

    private fun showPenaltyBanner(penalty: PenaltyEvent?) {
        penaltyDismissJob?.cancel()
        // PenaltyEvent only knows which SIDE was penalized (penalizedTeam) —
        // resolve it against the currently loaded game's actual team short
        // names here, mirroring showGoalBanner's scoringTeamShortName lookup.
        val penalizedTeamShortName = when (penalty?.penalizedTeam) {
            MatchTeamSide.HOME -> _uiState.value.game?.homeTeam?.shortName
            MatchTeamSide.AWAY -> _uiState.value.game?.awayTeam?.shortName
            null -> null
        }
        _uiState.update {
            it.copy(
                lastPenaltyEvent      = penalty,
                penaltyTeamShortName  = penalizedTeamShortName,
                penaltyBannerVisible  = true,
            )
        }
        // Push to the GL stream overlay (null-safe: no banner if penalty is null)
        if (penalty != null) overlayRendererPort.updatePenaltyBanner(penalty, penalizedTeamShortName)
        val dismissAfterMs = _uiState.value.goalBannerDurationMs
            .takeIf { it > 0 } ?: PENALTY_BANNER_DEFAULT_DISMISS_MS
        penaltyDismissJob = viewModelScope.launch {
            delay(dismissAfterMs)
            _uiState.update { it.copy(penaltyBannerVisible = false) }
            overlayRendererPort.updatePenaltyBanner(null)   // hide from stream when auto-dismissed
        }
    }

    private fun observeConnectionStatus() {
        streamPublisherPort.connectionStatus
            .onEach { status ->
                _uiState.update { it.copy(streamStatus = status) }
                when (status) {
                    is StreamStatus.Live -> {
                        // Connection established — kill the timeout watchdog, clear any
                        // pending reconnect, and reset the back-off so the next failure
                        // starts fresh from the shortest delay.
                        connectionTimeoutJob?.cancel()
                        connectionTimeoutJob = null
                        reconnectJob?.cancel()
                        reconnectJob = null
                        reconnectDelayMs = RECONNECT_INITIAL_DELAY_MS
                        // Also activate the YouTube broadcast so it goes live without
                        // requiring the user to click "Go Live" in YouTube Studio.
                        // Cancel any previous attempt first — a reconnect fires another
                        // StreamStatus.Live, and two overlapping retry loops racing each
                        // other against the YouTube API is exactly the kind of thing that
                        // leaves the broadcast in an unpredictable state.
                        goLiveJob?.cancel()
                        goLiveJob = viewModelScope.launch { tryGoLiveOnYouTube() }
                    }
                    is StreamStatus.Error -> {
                        // Connection failed — kill the timeout watchdog and surface the
                        // RTMP error reason as a snackbar so it isn't silently swallowed.
                        connectionTimeoutJob?.cancel()
                        connectionTimeoutJob = null
                        _uiState.update { it.copy(errorMessage = status.message) }
                        // Auto-reconnect if this was not a manual stop and a session is
                        // still active (i.e. the user hasn't pressed Stop Stream).
                        if (!isManualStop && _uiState.value.session != null) {
                            scheduleReconnect()
                        }
                    }
                    is StreamStatus.Stopped -> {
                        connectionTimeoutJob?.cancel()
                        connectionTimeoutJob = null
                        // StreamStatus.Stopped is emitted both on explicit disconnect()
                        // calls (isManualStop = true) and on unexpected network drops
                        // (isManualStop = false).  Only reconnect in the latter case.
                        if (!isManualStop && _uiState.value.session != null) {
                            scheduleReconnect()
                        }
                    }
                    else -> Unit
                }
            }
            .catch { }
            .launchIn(viewModelScope)
    }

    /**
     * Active connection-health monitoring on top of what the RTMP layer itself
     * reports. [observeConnectionStatus] already reacts to [StreamPublisherPort]
     * signalling [StreamStatus.Error]/[StreamStatus.Stopped] — a genuine
     * socket-level failure — but a camera, encoder or GL stall can leave the
     * RTMP socket itself still open (status stays [StreamStatus.Live]) while no
     * new video is actually being produced or sent, so nothing there ever
     * notices. This runs for the life of the ViewModel and, once video has
     * gone quiet for [STREAM_STALL_THRESHOLD_MS] while the status claims to be
     * live, first tries the cheap fix — restart camera capture into both the
     * phone preview and the GL compositor's input surface, without touching
     * the RTMP connection at all, which is the most common real-world cause
     * (including the "something covered the camera surface" class of bug) —
     * and only escalates to a full abort+reconnect if that alone doesn't get
     * packets flowing again.
     */
    private fun observeStreamHealth() {
        viewModelScope.launch {
            while (true) {
                delay(STREAM_HEALTH_CHECK_INTERVAL_MS)

                if (isManualStop || _uiState.value.streamStatus !is StreamStatus.Live) continue
                // A replay is actively publishing video through a separate
                // path (see playPacketsLiveInternal) — skip the check rather
                // than risk misreading it as a stall from here too.
                if (isReplayingFlag) continue

                val now         = System.currentTimeMillis()
                val silentForMs = now - lastVideoPacketWallClockMs
                if (silentForMs < STREAM_STALL_THRESHOLD_MS) continue

                // Already attempted a recovery recently — give it room to
                // actually take effect before trying again.
                if (now - lastStallRecoveryAtMs < STREAM_STALL_RECOVERY_GRACE_MS) continue

                Log.w(
                    "StreamingViewModel",
                    "No video packet published for ${silentForMs}ms while streamStatus=Live — attempting automatic recovery"
                )
                lastStallRecoveryAtMs = now
                _uiState.update {
                    it.copy(errorMessage = "Stream appears stuck — attempting to recover automatically…")
                }

                val surface = previewSurface
                if (surface != null) {
                    runCatching {
                        videoCapturePort.stopPreview()
                        startCameraIntoCompositor(surface)
                    }.onFailure { e ->
                        Log.w("StreamingViewModel", "Camera-restart recovery attempt failed", e)
                    }
                }

                // Give the cheap fix a moment, then check whether it actually
                // worked; if video is still silent, this isn't a camera-side
                // stall (or the restart didn't fix it) — force the same
                // abort+reconnect path a genuine RTMP error would trigger.
                delay(STREAM_STALL_RECOVERY_GRACE_MS)
                val stillSilent = System.currentTimeMillis() - lastVideoPacketWallClockMs >= STREAM_STALL_THRESHOLD_MS
                if (stillSilent && !isManualStop && _uiState.value.streamStatus is StreamStatus.Live) {
                    Log.w("StreamingViewModel", "Camera-restart recovery did not resume video — forcing an RTMP reconnect")
                    streamPublisherPort.abortStuckConnection()
                }
            }
        }
    }

    /**
     * Optional automatic ad-rotation slideshow. By default the ad overlay
     * (when visible) just shows whichever single ad is selected — this only
     * cycles once the operator explicitly starts it via [toggleAdRotation]
     * (the rotation button next to the streaming screen's ad picker), and
     * only while at least two saved ads are flagged
     * [Advertisement.includeInRotation] (configured in Overlay Settings →
     * Advertisements, which also holds the master on/off switch and the
     * interval). While active, advances to the next ad in that subset every
     * [OverlayConfig.adRotationIntervalSeconds], looping back to the first
     * after the last. Ads NOT flagged for rotation stay available for manual
     * selection (see [selectAd]) without ever being cycled in automatically.
     *
     * Polls rather than scheduling a single delayed job so that a setting
     * change made mid-stream (interval, master on/off, or which ads are
     * included) takes effect within [AD_ROTATION_CHECK_INTERVAL_MS] instead
     * of only on the next stream start — consistent with how the rest of
     * Overlay Settings is re-read fresh rather than cached (see
     * [setAutoReplayOnGoalEnabled]'s doc comment).
     */
    private fun observeAdRotation() {
        viewModelScope.launch {
            while (true) {
                delay(AD_ROTATION_CHECK_INTERVAL_MS)

                val state = _uiState.value
                if (!state.adRotationActive) continue
                if (!state.adVisible) continue // paused while the ad overlay itself is hidden

                val config = configurationPort.getDefaultOverlayConfig()
                if (!config.advertisementsEnabled) {
                    // Settings-level master switch was turned off mid-rotation —
                    // stop so the operator isn't left with a "Stop rotation"
                    // button controlling a feature Settings says is disabled.
                    _uiState.update { it.copy(adRotationActive = false) }
                    continue
                }

                val rotationAds = state.availableAds.filter { it.includeInRotation }
                if (rotationAds.size < 2) continue

                val intervalMs = config.adRotationIntervalSeconds.coerceAtLeast(1) * 1_000L
                if (System.currentTimeMillis() - lastAdRotationAtMs < intervalMs) continue

                val currentIndex = rotationAds.indexOf(state.selectedAd)
                val nextIndex    = if (currentIndex < 0) 0 else (currentIndex + 1) % rotationAds.size
                showAd(rotationAds[nextIndex])
            }
        }
    }

    /**
     * Ask YouTube to transition the broadcast to "live" so it becomes publicly
     * visible without the user clicking anything in YouTube Studio.
     *
     * **Why retries are needed:**
     * YouTube requires the RTMP stream to be "healthy" (a few seconds of received
     * data) before it accepts the `live` transition. The RTMP connection fires
     * [StreamStatus.Live] almost immediately after the handshake, but YouTube's
     * ingestion pipeline hasn't confirmed stream health yet. Sending the transition
     * request that early yields a `403 forbiddenVideoStateTransition`. We wait
     * [LIVE_TRANSITION_INITIAL_DELAY_MS] before the first attempt and retry up to
     * [LIVE_TRANSITION_MAX_ATTEMPTS] times, doubling the interval each time.
     *
     * Token refresh is attempted once on the first auth failure (HTTP 401/403 that
     * isn't a state-transition error) and the fresh token is used for the remaining
     * retries.
     *
     * If all attempts fail the error is surfaced as a dismissible snackbar so the
     * user knows to go live manually in YouTube Studio.
     */
    private suspend fun tryGoLiveOnYouTube() {
        val broadcastId = configurationPort.getYouTubeBroadcastId()
            ?.takeIf { it.isNotBlank() } ?: return

        var accessToken = configurationPort.getYouTubeAccessToken()
            .takeIf { it.isNotBlank() } ?: return

        var tokenRefreshed = false

        // Give YouTube's ingestion pipeline a moment to register the stream as healthy
        // before the first transition attempt.
        delay(LIVE_TRANSITION_INITIAL_DELAY_MS)

        var intervalMs = LIVE_TRANSITION_RETRY_INTERVAL_MS
        repeat(LIVE_TRANSITION_MAX_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(intervalMs).also { intervalMs = (intervalMs * 2).coerceAtMost(LIVE_TRANSITION_MAX_INTERVAL_MS) }

            // The user may have pressed Stop Stream while we were waiting — the
            // broadcast has likely already been transitioned to "complete" by
            // stopStream(), so going ahead here would flip it back to "live".
            if (isManualStop) return

            val result = youTubeApiPort.transitionBroadcastToLive(accessToken, broadcastId)
            if (result.isSuccess) return   // ← done

            // On first auth failure try a token refresh, then reuse the fresh token.
            if (!tokenRefreshed) {
                val refreshToken = configurationPort.getYouTubeRefreshToken().takeIf { it.isNotBlank() }
                val clientId     = configurationPort.getYouTubeOAuthClientId().takeIf { it.isNotBlank() }
                if (refreshToken != null && clientId != null) {
                    val newToken = youTubeApiPort.refreshAccessToken(refreshToken, clientId).getOrNull()
                    if (newToken != null) {
                        configurationPort.saveYouTubeAccessToken(newToken)
                        accessToken  = newToken
                        tokenRefreshed = true
                    }
                }
            }
        }

        // All attempts exhausted — tell the user so they can go live manually.
        _uiState.update {
            it.copy(errorMessage = "Stream is live on YouTube but the broadcast didn't switch to 'Live' automatically. Go live manually in YouTube Studio.")
        }
    }

    companion object {
        /** See [applyOfficialClock] — smaller local-vs-official differences are left alone. */
        private const val CLOCK_RESYNC_THRESHOLD_SECONDS = 2

        private const val LIVE_TRANSITION_INITIAL_DELAY_MS  =  5_000L   // wait after RTMP connect
        private const val LIVE_TRANSITION_RETRY_INTERVAL_MS =  5_000L   // first retry interval
        private const val LIVE_TRANSITION_MAX_INTERVAL_MS   = 20_000L   // cap on back-off
        private const val LIVE_TRANSITION_MAX_ATTEMPTS      = 6         // ~5+10+20+20+20 = ~80 s total
    }

    /**
     * Schedule an RTMP reconnect attempt after an exponential back-off delay.
     *
     * The delay starts at [RECONNECT_INITIAL_DELAY_MS] and doubles on every
     * consecutive failure, capped at [RECONNECT_MAX_DELAY_MS].  The counter is
     * reset when the stream successfully reaches [StreamStatus.Live].
     *
     * The ViewModel's streamStatus is set to [StreamStatus.Connecting] immediately
     * so the UI shows the reconnecting state right away rather than waiting for
     * the back-off delay to elapse.
     */
    private fun scheduleReconnect() {
        reconnectJob?.cancel()
        val delay = reconnectDelayMs
        // Double the delay for the next attempt, capped at the maximum.
        reconnectDelayMs = (reconnectDelayMs * 2).coerceAtMost(RECONNECT_MAX_DELAY_MS)
        reconnectJob = viewModelScope.launch {
            _uiState.update { it.copy(streamStatus = StreamStatus.Connecting) }
            delay(delay)
            // Re-check the flag after the delay — the user may have pressed Stop
            // Stream while we were waiting.
            if (isManualStop) return@launch
            val target = activeRtmpTarget ?: return@launch
            // Re-arm the key-frame gate: the encoder is still running, so the next
            // IDR it produces will be the first video packet on the new connection.
            streamPublisherPort.armKeyFrameGate()

            // Start the timeout watchdog as an INDEPENDENT SIBLING coroutine,
            // launched here before connect() is even called — not nested inside
            // it, and not raced against it with withTimeoutOrNull (that was
            // tried and doesn't work: connect() hops onto Dispatchers.IO, but
            // Pedro's RtmpClient still does one blocking synchronous socket
            // call with no suspension points of its own underneath, and
            // cooperative coroutine cancellation/timeout can only take effect
            // at a suspension point — a blocking call that never returns has
            // none, so racing a timeout directly around it just waits for that
            // call to finish on its own, however long that takes). delay() is
            // a real suspension point, so this sibling job's timer fires
            // reliably after CONNECTION_TIMEOUT_MS regardless of whether the
            // connect() call below has returned yet.
            connectionTimeoutJob?.cancel()
            connectionTimeoutJob = launch {
                delay(CONNECTION_TIMEOUT_MS)
                if (_uiState.value.streamStatus is StreamStatus.Connecting) {
                    // Not the public disconnect() — see abortStuckConnection()'s
                    // KDoc: that one also wipes the cached SPS/PPS/audio params,
                    // which the encoder won't re-emit mid-stream, silently
                    // breaking video/audio on every later reconnect attempt for
                    // the rest of this session even once the RTMP handshake
                    // itself starts succeeding again. abortStuckConnection()
                    // resets the connection without losing that cache, then
                    // reports Error so observeConnectionStatus() schedules the
                    // next retry through the normal single path.
                    streamPublisherPort.abortStuckConnection()
                }
            }

            streamPublisherPort.connect(target)
        }
    }
}
