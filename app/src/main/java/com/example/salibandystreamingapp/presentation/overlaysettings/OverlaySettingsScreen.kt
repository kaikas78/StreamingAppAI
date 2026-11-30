package com.example.salibandystreamingapp.presentation.overlaysettings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.salibandystreamingapp.domain.model.Advertisement
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverlaySettingsScreen(
    onNavigateBack: () -> Unit,
    viewModel: OverlaySettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    // Local form state for the "add advertisement" card
    var newAdName by remember { mutableStateOf("") }
    var newAdUrl  by remember { mutableStateOf("") }

    val snackbarHostState = remember { SnackbarHostState() }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importFiles(uris, context)
        }
    }

    LaunchedEffect(uiState.errorMessage) {
        val message = uiState.errorMessage
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearError()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Overlay Settings") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {

            // ── Scoreboard toggle ─────────────────────────────────────────
            item {
                Text("Scoreboard", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Show scoreboard overlay")
                    Switch(
                        checked = uiState.config.scoreboardEnabled,
                        onCheckedChange = {
                            viewModel.updateConfig(uiState.config.copy(scoreboardEnabled = it))
                        }
                    )
                }
                Spacer(Modifier.height(16.dp))
                HorizontalDivider()
                Spacer(Modifier.height(16.dp))
            }

            // ── Instant replay toggle ──────────────────────────────────────
            item {
                Text("Instant Replay", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Auto-start replay when opening goal panel")
                    Switch(
                        checked = uiState.autoReplayOnGoalEnabled,
                        onCheckedChange = { viewModel.setAutoReplayOnGoalEnabled(it) }
                    )
                }
                if (!uiState.autoReplayOnGoalEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Save goal clip without playing",
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = uiState.saveGoalReplayWithoutPlaying,
                            onCheckedChange = { viewModel.setSaveGoalReplayWithoutPlayingEnabled(it) }
                        )
                    }
                    Text(
                        "The goal button saves the seconds before the press to Saved " +
                            "Replays without showing them. Start the clip yourself from " +
                            "the Saved Replays list when it suits.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Goal replay start delay")
                    Text(
                        if (uiState.goalReplayDelaySeconds == 0) "Instant"
                        else "${uiState.goalReplayDelaySeconds} s",
                        color = if (uiState.autoReplayOnGoalEnabled) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Slider(
                    value = uiState.goalReplayDelaySeconds.toFloat(),
                    onValueChange = { viewModel.setGoalReplayDelaySeconds(Math.round(it)) },
                    valueRange = 0f..20f,
                    steps = 19,        // 0,1,2…20 = 21 values → 19 steps between them
                    enabled = uiState.autoReplayOnGoalEnabled,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "How long to keep showing the live celebration after the goal " +
                        "button is pressed before the replay starts. The replay still " +
                        "shows the seconds leading up to the button press. Tap the " +
                        "replay button during the wait to cancel it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                HorizontalDivider()
                Spacer(Modifier.height(16.dp))
            }

            // ── Live data (Torneopal) polling ───────────────────────────────
            item {
                Text("Live data", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "How often the app checks Torneopal for score updates and new " +
                        "goals while streaming. Lower values notice a goal sooner but " +
                        "call the API more often; higher values are gentler on the API " +
                        "but goals/clock corrections show up a bit later. Penalties " +
                        "(jäähy) aren't affected — they're always fetched on demand " +
                        "with the dedicated penalty button, never polled automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                // Keyed on the loaded value for the same reason as the ad-rotation
                // interval field below — without it this would freeze at the
                // in-memory default (30s) until an unrelated recomposition,
                // making a previously-saved value look reverted.
                var pollIntervalText by remember(uiState.eventPollIntervalSeconds) {
                    mutableStateOf(uiState.eventPollIntervalSeconds.toString())
                }
                OutlinedTextField(
                    value = pollIntervalText,
                    onValueChange = { text ->
                        pollIntervalText = text
                        text.toIntOrNull()?.let { viewModel.setEventPollIntervalSeconds(it) }
                    },
                    label = { Text("Poll interval (seconds, 10-120)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(0.6f)
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "Game clock sync: how often the scoreboard clock is checked against " +
                        "the official Torneopal timer, including whether it is running or " +
                        "stopped. Uses a light, uncached request, so short intervals are fine.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                var clockSyncText by remember(uiState.clockSyncIntervalSeconds) {
                    mutableStateOf(uiState.clockSyncIntervalSeconds.toString())
                }
                OutlinedTextField(
                    value = clockSyncText,
                    onValueChange = { text ->
                        clockSyncText = text
                        text.toIntOrNull()?.let { viewModel.setClockSyncIntervalSeconds(it) }
                    },
                    label = { Text("Clock sync interval (seconds, 2-30)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(0.6f)
                )
                Spacer(Modifier.height(16.dp))
                HorizontalDivider()
                Spacer(Modifier.height(16.dp))
            }

            // ── Goal scorer/assist lookup reliability ───────────────────────
            item {
                Text("Goal detection", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Torneopal can briefly report a score change before its " +
                        "scorer/assist details catch up, which would otherwise show " +
                        "the previous goal's scorer or team. These settings control " +
                        "how hard the app retries before giving up on showing that " +
                        "detail.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))

                Text(
                    "After an automatically-detected goal",
                    style = MaterialTheme.typography.labelLarge
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    var matchAttemptsText by remember(uiState.goalEventMatchMaxAttempts) {
                        mutableStateOf(uiState.goalEventMatchMaxAttempts.toString())
                    }
                    OutlinedTextField(
                        value = matchAttemptsText,
                        onValueChange = { text ->
                            matchAttemptsText = text
                            text.toIntOrNull()?.let { viewModel.setGoalEventMatchMaxAttempts(it) }
                        },
                        label = { Text("Retries (1-10)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    var matchDelayText by remember(uiState.goalEventMatchRetryDelaySeconds) {
                        mutableStateOf(uiState.goalEventMatchRetryDelaySeconds.toString())
                    }
                    OutlinedTextField(
                        value = matchDelayText,
                        onValueChange = { text ->
                            matchDelayText = text
                            text.toIntOrNull()?.let { viewModel.setGoalEventMatchRetryDelaySeconds(it) }
                        },
                        label = { Text("Seconds apart (1-15)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(16.dp))

                Text(
                    "After pressing the ⚽ goal button",
                    style = MaterialTheme.typography.labelLarge
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    var goalPollAttemptsText by remember(uiState.goalPollMaxAttempts) {
                        mutableStateOf(uiState.goalPollMaxAttempts.toString())
                    }
                    OutlinedTextField(
                        value = goalPollAttemptsText,
                        onValueChange = { text ->
                            goalPollAttemptsText = text
                            text.toIntOrNull()?.let { viewModel.setGoalPollMaxAttempts(it) }
                        },
                        label = { Text("Checks (1-120)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    var goalPollIntervalText by remember(uiState.goalPollIntervalSeconds) {
                        mutableStateOf(uiState.goalPollIntervalSeconds.toString())
                    }
                    OutlinedTextField(
                        value = goalPollIntervalText,
                        onValueChange = { text ->
                            goalPollIntervalText = text
                            text.toIntOrNull()?.let { viewModel.setGoalPollIntervalSeconds(it) }
                        },
                        label = { Text("Seconds apart (1-30)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(16.dp))
                HorizontalDivider()
                Spacer(Modifier.height(16.dp))
            }

            // ── Advertisement toggle ──────────────────────────────────────
            item {
                Text("Advertisements", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Auto-rotate ads during stream")
                    Switch(
                        checked = uiState.config.advertisementsEnabled,
                        onCheckedChange = {
                            viewModel.updateConfig(uiState.config.copy(advertisementsEnabled = it))
                        }
                    )
                }
                if (uiState.config.advertisementsEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Shows each ad checked \"Include in rotation\" below for the " +
                            "configured number of seconds, then automatically switches to " +
                            "the next one while the ad overlay is visible on stream.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    // Keyed on the loaded value (not `remember { }` alone) so this
                    // re-syncs once loadSettings()'s async DataStore read actually
                    // resolves. Without the key, the very first composition — which
                    // happens before that read completes — would freeze this field
                    // at OverlayConfig()'s in-memory default (8s) forever, making a
                    // previously-saved interval look like it had reverted even
                    // though the real stored value was untouched.
                    var intervalText by remember(uiState.config.adRotationIntervalSeconds) {
                        mutableStateOf(uiState.config.adRotationIntervalSeconds.toString())
                    }
                    OutlinedTextField(
                        value = intervalText,
                        onValueChange = { text ->
                            intervalText = text
                            text.toIntOrNull()?.let { viewModel.setAdRotationIntervalSeconds(it) }
                        },
                        label = { Text("Show each ad for (seconds)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(0.6f)
                    )
                }
                Spacer(Modifier.height(12.dp))
            }

            // ── Add new advertisement form ────────────────────────────────
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Add Advertisement", style = MaterialTheme.typography.labelLarge)

                        OutlinedButton(
                            onClick = { filePicker.launch(arrayOf("image/*", "application/pdf")) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("  Add from Phone (Image or PDF)")
                        }

                        Spacer(Modifier.height(4.dp))
                        Text(
                            "or add by URL",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedTextField(
                            value = newAdName,
                            onValueChange = { newAdName = it },
                            label = { Text("Name") },
                            placeholder = { Text("e.g. Sponsor Banner") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = newAdUrl,
                            onValueChange = { newAdUrl = it },
                            label = { Text("Image URL") },
                            placeholder = { Text("https://example.com/banner.jpg") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                        )
                        Button(
                            onClick = {
                                if (newAdName.isNotBlank() && newAdUrl.isNotBlank()) {
                                    viewModel.addAdvertisement(
                                        Advertisement(
                                            id              = UUID.randomUUID().toString(),
                                            name            = newAdName.trim(),
                                            sourceUri       = newAdUrl.trim(),
                                            mediaType       = "IMAGE",
                                            pageIndex       = 0,
                                            durationSeconds = 30,
                                            order           = uiState.advertisements.size
                                        )
                                    )
                                    newAdName = ""
                                    newAdUrl  = ""
                                }
                            },
                            enabled = newAdName.isNotBlank() && newAdUrl.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("  Add")
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            // ── Existing advertisements list ──────────────────────────────
            if (uiState.advertisements.isNotEmpty()) {
                item {
                    Text("Saved Advertisements", style = MaterialTheme.typography.labelLarge)
                }
                items(uiState.advertisements) { ad ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(ad.name, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        ad.sourceUri,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                                IconButton(onClick = { viewModel.removeAdvertisement(ad.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Remove ${ad.name}")
                                }
                            }
                            if (uiState.config.advertisementsEnabled) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 4.dp, end = 12.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = ad.includeInRotation,
                                        onCheckedChange = { viewModel.toggleAdRotationInclude(ad) }
                                    )
                                    Text(
                                        "Include in rotation",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
