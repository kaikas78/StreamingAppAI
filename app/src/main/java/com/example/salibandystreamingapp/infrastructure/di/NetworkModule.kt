package com.example.salibandystreamingapp.infrastructure.di

import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import com.example.salibandystreamingapp.infrastructure.torneopal.TorneopalApiAdapter
import com.example.salibandystreamingapp.infrastructure.torneopal.TorneopalApiService
import com.example.salibandystreamingapp.infrastructure.torneopal.TorneopalAuthInterceptor
import com.example.salibandystreamingapp.infrastructure.torneopal.TorneopalErrorInterceptor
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
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    private const val TORNEOPAL_BASE_URL = "https://salibandy-api.torneopal.fi/taso/rest/"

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
}
