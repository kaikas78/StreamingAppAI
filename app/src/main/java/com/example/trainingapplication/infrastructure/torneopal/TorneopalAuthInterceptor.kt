package com.example.trainingapplication.infrastructure.torneopal

import com.example.trainingapplication.domain.port.outbound.ConfigurationPort
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Response

class TorneopalAuthInterceptor(
    private val configPort: ConfigurationPort
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val apiKey = runBlocking { configPort.getTorneopalApiKey() }
        val newRequest = chain.request().newBuilder()
            .addHeader("X-Api-Key", apiKey ?: "")
            .build()
        return chain.proceed(newRequest)
    }
}
