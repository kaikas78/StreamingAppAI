package com.example.salibandystreamingapp.domain.port.outbound

import com.example.salibandystreamingapp.domain.model.YouTubeBroadcast

interface YouTubeApiPort {
    /** Build the Google OAuth2 authorization URL for Chrome Custom Tab. */
    fun buildAuthUrl(clientId: String, codeChallenge: String): String

    /**
     * Exchange the authorization [code] for an (accessToken, refreshToken) pair.
     * Returns failure if the exchange or network call fails.
     */
    suspend fun exchangeCodeForTokens(
        code: String,
        codeVerifier: String,
        clientId: String
    ): Result<Pair<String, String>>

    /**
     * Use the stored [refreshToken] to obtain a fresh access token.
     * Returns the new access token or failure.
     */
    suspend fun refreshAccessToken(
        refreshToken: String,
        clientId: String
    ): Result<String>

    /**
     * Fetch upcoming scheduled broadcasts for the authenticated user.
     * Includes the RTMP stream key from each broadcast's bound LiveStream.
     */
    suspend fun getUpcomingBroadcasts(accessToken: String): Result<List<YouTubeBroadcast>>

    /**
     * Transition the given broadcast to "live" status, making it publicly visible
     * on YouTube. Called when RTMP connection succeeds so the stream goes live
     * automatically without requiring manual action in YouTube Studio.
     * Requires "youtube" OAuth scope. Returns failure if the broadcast is not in
     * a transitionable state (e.g. already complete) — callers should treat this
     * as non-fatal.
     */
    suspend fun transitionBroadcastToLive(
        accessToken: String,
        broadcastId: String
    ): Result<Unit>

    /**
     * Transition the given broadcast to "complete" status, ending the live stream
     * immediately on the YouTube side.
     * Requires "youtube" OAuth scope (not youtube.readonly).
     * Returns failure if the API call fails (e.g. token expired, wrong state).
     */
    suspend fun transitionBroadcastToComplete(
        accessToken: String,
        broadcastId: String
    ): Result<Unit>
}
