package com.example.trainingapplication.domain.model

data class Advertisement(
    val id: String,
    val name: String,
    val localImagePath: String,
    val durationSeconds: Int = 30,
    val order: Int
)
