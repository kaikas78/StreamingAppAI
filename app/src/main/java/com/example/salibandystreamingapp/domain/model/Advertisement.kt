package com.example.salibandystreamingapp.domain.model

data class Advertisement(
    val id: String,
    val name: String,
    /** Publicly reachable URL of the advertisement image (JPEG / PNG / WebP). */
    val imageUrl: String,
    val durationSeconds: Int = 30,
    val order: Int
)
