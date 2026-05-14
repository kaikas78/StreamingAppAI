package com.example.salibandystreamingapp.presentation.gameselection

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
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
import androidx.compose.ui.text.input.KeyboardType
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
    val uiState           by viewModel.uiState.collectAsState()
    val torneopalEnabled  by viewModel.torneopalEnabled.collectAsState()
    val savedHomeLogoUrl  by viewModel.savedHomeLogoUrl.collectAsState()
    val savedAwayLogoUrl  by viewModel.savedAwayLogoUrl.collectAsState()
    val savedHomeRoster   by viewModel.savedHomeRosterCsv.collectAsState()
    val savedAwayRoster   by viewModel.savedAwayRosterCsv.collectAsState()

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
                // ── Manual mode: team names + logos + rosters in one card ──────
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .imePadding()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    ManualGameEntry(
                        savedHomeLogoUrl   = savedHomeLogoUrl,
                        savedAwayLogoUrl   = savedAwayLogoUrl,
                        savedHomeRosterCsv = savedHomeRoster,
                        savedAwayRosterCsv = savedAwayRoster,
                        onStart = { homeName, awayName, homeLogoUrl, awayLogoUrl, homeCsv, awayCsv ->
                            viewModel.saveRosters(homeCsv, awayCsv)
                            onGameSelected(
                                viewModel.createManualGame(homeName, awayName, homeLogoUrl, awayLogoUrl)
                            )
                        }
                    )
                }
            } else {
                // ── Torneopal mode: roster card + game list ────────────────────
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
                            // Local roster state — NOT driven by StateFlow so IME works
                            var homeRosterLocal by rememberSaveable(savedHomeRoster) {
                                mutableStateOf(savedHomeRoster)
                            }
                            var awayRosterLocal by rememberSaveable(savedAwayRoster) {
                                mutableStateOf(savedAwayRoster)
                            }
                            var rosterExpanded by rememberSaveable { mutableStateOf(false) }

                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(16.dp)
                            ) {
                                // Collapsible roster card above game list
                                item {
                                    RosterCard(
                                        expanded        = rosterExpanded,
                                        homeRosterLocal = homeRosterLocal,
                                        awayRosterLocal = awayRosterLocal,
                                        onToggle        = { rosterExpanded = !rosterExpanded },
                                        onHomeChange    = { homeRosterLocal = it },
                                        onAwayChange    = { awayRosterLocal = it },
                                        onSave          = {
                                            viewModel.saveRosters(homeRosterLocal, awayRosterLocal)
                                        }
                                    )
                                }
                                items(state.games, key = { it.id.value }) { game ->
                                    GameCard(
                                        game    = game,
                                        onClick = {
                                            // Save rosters before navigating to the stream
                                            viewModel.saveRosters(homeRosterLocal, awayRosterLocal)
                                            onGameSelected(game)
                                        }
                                    )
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

// ── Manual-mode setup card ────────────────────────────────────────────────────

@Composable
private fun ManualGameEntry(
    savedHomeLogoUrl: String,
    savedAwayLogoUrl: String,
    savedHomeRosterCsv: String,
    savedAwayRosterCsv: String,
    onStart: (homeName: String, awayName: String,
              homeLogoUrl: String, awayLogoUrl: String,
              homeCsv: String, awayCsv: String) -> Unit
) {
    var homeName        by rememberSaveable { mutableStateOf("") }
    var awayName        by rememberSaveable { mutableStateOf("") }
    var homeLogoUrl     by rememberSaveable { mutableStateOf("") }
    var awayLogoUrl     by rememberSaveable { mutableStateOf("") }
    var homeRosterLocal by rememberSaveable { mutableStateOf("") }
    var awayRosterLocal by rememberSaveable { mutableStateOf("") }

    // Pre-fill from DataStore once each value loads (only if user hasn't typed anything yet)
    LaunchedEffect(savedHomeLogoUrl)   { if (homeLogoUrl.isBlank()     && savedHomeLogoUrl.isNotBlank())   homeLogoUrl     = savedHomeLogoUrl }
    LaunchedEffect(savedAwayLogoUrl)   { if (awayLogoUrl.isBlank()     && savedAwayLogoUrl.isNotBlank())   awayLogoUrl     = savedAwayLogoUrl }
    LaunchedEffect(savedHomeRosterCsv) { if (homeRosterLocal.isBlank() && savedHomeRosterCsv.isNotBlank()) homeRosterLocal = savedHomeRosterCsv }
    LaunchedEffect(savedAwayRosterCsv) { if (awayRosterLocal.isBlank() && savedAwayRosterCsv.isNotBlank()) awayRosterLocal = savedAwayRosterCsv }

    Card(
        modifier  = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Aloita peli", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

            Text(
                "Kokoonpano: yksi pelaaja per rivi, numero,nimi",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // ── Home team ──────────────────────────────────────────────
            Text("Kotijoukkue", style = MaterialTheme.typography.labelLarge)
            OutlinedTextField(
                value         = homeName,
                onValueChange = { homeName = it },
                label         = { Text("Joukkueen nimi") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value         = homeLogoUrl,
                onValueChange = { homeLogoUrl = it },
                label         = { Text("Logo URL (valinnainen)") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value           = homeRosterLocal,
                onValueChange   = { homeRosterLocal = it },
                label           = { Text("Pelaajat CSV (valinnainen)") },
                placeholder     = { Text("7,Mäkinen\n15,Virtanen") },
                modifier        = Modifier.fillMaxWidth(),
                minLines        = 3,
                maxLines        = 10,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
            )

            HorizontalDivider()

            // ── Away team ──────────────────────────────────────────────
            Text("Vierasjoukkue", style = MaterialTheme.typography.labelLarge)
            OutlinedTextField(
                value         = awayName,
                onValueChange = { awayName = it },
                label         = { Text("Joukkueen nimi") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value         = awayLogoUrl,
                onValueChange = { awayLogoUrl = it },
                label         = { Text("Logo URL (valinnainen)") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value           = awayRosterLocal,
                onValueChange   = { awayRosterLocal = it },
                label           = { Text("Pelaajat CSV (valinnainen)") },
                placeholder     = { Text("5,Nieminen\n8,Leinonen") },
                modifier        = Modifier.fillMaxWidth(),
                minLines        = 3,
                maxLines        = 10,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
            )

            Button(
                onClick  = {
                    onStart(
                        homeName.trim(), awayName.trim(),
                        homeLogoUrl.trim(), awayLogoUrl.trim(),
                        homeRosterLocal, awayRosterLocal
                    )
                },
                enabled  = homeName.isNotBlank() && awayName.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Aloita lähetys")
            }
        }
    }
}

// ── Torneopal-mode roster card (collapsible) ──────────────────────────────────

@Composable
private fun RosterCard(
    expanded: Boolean,
    homeRosterLocal: String,
    awayRosterLocal: String,
    onToggle: () -> Unit,
    onHomeChange: (String) -> Unit,
    onAwayChange: (String) -> Unit,
    onSave: () -> Unit,
) {
    Card(
        modifier  = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            // Header — tap to expand/collapse
            Row(
                modifier              = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(vertical = 6.dp),
                verticalAlignment     = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Kokoonpanot (pelaajat)", style = MaterialTheme.typography.titleSmall)
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Sulje" else "Avaa"
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier            = Modifier.padding(top = 4.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Yksi pelaaja per rivi: numero,nimi  (esim. 7,Mäkinen)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value           = homeRosterLocal,
                        onValueChange   = onHomeChange,
                        label           = { Text("Kotijoukkue CSV") },
                        placeholder     = { Text("7,Mäkinen\n15,Virtanen") },
                        modifier        = Modifier.fillMaxWidth(),
                        minLines        = 3,
                        maxLines        = 10,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
                    )
                    OutlinedTextField(
                        value           = awayRosterLocal,
                        onValueChange   = onAwayChange,
                        label           = { Text("Vierasjoukkue CSV") },
                        placeholder     = { Text("5,Nieminen\n8,Leinonen") },
                        modifier        = Modifier.fillMaxWidth(),
                        minLines        = 3,
                        maxLines        = 10,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
                    )
                    Button(
                        onClick  = { onSave(); onToggle() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Tallenna kokoonpanot")
                    }
                }
            }
        }
    }
}

// ── Torneopal game card ───────────────────────────────────────────────────────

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
