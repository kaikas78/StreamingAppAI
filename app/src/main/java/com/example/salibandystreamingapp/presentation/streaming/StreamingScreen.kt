package com.example.salibandystreamingapp.presentation.streaming

import com.example.salibandystreamingapp.presentation.panorama.PanoramaPanel
import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.util.Log
import androidx.activity.compose.BackHandler
import com.example.salibandystreamingapp.presentation.common.ColorSwatchPicker
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayArrow as PlayIcon
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SyncDisabled
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.TimerOff
import androidx.compose.material.icons.filled.Warning
import com.example.salibandystreamingapp.domain.model.Period
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalDensity
import androidx.core.content.ContextCompat
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.example.salibandystreamingapp.domain.model.Advertisement
import com.example.salibandystreamingapp.domain.model.CameraOption
import com.example.salibandystreamingapp.domain.model.CameraSource
import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.GoalEvent
import com.example.salibandystreamingapp.domain.model.PenaltyEvent
import com.example.salibandystreamingapp.domain.model.Player
import com.example.salibandystreamingapp.domain.model.Score
import com.example.salibandystreamingapp.domain.model.SavedReplay
import com.example.salibandystreamingapp.domain.model.SavedTeam
import com.example.salibandystreamingapp.domain.model.StreamStatus
import com.example.salibandystreamingapp.domain.model.Team
import com.example.salibandystreamingapp.presentation.settings.parseHexColor
import kotlin.math.roundToInt

private val STREAMING_PERMISSIONS = arrayOf(
    Manifest.permission.CAMERA,
    Manifest.permission.RECORD_AUDIO,
)

@SuppressLint("UnusedBoxWithConstraintsScope")
@Composable
fun StreamingScreen(
    game: Game,
    onNavigateBack: () -> Unit,
    onNavigateToOverlaySettings: () -> Unit,
    viewModel: StreamingViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showStopDialog by remember { mutableStateOf(false) }
    var showScoreClockColorDialog by remember { mutableStateOf(false) }
    // A dropped/failing YouTube connection surfaces as a snackbar too (below),
    // but a snackbar auto-dismisses after a few seconds and is easy to miss
    // while attention is on the game, not the phone. This is the same
    // information as a modal AlertDialog instead, so a connection problem
    // can't go unnoticed. Re-alerts once per distinct outage (reset when the
    // stream reaches Live again) rather than on every automatic retry
    // attempt in between, so a prolonged reconnect loop doesn't spam dialogs.
    var showConnectionAlert            by remember { mutableStateOf(false) }
    var connectionAlertMessage         by remember { mutableStateOf("") }
    var connectionAlertShownForOutage  by remember { mutableStateOf(false) }
    val context = LocalContext.current

    // ── Runtime permission handling ────────────────────────────────────────
    // CAMERA + RECORD_AUDIO are "dangerous" permissions on Android 6+ and must
    // be requested at runtime; the manifest declaration alone is not enough.
    fun hasPermissions() = STREAMING_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
    var permissionsGranted by remember { mutableStateOf(hasPermissions()) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        permissionsGranted = result.values.all { it }
    }
    LaunchedEffect(Unit) {
        if (!permissionsGranted) permissionLauncher.launch(STREAMING_PERMISSIONS)
    }

    // ── Gate: show a message while permissions are not yet granted ────────
    if (!permissionsGranted) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.padding(32.dp)
            ) {
                Text("Camera & microphone permissions are required to stream.",
                    color = Color.White, textAlign = TextAlign.Center)
                Button(onClick = { permissionLauncher.launch(STREAMING_PERMISSIONS) }) {
                    Text("Grant permissions")
                }
                Button(onClick = onNavigateBack,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.DarkGray)) {
                    Text("Go back")
                }
            }
        }
        return
    }

    LaunchedEffect(game) { viewModel.setGame(game) }

    // ── Refresh the ad list on every screen resume ──────────────────────────
    // Overlay Settings (a dialog destination layered on top of this screen —
    // see MainActivity's NavHost) lets the operator add/remove/edit ads
    // through its OWN ViewModel and storage calls; it never touches this
    // screen's ViewModel, so without this an ad added mid-stream would not
    // show up in the ad picker below until the app was restarted. A dialog
    // destination keeps this screen at STARTED (not RESUMED) while it's on
    // top, so ON_RESUME fires exactly when that dialog is dismissed.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshAds()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // ── Keep screen on while streaming is active ───────────────────────────
    // Prevents the phone from going to standby / power-saving mode during a
    // live session, which was cutting the RTMP connection and leaving the
    // stream unable to reconnect.  The flag is cleared as soon as streaming
    // stops so normal screen-timeout behaviour is restored automatically.
    val isStreamingActive = uiState.streamStatus is StreamStatus.Connecting ||
                            uiState.streamStatus is StreamStatus.Live
    DisposableEffect(isStreamingActive) {
        val window = (context as? android.app.Activity)?.window
        if (isStreamingActive) {
            window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // ── Block navigating away while streaming is active ─────────────────────
    // Leaving this screen mid-stream (system back gesture/button, or the
    // in-app back arrow below) was killing the RTMP connection, and coming
    // back to this screen afterwards did not reconnect it. Require the
    // stream to be stopped first: intercept back and surface the same Stop
    // Stream confirmation the in-app Stop button uses.
    BackHandler(enabled = isStreamingActive) {
        showStopDialog = true
    }

    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    LaunchedEffect(uiState.streamStatus) {
        when (val status = uiState.streamStatus) {
            is StreamStatus.Live -> {
                // Back up — whatever was wrong is resolved. Next Error is a
                // fresh, distinct outage and should alert again.
                connectionAlertShownForOutage = false
                showConnectionAlert = false
            }
            is StreamStatus.Error -> {
                if (!connectionAlertShownForOutage) {
                    connectionAlertShownForOutage = true
                    connectionAlertMessage = status.message
                    showConnectionAlert = true
                }
            }
            else -> Unit
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {

        // The nav-arg `game` never changes after the initial setGame() call;
        // `uiState.game` is what renameTeam()/selectStoredTeamForSide() update,
        // so on-screen rendering must read this, not `game` directly.
        val liveGame = uiState.game ?: game

        // Whether the operator is currently allowed to drive the game clock
        // by hand (the play/pause button, both here and on the scoreboard
        // chip): true outside Torneopal mode (already fully manual there),
        // once EITHER manual override is active, or while the clock is
        // paused for a goal (StreamingViewModel.toggleGoalDetailPoll /
        // StreamingUiState.clockPausedForGoal) — that pause only lifts via a
        // play press or a confirmed Torneopal time advance, so the operator
        // needs to be able to press play the moment they see play resume,
        // without waiting on Torneopal's own data to catch up. Outside those
        // cases, Torneopal drives the clock automatically (see
        // StreamingViewModel.startScoreSync / maybeApplyClockCorrection), so
        // manually toggling it would just get overwritten by the next
        // correction — the button is disabled instead of letting that
        // happen silently.
        // Always true now: the operator can pause/resume the clock by hand
        // at any time, even while Torneopal is driving it automatically.
        // Pressing pause while automatic mode is active sets
        // StreamingUiState.clockOperatorPaused so the next startScoreSync
        // poll tick doesn't immediately start the clock back up underneath
        // them; pressing play (startClock, any path) clears it again. See
        // that flag's KDoc for the full reasoning.
        val clockManuallyControllable = true

        // ── Layer 1: full-screen camera with pinch-to-zoom ──────────────────
        // NOTE: only camera frames + the OpenGL scoreboard/ad overlays reach YouTube.
        // Everything in layers 2–5 is phone-screen-only.
        var pinchZoom by remember { mutableFloatStateOf(uiState.zoomRatio) }
        CameraPreview(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(uiState.maxZoomRatio) {
                    detectTransformGestures { _, _, zoomChange, _ ->
                        val newZoom = (pinchZoom * zoomChange)
                            .coerceIn(1.0f, uiState.maxZoomRatio.coerceAtLeast(1.0f))
                        pinchZoom = newZoom
                        viewModel.setZoom(newZoom)
                    }
                },
            onSurfaceReady = viewModel::startCameraPreview,
            onSurfaceDestroyed = viewModel::stopCameraPreview
        )
        // Keep pinchZoom in sync when zoom changes from the +/- buttons
        LaunchedEffect(uiState.zoomRatio) { pinchZoom = uiState.zoomRatio }

        // ── Layer 2: active advertisement preview (phone screen only) ────────
        // Shows the selected ad so the operator can see what viewers are watching.
        // The actual stream overlay is rendered by OpenGL — this is phone-only.
        val currentAd = uiState.selectedAd
        if (uiState.adVisible && currentAd != null) {
            AdPreviewOverlay(
                ad        = currentAd,
                loading   = uiState.adLoading,
                onDismiss = viewModel::toggleAdVisibility,
                modifier  = Modifier.align(Alignment.Center)
            )
        }

        // ── Layer 2b: zoom controls + penalty trigger (phone screen only) ────
        // Stacked together, vertically centred on the right edge — the
        // penalty ("jäähy") button used to sit top-end and partly overlap
        // the top bar's Overlay Settings icon; anchoring it here, right
        // below zoom, gives it a spot that's always clear regardless of how
        // many icons the top bar grows to.
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Visible only when the camera supports zoom (maxZoomRatio > 1.0).
            if (uiState.maxZoomRatio > 1.0f) {
                ZoomControls(
                    zoomRatio    = uiState.zoomRatio,
                    maxZoomRatio = uiState.maxZoomRatio,
                    onZoomIn     = { viewModel.smoothZoomTo(uiState.zoomRatio + 0.5f) },
                    onZoomOut    = { viewModel.smoothZoomTo(uiState.zoomRatio - 0.5f) },
                )
            }
            // Always shown, mirroring GoalTrackerChip's collapsed button — what
            // tapping it does depends on the mode (see togglePenaltyTracker's
            // KDoc): an on-demand Torneopal pull when enabled, or opens the
            // manual single-player picker below when disabled.
            FilledTonalIconButton(
                onClick  = viewModel::togglePenaltyTracker,
                modifier = Modifier.size(40.dp)
            ) {
                if (uiState.penaltyPollActive) {
                    CircularProgressIndicator(
                        modifier    = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(Icons.Default.Warning, contentDescription = "Jaahy", tint = Color.White)
                }
            }
        }

        // ── Layer 2c: camera picker toggle + panel (phone screen only) ───────
        // A floating button (not in the crowded top bar, so it's always
        // visible regardless of how many other icon buttons are shown) that
        // opens a small panel to switch cameras — works the same whether the
        // stream is idle or Live; see StreamingViewModel.switchCameraSource
        // for the mid-stream restart. Anchored top-start (mirroring
        // SavedReplaysPanel's top-end placement) rather than vertically
        // centered — CenterStart used to collide with the bottom-anchored
        // GoalTrackerChip in landscape, where the screen is short on height.
        // Clears the top bar itself with its OWN statusBarsPadding() (same
        // call the top bar Row uses) plus a fixed offset for the row's
        // content height (an IconButton, ~48dp, plus its 4dp vertical
        // padding) — a flat top=56.dp offset ignored the status-bar inset
        // and sat right under the back button on devices with a taller
        // status bar/notch, in both orientations.
        if (uiState.cameraPickerExpanded) {
            CameraPickerPanel(
                currentSource    = uiState.cameraSource,
                availableCameras = uiState.availableCameras,
                onSelect         = viewModel::switchCameraSource,
                onClose          = viewModel::toggleCameraPicker,
                modifier         = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(top = 60.dp, start = 12.dp)
            )
        } else {
            FilledTonalIconButton(
                onClick  = viewModel::toggleCameraPicker,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(top = 60.dp, start = 12.dp)
                    .size(40.dp)
            ) {
                Icon(Icons.Default.Cameraswitch, contentDescription = "Switch camera", tint = Color.White)
            }
        }

        // ── Layer 3: top controls bar (phone screen only) ────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopStart)
                .background(Color(0xAA000000))
                .statusBarsPadding()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { if (isStreamingActive) showStopDialog = true else onNavigateBack() }
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text(
                text = "${liveGame.homeTeam.shortName}  vs  ${liveGame.awayTeam.shortName}",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            StreamStatusDot(status = uiState.streamStatus)
            // ── Clock start/stop (icon only) ─────────────────────────────
            // Disabled while Torneopal is driving the clock automatically
            // (see clockManuallyControllable above) — otherwise a manual
            // toggle here would just get silently overwritten by the next
            // Torneopal correction.
            if (uiState.streamStatus is StreamStatus.Live && uiState.clockVisible) {
                IconButton(onClick = viewModel::toggleClock, enabled = clockManuallyControllable) {
                    Icon(
                        if (uiState.clockRunning) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (uiState.clockRunning) "Pysäytä kello" else "Käynnistä kello",
                        tint = if (!clockManuallyControllable) {
                            Color.White.copy(alpha = 0.35f)
                        } else if (uiState.clockRunning) {
                            Color(0xFF4CAF50)
                        } else {
                            Color.White
                        }
                    )
                }
            }
            // ── Advertisement show/hide toggle (icon only, mirrors Replay) ──
            if (uiState.availableAds.isNotEmpty()) {
                AdToggleButton(
                    adVisible = uiState.adVisible,
                    adLoading = uiState.adLoading,
                    onClick   = viewModel::toggleAdVisibility,
                )
            }
            // ── Manual score override toggle (Torneopal mode only) ───────
            // Lets the operator fall back to fully manual scoring mid-stream
            // if the Torneopal connection turns out to be unreliable,
            // without needing to stop the stream and redo setup with
            // Torneopal disabled. Hidden entirely outside Torneopal mode —
            // scoring is already manual there.
            if (uiState.torneopalEnabled) {
                IconButton(onClick = viewModel::toggleManualScoreOverride) {
                    Icon(
                        if (uiState.manualScoreOverrideEnabled) Icons.Default.SyncDisabled else Icons.Default.Sync,
                        contentDescription = if (uiState.manualScoreOverrideEnabled) {
                            "Manuaalinen tulospäivitys käytössä — palaa Torneopal-tilaan"
                        } else {
                            "Ota manuaalinen tulospäivitys käyttöön (Torneopal-ongelmien varalta)"
                        },
                        tint = if (uiState.manualScoreOverrideEnabled) Color(0xFFFFC107) else Color.White
                    )
                }
            }
            // ── Manual game-clock override toggle (Torneopal mode only) ──
            // Independent of the score override above: lets the operator
            // keep automatic Torneopal scoring while taking the game clock
            // fully under manual control, for when the Torneopal-reported
            // clock itself is wrong or laggy but the score is fine.
            if (uiState.torneopalEnabled) {
                IconButton(onClick = viewModel::toggleManualClockOverride) {
                    Icon(
                        if (uiState.manualClockOverrideEnabled) Icons.Default.TimerOff else Icons.Default.Timer,
                        contentDescription = if (uiState.manualClockOverrideEnabled) {
                            "Manuaalinen kello käytössä — palaa Torneopal-kelloon"
                        } else {
                            "Ota manuaalinen kello käyttöön (Torneopal-kellon ongelmien varalta)"
                        },
                        tint = if (uiState.manualClockOverrideEnabled) Color(0xFFFFC107) else Color.White
                    )
                }
            }
            // ── Saved Replays toggle — browse/play clips saved from earlier
            // instant replays, typically during an intermission. Deliberately
            // placed here, right next to Settings and away from the clock
            // start/stop button, after it turned out to sit close enough to
            // the clock toggle to get tapped by mistake while starting/
            // stopping the game clock mid-stream. ───────────────────────────
            if (uiState.savedReplays.isNotEmpty()) {
                IconButton(onClick = viewModel::toggleSavedReplaysPanel) {
                    Text("\uD83C\uDFAC", fontSize = 20.sp) // clapper board emoji
                }
            }
            // ── Replay button — fires (and saves) an instant replay into the
            // live stream. Moved here, next to Settings and away from the
            // clock start/stop button: it used to sit immediately after the
            // clock toggle, which was easy to hit by mistake while starting/
            // stopping the game clock — and a mis-tap here is worse than a
            // mis-tap on Saved Replays, since it actually cuts live video to
            // a replay clip. ──────────────────────────────────────────────
            ReplayButton(
                isLive          = uiState.streamStatus is StreamStatus.Live,
                isReplaying     = uiState.isReplaying,
                replayJobActive = uiState.replayJobActive,
                replayStartsInSeconds = uiState.replayStartsInSeconds,
                progress        = uiState.replayProgress,
                onClick         = viewModel::onReplayButtonPressed,
            )
            // ── Microphone mute toggle — placed right next to Settings so
            // it's always in the same, predictable spot in the top bar. ────
            IconButton(onClick = viewModel::toggleMicMuted) {
                Icon(
                    if (uiState.micMuted) Icons.Default.MicOff else Icons.Default.Mic,
                    contentDescription = if (uiState.micMuted) "Mikrofoni mykistetty — avaa mykistys" else "Mykistä mikrofoni",
                    tint = if (uiState.micMuted) Color(0xFFFFC107) else Color.White
                )
            }
            IconButton(onClick = onNavigateToOverlaySettings) {
                Icon(Icons.Default.Settings, contentDescription = "Overlay settings", tint = Color.White)
            }
        }

        // ── Layer 3b: saved replays panel (phone screen only) ────────────────
        // Lets the operator browse/play clips saved from earlier instant
        // replays — typically used during an intermission to fill the break
        // with a highlight reel, without needing to catch each moment live.
        if (uiState.savedReplaysExpanded) {
            SavedReplaysPanel(
                replays  = uiState.savedReplays,
                isLive   = uiState.streamStatus is StreamStatus.Live,
                onPlay           = viewModel::playSavedReplay,
                onPlayAll        = viewModel::playAllSavedReplays,
                onPlayPeriod     = viewModel::playAllSavedReplaysForPeriod,
                onDelete         = viewModel::deleteSavedReplay,
                onClose          = viewModel::toggleSavedReplaysPanel,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 56.dp, end = 12.dp)
            )
        }

        // ── Layer 4: draggable scoreboard overlay ────────────────────────────
        uiState.currentScore?.let { score ->
            DraggableScoreboardOverlay(
                game               = liveGame,
                score              = score,
                expanded           = uiState.scoreboardExpanded,
                // Manual score override lets the operator suppress Torneopal's
                // automatic scoreboard controls (score +/- and period +/-
                // stay hidden while torneopalEnabled is true) without
                // actually disabling Torneopal in Settings — so fold the
                // override flag into the same parameter here, rather than
                // threading a second boolean through every nested composable
                // that already branches on torneopalEnabled.
                torneopalEnabled   = uiState.torneopalEnabled && !uiState.manualScoreOverrideEnabled,
                homeLogoUrl        = uiState.homeTeamLogoUrl,
                awayLogoUrl        = uiState.awayTeamLogoUrl,
                bgColor            = parseHexColor(uiState.scoreboardBgColor) ?: Color(0xCC000000),
                textColor          = parseHexColor(uiState.scoreboardTextColor) ?: Color.White,
                scoreClockBgColorHex = uiState.scoreClockBgColor,
                containerWidthPx   = constraints.maxWidth.toFloat(),
                containerHeightPx  = constraints.maxHeight.toFloat(),
                onToggleExpanded   = viewModel::toggleScoreboardExpanded,
                clockRunning        = uiState.clockRunning,
                roundDisplayVisible = uiState.roundDisplayVisible,
                clockVisible        = uiState.clockVisible,
                // See clockManuallyControllable above — same disable reason
                // as the top-bar clock button, applied to this chip's own
                // play/pause control.
                clockControlEnabled = clockManuallyControllable,
                onToggleClock      = viewModel::toggleClock,
                onSetClockTime     = viewModel::setClockTime,
                maxRoundTimeMinutes = uiState.maxRoundTimeSeconds / 60,
                onSetMaxRoundTime   = viewModel::setMaxRoundTimeMinutes,
                showTotalGameClock    = uiState.showTotalGameClock,
                onToggleTotalGameClock = viewModel::toggleShowTotalGameClock,
                onIncrementPeriod  = viewModel::incrementPeriod,
                onDecrementPeriod  = viewModel::decrementPeriod,
                onIncrementHome    = viewModel::incrementHomeScore,
                onDecrementHome    = viewModel::decrementHomeScore,
                onIncrementAway    = viewModel::incrementAwayScore,
                onDecrementAway    = viewModel::decrementAwayScore,
                onPositionChanged  = viewModel::onScoreboardMoved,
                onEditHomeTeam     = { viewModel.openTeamNameEditor(isHome = true) },
                onEditAwayTeam     = { viewModel.openTeamNameEditor(isHome = false) },
                onEditScoreClockColor = { showScoreClockColorDialog = true },
            )
        }

        // ── Layer 4b: manual goal tracker chip ──────────────────────────────
        // Phone-screen only — shows a collapsible player-picker for recording
        // goals manually. Not rendered into the YouTube stream.
        //
        // Always shown, regardless of whether a roster is loaded: even with
        // an empty (or not-yet-fetched) player list, the operator must still
        // be able to record a goal for an "unknown" scorer while streaming —
        // GoalTrackerChip always offers a "?" button per team for exactly
        // that, independent of how many named players it also lists.
        GoalTrackerChip(
            expanded           = uiState.goalTrackerExpanded,
            selectionStep      = uiState.goalSelectionStep,
            pendingScorer      = uiState.pendingGoalScorer,
            pendingGoalIsHome  = uiState.pendingGoalIsHome,
            homeRoster         = uiState.homeRoster,
            awayRoster         = uiState.awayRoster,
            onToggleExpanded   = viewModel::toggleGoalTracker,
            onSelectScorer     = viewModel::selectGoalScorer,
            onSelectPasser     = viewModel::selectGoalPasser,
            onNoPasser         = viewModel::noGoalPasser,
            onUnknownHomeGoal  = { viewModel.selectUnknownGoalScorer(isHome = true) },
            onUnknownAwayGoal  = { viewModel.selectUnknownGoalScorer(isHome = false) },
            onCancel           = viewModel::cancelGoalSelection,
            goalPollActive     = uiState.goalPollActive,
            modifier           = Modifier
                .align(Alignment.BottomStart)
                .padding(
                    start  = 12.dp,
                    end    = 12.dp,
                    // No bottom bar to clear while picking a scorer — the
                    // panel can drop almost to the screen edge, gaining
                    // the vertical room it needs to show both rosters
                    // without scrolling. When collapsed, clear the
                    // stream-controls column (Layer 6): it grows an
                    // extra row for the ad name cycle chip whenever more
                    // than one ad is configured, so give the goal chip
                    // more headroom in that case to avoid overlapping it.
                    bottom = if (uiState.goalTrackerExpanded) {
                        12.dp
                    } else if (uiState.availableAds.size > 1) {
                        190.dp
                    } else {
                        140.dp
                    }
                )
        )

        // ── Layer 4c: manual penalty tracker chip ────────────────────────────
        // Phone-screen only — single-step version of GoalTrackerChip (one
        // player, no passer, since a penalty only involves one player). Only
        // ever expanded while Torneopal is disabled — see
        // togglePenaltyTracker's KDoc — so collapsed is a 0-size placeholder
        // (the actual trigger button lives with the zoom controls, Layer 2b)
        // and this composable only renders anything once expanded.
        if (uiState.penaltyTrackerExpanded) {
            PenaltyTrackerChip(
                homeRoster       = uiState.homeRoster,
                awayRoster       = uiState.awayRoster,
                onSelectPlayer   = viewModel::selectPenaltyPlayer,
                onCancel         = viewModel::cancelPenaltySelection,
                modifier         = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
            )
        }

        // ── Layer 5: goal notification banner (phone screen only) ───────────
        if (uiState.goalBannerVisible) {
            GoalBanner(
                goalEvent  = uiState.lastGoalEvent,
                scoringTeamShortName = uiState.goalScoringTeamShortName,
                bgColor    = parseHexColor(uiState.goalBannerBgColor) ?: Color(0xCC000000),
                textColor  = parseHexColor(uiState.goalBannerTextColor) ?: Color.White,
                onDismiss  = viewModel::dismissGoalBanner,
                modifier   = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    // Sit just above the bottom controls bar (roughly 130 dp)
                    .padding(bottom = 130.dp, start = 16.dp, end = 16.dp),
            )
        }

        // ── Layer 5b: penalty ("jäähy") notification banner (phone screen only) ──
        if (uiState.penaltyBannerVisible) {
            PenaltyBanner(
                penaltyEvent = uiState.lastPenaltyEvent,
                penalizedTeamShortName = uiState.penaltyTeamShortName,
                bgColor    = parseHexColor(uiState.goalBannerBgColor) ?: Color(0xCC000000),
                textColor  = parseHexColor(uiState.goalBannerTextColor) ?: Color.White,
                onDismiss  = viewModel::dismissPenaltyBanner,
                modifier   = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    // Stack above the goal banner's slot so both can show at once.
                    .padding(bottom = 200.dp, start = 16.dp, end = 16.dp),
            )
        }

        // ── Layer 6: stream controls — a small pill in the bottom-left corner ──
        // (not a full-width bar) so it doesn't shadow the whole bottom of the
        // video preview. Hidden entirely while the operator is choosing a goal
        // scorer: there's nothing to Go Live/Stop for mid-selection anyway, and
        // hiding it frees up the vertical space the scorer panel needs to show
        // both rosters without scrolling (landscape streaming is short on
        // height, not width).
        if (!uiState.goalTrackerExpanded) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 12.dp, bottom = 12.dp)
                .background(Color(0xAA000000), RoundedCornerShape(10.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Status text
            Text(
                text  = streamStatusText(uiState.streamStatus),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.8f)
            )

            // Ad name cycle chip — only shown with multiple ads configured.
            // The show/hide toggle itself now lives in the top bar as a small
            // icon button (AdToggleButton), so it no longer crowds the video.
            if (uiState.availableAds.size > 1) {
                AdControlRow(
                    ads              = uiState.availableAds,
                    selectedAd       = uiState.selectedAd,
                    onSelectAd       = viewModel::selectAd,
                    rotationActive   = uiState.adRotationActive,
                    onToggleRotation = viewModel::toggleAdRotation,
                )
                // Extra breathing room above Go Live/Stop specifically (the
                // Column's spacedBy(4.dp) alone was tight enough that a tap
                // meant for the ad controls could land on Stop Stream
                // instead) — deliberately more than the 4dp default gap
                // between the other rows here.
                Spacer(Modifier.height(14.dp))
            }

            // Go Live / Stop — kept compact (not fillMaxWidth, smaller padding
            // and icon/text) so it doesn't overwhelm the video preview.
            // Always last so it's as far down as possible.
            when (uiState.streamStatus) {
                is StreamStatus.Idle, is StreamStatus.Stopped, is StreamStatus.Error -> {
                    Button(
                        onClick  = { viewModel.startStream() },
                        enabled  = !uiState.isLoading,
                        colors   = ButtonDefaults.buttonColors(containerColor = Color(0xFFE53935)),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                    ) {
                        if (uiState.isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(" Go Live", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                is StreamStatus.Connecting, is StreamStatus.Live -> {
                    Button(
                        onClick  = { showStopDialog = true },
                        colors   = ButtonDefaults.buttonColors(containerColor = Color(0xFF555555)),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(" Stop Stream", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        }

        // ── Stop stream confirmation dialog ──────────────────────────────────
        if (showStopDialog) {
            AlertDialog(
                onDismissRequest = { showStopDialog = false },
                title   = { Text("Lopeta lähetys?") },
                text    = { Text("Haluatko varmasti lopettaa suoran lähetyksen?") },
                confirmButton   = {
                    Button(
                        onClick = { showStopDialog = false; viewModel.stopStream() },
                        colors  = ButtonDefaults.buttonColors(containerColor = Color(0xFFE53935))
                    ) { Text("Lopeta") }
                },
                dismissButton   = {
                    TextButton(onClick = { showStopDialog = false }) { Text("Peruuta") }
                }
            )
        }

        // ── Stop replay confirmation dialog ──────────────────────────────────
        // Tapping the replay button during a replay asks first instead of
        // cutting straight back to live. The replay keeps playing meanwhile;
        // the ViewModel closes this by itself if the replay ends first.
        if (uiState.stopReplayConfirmationVisible) {
            val pending = uiState.replayStartsInSeconds != null
            AlertDialog(
                onDismissRequest = viewModel::dismissStopReplayConfirmation,
                title = { Text(if (pending) "Peru uusinta?" else "Lopeta uusinta?") },
                text  = {
                    Text(
                        if (pending) "Haluatko varmasti perua tulossa olevan uusinnan? Suora lähetys jatkuu."
                        else "Haluatko varmasti lopettaa uusinnan ja palata suoraan lähetykseen?"
                    )
                },
                confirmButton = {
                    Button(
                        onClick = viewModel::confirmStopReplay,
                        colors  = ButtonDefaults.buttonColors(containerColor = Color(0xFFE53935))
                    ) { Text(if (pending) "Peru uusinta" else "Lopeta uusinta") }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissStopReplayConfirmation) { Text("Jatka uusintaa") }
                }
            )
        }

        // ── YouTube connection problem alert ─────────────────────────────────
        // Modal and requires a tap to dismiss — unlike the snackbar above, this
        // can't be missed while looking at the game instead of the phone.
        if (showConnectionAlert) {
            AlertDialog(
                onDismissRequest = { showConnectionAlert = false },
                title = { Text("YouTube connection problem") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(connectionAlertMessage)
                        Text(
                            "The app will keep trying to reconnect automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = { showConnectionAlert = false }) { Text("OK") }
                }
            )
        }

        // ── Team name / roster correction dialog ─────────────────────────────
        uiState.editingTeamIsHome?.let { isHome ->
            TeamNameEditDialog(
                isHome         = isHome,
                currentTeam    = if (isHome) liveGame.homeTeam else liveGame.awayTeam,
                savedTeams     = uiState.savedTeams,
                onRename       = { name, shortName -> viewModel.renameTeam(isHome, name, shortName) },
                onSelectStored = { saved -> viewModel.selectStoredTeamForSide(isHome, saved) },
                currentBgColor = (if (isHome) liveGame.homeTeam else liveGame.awayTeam).bgColorHex ?: "",
                onColorChange  = { viewModel.setTeamBgColor(isHome, it) },
                currentLogoUrl = (if (isHome) liveGame.homeTeam else liveGame.awayTeam).logoUri ?: "",
                onLogoChange   = { viewModel.setTeamLogo(isHome, it) },
                onDismiss      = viewModel::closeTeamNameEditor,
            )
        }

        // ── Score / clock background-color dialog ───────────────────────────────────────────
        if (showScoreClockColorDialog) {
            ScoreClockColorDialog(
                currentColor  = uiState.scoreClockBgColor,
                onColorChange = { viewModel.setScoreClockBgColor(it) },
                onDismiss     = { showScoreClockColorDialog = false },
            )
        }

        // ── StreamingAppAI: two-phone panorama panel (phone screen only) ─────
        // Collapsed "PANO" chip; see presentation/panorama/PanoramaPanel.kt.
        PanoramaPanel(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 56.dp, end = 12.dp)
        )

        // ── Snackbar ─────────────────────────────────────────────────────────
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
        )
    }
}

// ── Live team-name / roster correction dialog ─────────────────────────────────
//
// Reachable from the scoreboard's expanded chip (pencil icon next to each
// team's short name). Two ways to fix a team here:
//  1. Just retype the name/short name — for a typo, doesn't touch the roster.
//  2. Pick one of the teams saved on the pre-stream setup screen — swaps in
//     that team's name, short name, logo AND player roster together, for
//     when the wrong team was selected before the stream started.

@Composable
private fun TeamNameEditDialog(
    isHome: Boolean,
    currentTeam: Team,
    savedTeams: List<SavedTeam>,
    onRename: (name: String, shortName: String) -> Unit,
    onSelectStored: (SavedTeam) -> Unit,
    currentBgColor: String = "",
    onColorChange: (String) -> Unit = {},
    currentLogoUrl: String = "",
    onLogoChange: (String) -> Unit = {},
    onDismiss: () -> Unit,
) {
    var name      by remember(currentTeam.name) { mutableStateOf(currentTeam.name) }
    var shortName by remember(currentTeam.shortName) { mutableStateOf(currentTeam.shortName) }
    val context = LocalContext.current
    val logoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {}
            onLogoChange(uri.toString())
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isHome) "Muokkaa kotijoukkuetta" else "Muokkaa vierasjoukkuetta") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Korjaa nimi, jos valittiin väärä joukkue tai nimessä on virhe.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value         = name,
                    onValueChange = { name = it },
                    label         = { Text("Joukkueen nimi") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value         = shortName,
                    onValueChange = { if (it.length <= 8) shortName = it },
                    label         = { Text("Lyhenne (scoreboard, enintään 8 merkkiä)") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth()
                )
                Button(
                    onClick  = { if (name.isNotBlank() && shortName.isNotBlank()) onRename(name, shortName) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Tallenna nimi") }

                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TeamLogo(url = currentLogoUrl, description = currentTeam.shortName)
                    OutlinedButton(
                        onClick  = { logoPicker.launch(arrayOf("image/*")) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Vaihda logo puhelimesta")
                    }
                }

                HorizontalDivider()
                Text(
                    "Taustaväri (logo + nimi):",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ColorSwatchPicker(
                    selectedColorHex = currentBgColor,
                    onColorSelected  = onColorChange,
                )

                if (savedTeams.isNotEmpty()) {
                    HorizontalDivider()
                    Text(
                        "…tai valitse tallennettu joukkue (vaihtaa myös pelaajalistan):",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    for (team in savedTeams) {
                        OutlinedButton(
                            onClick  = { onSelectStored(team) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(team.name, modifier = Modifier.weight(1f), textAlign = TextAlign.Start)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Sulje") }
        }
    )
}

// ── Score number / period+clock zone background-color dialog ───────────────────
//
// Reachable by tapping the score "pill" in the expanded scoreboard chip.
// Sets the background color shared by the score number and the period/clock
// zone in both the stream overlay and (once applied) the live preview.

@Composable
private fun ScoreClockColorDialog(
    currentColor: String,
    onColorChange: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tuloksen ja kellon taustaväri") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Valitse tuloksen ja erä/kello-osion taustaväri.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ColorSwatchPicker(
                    selectedColorHex = currentColor,
                    onColorSelected  = onColorChange,
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Sulje") }
        }
    )
}

// ── Advertisement phone-side preview overlay ──────────────────────────────────

@Composable
private fun AdPreviewOverlay(
    ad: Advertisement,
    loading: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth(0.9f)
            .background(Color(0xEE000000), RoundedCornerShape(8.dp))
            .padding(8.dp)
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(48.dp).align(Alignment.Center),
                color = Color.White
            )
        } else {
            AsyncImage(
                model = ad.sourceUri,
                contentDescription = ad.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
            )
        }
        // Small label
        Text(
            text = "AD: ${ad.name}",
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 10.sp,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(4.dp)
        )
        // Dismiss button
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(32.dp).align(Alignment.TopEnd)
        ) {
            Icon(Icons.Default.Close, contentDescription = "Stop ad", tint = Color.White)
        }
    }
}

// ── Ad picker + rotation controls in the bottom bar ───────────────────────────
//
// Only rendered when multiple ads are configured. Kept the same compact
// ~44dp footprint as the collapsed goal-tracker chip (see [GoalTrackerChip])
// rather than full-size text buttons, since this sits directly above the Go
// Live/Stop button and used to eat into the camera preview / risk fat-finger
// taps. The chip on the left opens a dropdown listing every configured ad by
// name so the operator can jump straight to a specific one — rather than
// only stepping sequentially through all of them — without changing
// visibility. By default only the selected ad is shown, unchanging; the
// icon button on the right starts/stops the automatic rotation slideshow
// (see [StreamingViewModel.toggleAdRotation]) over just the ads checked
// "Include in rotation" in Overlay Settings, and only appears once at least
// two ads are checked — otherwise there is nothing to rotate between. The
// show/hide toggle for the overlay itself lives in the top bar as a small
// icon button (see [AdToggleButton]) so it no longer takes over the video
// preview the way a full-width button did.

@Composable
private fun AdControlRow(
    ads: List<Advertisement>,
    selectedAd: Advertisement?,
    onSelectAd: (Advertisement) -> Unit,
    rotationActive: Boolean,
    onToggleRotation: () -> Unit,
) {
    if (selectedAd == null) return
    var menuExpanded by remember { mutableStateOf(false) }
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            OutlinedButton(
                onClick = { menuExpanded = true },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier
                    .height(44.dp)
                    .widthIn(max = 130.dp),
            ) {
                Text(
                    text = selectedAd.name,
                    color = Color.White,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Icon(
                    Icons.Default.KeyboardArrowDown,
                    contentDescription = "Choose advertisement",
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                ads.forEach { ad ->
                    DropdownMenuItem(
                        text = { Text(ad.name) },
                        onClick = {
                            onSelectAd(ad)
                            menuExpanded = false
                        },
                        leadingIcon = {
                            if (ad == selectedAd) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        }
                    )
                }
            }
        }

        val rotationEligibleCount = ads.count { it.includeInRotation }
        if (rotationEligibleCount >= 2) {
            FilledTonalIconButton(
                onClick  = onToggleRotation,
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    if (rotationActive) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (rotationActive) "Stop ad rotation" else "Start ad rotation",
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

// ── Saved replays panel ───────────────────────────────────────────────────────
//
// Lists clips saved from earlier instant replays this game, most recent
// first. Tapping one plays it back into the live stream through the same
// gating mechanism a live replay uses — see StreamingViewModel.playSavedReplay.

@Composable
private fun SavedReplaysPanel(
    replays: List<SavedReplay>,
    isLive: Boolean,
    onPlay: (SavedReplay) -> Unit,
    onPlayAll: () -> Unit,
    onPlayPeriod: (Int) -> Unit,
    onDelete: (SavedReplay) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgColor   = Color(0xDD000000)
    val textColor = Color.White

    // Clips grouped under a header per game period (era) so a long game's
    // saved replays don't turn into one undifferentiated list — periods are
    // shown in play order (1, 2, 3, ...), with clips of unknown period
    // (SavedReplay.periodNumber == null, e.g. recovered after a process
    // restart) grouped last under "Muut". Each group keeps the overall
    // list's own order (most recent first) internally.
    val groupedByPeriod = replays.groupBy { it.periodNumber }
    val orderedPeriodKeys = groupedByPeriod.keys.sortedWith(nullsLast())

    // Pending delete needs a confirmation tap first — this list is used
    // live, mid-broadcast, so an accidental tap should never silently
    // destroy a clip.
    var pendingDelete by remember { mutableStateOf<SavedReplay?>(null) }
    pendingDelete?.let { replay ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title   = { Text("Poista tallenne?") },
            text    = { Text("Poistetaanko \"${replay.label}\"? Tätä ei voi perua.") },
            confirmButton = {
                Button(onClick = { onDelete(replay); pendingDelete = null }) { Text("Poista") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Peruuta") }
            }
        )
    }

    Column(
        modifier = modifier
            .widthIn(max = 260.dp)
            .background(bgColor, RoundedCornerShape(10.dp))
            .padding(10.dp)
            .heightIn(max = 320.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("\uD83C\uDFAC  Saved Replays", color = textColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            IconButton(onClick = onClose, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Close", tint = textColor)
            }
        }

        if (!isLive) {
            Text(
                "Go live to play a saved replay into the stream.",
                color = textColor.copy(alpha = 0.6f),
                fontSize = 11.sp,
            )
        }

        if (replays.size > 1) {
            FilledTonalButton(
                onClick  = onPlayAll,
                enabled  = isLive,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp),
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" Play all (oldest first)", fontSize = 12.sp)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            for (periodKey in orderedPeriodKeys) {
                val periodReplays = groupedByPeriod.getValue(periodKey)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (periodKey != null) "$periodKey. erä" else "Muut",
                            color      = textColor.copy(alpha = 0.85f),
                            fontSize   = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        if (periodKey != null && periodReplays.size > 1) {
                            TextButton(
                                onClick  = { onPlayPeriod(periodKey) },
                                enabled  = isLive,
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(14.dp))
                                Text(" Toista erä", fontSize = 11.sp)
                            }
                        }
                    }
                    for (replay in periodReplays) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(replay.label, color = textColor, fontSize = 13.sp, maxLines = 1)
                                Text(
                                    formatReplayDuration(replay.durationMs),
                                    color = textColor.copy(alpha = 0.6f),
                                    fontSize = 10.sp,
                                )
                            }
                            FilledTonalIconButton(
                                onClick  = { onPlay(replay) },
                                enabled  = isLive,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Default.PlayArrow,
                                    contentDescription = "Play \"${replay.label}\" into the stream",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick  = { pendingDelete = replay },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Delete \"${replay.label}\"",
                                    tint = textColor.copy(alpha = 0.8f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatReplayDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%d:%02d".format(minutes, seconds)
}

// ── Manual goal tracker chip ─────────────────────────────────────────────────
//
// Collapsed: small ⚽ button. Expanded: two-step player picker.
//   Step 1 — SELECTING_SCORER: tap player → becomes pendingScorer
//   Step 2 — SELECTING_PASSER: tap player OR "Ei syöttäjää" → banner shown

@Composable
private fun GoalTrackerChip(
    expanded: Boolean,
    selectionStep: GoalSelectionStep,
    pendingScorer: Player?,
    /** true = scorer is home, false = away, null = not yet selected. */
    pendingGoalIsHome: Boolean?,
    homeRoster: List<Player>,
    awayRoster: List<Player>,
    onToggleExpanded: () -> Unit,
    /** Called with the tapped player and whether they're on the home team. */
    onSelectScorer: (Player, Boolean) -> Unit,
    onSelectPasser: (Player) -> Unit,
    onNoPasser: () -> Unit,
    /** Operator knows the home team scored but not which player. */
    onUnknownHomeGoal: () -> Unit,
    /** Operator knows the away team scored but not which player. */
    onUnknownAwayGoal: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    /** True while the Torneopal goal-detail poll is running — see
     *  StreamingViewModel.toggleGoalDetailPoll() (runs whenever Torneopal is
     *  enabled, automatic or under manual score override). Shows a small
     *  spinner on the collapsed button instead of the ⚽ glyph so the
     *  operator can see a poll is in progress, and can tap again to cancel
     *  it early. */
    goalPollActive: Boolean = false,
) {
    val bgColor   = Color(0xDD000000)
    val textColor = Color.White

    if (!expanded) {
        // ── Collapsed: single tap-target ────────────────────────────────
        FilledTonalIconButton(
            onClick  = onToggleExpanded,
            modifier = modifier.size(44.dp)
        ) {
            if (goalPollActive) {
                CircularProgressIndicator(
                    modifier    = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                Text("⚽", fontSize = 20.sp)
            }
        }
        return
    }

    // ── Expanded ────────────────────────────────────────────────────────
    // BoxWithConstraints so the grid can size its column count to the actual
    // available width — streams are usually shot in landscape, where a fixed
    // 4-per-row grid left most of the width empty and forced a lot of
    // scrolling to reach every player.
    BoxWithConstraints(
        // The collapsed button (above) must stay small — it's the incoming
        // modifier that used to force full width on it. The expanded panel
        // is the one that should be wide, so it claims fillMaxWidth() here
        // instead of inheriting it from the call site.
        modifier = modifier
            .fillMaxWidth()
            .background(bgColor, RoundedCornerShape(10.dp))
            .padding(10.dp)
            .heightIn(max = 480.dp)
    ) {
        val slotWidth = 66.dp // 62dp button + 4dp spacing
        val columnsPerRow = (maxWidth / slotWidth).toInt().coerceIn(4, 10)

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Header — fixed, always visible
            val headerText = when (selectionStep) {
                GoalSelectionStep.SELECTING_SCORER -> "⚽  Valitse maalin tekijä"
                GoalSelectionStep.SELECTING_PASSER ->
                    "🎯  Syöttäjä — tekijä: #${pendingScorer?.number} ${pendingScorer?.name}"
                GoalSelectionStep.IDLE             -> "⚽  Maali"
            }
            Text(headerText, color = textColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)

            // ── Scrollable player grid ────────────────────────────────────────
            // During SELECTING_SCORER: show both teams — always, even with an
            // empty roster, since every team section also carries the "?"
            // unknown-scorer slot (see `slots` below) and that must stay
            // reachable however few (or no) named players are loaded.
            // During SELECTING_PASSER: show only the scoring team (same-team
            // constraint); that team's roster is guaranteed non-empty here,
            // since reaching this step required picking a named player from
            // it in the first place (an unknown scorer skips this step).
            val visibleTeams: List<Pair<String, List<Player>>> = when (selectionStep) {
                GoalSelectionStep.SELECTING_PASSER -> buildList {
                    when (pendingGoalIsHome) {
                        true  -> add("Koti" to homeRoster)
                        false -> add("Vieras" to awayRoster)
                        null  -> Unit
                    }
                }
                else -> listOf("Koti" to homeRoster, "Vieras" to awayRoster)
            }

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for ((teamLabel, roster) in visibleTeams) {
                    val isHomeTeam = teamLabel == "Koti"
                    Text(
                        teamLabel,
                        color      = textColor.copy(alpha = 0.55f),
                        fontSize   = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    // Known players in a grid sized to columnsPerRow; unknown "?" button appended at the end
                    val playerButtonPadding = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 4.dp, vertical = 4.dp
                    )
                    val unknownAction: () -> Unit = {
                        when (selectionStep) {
                            GoalSelectionStep.SELECTING_SCORER ->
                                if (isHomeTeam) onUnknownHomeGoal() else onUnknownAwayGoal()
                            GoalSelectionStep.SELECTING_PASSER -> onNoPasser()
                            else -> Unit
                        }
                    }
                    // Combine players with a sentinel null to represent the unknown slot
                    val slots: List<Player?> = roster + listOf(null)
                    slots.chunked(columnsPerRow).forEach { rowSlots ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (slot in rowSlots) {
                                if (slot == null) {
                                    // ── Unknown player slot ───────────────────
                                    OutlinedButton(
                                        onClick        = unknownAction,
                                        modifier       = Modifier.width(62.dp),
                                        contentPadding = playerButtonPadding,
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                "?",
                                                fontSize   = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                color      = textColor.copy(alpha = 0.75f),
                                                maxLines   = 1
                                            )
                                            Text(
                                                "Tuntem.",
                                                fontSize = 8.sp,
                                                color    = textColor.copy(alpha = 0.75f),
                                                maxLines = 1
                                            )
                                        }
                                    }
                                } else {
                                    val isScorerSelected = selectionStep == GoalSelectionStep.SELECTING_PASSER &&
                                        slot.number == pendingScorer?.number
                                    FilledTonalButton(
                                        onClick  = {
                                            when (selectionStep) {
                                                GoalSelectionStep.SELECTING_SCORER -> onSelectScorer(slot, isHomeTeam)
                                                GoalSelectionStep.SELECTING_PASSER -> if (!isScorerSelected) onSelectPasser(slot)
                                                else                               -> Unit
                                            }
                                        },
                                        enabled        = !isScorerSelected,
                                        modifier       = Modifier.width(62.dp),
                                        contentPadding = playerButtonPadding,
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                "#${slot.number}",
                                                fontSize   = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines   = 1
                                            )
                                            Text(
                                                slot.name.split(" ").last(),
                                                fontSize = 8.sp,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ── Cancel — fixed at the bottom, always reachable ────────────────
            OutlinedButton(
                onClick  = onCancel,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Peruuta", color = textColor.copy(alpha = 0.7f), fontSize = 11.sp)
            }
        }
    }
}

// ── Manual penalty tracker chip ───────────────────────────────────────────────
//
// Single-step version of GoalTrackerChip above: tap a player (or the "?"
// unknown-player slot) and the penalty is recorded immediately — there is
// no second "passer" step, since a penalty only ever involves one player.
// Collapsed state doesn't apply here (the trigger button lives elsewhere,
// with the zoom controls) — this composable only ever renders expanded.

@Composable
private fun PenaltyTrackerChip(
    homeRoster: List<Player>,
    awayRoster: List<Player>,
    /** Called with the tapped player (null = unknown player) and whether they're on the home team. */
    onSelectPlayer: (Player?, Boolean) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgColor   = Color(0xDD000000)
    val textColor = Color.White

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .background(bgColor, RoundedCornerShape(10.dp))
            .padding(10.dp)
            .heightIn(max = 480.dp)
    ) {
        val slotWidth = 66.dp // 62dp button + 4dp spacing
        val columnsPerRow = (maxWidth / slotWidth).toInt().coerceIn(4, 10)

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Jaahy — valitse pelaaja", color = textColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for ((teamLabel, roster) in listOf("Koti" to homeRoster, "Vieras" to awayRoster)) {
                    val isHomeTeam = teamLabel == "Koti"
                    Text(
                        teamLabel,
                        color      = textColor.copy(alpha = 0.55f),
                        fontSize   = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    val playerButtonPadding = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 4.dp, vertical = 4.dp
                    )
                    // Combine players with a sentinel null to represent the unknown slot
                    val slots: List<Player?> = roster + listOf(null)
                    slots.chunked(columnsPerRow).forEach { rowSlots ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (slot in rowSlots) {
                                if (slot == null) {
                                    // ── Unknown player slot ───────────────────
                                    OutlinedButton(
                                        onClick        = { onSelectPlayer(null, isHomeTeam) },
                                        modifier       = Modifier.width(62.dp),
                                        contentPadding = playerButtonPadding,
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                "?",
                                                fontSize   = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                color      = textColor.copy(alpha = 0.75f),
                                                maxLines   = 1
                                            )
                                            Text(
                                                "Tuntem.",
                                                fontSize = 8.sp,
                                                color    = textColor.copy(alpha = 0.75f),
                                                maxLines = 1
                                            )
                                        }
                                    }
                                } else {
                                    FilledTonalButton(
                                        onClick        = { onSelectPlayer(slot, isHomeTeam) },
                                        modifier       = Modifier.width(62.dp),
                                        contentPadding = playerButtonPadding,
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                "#${slot.number}",
                                                fontSize   = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines   = 1
                                            )
                                            Text(
                                                slot.name.split(" ").last(),
                                                fontSize = 8.sp,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ── Cancel — fixed at the bottom, always reachable ────────────────
            OutlinedButton(
                onClick  = onCancel,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Peruuta", color = textColor.copy(alpha = 0.7f), fontSize = 11.sp)
            }
        }
    }
}

// ── Goal notification banner ──────────────────────────────────────────────────
//
// Shown for 30 s after a score change. Displays:
//   MAALI!
//   #7  Mäkinen  (#15 Virtanen)     ← assist in parentheses if available
//
// When Torneopal is disabled (manual score mode) the player line is omitted.

@Composable
private fun GoalBanner(
    goalEvent: GoalEvent?,
    /** Scoring side's short team name (e.g. "O2JKL") — see StreamingUiState.goalScoringTeamShortName. */
    scoringTeamShortName: String?,
    bgColor: Color,
    textColor: Color,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(bgColor, RoundedCornerShape(10.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(end = 32.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = if (scoringTeamShortName.isNullOrBlank()) "MAALI!" else "MAALI! $scoringTeamShortName",
                color = textColor,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            if (goalEvent != null) {
                val scorer = goalEvent.scorer
                val assist = goalEvent.assist
                val assistText = if (assist != null) "  (#${assist.number} ${assist.name})" else ""
                Text(
                    text = "#${scorer.number}  ${scorer.name}$assistText",
                    color = textColor,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        // Dismiss button (top-right corner)
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(32.dp).align(Alignment.TopEnd)
        ) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = textColor)
        }
    }
}

// Penalty ("jäähy") notification banner. Same layout convention as GoalBanner:
//   Jäähy O2JKL (2min (MRK), Mailarike)
//   #6  Hokkanen Oliver
//
// When Torneopal is disabled (manual score mode) this banner is never shown
// at all (see the trigger button's torneopalEnabled gate) since there's no
// event data to fetch, unlike GoalBanner which still supports a player-less
// manual mode.

@Composable
private fun PenaltyBanner(
    penaltyEvent: PenaltyEvent?,
    /** Penalized side's short team name (e.g. "O2JKL") — see StreamingUiState.penaltyTeamShortName. */
    penalizedTeamShortName: String?,
    bgColor: Color,
    textColor: Color,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(bgColor, RoundedCornerShape(10.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(end = 32.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            val header = "Jäähy" + (penalizedTeamShortName?.takeIf { it.isNotBlank() }?.let { " $it" } ?: "")
            val reason = penaltyEvent?.let {
                listOf(it.reasonCode, it.reasonText).filter { r -> r.isNotBlank() }.joinToString(", ")
            }.orEmpty()
            Text(
                text = if (reason.isBlank()) header else "$header ($reason)",
                color = textColor,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            if (penaltyEvent != null && penaltyEvent.player.name.isNotBlank()) {
                Text(
                    text = "#${penaltyEvent.player.number}  ${penaltyEvent.player.name}",
                    color = textColor,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        // Dismiss button (top-right corner)
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(32.dp).align(Alignment.TopEnd)
        ) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = textColor)
        }
    }
}

// ── Draggable scoreboard overlay ──────────────────────────────────────────────

@Composable
private fun DraggableScoreboardOverlay(
    game: Game,
    score: Score,
    expanded: Boolean,
    torneopalEnabled: Boolean,
    clockRunning: Boolean,
    roundDisplayVisible: Boolean,
    clockVisible: Boolean,
    /** See StreamingScreen's clockManuallyControllable — disables the play/pause button below without hiding it. */
    clockControlEnabled: Boolean,
    homeLogoUrl: String,
    awayLogoUrl: String,
    bgColor: Color,
    textColor: Color,
    containerWidthPx: Float,
    containerHeightPx: Float,
    onToggleExpanded: () -> Unit,
    onToggleClock: () -> Unit,
    onSetClockTime: (Int) -> Unit,
    /** Current erä length in minutes — prefills the erä-length edit dialog opened by tapping the erä display. */
    maxRoundTimeMinutes: Int,
    onSetMaxRoundTime: (Int) -> Unit,
    /** See StreamingUiState.showTotalGameClock — whether the clock text shows total game time instead of per-erä time. */
    showTotalGameClock: Boolean = false,
    onToggleTotalGameClock: () -> Unit = {},
    onIncrementPeriod: () -> Unit,
    onDecrementPeriod: () -> Unit,
    onIncrementHome: () -> Unit,
    onDecrementHome: () -> Unit,
    onIncrementAway: () -> Unit,
    onDecrementAway: () -> Unit,
    /** Called with normalised top-left coordinates (0..1) after each drag step. */
    onPositionChanged: (normX: Float, normY: Float) -> Unit = { _, _ -> },
    onEditHomeTeam: () -> Unit = {},
    onEditAwayTeam: () -> Unit = {},
    scoreClockBgColorHex: String = "",
    onEditScoreClockColor: () -> Unit = {},
) {
    val density = LocalDensity.current

    // Starting estimate only, used before the chip's first layout pass and
    // before the real collapsed width has ever been measured (see
    // lastCollapsedWidthPx below).
    val fallbackWidthPx  = with(density) { 220.dp.toPx() }
    val collapsedHeightPx = with(density) { 52.dp.toPx() }

    val defaultX = (containerWidthPx - fallbackWidthPx) / 2f
    val defaultY = with(density) { 4.dp.toPx() }

    var position by remember { mutableStateOf(Offset(defaultX, defaultY)) }

    // Real rendered size of the chip, updated by onGloballyPositioned below.
    // Both the drag clamp and the position itself are kept within this, so
    // the chip — and its close (×) button — can never be pushed off-screen.
    var chipWidthPx  by remember { mutableFloatStateOf(fallbackWidthPx) }
    var chipHeightPx by remember { mutableFloatStateOf(collapsedHeightPx) }

    // The COLLAPSED chip's own natural (wrap-content) width — measured only
    // while collapsed, so it always reflects what the collapsed pill
    // actually needs to show everything (logos, names, score, period,
    // clock) on one line without clipping. The expanded chip is then never
    // allowed to render narrower than this (see minWidth below), which in
    // practice keeps both states at the exact same width — the collapsed
    // row is normally the wider of the two (it's the only one that also
    // carries the period/clock text) — so opening/closing the chip changes
    // its height only, never its width or on-screen position, WITHOUT
    // hardcoding a guessed width that content could later outgrow.
    var lastCollapsedWidthPx by remember { mutableFloatStateOf(fallbackWidthPx) }

    fun clampToScreen(pos: Offset): Offset = Offset(
        x = pos.x.coerceIn(0f, (containerWidthPx - chipWidthPx).coerceAtLeast(0f)),
        y = pos.y.coerceIn(0f, (containerHeightPx - chipHeightPx).coerceAtLeast(0f))
    )

    // Re-clamp whenever the measured size changes (e.g. expanding/collapsing,
    // or a team name changing the chip's width) so a chip already sitting
    // near an edge doesn't get left hanging off-screen once it grows.
    LaunchedEffect(chipWidthPx, chipHeightPx, containerWidthPx, containerHeightPx) {
        val clamped = clampToScreen(position)
        if (clamped != position) {
            position = clamped
            onPositionChanged(clamped.x / containerWidthPx, clamped.y / containerHeightPx)
        }
    }

    Box(
        modifier = Modifier
            .offset { IntOffset(position.x.roundToInt(), position.y.roundToInt()) }
            .onGloballyPositioned { coordinates ->
                chipWidthPx  = coordinates.size.width.toFloat()
                chipHeightPx = coordinates.size.height.toFloat()
                if (!expanded) lastCollapsedWidthPx = chipWidthPx
            }
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    val newPos = clampToScreen(Offset(position.x + dragAmount.x, position.y + dragAmount.y))
                    position = newPos
                    // Notify the GL compositor so the stream scoreboard follows the drag.
                    onPositionChanged(
                        newPos.x / containerWidthPx,
                        newPos.y / containerHeightPx
                    )
                }
            }
    ) {
        if (expanded) {
            ExpandedScoreboardChip(
                homeShort           = game.homeTeam.shortName,
                awayShort           = game.awayTeam.shortName,
                score               = score,
                homeLogoUrl         = homeLogoUrl,
                awayLogoUrl         = awayLogoUrl,
                bgColor             = bgColor,
                textColor           = textColor,
                torneopalEnabled    = torneopalEnabled,
                clockRunning        = clockRunning,
                roundDisplayVisible = roundDisplayVisible,
                clockVisible        = clockVisible,
                clockControlEnabled = clockControlEnabled,
                minWidth            = with(density) { lastCollapsedWidthPx.toDp() },
                onCollapse          = onToggleExpanded,
                onToggleClock       = onToggleClock,
                onSetClockTime      = onSetClockTime,
                maxRoundTimeMinutes = maxRoundTimeMinutes,
                onSetMaxRoundTime   = onSetMaxRoundTime,
                showTotalGameClock  = showTotalGameClock,
                onToggleTotalGameClock = onToggleTotalGameClock,
                onIncrementPeriod   = onIncrementPeriod,
                onDecrementPeriod   = onDecrementPeriod,
                onIncrementHome     = onIncrementHome,
                onDecrementHome     = onDecrementHome,
                onIncrementAway     = onIncrementAway,
                onDecrementAway     = onDecrementAway,
                onEditHome          = onEditHomeTeam,
                onEditAway          = onEditAwayTeam,
                homeBgColorHex      = game.homeTeam.bgColorHex ?: "",
                awayBgColorHex      = game.awayTeam.bgColorHex ?: "",
                scoreClockBgColorHex = scoreClockBgColorHex,
                onEditScoreClockColor = onEditScoreClockColor,
            )
        } else {
            ScoreboardChip(
                homeShort           = game.homeTeam.shortName,
                awayShort           = game.awayTeam.shortName,
                score               = score,
                homeLogoUrl         = homeLogoUrl,
                awayLogoUrl         = awayLogoUrl,
                bgColor             = bgColor,
                textColor           = textColor,
                roundDisplayVisible = roundDisplayVisible,
                clockVisible        = clockVisible,
                showTotalGameClock  = showTotalGameClock,
                maxRoundTimeSeconds = maxRoundTimeMinutes * 60,
                homeBgColorHex      = game.homeTeam.bgColorHex ?: "",
                awayBgColorHex      = game.awayTeam.bgColorHex ?: "",
                scoreClockBgColorHex = scoreClockBgColorHex,
                onClick             = onToggleExpanded,
            )
        }
    }
}

// ── Collapsed scoreboard chip ─────────────────────────────────────────────────
//
// Shows: HOME  N – N  AWAY  |  Erä X  MM:SS

@Composable
private fun ScoreboardChip(
    homeShort: String,
    awayShort: String,
    score: Score,
    homeLogoUrl: String,
    awayLogoUrl: String,
    bgColor: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
    roundDisplayVisible: Boolean = true,
    clockVisible: Boolean = true,
    showTotalGameClock: Boolean = false,
    maxRoundTimeSeconds: Int = 1200,
    homeBgColorHex: String = "",
    awayBgColorHex: String = "",
    scoreClockBgColorHex: String = "",
    onClick: () -> Unit = {},
) {
    // Same four zones as the stream overlay (home | score | away |
    // period/clock) — each falls back to the overall [bgColor] when its own
    // color isn't set, so a scoreboard with no colors configured still looks
    // like a single flat pill, matching what already renders in the stream.
    val homeZoneColor  = parseHexColor(homeBgColorHex) ?: bgColor
    val awayZoneColor  = parseHexColor(awayBgColorHex) ?: bgColor
    val clockZoneColor = parseHexColor(scoreClockBgColorHex) ?: bgColor

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable { onClick() },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .background(homeZoneColor)
                .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TeamLogo(url = homeLogoUrl, description = homeShort)
            Text(homeShort, color = textColor, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            "${score.homeGoals} – ${score.awayGoals}",
            color      = textColor,
            fontSize   = 18.sp,
            fontWeight = FontWeight.Bold,
            modifier   = Modifier
                .background(clockZoneColor)
                .padding(horizontal = 6.dp, vertical = 6.dp)
        )
        Row(
            modifier = Modifier
                .background(awayZoneColor)
                .padding(start = 6.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(awayShort, color = textColor, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            TeamLogo(url = awayLogoUrl, description = awayShort)
        }

        Row(
            modifier = Modifier
                .background(clockZoneColor)
                .padding(start = 6.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (roundDisplayVisible || clockVisible) {
                // Thin vertical divider
                Box(modifier = Modifier.height(18.dp).width(1.dp).background(textColor.copy(alpha = 0.4f)))
                if (roundDisplayVisible) {
                    Text(
                        periodDisplayText(score.period),
                        color      = textColor,
                        fontSize   = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (clockVisible) {
                    Text(
                        formatClockUi(clockDisplaySeconds(score, showTotalGameClock, maxRoundTimeSeconds)),
                        color      = textColor.copy(alpha = 0.85f),
                        fontSize   = 12.sp,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                    )
                }
            }

            // Persistent chevron — makes it visually obvious the whole pill is
            // tappable to open the score/team editor, instead of the operator
            // having to guess and hunt for a tap target.
            Icon(
                Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = textColor.copy(alpha = 0.6f),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

// ── Team short-name + edit-icon tap target ────────────────────────────────────
//
// A visible pill (name + pencil) rather than a bare 20dp icon button, so it's
// both easier to spot and easier to hit — this is what "Muokkaa <team>" opens.
// Kept as its own click target, separate from the row it sits in, so a
// slightly-missed tap lands on empty row space (does nothing) rather than
// on some other action.

@Composable
private fun TeamNameEditTarget(
    shortName: String,
    textColor: Color,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(textColor.copy(alpha = 0.14f))
            .clickable(onClickLabel = contentDescription) { onClick() }
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            shortName,
            color      = textColor,
            fontSize   = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines   = 1,
            overflow   = TextOverflow.Ellipsis
        )
        Icon(
            Icons.Default.Edit,
            contentDescription = null,
            tint = textColor.copy(alpha = 0.75f),
            modifier = Modifier.size(13.dp)
        )
    }
}

// ── Expanded scoreboard chip ──────────────────────────────────────────────────
//
// Layout (Column):
//   Row 1: score row (same visual as collapsed chip)
//   Row 2: score +/- controls  (manual mode only)
//   Row 3: [−] Erä N [+]   [▶/⏸] MM:SS

@Composable
private fun ExpandedScoreboardChip(
    homeShort: String,
    awayShort: String,
    score: Score,
    homeLogoUrl: String,
    awayLogoUrl: String,
    bgColor: Color,
    textColor: Color,
    torneopalEnabled: Boolean,
    clockRunning: Boolean,
    modifier: Modifier = Modifier,
    roundDisplayVisible: Boolean = true,
    clockVisible: Boolean = true,
    /** See StreamingScreen's clockManuallyControllable — disables the play/pause button below without hiding it. */
    clockControlEnabled: Boolean = true,
    /** Never render narrower than this — see [DraggableScoreboardOverlay]. */
    minWidth: Dp = 0.dp,
    onCollapse: () -> Unit = {},
    onToggleClock: () -> Unit,
    onSetClockTime: (Int) -> Unit,
    /** Current erä length in minutes — prefills the erä-length edit dialog opened by tapping the erä display. */
    maxRoundTimeMinutes: Int = 20,
    onSetMaxRoundTime: (Int) -> Unit = {},
    /** See StreamingUiState.showTotalGameClock — whether the clock text shows total game time instead of per-erä time. */
    showTotalGameClock: Boolean = false,
    onToggleTotalGameClock: () -> Unit = {},
    onIncrementPeriod: () -> Unit,
    onDecrementPeriod: () -> Unit,
    onIncrementHome: () -> Unit,
    onDecrementHome: () -> Unit,
    onIncrementAway: () -> Unit,
    onDecrementAway: () -> Unit,
    onEditHome: () -> Unit = {},
    onEditAway: () -> Unit = {},
    homeBgColorHex: String = "",
    awayBgColorHex: String = "",
    scoreClockBgColorHex: String = "",
    onEditScoreClockColor: () -> Unit = {},
) {
    // Local state for the clock-edit dialog
    var showClockEdit  by remember { mutableStateOf(false) }
    var minutesInput   by remember { mutableStateOf("") }
    var secondsInput   by remember { mutableStateOf("") }
    var clockInputErr  by remember { mutableStateOf(false) }

    // Local state for the erä-length ("max round time") edit dialog —
    // opened by tapping the erä display, same tap-to-edit pattern as the
    // clock time below. Lets the operator change the period length (e.g.
    // to a short sudden-death overtime) without leaving the stream.
    var showMaxRoundEdit by remember { mutableStateOf(false) }
    var maxRoundInput    by remember { mutableStateOf("") }
    var maxRoundInputErr by remember { mutableStateOf(false) }

    fun confirmMaxRoundEdit() {
        val minutes = maxRoundInput.toIntOrNull()
        if (minutes == null || minutes < 1 || minutes > 90) { maxRoundInputErr = true; return }
        onSetMaxRoundTime(minutes)
        showMaxRoundEdit = false
    }

    // Confirm helper — combines separate minute/second fields, calls onSetClockTime
    fun confirmClockEdit() {
        val mm = minutesInput.toIntOrNull() ?: 0
        val ss = secondsInput.toIntOrNull()
        if (ss == null || ss > 59) { clockInputErr = true; return }
        onSetClockTime(mm * 60 + ss)
        showClockEdit = false
    }

    if (showClockEdit) {
        AlertDialog(
            onDismissRequest = { showClockEdit = false; clockInputErr = false },
            title   = { Text("Aseta peliaika") },
            text    = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment     = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value         = minutesInput,
                            onValueChange = { v ->
                                if (v.all(Char::isDigit) && v.length <= 3) {
                                    minutesInput  = v
                                    clockInputErr = false
                                }
                            },
                            label       = { Text("Min") },
                            singleLine  = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction    = ImeAction.Next
                            ),
                            // Clear the pre-filled current time as soon as this
                            // field is tapped, so entering a new value never
                            // requires deleting the old one first.
                            modifier = Modifier
                                .weight(1f)
                                .onFocusChanged { if (it.isFocused) minutesInput = "" }
                        )
                        Text(
                            ":",
                            style    = androidx.compose.material3.MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                        OutlinedTextField(
                            value         = secondsInput,
                            onValueChange = { v ->
                                if (v.all(Char::isDigit) && v.length <= 2) {
                                    secondsInput  = v
                                    clockInputErr = false
                                }
                            },
                            label       = { Text("Sek") },
                            singleLine  = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction    = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = { confirmClockEdit() }),
                            // Same clear-on-focus behavior as the minutes field above.
                            modifier = Modifier
                                .weight(1f)
                                .onFocusChanged { if (it.isFocused) secondsInput = "" }
                        )
                    }
                    if (clockInputErr) {
                        Text(
                            "Sekunnit 0–59",
                            color  = androidx.compose.material3.MaterialTheme.colorScheme.error,
                            style  = androidx.compose.material3.MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = { confirmClockEdit() }) { Text("Aseta") }
            },
            dismissButton = {
                TextButton(onClick = { showClockEdit = false; clockInputErr = false }) { Text("Peruuta") }
            }
        )
    }

    if (showMaxRoundEdit) {
        AlertDialog(
            onDismissRequest = { showMaxRoundEdit = false; maxRoundInputErr = false },
            title   = { Text("Aseta erän pituus") },
            text    = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        value           = maxRoundInput,
                        onValueChange   = { v ->
                            if (v.all(Char::isDigit) && v.length <= 2) {
                                maxRoundInput    = v
                                maxRoundInputErr = false
                            }
                        },
                        label           = { Text("Min") },
                        singleLine      = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction    = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { confirmMaxRoundEdit() }),
                        // Clear the pre-filled current length as soon as this
                        // field is tapped, same as the clock-edit fields above.
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { if (it.isFocused) maxRoundInput = "" }
                    )
                    if (maxRoundInputErr) {
                        Text(
                            "Minuutit 1–90",
                            color  = androidx.compose.material3.MaterialTheme.colorScheme.error,
                            style  = androidx.compose.material3.MaterialTheme.typography.bodySmall
                        )
                    }
                    Text(
                        "Vaikuttaa kellon automaattiseen pysäytykseen — ei muuta jo kulunutta aikaa tai erän numeroa.",
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(onClick = { confirmMaxRoundEdit() }) { Text("Aseta") }
            },
            dismissButton = {
                TextButton(onClick = { showMaxRoundEdit = false; maxRoundInputErr = false }) { Text("Peruuta") }
            }
        )
    }

    Column(
        modifier = modifier
            .widthIn(min = minWidth)
            .background(bgColor, RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Row 1 — score display, team-name editors, and an explicit close
        // button. This used to close the whole board on a tap ANYWHERE in the
        // row, which meant a slightly-missed tap on the away-team edit icon
        // (squeezed between the score and the away name) closed the board
        // instead of opening the editor — home worked because it sits in
        // more open space near the logo. Closing now has its own clearly
        // sized button instead of being the fallback for every stray tap.
        Row(
            modifier = Modifier
                .padding(bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val homeZonePillColor = parseHexColor(homeBgColorHex) ?: Color.Transparent
            val awayZonePillColor = parseHexColor(awayBgColorHex) ?: Color.Transparent
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(homeZonePillColor)
                    .padding(horizontal = 2.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TeamLogo(url = homeLogoUrl, description = homeShort)
                TeamNameEditTarget(
                    shortName          = homeShort,
                    textColor          = textColor,
                    contentDescription = "Muokkaa kotijoukkuetta",
                    onClick            = onEditHome,
                )
            }
            val scoreZonePillColor = parseHexColor(scoreClockBgColorHex) ?: textColor.copy(alpha = 0.15f)
            Text(
                "${score.homeGoals} – ${score.awayGoals}",
                color      = textColor,
                fontSize   = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier   = Modifier
                    .background(scoreZonePillColor, RoundedCornerShape(4.dp))
                    .clickable(onClickLabel = "Muokkaa tuloksen ja kellon taustaväriä") { onEditScoreClockColor() }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(awayZonePillColor)
                    .padding(horizontal = 2.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TeamNameEditTarget(
                    shortName          = awayShort,
                    textColor          = textColor,
                    contentDescription = "Muokkaa vierasjoukkuetta",
                    onClick            = onEditAway,
                )
                TeamLogo(url = awayLogoUrl, description = awayShort)
            }
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = onCollapse, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "Pienennä tulostaulu",
                    tint = textColor.copy(alpha = 0.7f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Row 2 — score adjust controls (manual mode only). No fixed/fillMax
        // width here — a fixed or fillMaxWidth modifier would force this row
        // (and therefore the whole chip, since the Column has no width cap of
        // its own beyond minWidth) wider than the content actually needs,
        // which is exactly the "chip changes width" bug this screen must not
        // have. spacedBy just puts a fixed gap between the two columns and
        // lets the row hug its own content instead.
        if (!torneopalEnabled) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(32.dp),
                verticalAlignment     = Alignment.CenterVertically
            ) {
                ScoreAdjustColumn(
                    homeShort, homeLogoUrl, score.homeGoals, textColor, onIncrementHome, onDecrementHome
                )
                ScoreAdjustColumn(
                    awayShort, awayLogoUrl, score.awayGoals, textColor, onIncrementAway, onDecrementAway
                )
            }
        }

        // Row 3a — period controls (own row, only when roundDisplayVisible)
        if (roundDisplayVisible) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment     = Alignment.CenterVertically
            ) {
                // Tappable — opens the erä-length ("max round time") edit
                // dialog, same tap-to-edit affordance (background pill) as
                // the clock time below. Available regardless of torneopalEnabled
                // — it only changes local auto-stop/rollover behavior, not
                // anything Torneopal-synced.
                val periodTextModifier = Modifier
                    .background(textColor.copy(alpha = 0.15f), RoundedCornerShape(4.dp))
                    .clickable(onClickLabel = "Muokkaa erän pituutta") {
                        maxRoundInput    = maxRoundTimeMinutes.toString()
                        maxRoundInputErr = false
                        showMaxRoundEdit = true
                    }
                    .padding(horizontal = 4.dp, vertical = 1.dp)
                if (!torneopalEnabled) {
                    FilledTonalIconButton(onClick = onDecrementPeriod, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Remove, contentDescription = "Edellinen erä", modifier = Modifier.size(14.dp))
                    }
                    Text(
                        periodDisplayText(score.period),
                        color      = textColor,
                        fontSize   = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier   = periodTextModifier
                    )
                    FilledTonalIconButton(onClick = onIncrementPeriod, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Add, contentDescription = "Seuraava erä", modifier = Modifier.size(14.dp))
                    }
                } else {
                    Text(
                        periodDisplayText(score.period),
                        color      = textColor,
                        fontSize   = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier   = periodTextModifier
                    )
                }
            }
        }

        // Row 3b — clock controls (own row, only when clockVisible)
        if (clockVisible) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment     = Alignment.CenterVertically
            ) {
                // Play/pause button — disabled while Torneopal is driving
                // the clock automatically (see clockControlEnabled).
                FilledTonalIconButton(
                    onClick  = onToggleClock,
                    enabled  = clockControlEnabled,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        if (clockRunning) Icons.Default.Pause else Icons.Filled.PlayIcon,
                        contentDescription = if (clockRunning) "Pysäytä kello" else "Käynnistä kello",
                        modifier = Modifier.size(18.dp)
                    )
                }
                // Tappable time — tap to open the manual-edit dialog. Always
                // seeded/edited in real per-erä time (score.gameTimeSeconds)
                // regardless of showTotalGameClock — only the displayed text
                // (clockDisplaySeconds) changes with that setting.
                Text(
                    formatClockUi(clockDisplaySeconds(score, showTotalGameClock, maxRoundTimeMinutes * 60)),
                    color      = if (clockRunning) textColor else textColor.copy(alpha = 0.7f),
                    fontSize   = 18.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    modifier   = Modifier
                        .background(textColor.copy(alpha = 0.15f), RoundedCornerShape(4.dp))
                        .clickable {
                            minutesInput  = (score.gameTimeSeconds / 60).toString()
                            secondsInput  = (score.gameTimeSeconds % 60).toString().padStart(2, '0')
                            clockInputErr = false
                            showClockEdit = true
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
                // Total vs per-erä display toggle — live during streaming,
                // affects only what's rendered here and on the broadcast
                // overlay (see StreamingUiState.showTotalGameClock).
                FilledTonalIconButton(
                    onClick  = onToggleTotalGameClock,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        Icons.Default.SwapHoriz,
                        contentDescription = if (showTotalGameClock) "Näytä erän aika" else "Näytä kokonaisaika",
                        modifier = Modifier.size(18.dp)
                    )
                }
                // Reset clock to 0:00
                FilledTonalIconButton(
                    onClick  = { onSetClockTime(0) },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        Icons.Default.Replay,
                        contentDescription = "Nollaa kello",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ScoreAdjustColumn(
    teamShort: String,
    logoUrl: String,
    goals: Int,
    textColor: Color,
    onIncrement: () -> Unit,
    onDecrement: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        TeamLogo(url = logoUrl, description = teamShort, size = 28.dp)
        Text(teamShort, color = textColor, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        FilledTonalIconButton(onClick = onIncrement, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Default.Add, contentDescription = "Lisää maali: $teamShort", modifier = Modifier.size(16.dp))
        }
        FilledTonalIconButton(onClick = onDecrement, enabled = goals > 0, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Default.Remove, contentDescription = "Vähennä maali: $teamShort", modifier = Modifier.size(16.dp))
        }
    }
}

// ── Scoreboard display helpers ────────────────────────────────────────────────

private fun periodDisplayText(period: Period): String = when (period) {
    is Period.InProgress   -> "Erä ${period.number}"
    is Period.Intermission -> "Tauko"
    is Period.Finished     -> "Loppu"
    is Period.NotStarted   -> "Erä 1"   // default so label is visible from the start
}

/**
 * [Score.gameTimeSeconds] is always per-erä elapsed time (0..maxRoundTimeSeconds)
 * — see [com.example.salibandystreamingapp.infrastructure.torneopal.TorneopalMapper].
 * When [showTotalGameClock] is on, add back the time from every completed
 * prior erä so the operator's on-screen clock shows the same cumulative
 * total Torneopal itself reports. Display-only: never used to seed the
 * manual clock-edit dialog or +/- controls, which keep working against the
 * real per-erä value regardless of this setting.
 */
private fun clockDisplaySeconds(score: Score, showTotalGameClock: Boolean, maxRoundTimeSeconds: Int): Int {
    if (!showTotalGameClock) return score.gameTimeSeconds
    val periodNumber = (score.period as? Period.InProgress)?.number ?: 1
    return score.gameTimeSeconds + (periodNumber - 1).coerceAtLeast(0) * maxRoundTimeSeconds
}

private fun formatClockUi(totalSeconds: Int): String {
    val s = totalSeconds.coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/**
 * Parse a user-typed clock string into total seconds.
 * Accepts: "5:30", "05:30", "12:00", "0:05".
 * Returns null if the format is invalid.
 */
private fun parseClockInput(input: String): Int? {
    val trimmed = input.trim()
    val colonIdx = trimmed.indexOf(':')
    if (colonIdx < 1) return null           // must have at least one digit before ':'
    val minutesPart = trimmed.substring(0, colonIdx).toIntOrNull() ?: return null
    val secondsPart = trimmed.substring(colonIdx + 1).toIntOrNull() ?: return null
    if (secondsPart !in 0..59) return null   // seconds must be 0-59
    if (minutesPart < 0) return null
    return minutesPart * 60 + secondsPart
}

// ── Team logo (optional — hidden when URL is blank) ───────────────────────────

@Composable
private fun TeamLogo(
    url: String,
    description: String,
    size: androidx.compose.ui.unit.Dp = 28.dp,
) {
    if (url.isBlank()) return

    // Keyed by url + attempt: a genuinely broken URL/URI still falls back to
    // the initial-letter circle, but a transient failure (SAF permission not
    // yet warmed up right after the stream starts, a brief network hiccup)
    // now gets one retry a couple of seconds later instead of being stuck
    // showing the fallback forever — this is why reopening the team editor
    // used to "fix" a logo that failed to load at stream start: it created a
    // fresh AsyncImage instance, which retried by accident. Now it retries
    // on its own.
    var attempt    by remember(url) { mutableStateOf(0) }
    var loadFailed by remember(url, attempt) { mutableStateOf(false) }

    LaunchedEffect(loadFailed, attempt) {
        if (loadFailed && attempt < 3) {
            kotlinx.coroutines.delay(2000L)
            attempt += 1
        }
    }

    if (loadFailed) {
        Box(
            modifier = Modifier.size(size).clip(CircleShape).background(Color.White.copy(alpha = 0.25f)),
            contentAlignment = Alignment.Center
        ) {
            Text(description.firstOrNull()?.toString() ?: "?", color = Color.White, fontSize = (size.value * 0.45f).sp, fontWeight = FontWeight.Bold)
        }
    } else {
        AsyncImage(
            model = url,
            contentDescription = "$description logo",
            contentScale = ContentScale.Fit,
            onError = { state ->
                // Logged (not just swallowed) so a real failure reason —
                // malformed URL, 404, unreachable host, wrong content type —
                // shows up in Logcat instead of just silently falling back to
                // the initial-letter circle with no way to tell why.
                Log.w(
                    "TeamLogo",
                    "Failed to load logo for \"$description\" from \"$url\" (attempt $attempt): ${state.result.throwable.message}",
                    state.result.throwable
                )
                loadFailed = true
            },
            modifier = Modifier.size(size).clip(RoundedCornerShape(3.dp))
        )
    }
}

// ── Camera preview ────────────────────────────────────────────────────────────

@Composable
private fun CameraPreview(
    modifier: Modifier = Modifier,
    onSurfaceReady: (android.view.Surface) -> Unit,
    onSurfaceDestroyed: () -> Unit
) {
    val callback = remember {
        object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) { onSurfaceReady(holder.surface) }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
            override fun surfaceDestroyed(holder: SurfaceHolder) { onSurfaceDestroyed() }
        }
    }
    AndroidView(modifier = modifier, factory = { context ->
        SurfaceView(context).apply { holder.addCallback(callback) }
    })
    DisposableEffect(Unit) { onDispose { onSurfaceDestroyed() } }
}

// ── Helpers ───────────────────────────────────────────────────────────────────

// ── Zoom controls widget ──────────────────────────────────────────────────────

/**
 * Vertical column with a + button, current zoom label, and − button.
 * Semi-transparent so it doesn't occlude too much of the preview.
 */
@Composable
private fun ZoomControls(
    zoomRatio: Float,
    maxZoomRatio: Float,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(Color(0x88000000), RoundedCornerShape(24.dp))
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // Zoom in (+)
        FilledTonalIconButton(
            onClick  = onZoomIn,
            enabled  = zoomRatio < maxZoomRatio,
            modifier = Modifier.size(40.dp)
        ) {
            Icon(Icons.Default.Add, contentDescription = "Zoom in", tint = Color.White)
        }

        // Zoom level label e.g. "2.0×"
        Text(
            text  = "${"%.1f".format(zoomRatio)}×",
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )

        // Zoom out (−)
        FilledTonalIconButton(
            onClick  = onZoomOut,
            enabled  = zoomRatio > 1.0f,
            modifier = Modifier.size(40.dp)
        ) {
            Icon(Icons.Default.Remove, contentDescription = "Zoom out", tint = Color.White)
        }
    }
}

/**
 * Lets the operator pick which camera feeds the stream — the phone's back
 * or front lens, or a connected external USB camera — at any time,
 * including mid-stream (see StreamingViewModel.switchCameraSource).
 * Mirrors the four-way camera choice on the Settings screen, but inline on
 * the streaming screen itself so switching never requires navigating away
 * (and tearing down the live preview Surface to do it).
 */
@Composable
private fun CameraPickerPanel(
    currentSource: CameraSource,
    availableCameras: List<CameraOption>,
    onSelect: (CameraSource) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgColor   = Color(0xDD000000)
    val textColor = Color.White
    val externalDetected = availableCameras.any { it.source == CameraSource.EXTERNAL }

    Column(
        modifier = modifier
            .widthIn(max = 220.dp)
            .background(bgColor, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Camera", color = textColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            IconButton(onClick = onClose, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Close", tint = textColor)
            }
        }

        CameraSourceOptionRow("Automatic", CameraSource.AUTO, currentSource, onSelect)
        CameraSourceOptionRow("Back camera", CameraSource.BUILT_IN_BACK, currentSource, onSelect)
        CameraSourceOptionRow("Front camera", CameraSource.BUILT_IN_FRONT, currentSource, onSelect)
        CameraSourceOptionRow("External (USB)", CameraSource.EXTERNAL, currentSource, onSelect)

        Text(
            text = if (externalDetected) "✓ External camera detected" else "No external camera detected right now",
            color = if (externalDetected) Color(0xFF4CAF50) else textColor.copy(alpha = 0.6f),
            fontSize = 10.sp,
        )
    }
}

@Composable
private fun CameraSourceOptionRow(
    label: String,
    source: CameraSource,
    currentSource: CameraSource,
    onSelect: (CameraSource) -> Unit,
) {
    val selected = source == currentSource
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) Color(0x33FFFFFF) else Color.Transparent)
            .clickable(enabled = !selected) { onSelect(source) }
            .padding(vertical = 6.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (selected) {
            Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
        } else {
            Spacer(Modifier.size(16.dp))
        }
        Text(
            label,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

/**
 * Replay button shown in the top-right of the streaming screen.
 *
 * - Hidden (greyed out) when the stream is not yet live.
 * - Shows a circular progress ring while a replay is playing back.
 * - Toggle button: tapping while idle starts a fresh instant replay; tapping
 *   again while [replayJobActive] — a single clip OR an in-progress "play
 *   all"/"play period" queue, including the brief gaps between its clips —
 *   stops it and returns to live immediately instead of waiting it out. See
 *   [StreamingViewModel.onReplayButtonPressed].
 * - While a delayed goal replay is waiting to start ([replayStartsInSeconds]
 *   non-null), shows the countdown instead of the icon; tapping cancels it.
 */
@Composable
private fun ReplayButton(
    isLive: Boolean,
    isReplaying: Boolean,
    replayJobActive: Boolean,
    replayStartsInSeconds: Int?,
    progress: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.size(48.dp),
        contentAlignment = Alignment.Center
    ) {
        // Circular progress ring visible while THIS clip's packets are sending.
        if (isReplaying) {
            CircularProgressIndicator(
                progress    = { progress },
                modifier    = Modifier.size(40.dp),
                color       = Color(0xFFFF9800),
                strokeWidth = 3.dp,
            )
        }
        IconButton(
            // Stays enabled during replay/queue playback — that's what lets a
            // second tap stop it and return to live rather than being a no-op.
            onClick  = onClick,
            enabled  = isLive,
            modifier = Modifier.size(40.dp)
        ) {
            if (replayStartsInSeconds != null) {
                Text(
                    text       = replayStartsInSeconds.toString(),
                    color      = Color(0xFFFF9800),
                    fontWeight = FontWeight.Bold,
                    fontSize   = 18.sp,
                    modifier   = Modifier.semantics {
                        contentDescription = "Replay starts in $replayStartsInSeconds seconds, tap to cancel"
                    }
                )
            } else {
                Icon(
                    imageVector        = Icons.Default.Replay,
                    contentDescription = if (replayJobActive) "Stop replay and return to live" else "Instant replay",
                    tint               = when {
                        replayJobActive -> Color(0xFFFF9800)
                        isLive          -> Color.White
                        else            -> Color.White.copy(alpha = 0.3f)
                    },
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

/**
 * Advertisement show/hide toggle, styled to match [ReplayButton] — a small
 * icon button in the top bar instead of the old full-width bottom-bar button
 * that covered too much of the video preview.
 */
@Composable
private fun AdToggleButton(
    adVisible: Boolean,
    adLoading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.size(48.dp),
        contentAlignment = Alignment.Center
    ) {
        if (adLoading) {
            CircularProgressIndicator(
                modifier    = Modifier.size(40.dp),
                color       = Color(0xFF2196F3),
                strokeWidth = 3.dp,
            )
        }
        IconButton(
            onClick  = onClick,
            enabled  = !adLoading,
            modifier = Modifier.size(40.dp)
        ) {
            if (adVisible) {
                Icon(
                    imageVector        = Icons.Default.Close,
                    contentDescription = "Hide advertisement",
                    tint               = Color(0xFFFF9800),
                    modifier           = Modifier.size(24.dp)
                )
            } else {
                Text(
                    text  = "Ad",
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun StreamStatusDot(status: StreamStatus) {
    val color = when (status) {
        is StreamStatus.Live       -> Color(0xFF4CAF50)
        is StreamStatus.Connecting -> Color(0xFFFF9800)
        is StreamStatus.Error      -> Color(0xFFE53935)
        else                       -> Color.Gray
    }
    Box(modifier = Modifier.padding(end = 12.dp).size(12.dp).background(color, CircleShape))
}

private fun streamStatusText(status: StreamStatus): String = when (status) {
    is StreamStatus.Idle       -> "Ready to stream"
    is StreamStatus.Connecting -> "Connecting to YouTube…"
    is StreamStatus.Live       -> "● LIVE"
    is StreamStatus.Error      -> "Connection lost — reconnecting… (${status.message})"
    is StreamStatus.Stopped    -> "Stream stopped"
}
