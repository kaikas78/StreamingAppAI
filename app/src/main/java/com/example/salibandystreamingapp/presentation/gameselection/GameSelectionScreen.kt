package com.example.salibandystreamingapp.presentation.gameselection

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.salibandystreamingapp.domain.model.Game
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameSelectionScreen(
    onGameSelected: (Game) -> Unit,
    onNavigateToSettings: () -> Unit,
    viewModel: GameSelectionViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val torneopalEnabled  by viewModel.torneopalEnabled.collectAsState()
    val savedHomeLogoUrl  by viewModel.savedHomeLogoUrl.collectAsState()
    val savedAwayLogoUrl  by viewModel.savedAwayLogoUrl.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Floorball Streamer") },
                actions = {
                    if (torneopalEnabled) {
                        IconButton(onClick = { viewModel.loadGames() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                        }
                    }
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (!torneopalEnabled) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .imePadding()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    ManualGameEntry(
                        savedHomeLogoUrl = savedHomeLogoUrl,
                        savedAwayLogoUrl = savedAwayLogoUrl,
                        onStart = { homeName, awayName, homeLogoUrl, awayLogoUrl ->
                            onGameSelected(
                                viewModel.createManualGame(homeName, awayName, homeLogoUrl, awayLogoUrl)
                            )
                        }
                    )
                }
            } else {
                when (val state = uiState) {
                    is GameSelectionUiState.Loading -> {
                        CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    }
                    is GameSelectionUiState.Success -> {
                        if (state.games.isEmpty()) {
                            Column(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("No upcoming games today", style = MaterialTheme.typography.bodyLarge)
                                Spacer(Modifier.height(8.dp))
                                Button(onClick = { viewModel.loadGames() }) { Text("Refresh") }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(16.dp)
                            ) {
                                items(state.games, key = { it.id.value }) { game ->
                                    GameCard(game = game, onClick = { onGameSelected(game) })
                                }
                            }
                        }
                    }
                    is GameSelectionUiState.Error -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Error: ${state.message}", color = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { viewModel.loadGames() }) { Text("Retry") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualGameEntry(
    savedHomeLogoUrl: String,
    savedAwayLogoUrl: String,
    onStart: (homeName: String, awayName: String, homeLogoUrl: String, awayLogoUrl: String) -> Unit
) {
    var homeName     by rememberSaveable { mutableStateOf("") }
    var awayName     by rememberSaveable { mutableStateOf("") }
    var homeLogoUrl  by rememberSaveable { mutableStateOf("") }
    var awayLogoUrl  by rememberSaveable { mutableStateOf("") }

    // Pre-fill logo URL fields once the saved values load from DataStore,
    // but only if the user hasn't typed anything yet.
    LaunchedEffect(savedHomeLogoUrl) {
        if (homeLogoUrl.isBlank() && savedHomeLogoUrl.isNotBlank()) homeLogoUrl = savedHomeLogoUrl
    }
    LaunchedEffect(savedAwayLogoUrl) {
        if (awayLogoUrl.isBlank() && savedAwayLogoUrl.isNotBlank()) awayLogoUrl = savedAwayLogoUrl
    }

    Card(
        modifier  = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text       = "Enter Teams",
                style      = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            // ── Home team ──────────────────────────────────────────────
            OutlinedTextField(
                value         = homeName,
                onValueChange = { homeName = it },
                label         = { Text("Home Team") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value         = homeLogoUrl,
                onValueChange = { homeLogoUrl = it },
                label         = { Text("Home Team Logo URL (optional)") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth()
            )

            HorizontalDivider()

            // ── Away team ──────────────────────────────────────────────
            OutlinedTextField(
                value         = awayName,
                onValueChange = { awayName = it },
                label         = { Text("Away Team") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value         = awayLogoUrl,
                onValueChange = { awayLogoUrl = it },
                label         = { Text("Away Team Logo URL (optional)") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth()
            )

            Button(
                onClick  = { onStart(homeName.trim(), awayName.trim(), homeLogoUrl.trim(), awayLogoUrl.trim()) },
                enabled  = homeName.isNotBlank() && awayName.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Start Stream")
            }
        }
    }
}

@Composable
private fun GameCard(game: Game, onClick: () -> Unit) {
    Card(
        modifier  = Modifier.fillMaxWidth().clickable(onClick = onClick),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text  = game.tournamentName,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier              = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment     = Alignment.CenterVertically
            ) {
                Text(game.homeTeam.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("vs", style = MaterialTheme.typography.bodyMedium)
                Text(game.awayTeam.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(4.dp))
            Text(game.venue, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text  = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(game.scheduledStart)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
