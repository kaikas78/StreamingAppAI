package com.example.trainingapplication.infrastructure.di

import com.example.trainingapplication.domain.port.outbound.ConfigurationPort
import com.example.trainingapplication.infrastructure.torneopal.TorneopalApiAdapter
import com.example.trainingapplication.infrastructure.torneopal.TorneopalApiService
import com.example.trainingapplication.infrastructure.torneopal.TorneopalAuthInterceptor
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
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(configurationPort: ConfigurationPort): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(TorneopalAuthInterceptor(configurationPort))
            .addInterceptor(HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BODY
            })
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
