package com.example.salibandystreamingapp.presentation.settings

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    var youtubeKeyVisible by remember { mutableStateOf(false) }
    var torneopalKeyVisible by remember { mutableStateOf(false) }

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

            Spacer(Modifier.height(24.dp))
            HorizontalDivider()
            Spacer(Modifier.height(24.dp))

            // ── Scoreboard Appearance ─────────────────────────────────────
            Text("Scoreboard", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))

            Text("Team Logos (image URL)", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = uiState.homeTeamLogoUrl,
                onValueChange = { viewModel.onHomeTeamLogoUrlChange(it) },
                label = { Text("Home team logo URL") },
                placeholder = { Text("https://example.com/logo.png") },
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                singleLine = true
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = uiState.awayTeamLogoUrl,
                onValueChange = { viewModel.onAwayTeamLogoUrlChange(it) },
                label = { Text("Away team logo URL") },
                placeholder = { Text("https://example.com/logo.png") },
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                singleLine = true
            )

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

            Spacer(Modifier.height(32.dp))

            Button(
                onClick = { viewModel.saveSettings() },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (uiState.isSaved) "Saved!" else "Save Settings")
            }
        }
    }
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
    Color(AndroidColor.parseColor(hex.trim()))
} catch (_: Exception) { null }
