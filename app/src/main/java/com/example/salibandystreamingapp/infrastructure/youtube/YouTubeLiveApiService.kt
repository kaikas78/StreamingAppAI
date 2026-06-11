package com.example.salibandystreamingapp.infrastructure.youtube

import com.example.salibandystreamingapp.infrastructure.youtube.dto.BroadcastListResponseDto
import com.example.salibandystreamingapp.infrastructure.youtube.dto.LiveStreamListResponseDto
import com.example.salibandystreamingapp.infrastructure.youtube.dto.TokenResponseDto
import okhttp3.ResponseBody
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Query

/** Retrofit service for Google OAuth2 token exchange (base URL: https://oauth2.googleapis.com/). */
interface GoogleAuthService {

    @FormUrlEncoded
    @POST("token")
    suspend fun exchangeCode(
        @Field("code")          code: String,
        @Field("code_verifier") codeVerifier: String,
        @Field("redirect_uri")  redirectUri: String,
        @Field("client_id")     clientId: String,
        @Field("grant_type")    grantType: String = "authorization_code"
    ): TokenResponseDto

    @FormUrlEncoded
    @POST("token")
    suspend fun refreshToken(
        @Field("refresh_token") refreshToken: String,
        @Field("client_id")     clientId: String,
        @Field("grant_type")    grantType: String = "refresh_token"
    ): TokenResponseDto
}

/** Retrofit service for YouTube Data API v3 (base URL: https://www.googleapis.com/youtube/v3/). */
interface YouTubeDataApiService {

    @GET("liveBroadcasts")
    suspend fun listBroadcasts(
        @Header("Authorization") bearerToken: String,
        @Query("part")            part: String = "snippet,status,contentDetails",
        @Query("broadcastStatus") broadcastStatus: String = "upcoming",
        @Query("mine")            mine: Boolean = true,
        @Query("maxResults")      maxResults: Int = 20
    ): BroadcastListResponseDto

    @GET("liveStreams")
    suspend fun listLiveStreams(
        @Header("Authorization") bearerToken: String,
        @Query("part")           part: String = "cdn",
        @Query("id")             id: String,
        @Query("mine")           mine: Boolean = true
    ): LiveStreamListResponseDto

    /**
     * Transition a live broadcast to a new lifecycle status.
     * Use broadcastStatus="complete" to end the broadcast immediately.
     * Requires the "youtube" OAuth scope (not youtube.readonly).
     */
    @POST("liveBroadcasts/transition")
    suspend fun transitionBroadcast(
        @Header("Authorization")  bearerToken: String,
        @Query("broadcastStatus") broadcastStatus: String,
        @Query("id")              id: String,
        @Query("part")            part: String = "status"
    ): ResponseBody
}
