package com.example.salibandystreamingapp

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.compose.ui.window.DialogProperties
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.dialog
import androidx.navigation.compose.rememberNavController
import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.infrastructure.youtube.OAuthStateManager
import com.example.salibandystreamingapp.presentation.gameselection.GameSelectionScreen
import com.example.salibandystreamingapp.presentation.cameraphone.CameraPhoneScreen
import com.example.salibandystreamingapp.presentation.overlaysettings.OverlaySettingsScreen
import com.example.salibandystreamingapp.presentation.advertisements.AdvertisementsScreen
import com.example.salibandystreamingapp.presentation.settings.SettingsScreen
import com.example.salibandystreamingapp.presentation.streaming.StreamingScreen
import com.example.salibandystreamingapp.ui.theme.FloorballStreamerTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

private val REQUIRED_PERMISSIONS = arrayOf(
    Manifest.permission.CAMERA,
    Manifest.permission.RECORD_AUDIO
)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var oAuthStateManager: OAuthStateManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Handle the case where the app was launched cold via the OAuth2 redirect URI.
        handleOAuthRedirect(intent)
        setContent {
            FloorballStreamerTheme {
                PermissionGate {
                    FloorballStreamerNavigation()
                }
            }
        }
    }

    /**
     * Called when the app is already running and Chrome Custom Tab redirects back.
     * Because MainActivity is singleTop, this receives the redirect intent without
     * recreating the Activity.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleOAuthRedirect(intent)
    }

    private fun handleOAuthRedirect(intent: Intent) {
        val data = intent.data ?: return
        if (data.scheme == "com.example.streamingappai" &&
            data.host == "oauth2callback"
        ) {
            val code = data.getQueryParameter("code") ?: return
            oAuthStateManager.onAuthCodeReceived(code)
        }
    }
}

@Composable
private fun PermissionGate(content: @Composable () -> Unit) {
    val context = LocalContext.current

    fun allGranted() = REQUIRED_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    var permissionsGranted by remember { mutableStateOf(allGranted()) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        permissionsGranted = results.values.all { it }
    }

    LaunchedEffect(Unit) {
        if (!permissionsGranted) launcher.launch(REQUIRED_PERMISSIONS)
    }

    if (permissionsGranted) {
        content()
    } else {
        PermissionDeniedScreen(onRetry = { launcher.launch(REQUIRED_PERMISSIONS) })
    }
}

@Composable
private fun PermissionDeniedScreen(onRetry: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Camera & Microphone Required",
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Floorball Streamer needs camera and microphone access to broadcast games.",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(24.dp))
            Button(onClick = onRetry) {
                Text("Grant Permissions")
            }
        }
    }
}

private object Routes {
    const val GAME_SELECTION = "game_selection"
    const val STREAMING = "streaming"
    const val OVERLAY_SETTINGS = "overlay_settings"
    const val SETTINGS = "settings"
    const val ADVERTISEMENTS = "advertisements"
    const val CAMERA_PHONE = "camera_phone"
}

@Composable
private fun FloorballStreamerNavigation() {
    val navController = rememberNavController()
    var selectedGame by remember { mutableStateOf<Game?>(null) }

    NavHost(navController = navController, startDestination = Routes.GAME_SELECTION) {
        composable(Routes.GAME_SELECTION) {
            GameSelectionScreen(
                onGameSelected = { game ->
                    selectedGame = game
                    navController.navigate(Routes.STREAMING)
                },
                onNavigateToSettings = { navController.navigate(Routes.SETTINGS) },
                onNavigateToCameraPhone = { navController.navigate(Routes.CAMERA_PHONE) }
            )
        }
        composable(Routes.CAMERA_PHONE) {
            CameraPhoneScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable(Routes.STREAMING) {
            selectedGame?.let { game ->
                StreamingScreen(
                    game = game,
                    onNavigateBack = { navController.popBackStack() },
                    onNavigateToOverlaySettings = { navController.navigate(Routes.OVERLAY_SETTINGS) }
                )
            }
        }
        // A dialog destination, not a plain composable — the operator opens this
        // MID-STREAM by tapping the gear icon on the streaming screen. A normal
        // composable() destination fully replaces StreamingScreen in the NavHost,
        // disposing its CameraPreview surface, which called
        // viewModel.stopCameraPreview() and killed the video feed into the
        // encoder/RTMP pipeline — the stream would silently die in the
        // background while "Overlay Settings" was open, with nothing to
        // reconnect it afterwards. A dialog destination renders in its own
        // window on TOP of the still-composed StreamingScreen underneath, so
        // the camera surface, GL compositor and RTMP push all keep running
        // the whole time this is open. usePlatformDefaultWidth = false makes
        // the dialog span the full screen instead of a small centered box.
        dialog(
            Routes.OVERLAY_SETTINGS,
            dialogProperties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            OverlaySettingsScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                onNavigateBack = { navController.popBackStack() },
                onNavigateToAdvertisements = { navController.navigate(Routes.ADVERTISEMENTS) }
            )
        }
        composable(Routes.ADVERTISEMENTS) {
            AdvertisementsScreen(onNavigateBack = { navController.popBackStack() })
        }
    }
}
