package com.example.salibandystreamingapp.presentation.settings

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.core.graphics.toColorInt
import com.example.salibandystreamingapp.domain.model.CameraSource
import com.example.salibandystreamingapp.domain.model.SavedStreamKey
import com.example.salibandystreamingapp.domain.model.SavedTorneopalApiKey
import com.example.salibandystreamingapp.domain.model.SavedTorneopalTeamId
import com.example.salibandystreamingapp.domain.model.YouTubeBroadcast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
    onNavigateToAdvertisements: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val savedStreamKeys by viewModel.savedStreamKeys.collectAsState()
    val savedTorneopalApiKeys by viewModel.savedTorneopalApiKeys.collectAsState()
    val savedTorneopalTeamIds by viewModel.savedTorneopalTeamIds.collectAsState()
    val context = LocalContext.current
    var youtubeKeyVisible by remember { mutableStateOf(false) }
    var torneopalKeyVisible by remember { mutableStateOf(false) }

    val homeLogoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {}
            viewModel.onHomeTeamLogoUrlChange(uri.toString())
        }
    }
    val awayLogoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {}
            viewModel.onAwayTeamLogoUrlChange(uri.toString())
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // ── YouTube Live ─────────────────────────────────────────────
            Text("YouTube Live", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = uiState.youtubeStreamKey,
                onValueChange = { viewModel.onYoutubeStreamKeyChange(it) },
                label = { Text("Stream Key") },
                placeholder = { Text("xxxx-xxxx-xxxx-xxxx") },
                modifier = Modifier.fillMaxWidth(),
                visualTransformation = if (youtubeKeyVisible) VisualTransformation.None
                                       else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { youtubeKeyVisible = !youtubeKeyVisible }) {
                        Icon(
                            if (youtubeKeyVisible) Icons.Default.VisibilityOff
                            else Icons.Default.Visibility,
                            contentDescription = "Toggle visibility"
                        )
                    }
                }
            )

            Spacer(Modifier.height(12.dp))

            // ── Saved Stream Keys ────────────────────────────────────
            Text("Saved Stream Keys", style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(6.dp))
            Text(
                "Name the key above and save it so you can quickly switch between " +
                "streams later — e.g. one per rink or event — without retyping or losing track.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier              = Modifier.fillMaxWidth(),
                verticalAlignment     = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value         = uiState.newStreamKeyName,
                    onValueChange = { viewModel.onNewStreamKeyNameChange(it) },
                    label         = { Text("Name this key") },
                    placeholder   = { Text("e.g. Kotihalli") },
                    singleLine    = true,
                    modifier      = Modifier.weight(1f)
                )
                Button(
                    onClick = { viewModel.saveCurrentStreamKeyAs(uiState.newStreamKeyName) },
                    enabled = uiState.newStreamKeyName.isNotBlank() && uiState.youtubeStreamKey.isNotBlank()
                ) {
                    Text("Save")
                }
            }
            Spacer(Modifier.height(8.dp))
            if (savedStreamKeys.isEmpty()) {
                Text(
                    "No saved keys yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                savedStreamKeys.forEach { entry ->
                    SavedStreamKeyRow(
                        entry      = entry,
                        isSelected = entry.key == uiState.youtubeStreamKey,
                        onSelect   = { viewModel.selectSavedStreamKey(entry) },
                        onDelete   = { viewModel.deleteSavedStreamKey(entry.id) }
                    )
                    Spacer(Modifier.height(4.dp))
                }
            }

            Spacer(Modifier.height(16.dp))

            // ── YouTube Scheduled Broadcasts ──────────────────────────────
            Text("YouTube Scheduled Broadcasts", style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(6.dp))
            Text(
                "Connect your Google account to automatically select the stream key " +
                "for your next scheduled YouTube Live broadcast.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))

            if (!uiState.isYouTubeConnected) {
                OutlinedTextField(
                    value         = uiState.youtubeOAuthClientId,
                    onValueChange = { viewModel.onYoutubeOAuthClientIdChange(it) },
                    label         = { Text("OAuth Client ID (Desktop app type)") },
                    placeholder   = { Text("123456789-abc....apps.googleusercontent.com") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Get your Client ID from Google Cloud Console → APIs & Services → " +
                    "Credentials → Create OAuth client ID (Desktop app type).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        val url = viewModel.buildOAuthUrl()
                        if (url != null) {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }
                    },
                    enabled  = uiState.youtubeOAuthClientId.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Connect to YouTube") }
            } else {
                Row(
                    modifier              = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment     = Alignment.CenterVertically
                ) {
                    Text("Connected to YouTube ✓", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    Row {
                        OutlinedButton(onClick = { viewModel.refreshBroadcasts() }) {
                            Text("Refresh")
                        }
                        androidx.compose.foundation.layout.Spacer(Modifier.padding(4.dp))
                        OutlinedButton(onClick = { viewModel.disconnectYouTube() }) {
                            Text("Disconnect")
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))

                if (uiState.isLoadingBroadcasts) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                } else if (uiState.youtubeBroadcastsError != null) {
                    Text(uiState.youtubeBroadcastsError!!, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                } else if (uiState.youtubeBroadcasts.isEmpty()) {
                    Text("No upcoming scheduled broadcasts found.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    uiState.youtubeBroadcasts.forEach { broadcast ->
                        YouTubeBroadcastRow(
                            broadcast = broadcast,
                            isSelected = broadcast.streamKey == uiState.youtubeStreamKey,
                            onSelect   = { viewModel.selectBroadcast(broadcast) }
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
            HorizontalDivider()
            Spacer(Modifier.height(24.dp))

            // ── Torneopal API ─────────────────────────────────────────────
            Text("Torneopal API", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Use Torneopal", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = if (uiState.torneopalEnabled)
                            "Fetching live games and scores from the API"
                        else
                            "Disabled — mock games are shown for testing",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = uiState.torneopalEnabled,
                    onCheckedChange = { viewModel.onTorneopalEnabledChange(it) }
                )
            }

            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = uiState.torneopalApiKey,
                onValueChange = { viewModel.onTorneopalApiKeyChange(it) },
                label = { Text("API Key") },
                modifier = Modifier.fillMaxWidth(),
                enabled = uiState.torneopalEnabled,
                visualTransformation = if (torneopalKeyVisible) VisualTransformation.None
                                       else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(
                        onClick = { torneopalKeyVisible = !torneopalKeyVisible },
                        enabled = uiState.torneopalEnabled
                    ) {
                        Icon(
                            if (torneopalKeyVisible) Icons.Default.VisibilityOff
                            else Icons.Default.Visibility,
                            contentDescription = "Toggle visibility"
                        )
                    }
                }
            )

            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = uiState.torneopalTeamId,
                onValueChange = { viewModel.onTorneopalTeamIdChange(it) },
                label = { Text("Team ID") },
                supportingText = {
                    Text(
                        "Your own team's Torneopal team_id, e.g. \"4758\". Find it in the " +
                            "team's tulospalvelu.salibandy.fi URL (team/<id>/info). Required " +
                            "for the game list to find your matches."
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = uiState.torneopalEnabled,
                singleLine = true
            )

            Spacer(Modifier.height(12.dp))

            // ── Saved Torneopal API Keys ──────────────────────────────
            Text("Saved API Keys", style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(6.dp))
            Text(
                "Name the API key above and save it so you can quickly switch between " +
                "clubs later. Each key can have several Team IDs saved under it below.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier              = Modifier.fillMaxWidth(),
                verticalAlignment     = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value         = uiState.newTorneopalApiKeyName,
                    onValueChange = { viewModel.onNewTorneopalApiKeyNameChange(it) },
                    label         = { Text("Name this key") },
                    placeholder   = { Text("e.g. Oma Seura") },
                    singleLine    = true,
                    enabled       = uiState.torneopalEnabled,
                    modifier      = Modifier.weight(1f)
                )
                Button(
                    onClick = { viewModel.saveCurrentTorneopalApiKeyAs(uiState.newTorneopalApiKeyName) },
                    enabled = uiState.torneopalEnabled &&
                        uiState.newTorneopalApiKeyName.isNotBlank() && uiState.torneopalApiKey.isNotBlank()
                ) {
                    Text("Save")
                }
            }
            Spacer(Modifier.height(8.dp))
            if (savedTorneopalApiKeys.isEmpty()) {
                Text(
                    "No saved API keys yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                savedTorneopalApiKeys.forEach { entry ->
                    SavedTorneopalApiKeyRow(
                        entry      = entry,
                        isSelected = entry.apiKey == uiState.torneopalApiKey,
                        onSelect   = { viewModel.selectSavedTorneopalApiKey(entry) },
                        onDelete   = { viewModel.deleteSavedTorneopalApiKey(entry.id) }
                    )
                    Spacer(Modifier.height(4.dp))
                }
            }

            Spacer(Modifier.height(16.dp))

            // ── Saved Torneopal Team IDs ──────────────────────────────
            val activeTorneopalApiKeyEntry = savedTorneopalApiKeys.firstOrNull { it.apiKey == uiState.torneopalApiKey }
            Text("Saved Team IDs", style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(6.dp))
            Text(
                if (activeTorneopalApiKeyEntry == null)
                    "Save the API key above first — team_ids are saved under a named key, " +
                    "since a team_id is only meaningful for the club/key that issued it."
                else
                    "Name the Team ID above and save it under \"${activeTorneopalApiKeyEntry.name}\" " +
                    "so you can quickly switch between teams for this key later.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier              = Modifier.fillMaxWidth(),
                verticalAlignment     = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value         = uiState.newTorneopalTeamIdName,
                    onValueChange = { viewModel.onNewTorneopalTeamIdNameChange(it) },
                    label         = { Text("Name this team") },
                    placeholder   = { Text("e.g. Edustusjoukkue") },
                    singleLine    = true,
                    enabled       = uiState.torneopalEnabled && activeTorneopalApiKeyEntry != null,
                    modifier      = Modifier.weight(1f)
                )
                Button(
                    onClick = { viewModel.saveCurrentTorneopalTeamIdAs(uiState.newTorneopalTeamIdName) },
                    enabled = uiState.torneopalEnabled && activeTorneopalApiKeyEntry != null &&
                        uiState.newTorneopalTeamIdName.isNotBlank() && uiState.torneopalTeamId.isNotBlank()
                ) {
                    Text("Save")
                }
            }
            Spacer(Modifier.height(8.dp))
            val teamIdsForActiveKey = activeTorneopalApiKeyEntry?.let { active ->
                savedTorneopalTeamIds.filter { it.apiKeyId == active.id }
            } ?: emptyList()
            if (teamIdsForActiveKey.isEmpty()) {
                if (activeTorneopalApiKeyEntry != null) {
                    Text(
                        "No saved team_ids yet for this key.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                teamIdsForActiveKey.forEach { entry ->
                    SavedTorneopalTeamIdRow(
                        entry      = entry,
                        isSelected = entry.teamId == uiState.torneopalTeamId,
                        onSelect   = { viewModel.selectSavedTorneopalTeamId(entry) },
                        onDelete   = { viewModel.deleteSavedTorneopalTeamId(entry.id) }
                    )
                    Spacer(Modifier.height(4.dp))
                }
            }

            Spacer(Modifier.height(24.dp))
            HorizontalDivider()
            Spacer(Modifier.height(24.dp))

            // ── Scoreboard Appearance ─────────────────────────────────────
            Text("Scoreboard", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))

            Text("Team Logos (image URL)", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                OutlinedTextField(
                    value         = uiState.homeTeamLogoUrl,
                    onValueChange = { viewModel.onHomeTeamLogoUrlChange(it) },
                    label         = { Text("Home team logo URL") },
                    placeholder   = { Text("https://example.com/home.png") },
                    modifier      = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine    = true
                )
                IconButton(onClick = { homeLogoPicker.launch(arrayOf("image/*")) }) {
                    Icon(Icons.Filled.AddPhotoAlternate, contentDescription = "Choose logo image from phone")
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                OutlinedTextField(
                    value         = uiState.awayTeamLogoUrl,
                    onValueChange = { viewModel.onAwayTeamLogoUrlChange(it) },
                    label         = { Text("Away team logo URL") },
                    placeholder   = { Text("https://example.com/away.png") },
                    modifier      = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine    = true
                )
                IconButton(onClick = { awayLogoPicker.launch(arrayOf("image/*")) }) {
                    Icon(Icons.Filled.AddPhotoAlternate, contentDescription = "Choose logo image from phone")
                }
            }

            Spacer(Modifier.height(16.dp))
            Text("Colors (ARGB hex, e.g. #CC000000)", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))

            ColorInputRow(
                label       = "Background",
                value       = uiState.scoreboardBgColor,
                onValueChange = { viewModel.onScoreboardBgColorChange(it) }
            )
            Spacer(Modifier.height(8.dp))
            ColorInputRow(
                label       = "Text",
                value       = uiState.scoreboardTextColor,
                onValueChange = { viewModel.onScoreboardTextColorChange(it) }
            )

            Spacer(Modifier.height(24.dp))
            HorizontalDivider()
            Spacer(Modifier.height(24.dp))

            // ── Goal Notification ─────────────────────────────────────────
            Text("Goal Notification", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Show goal banner", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = if (uiState.goalNotificationEnabled)
                            "Scorer and assist shown after each goal"
                        else
                            "Disabled — goal events are not displayed",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = uiState.goalNotificationEnabled,
                    onCheckedChange = { viewModel.onGoalNotificationEnabledChange(it) }
                )
            }

            Spacer(Modifier.height(12.dp))
            Text(
                "Colors (ARGB hex, e.g. #CC000000)",
                style = MaterialTheme.typography.labelLarge,
            )
            Spacer(Modifier.height(6.dp))

            ColorInputRow(
                label         = "Background",
                value         = uiState.goalBannerBgColor,
                onValueChange = { viewModel.onGoalBannerBgColorChange(it) }
            )
            Spacer(Modifier.height(8.dp))
            ColorInputRow(
                label         = "Text",
                value         = uiState.goalBannerTextColor,
                onValueChange = { viewModel.onGoalBannerTextColorChange(it) }
            )

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Banner visibility duration", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "${uiState.goalBannerDurationSeconds} s",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                value        = uiState.goalBannerDurationSeconds.toFloat(),
                onValueChange = { viewModel.onGoalBannerDurationChange(it.toInt()) },
                valueRange   = 5f..20f,
                steps        = 14,   // 5,6,7…20 = 16 values → 14 steps
                modifier     = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(24.dp))
            HorizontalDivider()
            Spacer(Modifier.height(24.dp))

            // ── Penalty Notification ─────────────────────────────────────
            Text("Penalty Notification", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto-show penalty banner", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = if (uiState.penaltyNotificationEnabled)
                            "Shown automatically when Torneopal reports a new penalty — uses the same colors and duration as the goal banner above"
                        else
                            "Disabled — penalties are only shown when entered manually with the penalty button",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = uiState.penaltyNotificationEnabled,
                    onCheckedChange = { viewModel.onPenaltyNotificationEnabledChange(it) }
                )
            }

            Spacer(Modifier.height(24.dp))
            HorizontalDivider()
            Spacer(Modifier.height(24.dp))

            // ── Game Clock ────────────────────────────────────────────────
            Text("Game Clock", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Max round time", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "${uiState.maxRoundTimeMinutes} min",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                value = uiState.maxRoundTimeMinutes.toFloat(),
                onValueChange = { viewModel.onMaxRoundTimeChange(it.toInt()) },
                valueRange = 10f..30f,
                steps = 19,   // 10,11,12…30 = 21 values → 19 steps
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                "Clock counts up from 0:00 to this limit, then stops automatically.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(12.dp))

            // Round display toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Show round number (Erä N)", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (uiState.roundDisplayVisible) "Visible in scoreboard overlay"
                        else "Hidden from scoreboard overlay",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = uiState.roundDisplayVisible,
                    onCheckedChange = { viewModel.onRoundDisplayVisibleChange(it) }
                )
            }

            Spacer(Modifier.height(8.dp))

            // Clock visibility toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Show game clock (MM:SS)", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (uiState.clockVisible) "Visible in scoreboard overlay"
                        else "Hidden from scoreboard overlay",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = uiState.clockVisible,
                    onCheckedChange = { viewModel.onClockVisibleChange(it) }
                )
            }

            Spacer(Modifier.height(8.dp))

            // Total vs per-period clock display toggle — same switch is
            // reachable live during streaming (tap the swap icon next to
            // the clock in the scoreboard overlay), this is just the
            // default it starts each stream with.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Show total game time", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (uiState.showTotalGameClock)
                            "Clock counts up across the whole game (e.g. 20:00–40:00 in erä 2)"
                        else
                            "Clock resets to 0:00 at the start of each erä",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = uiState.showTotalGameClock,
                    onCheckedChange = { viewModel.onShowTotalGameClockChange(it) }
                )
            }

            Spacer(Modifier.height(24.dp))
            HorizontalDivider()
            Spacer(Modifier.height(24.dp))

            // ── Instant Replay ────────────────────────────────────────────
            Text("Instant Replay", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Replay duration", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "${uiState.replayDurationSeconds} s",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                value = uiState.replayDurationSeconds.toFloat(),
                onValueChange = { viewModel.onReplayDurationChange(it.toInt()) },
                valueRange = 5f..20f,
                steps = 14,        // 5,6,7…20 = 16 values → 14 steps between them
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                "Tap the Replay button during a live stream to send the last " +
                "${uiState.replayDurationSeconds} seconds back to YouTube.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(24.dp))
            HorizontalDivider()
            Spacer(Modifier.height(24.dp))

            // ── Camera ────────────────────────────────────────────────────
            Text("Camera", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Stream from the phone's built-in camera, or an external " +
                    "USB/UVC video camera connected via a USB-C OTG adapter. " +
                    "The first time a USB camera is plugged in, Android may " +
                    "show a one-time \"Allow app to access USB device?\" " +
                    "prompt — approve it (checking \"always\" avoids seeing it " +
                    "again for that camera). Phones without USB-C OTG support " +
                    "at all still can't use this.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CameraSourceChip(
                    label    = "Automatic",
                    source   = CameraSource.AUTO,
                    selected = uiState.cameraSource,
                    onSelect = viewModel::onCameraSourceChange,
                )
                CameraSourceChip(
                    label    = "Back camera",
                    source   = CameraSource.BUILT_IN_BACK,
                    selected = uiState.cameraSource,
                    onSelect = viewModel::onCameraSourceChange,
                )
                CameraSourceChip(
                    label    = "Front camera",
                    source   = CameraSource.BUILT_IN_FRONT,
                    selected = uiState.cameraSource,
                    onSelect = viewModel::onCameraSourceChange,
                )
                CameraSourceChip(
                    label    = "External (USB)",
                    source   = CameraSource.EXTERNAL,
                    selected = uiState.cameraSource,
                    onSelect = viewModel::onCameraSourceChange,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val externalConnected = uiState.availableCameras.any { it.source == CameraSource.EXTERNAL }
                Text(
                    text = if (externalConnected) {
                        "✓ External camera detected"
                    } else {
                        "No external camera detected right now"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (externalConnected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                TextButton(onClick = { viewModel.refreshAvailableCameras() }) {
                    Text("Refresh")
                }
            }

            Spacer(Modifier.height(24.dp))
            HorizontalDivider()
            Spacer(Modifier.height(24.dp))

            Text("Mainokset", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onNavigateToAdvertisements,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Hallinnoi mainoksia")
            }

            Spacer(Modifier.height(32.dp))

            Button(
                onClick  = { viewModel.saveSettings() },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (uiState.isSaved) "Saved!" else "Save Settings")
            }
        }
    }
}

// ── Camera-source selector chip ───────────────────────────────────────────────

@Composable
private fun CameraSourceChip(
    label: String,
    source: CameraSource,
    selected: CameraSource,
    onSelect: (CameraSource) -> Unit,
) {
    FilterChip(
        selected = selected == source,
        onClick  = { onSelect(source) },
        label    = { Text(label) }
    )
}

// ── Color input row: text field + live preview swatch ────────────────────────

@Composable
private fun ColorInputRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
) {
    val previewColor = remember(value) { parseHexColor(value) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            placeholder = { Text("#AARRGGBB") },
            modifier = Modifier.weight(1f),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii)
        )
        // Live color swatch
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(MaterialTheme.shapes.small)
                .background(previewColor ?: Color.Gray)
                .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
        )
    }
}

/** Parses "#RRGGBB" or "#AARRGGBB". Returns null if the string is invalid. */
fun parseHexColor(hex: String): Color? = try {
    Color(hex.trim().toColorInt())
} catch (_: Exception) { null }

// ── Saved stream key row ──────────────────────────────────────────────────────

@Composable
private fun SavedStreamKeyRow(
    entry: SavedStreamKey,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier              = Modifier.fillMaxWidth(),
        verticalAlignment     = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                entry.name,
                style      = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
            )
            Text(
                maskedStreamKeyPreview(entry.key),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Button(onClick = onSelect, enabled = !isSelected) {
            Text(if (isSelected) "Active" else "Use")
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Default.Delete, contentDescription = "Delete \"${entry.name}\"")
        }
    }
}

/** Shows only the last 4 characters of a stream key, e.g. "••••ab12". */
private fun maskedStreamKeyPreview(key: String): String =
    if (key.length <= 4) "••••" else "••••${key.takeLast(4)}"

// ── Saved Torneopal API key row ──────────────────────────────────────────────

@Composable
private fun SavedTorneopalApiKeyRow(
    entry: SavedTorneopalApiKey,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier              = Modifier.fillMaxWidth(),
        verticalAlignment     = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                entry.name,
                style      = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
            )
            Text(
                maskedStreamKeyPreview(entry.apiKey),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Button(onClick = onSelect, enabled = !isSelected) {
            Text(if (isSelected) "Active" else "Use")
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Default.Delete, contentDescription = "Delete \"${entry.name}\"")
        }
    }
}

// ── Saved Torneopal team_id row ──────────────────────────────────────────────

@Composable
private fun SavedTorneopalTeamIdRow(
    entry: SavedTorneopalTeamId,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier              = Modifier.fillMaxWidth(),
        verticalAlignment     = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                entry.name,
                style      = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
            )
            Text(
                entry.teamId,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Button(onClick = onSelect, enabled = !isSelected) {
            Text(if (isSelected) "Active" else "Use")
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Default.Delete, contentDescription = "Delete \"${entry.name}\"")
        }
    }
}

@Composable
private fun YouTubeBroadcastRow(
    broadcast: YouTubeBroadcast,
    isSelected: Boolean,
    onSelect: () -> Unit
) {
    val timeStr = remember(broadcast.scheduledStartMs) {
        if (broadcast.scheduledStartMs > 0L)
            SimpleDateFormat("HH:mm dd.MM.", Locale.getDefault())
                .format(Date(broadcast.scheduledStartMs))
        else "—"
    }
    val statusColor = when {
        broadcast.lifeCycleStatus == "live"  -> Color(0xFF2E7D32)
        broadcast.isReady                    -> Color(0xFF1565C0)
        else                                 -> Color.Gray
    }

    Row(
        modifier              = Modifier.fillMaxWidth(),
        verticalAlignment     = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(broadcast.title, style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal)
            Text(
                "$timeStr · ${broadcast.lifeCycleStatus}",
                style = MaterialTheme.typography.bodySmall,
                color = statusColor
            )
        }
        Button(
            onClick  = onSelect,
            enabled  = broadcast.streamKey.isNotBlank() && !isSelected
        ) {
            Text(if (isSelected) "Active" else "Use")
        }
    }
}
