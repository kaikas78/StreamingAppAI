package com.example.salibandystreamingapp.presentation.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt

/**
 * Preset background colors offered for quick tap-selection — team/scoreboard
 * zone colors. The first entry is always blank, meaning "use the default
 * scoreboard color" rather than a specific override. A broader palette than
 * a handful of primaries, since real team colors rarely land exactly on
 * "red" or "blue" — light/dark variants of each hue are included so more
 * teams' actual colors are one tap away. Anything still not close enough is
 * covered by the custom hex field in [ColorSwatchPicker] below.
 */
val SCOREBOARD_COLOR_SWATCHES: List<String> = listOf(
    "",            // "Oletus" — blank = inherit the default scoreboard color
    "#CC000000",   // black
    "#CC424242",   // dark gray
    "#CC9E9E9E",   // gray
    "#CCFFFFFF",   // white
    "#CCD32F2F",   // red
    "#CC8B0000",   // dark red / maroon
    "#CCEF6C00",   // orange
    "#CCF9A825",   // amber
    "#CCFBC02D",   // yellow
    "#CC388E3C",   // green
    "#CC1B5E20",   // dark green
    "#CC00838F",   // teal
    "#CC0097A7",   // cyan
    "#CC1976D2",   // blue
    "#CC0D47A1",   // navy
    "#CC7B1FA2",   // purple
    "#CCC2185B",   // magenta / pink
    "#CC5D4037",   // brown
)

/**
 * A horizontally-scrollable row of tappable color swatches, used everywhere
 * a team/scoreboard-zone background color can be picked — team setup, the
 * live "edit team" dialog during a stream, and the score/clock color dialog.
 * The first swatch is always a neutral "default" circle (an empty string),
 * matching how a blank color hex means "inherit" throughout the app's
 * scoreboard-color fields.
 *
 * Below the presets, a compact custom-hex field covers any color not in the
 * list (a team's exact official color, say) — type an ARGB/RGB hex value
 * and tap "Aseta" to apply it.
 */
@Composable
fun ColorSwatchPicker(
    selectedColorHex: String,
    onColorSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SCOREBOARD_COLOR_SWATCHES.forEach { hex ->
                val isSelected  = hex.equals(selectedColorHex, ignoreCase = true)
                val swatchColor = remember(hex) { parseSwatchColor(hex) }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .border(
                            width = if (isSelected) 3.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary
                                    else Color.Gray.copy(alpha = 0.4f),
                            shape = CircleShape
                        )
                        .padding(3.dp)
                        .background(swatchColor, CircleShape)
                        .clickable { onColorSelected(hex) }
                )
            }
        }

        var customHex by rememberSaveable(selectedColorHex) { mutableStateOf("") }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .border(1.dp, Color.Gray.copy(alpha = 0.4f), CircleShape)
                    .padding(2.dp)
                    .background(
                        parseSwatchColor(customHex.ifBlank { selectedColorHex }),
                        CircleShape
                    )
            )
            OutlinedTextField(
                value         = customHex,
                onValueChange = { customHex = it },
                label         = { Text("Oma väri (#AARRGGBB)") },
                singleLine    = true,
                modifier      = Modifier.weight(1f)
            )
            TextButton(onClick = { if (customHex.isNotBlank()) onColorSelected(customHex.trim()) }) {
                Text("Aseta")
            }
        }
    }
}

/** Blank = "no override" — rendered as a light neutral gray so it reads as empty. */
private fun parseSwatchColor(hex: String): Color =
    if (hex.isBlank()) Color(0xFFE0E0E0)
    else try {
        Color(hex.trim().toColorInt())
    } catch (_: Exception) {
        Color.Gray
    }
