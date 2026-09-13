package com.example.salibandystreamingapp.infrastructure.torneopal

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * Intercepts non-2xx responses and throws a readable [IOException] with the
 * actual response body (e.g. "No Api key provided") instead of letting the
 * JSON converter crash on non-JSON text.
 *
 * Also guards against a second, HTTP-200 failure mode confirmed by live
 * testing: some Torneopal calls (`getTeam` in particular) don't report an
 * unauthorized/not-found team_id as a normal `{"call":{"status":"error",...}}`
 * body the way `getMatches` does — instead they return HTTP 200 with a raw
 * PHP `var_dump()` string starting with `"array(...)"`, seen for both a
 * team_id belonging to a different club than this api_key is authorized for,
 * and a team_id that doesn't exist at all. Left alone, that reaches
 * kotlinx.serialization as the response body and fails with a cryptic
 * "Unexpected JSON token at offset 0. Expected start of object but had 'a'"
 * — this turns that into a message that actually explains what happened.
 */
class TorneopalErrorInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (!response.isSuccessful) {
            val errorBody = response.peekBody(Long.MAX_VALUE).string().trim()
            val message = "Torneopal API error ${response.code}: $errorBody"
            throw IOException(message)
        }
        val peeked = response.peekBody(2_048).string().trim()
        if (peeked.isNotEmpty() && peeked[0] != '{' && peeked[0] != '[') {
            throw IOException(
                "Torneopal did not return usable data for this request — this usually " +
                    "means the team_id isn't accessible with this api_key (a different " +
                    "club's team, or a team_id that doesn't exist). Raw response: " +
                    peeked.take(200)
            )
        }
        return response
    }
}
