package com.example.salibandystreamingapp.infrastructure.youtube.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ── OAuth2 token response ─────────────────────────────────────────────────────

@Serializable
data class TokenResponseDto(
    @SerialName("access_token")  val accessToken: String  = "",
    @SerialName("refresh_token") val refreshToken: String = "",
    @SerialName("expires_in")    val expiresIn: Int       = 0,
    @SerialName("token_type")    val tokenType: String    = ""
)

// ── YouTube liveBroadcasts list ───────────────────────────────────────────────

@Serializable
data class BroadcastListResponseDto(
    val items: List<BroadcastItemDto> = emptyList()
)

@Serializable
data class BroadcastItemDto(
    val id: String = "",
    val snippet: BroadcastSnippetDto = BroadcastSnippetDto(),
    val status: BroadcastStatusDto = BroadcastStatusDto(),
    val contentDetails: BroadcastContentDetailsDto = BroadcastContentDetailsDto()
)

@Serializable
data class BroadcastSnippetDto(
    val title: String = "",
    @SerialName("scheduledStartTime") val scheduledStartTime: String = ""
)

@Serializable
data class BroadcastStatusDto(
    @SerialName("lifeCycleStatus") val lifeCycleStatus: String = ""
)

@Serializable
data class BroadcastContentDetailsDto(
    @SerialName("boundStreamId") val boundStreamId: String = ""
)

// ── YouTube liveStreams list ───────────────────────────────────────────────────

@Serializable
data class LiveStreamListResponseDto(
    val items: List<LiveStreamItemDto> = emptyList()
)

@Serializable
data class LiveStreamItemDto(
    val id: String = "",
    val cdn: LiveStreamCdnDto = LiveStreamCdnDto()
)

@Serializable
data class LiveStreamCdnDto(
    val ingestionInfo: IngestionInfoDto = IngestionInfoDto()
)

@Serializable
data class IngestionInfoDto(
    @SerialName("streamName") val streamName: String = ""
)
