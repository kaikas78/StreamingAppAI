package com.example.salibandystreamingapp.infrastructure.youtube

import android.util.Log
import com.example.salibandystreamingapp.domain.model.YouTubeBroadcast
import com.example.salibandystreamingapp.domain.port.outbound.YouTubeApiPort
import retrofit2.HttpException
import java.time.Instant
import javax.inject.Inject
import javax.inject.Named

class YouTubeApiAdapter @Inject constructor(
    private val googleAuthService: GoogleAuthService,
    @Named("youtubeDataApi") private val youTubeDataApiService: YouTubeDataApiService
) : YouTubeApiPort {

    companion object {
        const val REDIRECT_URI = "com.example.salibandystreamingapp:/oauth2callback"
        private const val AUTH_BASE = "https://accounts.google.com/o/oauth2/v2/auth"
        private const val SCOPE = "https://www.googleapis.com/auth/youtube"
    }

    override fun buildAuthUrl(clientId: String, codeChallenge: String): String =
        buildString {
            append(AUTH_BASE)
            append("?client_id=").append(clientId)
            append("&redirect_uri=").append(REDIRECT_URI)
            append("&response_type=code")
            append("&scope=").append(SCOPE)
            append("&code_challenge=").append(codeChallenge)
            append("&code_challenge_method=S256")
            append("&access_type=offline")
            append("&prompt=consent")   // always show consent so refresh_token is returned
        }

    override suspend fun exchangeCodeForTokens(
        code: String,
        codeVerifier: String,
        clientId: String
    ): Result<Pair<String, String>> = runCatching {
        val response = googleAuthService.exchangeCode(
            code         = code,
            codeVerifier = codeVerifier,
            redirectUri  = REDIRECT_URI,
            clientId     = clientId
        )
        Pair(response.accessToken, response.refreshToken)
    }

    override suspend fun refreshAccessToken(
        refreshToken: String,
        clientId: String
    ): Result<String> = runCatching {
        val response = googleAuthService.refreshToken(
            refreshToken = refreshToken,
            clientId     = clientId
        )
        response.accessToken
    }

    override suspend fun getUpcomingBroadcasts(accessToken: String): Result<List<YouTubeBroadcast>> =
        runCatching {
            val bearer = "Bearer $accessToken"
            val broadcastResponse = youTubeDataApiService.listBroadcasts(bearer)

            // Collect all distinct boundStreamIds so we can batch-fetch stream keys.
            val streamIds = broadcastResponse.items
                .map { it.contentDetails.boundStreamId }
                .filter { it.isNotBlank() }
                .distinct()

            // Fetch stream key for each bound LiveStream (batch if possible).
            val streamKeyById = if (streamIds.isEmpty()) emptyMap()
            else {
                val streamResponse = youTubeDataApiService.listLiveStreams(
                    bearerToken = bearer,
                    id = streamIds.joinToString(",")
                )
                streamResponse.items.associate { it.id to it.cdn.ingestionInfo.streamName }
            }

            broadcastResponse.items.map { item ->
                val scheduledMs = runCatching {
                    Instant.parse(item.snippet.scheduledStartTime).toEpochMilli()
                }.getOrDefault(0L)

                YouTubeBroadcast(
                    id                = item.id,
                    title             = item.snippet.title,
                    scheduledStartMs  = scheduledMs,
                    lifeCycleStatus   = item.status.lifeCycleStatus,
                    streamKey         = streamKeyById[item.contentDetails.boundStreamId] ?: ""
                )
            }
                // When multiple broadcasts share the same stream key (e.g. a past
                // scheduled broadcast that was never cleaned up alongside a new one),
                // YouTube's ingestion pipeline is bound to the oldest broadcast.
                // Keep only the oldest (lowest scheduledStartMs) per stream key so
                // the app always selects and transitions the correct broadcast.
                .groupBy { it.streamKey }
                .values
                .map { group -> group.minByOrNull { it.scheduledStartMs } ?: group.first() }
                .sortedBy { it.scheduledStartMs }
        }

    override suspend fun transitionBroadcastToLive(
        accessToken: String,
        broadcastId: String
    ): Result<Unit> = transitionBroadcast(accessToken, broadcastId, "live")

    override suspend fun transitionBroadcastToComplete(
        accessToken: String,
        broadcastId: String
    ): Result<Unit> = transitionBroadcast(accessToken, broadcastId, "complete")

    /**
     * Calls the YouTube liveBroadcasts.transition API and maps the result.
     *
     * A `400 redundantTransition` response means the broadcast is already in the
     * requested state — that is treated as success so the caller doesn't keep
     * retrying unnecessarily.
     *
     * All other HTTP errors are returned as [Result.failure] so the caller can
     * decide whether to retry or surface them to the user.
     */
    private suspend fun transitionBroadcast(
        accessToken: String,
        broadcastId: String,
        targetStatus: String
    ): Result<Unit> = try {
        youTubeDataApiService.transitionBroadcast(
            bearerToken     = "Bearer $accessToken",
            broadcastStatus = targetStatus,
            id              = broadcastId
        ).close()
        Result.success(Unit)
    } catch (e: HttpException) {
        val body = e.response()?.errorBody()?.string().orEmpty()
        Log.w("YouTubeApiAdapter", "transitionBroadcast($targetStatus) HTTP ${e.code()}: $body")
        // redundantTransition = already in this state → treat as success
        if (e.code() == 400 && "redundantTransition" in body) {
            Result.success(Unit)
        } else {
            Result.failure(e)
        }
    } catch (e: Exception) {
        Log.w("YouTubeApiAdapter", "transitionBroadcast($targetStatus) error: ${e.message}")
        Result.failure(e)
    }
}
