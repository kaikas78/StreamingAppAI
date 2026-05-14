package com.example.salibandystreamingapp.infrastructure.streaming

import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.math.pow

data class ReconnectionPolicy(
    val maxRetries: Int = 5,
    val initialDelayMs: Long = 1_000L,
    val maxDelayMs: Long = 30_000L,
    val backoffMultiplier: Double = 2.0
) {
    suspend fun delayBeforeRetry(retryCount: Int) {
        val delayMs = min(
            (initialDelayMs * backoffMultiplier.pow(retryCount.toDouble())).toLong(),
            maxDelayMs
        )
        delay(delayMs)
    }

    fun shouldRetry(retryCount: Int) = retryCount < maxRetries
}
