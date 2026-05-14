package com.example.salibandystreamingapp.infrastructure.torneopal

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * Intercepts non-2xx responses and throws a readable [IOException] with the
 * actual response body (e.g. "No Api key provided") instead of letting the
 * JSON converter crash on non-JSON text.
 */
class TorneopalErrorInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (!response.isSuccessful) {
            val errorBody = response.peekBody(Long.MAX_VALUE).string().trim()
            val message = "Torneopal API error ${response.code}: $errorBody"
            throw IOException(message)
        }
        return response
    }
}
