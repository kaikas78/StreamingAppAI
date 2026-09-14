package com.example.salibandystreamingapp.infrastructure.torneopal

import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Response

class TorneopalAuthInterceptor(
    private val configPort: ConfigurationPort
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val apiKey = runBlocking { configPort.getTorneopalApiKey() }

        // Build request with the API key both as a query param and as a header,
        // because different Torneopal endpoint versions use different conventions.
        val originalUrl = chain.request().url
        val newUrl = if (!apiKey.isNullOrBlank()) {
            originalUrl.newBuilder()
                .addQueryParameter("api_key", apiKey)
                .build()
        } else {
            originalUrl
        }

        val newRequest = chain.request().newBuilder()
            .url(newUrl)
            .apply { if (!apiKey.isNullOrBlank()) addHeader("X-Api-Key", apiKey) }
            .build()

        return chain.proceed(newRequest)
    }
}
