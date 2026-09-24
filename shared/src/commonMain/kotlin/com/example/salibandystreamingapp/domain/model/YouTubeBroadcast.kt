package com.example.salibandystreamingapp.domain.model

/**
 * A YouTube Live scheduled broadcast with its associated RTMP stream key.
 *
 * @param id             YouTube broadcast ID.
 * @param title          Human-readable title as set in YouTube Studio.
 * @param scheduledStartMs Epoch-millisecond scheduled start time (0 if unknown).
 * @param lifeCycleStatus YouTube broadcast lifecycle status: "created", "ready",
 *                        "testStarted", "live", "complete".
 * @param streamKey      RTMP stream key (streamName) from the bound LiveStream object.
 *                       Empty string if the stream info could not be fetched.
 */
data class YouTubeBroadcast(
    val id: String,
    val title: String,
    val scheduledStartMs: Long,
    val lifeCycleStatus: String,
    val streamKey: String
) {
    /** True if YouTube considers this broadcast ready to go live. */
    val isReady: Boolean get() = lifeCycleStatus in setOf("ready", "testStarted", "live")
}
