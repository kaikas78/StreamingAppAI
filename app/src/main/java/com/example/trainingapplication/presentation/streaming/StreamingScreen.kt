package com.example.trainingapplication.presentation.streaming

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.trainingapplication.domain.model.Game
import com.example.trainingapplication.domain.model.Score
import com.example.trainingapplication.domain.model.StreamStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StreamingScreen(
    game: Game,
    onNavigateBack: () -> Unit,
    onNavigateToOverlaySettings: () -> Unit,
    viewModel: StreamingViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(game) { viewModel.setGame(game) }

    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("${game.homeTeam.shortName}  vs  ${game.awayTeam.shortName}") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    StreamStatusDot(status = uiState.streamStatus)
                    IconButton(onClick = onNavigateToOverlaySettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Overlay settings")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {

            // ── Camera preview ──────────────────────────────────────────────
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Color.Black)
            ) {
                CameraPreview(
                    modifier = Modifier.fillMaxSize(),
                    onSurfaceReady = viewModel::startCameraPreview,
                    onSurfaceDestroyed = viewModel::stopCameraPreview
                )

                // Scoreboard overlay (bottom-left, drawn on top of the preview)
                uiState.currentScore?.let { score ->
                    ScoreboardOverlay(
                        homeShort = game.homeTeam.shortName,
                        awayShort = game.awayTeam.shortName,
                        score = score,
                        modifier = Modifier.align(Alignment.BottomStart)
                    )
                }
            }

            // ── Controls ────────────────────────────────────────────────────
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (uiState.streamStatus) {
                    is StreamStatus.Idle, is StreamStatus.Stopped, is StreamStatus.Error -> {
                        Button(
                            onClick = { viewModel.startStream() },
                            enabled = !uiState.isLoading,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE53935)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (uiState.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = Color.White,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(Icons.Default.PlayArrow, contentDescription = null)
                                Text("  Go Live")
                            }
                        }
                    }
                    is StreamStatus.Connecting, is StreamStatus.Live -> {
                        Button(
                            onClick = { viewModel.stopStream() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = null)
                            Text("  Stop Stream")
                        }
                    }
                }
                Text(
                    text = streamStatusText(uiState.streamStatus),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Wraps an Android [SurfaceView] inside a Composable.
 * Calls [onSurfaceReady] with the live [android.view.Surface] once the
 * SurfaceHolder is created, and [onSurfaceDestroyed] when it is torn down.
 */
@Composable
private fun CameraPreview(
    modifier: Modifier = Modifier,
    onSurfaceReady: (android.view.Surface) -> Unit,
    onSurfaceDestroyed: () -> Unit
) {
    // Keep a stable callback reference so DisposableEffect doesn't rebuild on every recomposition
    val callback = remember {
        object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                onSurfaceReady(holder.surface)
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                onSurfaceDestroyed()
            }
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            SurfaceView(context).apply {
                holder.addCallback(callback)
            }
        }
    )

    // Ensure we clean up if the composable leaves the composition before surfaceDestroyed fires
    DisposableEffect(Unit) {
        onDispose { onSurfaceDestroyed() }
    }
}

@Composable
private fun StreamStatusDot(status: StreamStatus) {
    val color = when (status) {
        is StreamStatus.Live -> Color(0xFF4CAF50)
        is StreamStatus.Connecting -> Color(0xFFFF9800)
        is StreamStatus.Error -> Color(0xFFE53935)
        else -> Color.Gray
    }
    Box(
        modifier = Modifier
            .padding(end = 12.dp)
            .size(12.dp)
            .background(color, CircleShape)
    )
}

@Composable
private fun ScoreboardOverlay(
    homeShort: String,
    awayShort: String,
    score: Score,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .padding(8.dp)
            .background(Color(0xCC000000), MaterialTheme.shapes.small)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(homeShort, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text("${score.homeGoals} - ${score.awayGoals}", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(awayShort, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private fun streamStatusText(status: StreamStatus): String = when (status) {
    is StreamStatus.Idle -> "Ready to stream"
    is StreamStatus.Connecting -> "Connecting to YouTube..."
    is StreamStatus.Live -> "● LIVE"
    is StreamStatus.Error -> "Error (retry ${status.retryCount}): ${status.message}"
    is StreamStatus.Stopped -> "Stream stopped"
}
