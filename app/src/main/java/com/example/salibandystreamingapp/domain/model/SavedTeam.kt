package com.example.salibandystreamingapp.domain.model

data class SavedTeam(
    val id: String,
    val name: String,
    val shortName: String,
    val logoUri: String,
    val rosterCsv: String,
    /** ARGB hex color, e.g. "#CC1976D2". Blank means "use the default color". */
    val bgColorHex: String = ""
)
