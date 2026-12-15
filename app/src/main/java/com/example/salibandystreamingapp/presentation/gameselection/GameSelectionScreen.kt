package com.example.salibandystreamingapp.presentation.gameselection

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.SavedTeam
import com.example.salibandystreamingapp.presentation.common.ColorSwatchPicker
import com.example.salibandystreamingapp.domain.model.TeamId
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameSelectionScreen(
    onGameSelected: (Game) -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToCameraPhone: () -> Unit = {},
    viewModel: GameSelectionViewModel = hiltViewModel()
) {
    val uiState           by viewModel.uiState.collectAsState()
    val torneopalEnabled  by viewModel.torneopalEnabled.collectAsState()
    val savedHomeLogoUrl  by viewModel.savedHomeLogoUrl.collectAsState()
    val savedAwayLogoUrl  by viewModel.savedAwayLogoUrl.collectAsState()
    val savedHomeBgColor  by viewModel.savedHomeBgColor.collectAsState()
    val savedAwayBgColor  by viewModel.savedAwayBgColor.collectAsState()
    val savedHomeRoster   by viewModel.savedHomeRosterCsv.collectAsState()
    val savedAwayRoster   by viewModel.savedAwayRosterCsv.collectAsState()
    val savedTeams        by viewModel.savedTeams.collectAsState()
    val fetchedHomeRoster by viewModel.fetchedHomeRosterCsv.collectAsState()
    val fetchedAwayRoster by viewModel.fetchedAwayRosterCsv.collectAsState()
    val rosterFetchState  by viewModel.rosterFetchState.collectAsState()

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
                    // StreamingAppAI: use this phone as the second (sending) camera of a panorama rig.
                    IconButton(onClick = onNavigateToCameraPhone) {
                        Icon(Icons.Default.Videocam, contentDescription = "Camera phone (panorama)")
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
                        savedHomeBgColor   = savedHomeBgColor,
                        savedAwayBgColor   = savedAwayBgColor,
                        savedHomeRosterCsv = savedHomeRoster,
                        savedAwayRosterCsv = savedAwayRoster,
                        savedTeams         = savedTeams,
                        onSaveTeam         = { id, name, shortName, logo, roster, bgColor ->
                            viewModel.saveTeam(id, name, shortName, logo, roster, bgColor)
                        },
                        onDeleteTeam       = { viewModel.deleteTeam(it) },
                        onStart = { homeName, awayName, homeShortName, awayShortName, homeLogoUrl, awayLogoUrl, homeBgColor, awayBgColor, homeCsv, awayCsv ->
                            viewModel.saveRosters(homeCsv, awayCsv)
                            onGameSelected(
                                viewModel.createManualGame(
                                    homeName, awayName, homeShortName, awayShortName, homeLogoUrl, awayLogoUrl, homeBgColor, awayBgColor
                                )
                            )
                        }
                    )
                }
            } else {
                // ── Torneopal mode: date selector + roster card + game list ────
                val selectedDate by viewModel.selectedDate.collectAsState()

                Column(modifier = Modifier.fillMaxSize()) {
                    // Lets the operator browse a different day's Torneopal
                    // schedule (typically forward, to a future day) so teams
                    // and rosters can be set up in advance when nothing is
                    // scheduled today yet — see GameSelectionViewModel.selectDate().
                    DateSelectorRow(
                        selectedDate  = selectedDate,
                        onPreviousDay = viewModel::goToPreviousDay,
                        onNextDay     = viewModel::goToNextDay,
                        onToday       = viewModel::goToToday,
                    )
                    HorizontalDivider()
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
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
                                Text(
                                    if (selectedDate == LocalDate.now()) {
                                        "Ei otteluita tänään"
                                    } else {
                                        "Ei otteluita valittuna päivänä"
                                    },
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "Selaa seuraavia päiviä ▶-painikkeella löytääksesi tulevan ottelun.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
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

                            // Which loaded game's team IDs are used for the Torneopal roster fetch.
                            var selectedRosterGameId by rememberSaveable { mutableStateOf<String?>(null) }
                            val selectedRosterGame = state.games.firstOrNull { it.id.value == selectedRosterGameId }
                                ?: state.games.firstOrNull()

                            // Apply fetched rosters into the (still editable) local CSV fields.
                            LaunchedEffect(fetchedHomeRoster?.requestId) {
                                fetchedHomeRoster?.let { homeRosterLocal = it.csv }
                            }
                            LaunchedEffect(fetchedAwayRoster?.requestId) {
                                fetchedAwayRoster?.let { awayRosterLocal = it.csv }
                            }

                            // Auto-fetch both teams' rosters from Torneopal as soon as a
                            // game is selected for roster purposes (including the default
                            // selection — the first game in today's list — on initial
                            // load), instead of requiring the operator to expand the
                            // roster card and tap "Hae" separately for each side. Keyed on
                            // the game id so it only re-fires when the selection actually
                            // changes, not on every recomposition; a failed/empty fetch
                            // just leaves the CSV field blank for manual typing, and the
                            // "Hae" buttons in RosterCard remain as a manual retry.
                            LaunchedEffect(selectedRosterGame?.id?.value) {
                                selectedRosterGame?.let { game ->
                                    viewModel.fetchHomeRosterFromTorneopal(game.homeTeam.id)
                                    viewModel.fetchAwayRosterFromTorneopal(game.awayTeam.id)
                                }
                            }

                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(16.dp)
                            ) {
                                // Collapsible roster card above game list
                                item {
                                    RosterCard(
                                        expanded            = rosterExpanded,
                                        homeRosterLocal     = homeRosterLocal,
                                        awayRosterLocal     = awayRosterLocal,
                                        games               = state.games,
                                        selectedGame        = selectedRosterGame,
                                        fetchState          = rosterFetchState,
                                        onToggle            = { rosterExpanded = !rosterExpanded },
                                        onHomeChange        = { homeRosterLocal = it },
                                        onAwayChange        = { awayRosterLocal = it },
                                        onSelectGame        = { selectedRosterGameId = it.id.value },
                                        onFetchHomeRoster   = { viewModel.fetchHomeRosterFromTorneopal(it) },
                                        onFetchAwayRoster   = { viewModel.fetchAwayRosterFromTorneopal(it) },
                                        onSave              = {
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
                    } // Box(weight)
                } // Column
            }
        }
    }
}

// ── Day stepper for the Torneopal game list ───────────────────────────────────

/**
 * Lets the operator step the visible Torneopal game list forward/back a day
 * at a time (see GameSelectionViewModel.selectDate()). The main use case is
 * stepping forward when nothing is scheduled today, to find and prepare a
 * future game's teams/rosters ahead of time — so "previous day" is disabled
 * once back at today (past games aren't useful for that), while "next day"
 * has no upper bound.
 */
@Composable
private fun DateSelectorRow(
    selectedDate: LocalDate,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    onToday: () -> Unit,
) {
    val isToday = selectedDate == LocalDate.now()
    Row(
        modifier              = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment     = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        IconButton(onClick = onPreviousDay, enabled = !isToday) {
            Icon(Icons.Default.ChevronLeft, contentDescription = "Edellinen päivä")
        }
        Text(
            formatSelectedDate(selectedDate),
            style    = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        IconButton(onClick = onNextDay) {
            Icon(Icons.Default.ChevronRight, contentDescription = "Seuraava päivä")
        }
        if (!isToday) {
            Spacer(Modifier.width(4.dp))
            OutlinedButton(onClick = onToday) {
                Text("Tänään")
            }
        }
    }
}

private val dayLabelFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE d.M.", Locale("fi", "FI"))

/** "Tänään" / "Huomenna" for the next two days, otherwise e.g. "ke 17.9." */
private fun formatSelectedDate(date: LocalDate): String {
    val today = LocalDate.now()
    return when (date) {
        today             -> "Tänään"
        today.plusDays(1) -> "Huomenna"
        else              -> date.format(dayLabelFormatter)
    }
}

// ── Team picker dropdown ──────────────────────────────────────────────────────

/**
 * A dropdown that lists [savedTeams]. Selecting a team calls [onSelected]; the
 * delete icon next to each entry calls [onDelete]. [label] is used as both the
 * button label and the "no saved teams" hint.
 */
@Composable
private fun TeamPickerDropdown(
    label: String,
    savedTeams: List<SavedTeam>,
    onSelected: (SavedTeam) -> Unit,
    onDelete: (SavedTeam) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }

    Box {
        OutlinedButton(
            onClick  = { expanded = !expanded },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(label, modifier = Modifier.weight(1f))
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }

        DropdownMenu(
            expanded         = expanded,
            onDismissRequest = { expanded = false }
        ) {
            if (savedTeams.isEmpty()) {
                DropdownMenuItem(
                    text    = { Text("Ei tallennettuja joukkueita", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    onClick = { expanded = false }
                )
            } else {
                savedTeams.forEach { team ->
                    DropdownMenuItem(
                        text = {
                            Row(
                                modifier              = Modifier.fillMaxWidth(),
                                verticalAlignment     = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(team.name, modifier = Modifier.weight(1f))
                                IconButton(onClick = {
                                    onDelete(team)
                                }) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Poista ${team.name}",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        },
                        onClick = {
                            onSelected(team)
                            expanded = false
                        }
                    )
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
    savedHomeBgColor: String,
    savedAwayBgColor: String,
    savedHomeRosterCsv: String,
    savedAwayRosterCsv: String,
    savedTeams: List<SavedTeam>,
    onSaveTeam: (id: String?, name: String, shortName: String, logo: String, roster: String, bgColor: String) -> Unit,
    onDeleteTeam: (id: String) -> Unit,
    onStart: (homeName: String, awayName: String,
              homeShortName: String, awayShortName: String,
              homeLogoUrl: String, awayLogoUrl: String,
              homeBgColor: String, awayBgColor: String,
              homeCsv: String, awayCsv: String) -> Unit
) {
    // Per-team IDs — set when a saved team is selected so Save overwrites that entry.
    var homeTeamId      by rememberSaveable { mutableStateOf<String?>(null) }
    var awayTeamId      by rememberSaveable { mutableStateOf<String?>(null) }

    var homeName        by rememberSaveable { mutableStateOf("") }
    var awayName        by rememberSaveable { mutableStateOf("") }
    var homeShortName   by rememberSaveable { mutableStateOf("") }
    var awayShortName   by rememberSaveable { mutableStateOf("") }
    var homeLogoUrl     by rememberSaveable { mutableStateOf("") }
    var awayLogoUrl     by rememberSaveable { mutableStateOf("") }
    var homeBgColor      by rememberSaveable { mutableStateOf("") }
    var awayBgColor      by rememberSaveable { mutableStateOf("") }
    var homeRosterLocal by rememberSaveable { mutableStateOf("") }
    var awayRosterLocal by rememberSaveable { mutableStateOf("") }

    // Pre-fill from DataStore once each value loads (only if user hasn't typed anything yet)
    LaunchedEffect(savedHomeLogoUrl)   { if (homeLogoUrl.isBlank()     && savedHomeLogoUrl.isNotBlank())   homeLogoUrl     = savedHomeLogoUrl }
    LaunchedEffect(savedAwayLogoUrl)   { if (awayLogoUrl.isBlank()     && savedAwayLogoUrl.isNotBlank())   awayLogoUrl     = savedAwayLogoUrl }
    LaunchedEffect(savedHomeBgColor)   { if (homeBgColor.isBlank()      && savedHomeBgColor.isNotBlank())   homeBgColor     = savedHomeBgColor }
    LaunchedEffect(savedAwayBgColor)   { if (awayBgColor.isBlank()      && savedAwayBgColor.isNotBlank())   awayBgColor     = savedAwayBgColor }
    LaunchedEffect(savedHomeRosterCsv) { if (homeRosterLocal.isBlank() && savedHomeRosterCsv.isNotBlank()) homeRosterLocal = savedHomeRosterCsv }
    LaunchedEffect(savedAwayRosterCsv) { if (awayRosterLocal.isBlank() && savedAwayRosterCsv.isNotBlank()) awayRosterLocal = savedAwayRosterCsv }

    val context = LocalContext.current

    val homeLogoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (e: Exception) {
                // Was silently swallowed before — logged now so a permission
                // grant that didn't actually stick (which would make this
                // logo fail to load every time, permanently, once picked)
                // shows up in Logcat instead of just quietly not working.
                Log.w("GameSelectionScreen", "Failed to persist read permission for home logo \"$uri\"", e)
            }
            homeLogoUrl = uri.toString()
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
            } catch (e: Exception) {
                Log.w("GameSelectionScreen", "Failed to persist read permission for away logo \"$uri\"", e)
            }
            awayLogoUrl = uri.toString()
        }
    }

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

            TeamPickerDropdown(
                label      = if (homeName.isBlank()) "Valitse tallennettu joukkue" else "Vaihda joukkue: $homeName",
                savedTeams = savedTeams,
                onSelected = { team ->
                    homeTeamId      = team.id
                    homeName        = team.name
                    homeShortName   = team.shortName
                    homeLogoUrl     = team.logoUri
                    homeRosterLocal = team.rosterCsv
                    homeBgColor     = team.bgColorHex
                },
                onDelete   = { onDeleteTeam(it.id) }
            )

            OutlinedTextField(
                value         = homeName,
                onValueChange = { homeName = it; homeTeamId = null },
                label         = { Text("Joukkueen nimi") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value         = homeShortName,
                onValueChange = { if (it.length <= 8) homeShortName = it },
                label         = { Text("Lyhenne (scoreboard, enintään 8 merkkiä)") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                OutlinedTextField(
                    value         = homeLogoUrl,
                    onValueChange = { homeLogoUrl = it },
                    label         = { Text("Logo URL (valinnainen)") },
                    singleLine    = true,
                    modifier      = Modifier.weight(1f)
                )
                IconButton(onClick = { homeLogoPicker.launch(arrayOf("image/*")) }) {
                    Icon(Icons.Filled.AddPhotoAlternate, contentDescription = "Valitse logokuva puhelimesta")
                }
            }
            Text("Taustaväri (logo + nimi)", style = MaterialTheme.typography.labelMedium)
            ColorSwatchPicker(
                selectedColorHex = homeBgColor,
                onColorSelected  = { homeBgColor = it }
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

            // Save home team button — only shown when a name is entered
            if (homeName.isNotBlank()) {
                OutlinedButton(
                    onClick  = {
                        onSaveTeam(homeTeamId, homeName, homeShortName.trim().ifBlank { homeName.take(8) }, homeLogoUrl, homeRosterLocal, homeBgColor)
                        homeTeamId = homeTeamId ?: homeName // stable id after first save
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Tallenna \"$homeName\" joukkueeksi")
                }
            }

            HorizontalDivider()

            // ── Away team ──────────────────────────────────────────────
            Text("Vierasjoukkue", style = MaterialTheme.typography.labelLarge)

            TeamPickerDropdown(
                label      = if (awayName.isBlank()) "Valitse tallennettu joukkue" else "Vaihda joukkue: $awayName",
                savedTeams = savedTeams,
                onSelected = { team ->
                    awayTeamId      = team.id
                    awayName        = team.name
                    awayShortName   = team.shortName
                    awayLogoUrl     = team.logoUri
                    awayRosterLocal = team.rosterCsv
                    awayBgColor     = team.bgColorHex
                },
                onDelete   = { onDeleteTeam(it.id) }
            )

            OutlinedTextField(
                value         = awayName,
                onValueChange = { awayName = it; awayTeamId = null },
                label         = { Text("Joukkueen nimi") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value         = awayShortName,
                onValueChange = { if (it.length <= 8) awayShortName = it },
                label         = { Text("Lyhenne (scoreboard, enintään 8 merkkiä)") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                OutlinedTextField(
                    value         = awayLogoUrl,
                    onValueChange = { awayLogoUrl = it },
                    label         = { Text("Logo URL (valinnainen)") },
                    singleLine    = true,
                    modifier      = Modifier.weight(1f)
                )
                IconButton(onClick = { awayLogoPicker.launch(arrayOf("image/*")) }) {
                    Icon(Icons.Filled.AddPhotoAlternate, contentDescription = "Valitse logokuva puhelimesta")
                }
            }
            Text("Taustaväri (logo + nimi)", style = MaterialTheme.typography.labelMedium)
            ColorSwatchPicker(
                selectedColorHex = awayBgColor,
                onColorSelected  = { awayBgColor = it }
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

            // Save away team button — only shown when a name is entered
            if (awayName.isNotBlank()) {
                OutlinedButton(
                    onClick  = {
                        onSaveTeam(awayTeamId, awayName, awayShortName.trim().ifBlank { awayName.take(8) }, awayLogoUrl, awayRosterLocal, awayBgColor)
                        awayTeamId = awayTeamId ?: awayName
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Tallenna \"$awayName\" joukkueeksi")
                }
            }

            Button(
                onClick  = {
                    onStart(
                        homeName.trim(), awayName.trim(),
                        homeShortName.trim().ifBlank { homeName.trim() },
                        awayShortName.trim().ifBlank { awayName.trim() },
                        homeLogoUrl.trim(), awayLogoUrl.trim(),
                        homeBgColor.trim(), awayBgColor.trim(),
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
    games: List<Game>,
    selectedGame: Game?,
    fetchState: RosterFetchState,
    onToggle: () -> Unit,
    onHomeChange: (String) -> Unit,
    onAwayChange: (String) -> Unit,
    onSelectGame: (Game) -> Unit,
    onFetchHomeRoster: (TeamId) -> Unit,
    onFetchAwayRoster: (TeamId) -> Unit,
    onSave: () -> Unit,
) {
    val isFetching = fetchState is RosterFetchState.Loading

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

                    if (games.isNotEmpty()) {
                        Text(
                            "Kokoonpanot haetaan automaattisesti Torneopalista tästä ottelusta — \"Hae\"-painikkeella voi hakea uudelleen:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        GameRefDropdown(
                            games      = games,
                            selected   = selectedGame,
                            onSelected = onSelectGame
                        )
                    }

                    Row(
                        verticalAlignment     = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value           = homeRosterLocal,
                            onValueChange   = onHomeChange,
                            label           = { Text("Kotijoukkue CSV") },
                            placeholder     = { Text("7,Mäkinen\n15,Virtanen") },
                            modifier        = Modifier.weight(1f),
                            minLines        = 3,
                            maxLines        = 10,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
                        )
                        OutlinedButton(
                            onClick  = { selectedGame?.let { onFetchHomeRoster(it.homeTeam.id) } },
                            enabled  = selectedGame != null && !isFetching
                        ) {
                            Text("Hae uudelleen")
                        }
                    }
                    Row(
                        verticalAlignment     = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value           = awayRosterLocal,
                            onValueChange   = onAwayChange,
                            label           = { Text("Vierasjoukkue CSV") },
                            placeholder     = { Text("5,Nieminen\n8,Leinonen") },
                            modifier        = Modifier.weight(1f),
                            minLines        = 3,
                            maxLines        = 10,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
                        )
                        OutlinedButton(
                            onClick  = { selectedGame?.let { onFetchAwayRoster(it.awayTeam.id) } },
                            enabled  = selectedGame != null && !isFetching
                        ) {
                            Text("Hae uudelleen")
                        }
                    }

                    if (isFetching) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Haetaan kokoonpanoa Torneopalista…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (fetchState is RosterFetchState.Error) {
                        Text(
                            "Virhe: ${fetchState.message}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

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

/** Compact dropdown listing [games] as "Home vs Away" — used to pick which teams' rosters to fetch. */
@Composable
private fun GameRefDropdown(
    games: List<Game>,
    selected: Game?,
    onSelected: (Game) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }

    Box {
        OutlinedButton(
            onClick  = { expanded = !expanded },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                selected?.let { "${it.homeTeam.name} vs ${it.awayTeam.name}" } ?: "Valitse ottelu",
                modifier = Modifier.weight(1f)
            )
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }

        DropdownMenu(
            expanded         = expanded,
            onDismissRequest = { expanded = false }
        ) {
            games.forEach { game ->
                DropdownMenuItem(
                    text    = { Text("${game.homeTeam.name} vs ${game.awayTeam.name}") },
                    onClick = { onSelected(game); expanded = false }
                )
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
