package com.example.salibandystreamingapp.infrastructure.di

import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import com.example.salibandystreamingapp.infrastructure.torneopal.TorneopalApiAdapter
import com.example.salibandystreamingapp.infrastructure.torneopal.TorneopalApiService
import com.example.salibandystreamingapp.infrastructure.torneopal.TorneopalAuthInterceptor
import com.example.salibandystreamingapp.infrastructure.torneopal.TorneopalErrorInterceptor
import com.example.salibandystreamingapp.infrastructure.youtube.GoogleAuthService
import com.example.salibandystreamingapp.infrastructure.youtube.YouTubeDataApiService
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    // Confirmed by live testing (Sept 2026): the ".fi" host returns
    // structurally valid-looking API error envelopes for bad calls, but a
    // *successful* getMatches call only works against ".net" — the host the
    // production tulospalvelu.salibandy.fi site itself calls.
    private const val TORNEOPAL_BASE_URL = "https://salibandy-api.torneopal.net/taso/rest/"

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true  // treats JSON null for non-null fields as the default value
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(configurationPort: ConfigurationPort): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(TorneopalAuthInterceptor(configurationPort))
            .addInterceptor(HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BODY
            })
            .addInterceptor(TorneopalErrorInterceptor())
            .build()

    @Provides
    @Singleton
    fun provideRetrofit(okHttpClient: OkHttpClient, json: Json): Retrofit =
        Retrofit.Builder()
            .baseUrl(TORNEOPAL_BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()

    @Provides
    @Singleton
    fun provideTorneopalApiService(retrofit: Retrofit): TorneopalApiService =
        retrofit.create(TorneopalApiService::class.java)

    // ── YouTube / Google OAuth2 Retrofit ─────────────────────────────────────

    /** Bare OkHttpClient without Torneopal interceptors — used for YouTube & Google APIs. */
    @Provides
    @Singleton
    @Named("plain")
    fun providePlainOkHttpClient(): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BODY
            })
            .build()

    @Provides
    @Singleton
    fun provideGoogleAuthService(
        @Named("plain") okHttpClient: OkHttpClient,
        json: Json
    ): GoogleAuthService =
        Retrofit.Builder()
            .baseUrl("https://oauth2.googleapis.com/")
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(GoogleAuthService::class.java)

    @Provides
    @Singleton
    @Named("youtubeDataApi")
    fun provideYouTubeDataApiService(
        @Named("plain") okHttpClient: OkHttpClient,
        json: Json
    ): YouTubeDataApiService =
        Retrofit.Builder()
            .baseUrl("https://www.googleapis.com/youtube/v3/")
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(YouTubeDataApiService::class.java)
}
