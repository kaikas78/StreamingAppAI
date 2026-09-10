package com.example.salibandystreamingapp.domain.model

/** A named RTMP/YouTube stream key the operator has saved for quick reuse. */
data class SavedStreamKey(
    val id: String,
    val name: String,
    val key: String
)
