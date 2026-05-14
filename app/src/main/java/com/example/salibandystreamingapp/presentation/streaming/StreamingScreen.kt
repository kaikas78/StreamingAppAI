package com.example.salibandystreamingapp.presentation.streaming

import android.Manifest
import android.content.pm.PackageManager
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.core.content.ContextCompat
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.example.salibandystreamingapp.domain.model.Advertisement
import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.GoalEvent
import com.example.salibandystreamingapp.domain.model.Score
import com.example.salibandystreamingapp.domain.model.StreamStatus
import com.example.salibandystreamingapp.presentation.settings.parseHexColor
import kotlin.math.roundToInt

private val STREAMING_PERMISSIONS = arrayOf(
    Manifest.permission.CAMERA,
    Manifest.permission.RECORD_AUDIO,
)

@Composable
fun StreamingScreen(
    game: Game,
    onNavigateBack: () -> Unit,
    onNavigateToOverlaySettings: () -> Unit,
    viewModel: StreamingViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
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

    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {

        // ── Layer 1: full-screen camera ──────────────────────────────────────
        // NOTE: only camera frames + the OpenGL scoreboard/ad overlays reach YouTube.
        // Everything in layers 2–5 is phone-screen-only.
        CameraPreview(
            modifier = Modifier.fillMaxSize(),
            onSurfaceReady = viewModel::startCameraPreview,
            onSurfaceDestroyed = viewModel::stopCameraPreview
        )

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
            IconButton(onClick = onNavigateBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text(
                text = "${game.homeTeam.shortName}  vs  ${game.awayTeam.shortName}",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            StreamStatusDot(status = uiState.streamStatus)
            IconButton(onClick = onNavigateToOverlaySettings) {
                Icon(Icons.Default.Settings, contentDescription = "Overlay settings", tint = Color.White)
            }
        }

        // ── Layer 4: draggable scoreboard overlay ────────────────────────────
        uiState.currentScore?.let { score ->
            DraggableScoreboardOverlay(
                game               = game,
                score              = score,
                expanded           = uiState.scoreboardExpanded,
                torneopalEnabled   = uiState.torneopalEnabled,
                homeLogoUrl        = uiState.homeTeamLogoUrl,
                awayLogoUrl        = uiState.awayTeamLogoUrl,
                bgColor            = parseHexColor(uiState.scoreboardBgColor) ?: Color(0xCC000000),
                textColor          = parseHexColor(uiState.scoreboardTextColor) ?: Color.White,
                containerWidthPx   = constraints.maxWidth.toFloat(),
                containerHeightPx  = constraints.maxHeight.toFloat(),
                onToggleExpanded   = viewModel::toggleScoreboardExpanded,
                onIncrementHome    = viewModel::incrementHomeScore,
                onDecrementHome    = viewModel::decrementHomeScore,
                onIncrementAway    = viewModel::incrementAwayScore,
                onDecrementAway    = viewModel::decrementAwayScore,
                onPositionChanged  = viewModel::onScoreboardMoved,
            )
        }

        // ── Layer 5: goal notification banner (phone screen only) ───────────
        if (uiState.goalBannerVisible) {
            GoalBanner(
                goalEvent  = uiState.lastGoalEvent,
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

        // ── Layer 6: bottom stream controls (phone screen only) ──────────────
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Color(0xAA000000))
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Stream start/stop button
            when (uiState.streamStatus) {
                is StreamStatus.Idle, is StreamStatus.Stopped, is StreamStatus.Error -> {
                    Button(
                        onClick = { viewModel.startStream() },
                        enabled = !uiState.isLoading,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE53935)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (uiState.isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Text("  Go Live")
                        }
                    }
                }
                is StreamStatus.Connecting, is StreamStatus.Live -> {
                    Button(onClick = { viewModel.stopStream() }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Stop, contentDescription = null)
                        Text("  Stop Stream")
                    }
                }
            }

            // Advertisement activation row (only shown when ads are configured)
            if (uiState.availableAds.isNotEmpty()) {
                AdControlRow(
                    ads        = uiState.availableAds,
                    selectedAd = uiState.selectedAd,
                    adVisible  = uiState.adVisible,
                    adLoading  = uiState.adLoading,
                    onToggle   = viewModel::toggleAdVisibility,
                    onSelectAd = viewModel::selectAd,
                )
            }

            Text(
                text = streamStatusText(uiState.streamStatus),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.8f)
            )
        }

        // ── Snackbar ─────────────────────────────────────────────────────────
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
        )
    }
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
                model = ad.imageUrl,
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

// ── Ad control row in the bottom bar ─────────────────────────────────────────
//
// Layout:
//   • Single ad  →  [    Show Ad / Hide Ad    ]  (full width)
//   • Multi ads  →  [  ← ad name →  ] [ Show / Hide ]  (50/50)
//
// The selected ad stays selected even when hidden, so one tap re-shows it.

@Composable
private fun AdControlRow(
    ads: List<Advertisement>,
    selectedAd: Advertisement?,
    adVisible: Boolean,
    adLoading: Boolean,
    onToggle: () -> Unit,
    onSelectAd: (Advertisement) -> Unit,
) {
    val multipleAds = ads.size > 1

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // ── Ad selector chip (multi-ad only) ─────────────────────────────
        // Tapping cycles to the next ad without changing visibility.
        if (multipleAds && selectedAd != null) {
            val nextAd = ads[(ads.indexOf(selectedAd) + 1) % ads.size]
            OutlinedButton(
                onClick = { onSelectAd(nextAd) },
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = selectedAd.name,
                    color = Color.White,
                    maxLines = 1,
                )
            }
        }

        // ── Show / Hide toggle button ─────────────────────────────────────
        FilledTonalButton(
            onClick = onToggle,
            enabled = !adLoading,
            modifier = if (multipleAds) Modifier.weight(1f) else Modifier.fillMaxWidth()
        ) {
            when {
                adLoading -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Loading…", color = Color.White)
                }
                adVisible -> {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Hide Ad", color = Color.White)
                }
                else -> {
                    Text("Show Ad", color = Color.White)
                }
            }
        }
    }
}

// ── Goal notification banner ──────────────────────────────────────────────────
//
// Shown for 30 s after a score change. Displays:
//   GOAL!
//   #7  Mäkinen  (#15 Virtanen)     ← assist in parentheses if available
//
// When Torneopal is disabled (manual score mode) the player line is omitted.

@Composable
private fun GoalBanner(
    goalEvent: GoalEvent?,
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
                text = "GOAL!",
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

// ── Draggable scoreboard overlay ──────────────────────────────────────────────

@Composable
private fun DraggableScoreboardOverlay(
    game: Game,
    score: Score,
    expanded: Boolean,
    torneopalEnabled: Boolean,
    homeLogoUrl: String,
    awayLogoUrl: String,
    bgColor: Color,
    textColor: Color,
    containerWidthPx: Float,
    containerHeightPx: Float,
    onToggleExpanded: () -> Unit,
    onIncrementHome: () -> Unit,
    onDecrementHome: () -> Unit,
    onIncrementAway: () -> Unit,
    onDecrementAway: () -> Unit,
    /** Called with normalised top-left coordinates (0..1) after each drag step. */
    onPositionChanged: (normX: Float, normY: Float) -> Unit = { _, _ -> },
) {
    val density = LocalDensity.current

    val overlayWidthPx  = with(density) { 220.dp.toPx() }
    val overlayHeightPx = with(density) { 52.dp.toPx() }

    val defaultX = (containerWidthPx - overlayWidthPx) / 2f
    val defaultY = with(density) { 4.dp.toPx() }

    var position by remember { mutableStateOf(Offset(defaultX, defaultY)) }

    Box(
        modifier = Modifier
            .offset { IntOffset(position.x.roundToInt(), position.y.roundToInt()) }
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    val newPos = Offset(
                        x = (position.x + dragAmount.x).coerceIn(0f, containerWidthPx - overlayWidthPx),
                        y = (position.y + dragAmount.y).coerceIn(0f, containerHeightPx - overlayHeightPx)
                    )
                    position = newPos
                    // Notify the GL compositor so the stream scoreboard follows the drag.
                    onPositionChanged(
                        newPos.x / containerWidthPx,
                        newPos.y / containerHeightPx
                    )
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { onToggleExpanded() }
            }
    ) {
        if (expanded && !torneopalEnabled) {
            ExpandedScoreboardChip(
                homeShort       = game.homeTeam.shortName,
                awayShort       = game.awayTeam.shortName,
                score           = score,
                homeLogoUrl     = homeLogoUrl,
                awayLogoUrl     = awayLogoUrl,
                bgColor         = bgColor,
                textColor       = textColor,
                onIncrementHome = onIncrementHome,
                onDecrementHome = onDecrementHome,
                onIncrementAway = onIncrementAway,
                onDecrementAway = onDecrementAway,
            )
        } else {
            ScoreboardChip(
                homeShort   = game.homeTeam.shortName,
                awayShort   = game.awayTeam.shortName,
                score       = score,
                homeLogoUrl = homeLogoUrl,
                awayLogoUrl = awayLogoUrl,
                bgColor     = bgColor,
                textColor   = textColor,
            )
        }
    }
}

// ── Collapsed scoreboard chip ─────────────────────────────────────────────────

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
) {
    Row(
        modifier = modifier
            .background(bgColor, RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TeamLogo(url = homeLogoUrl, description = homeShort)
        Text(homeShort, color = textColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Text("${score.homeGoals} - ${score.awayGoals}", color = textColor, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(awayShort, color = textColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        TeamLogo(url = awayLogoUrl, description = awayShort)
    }
}

// ── Expanded scoreboard chip with inline +/− controls ────────────────────────

@Composable
private fun ExpandedScoreboardChip(
    homeShort: String,
    awayShort: String,
    score: Score,
    homeLogoUrl: String,
    awayLogoUrl: String,
    bgColor: Color,
    textColor: Color,
    onIncrementHome: () -> Unit,
    onDecrementHome: () -> Unit,
    onIncrementAway: () -> Unit,
    onDecrementAway: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .background(bgColor, RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ScoreAdjustColumn(homeShort, homeLogoUrl, score.homeGoals, textColor, onIncrementHome, onDecrementHome)
        Spacer(Modifier.width(4.dp))
        Text("${score.homeGoals} - ${score.awayGoals}", color = textColor, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.width(4.dp))
        ScoreAdjustColumn(awayShort, awayLogoUrl, score.awayGoals, textColor, onIncrementAway, onDecrementAway)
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
            Icon(Icons.Default.Add, contentDescription = "Increase $teamShort score", modifier = Modifier.size(16.dp))
        }
        FilledTonalIconButton(onClick = onDecrement, enabled = goals > 0, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Default.Remove, contentDescription = "Decrease $teamShort score", modifier = Modifier.size(16.dp))
        }
    }
}

// ── Team logo (optional — hidden when URL is blank) ───────────────────────────

@Composable
private fun TeamLogo(
    url: String,
    description: String,
    size: androidx.compose.ui.unit.Dp = 28.dp,
) {
    if (url.isBlank()) return

    var loadFailed by remember(url) { mutableStateOf(false) }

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
            onError = { loadFailed = true },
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
    is StreamStatus.Connecting -> "Connecting to YouTube..."
    is StreamStatus.Live       -> "● LIVE"
    is StreamStatus.Error      -> "Error (retry ${status.retryCount}): ${status.message}"
    is StreamStatus.Stopped    -> "Stream stopped"
}
