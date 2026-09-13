package com.example.salibandystreamingapp.infrastructure.torneopal

import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Response

class TorneopalAuthInterceptor(
    private val configPort: ConfigurationPort
) : Interceptor {

    companion object {
        /**
         * Marker header set on [TorneopalApiService.getTeamNoAuth] via a
         * Retrofit `@Headers` annotation. It never actually reaches
         * Torneopal — it's stripped here, and its only effect is to skip
         * adding our club-scoped api_key to this one request, so an
         * opponent's team_id (which the api_key would get "Not authorized"
         * for) can still be fetched the same key-less way the public
         * tulospalvelu.salibandy.fi results site fetches it.
         */
        const val SKIP_API_KEY_HEADER = "X-Torneopal-Skip-Api-Key"
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()

        if (request.header(SKIP_API_KEY_HEADER) != null) {
            val cleanedRequest = request.newBuilder()
                .removeHeader(SKIP_API_KEY_HEADER)
                .build()
            return chain.proceed(cleanedRequest)
        }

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
