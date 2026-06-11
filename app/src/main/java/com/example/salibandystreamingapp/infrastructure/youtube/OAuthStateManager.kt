package com.example.salibandystreamingapp.infrastructure.youtube

import android.util.Base64
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.security.MessageDigest
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Singleton that manages in-flight PKCE state and routes the OAuth2 auth-code
 * callback from [MainActivity] to whoever is currently listening (SettingsViewModel).
 *
 * Using a singleton avoids cross-lifecycle state issues: MainActivity receives
 * the redirect intent and calls [onAuthCodeReceived]; SettingsViewModel collects
 * [authCodeFlow] to react.
 */
@Singleton
class OAuthStateManager @Inject constructor() {

    /** PKCE code verifier for the most recently opened auth session. */
    @Volatile private var codeVerifier: String? = null

    /**
     * Emits the authorization code once when the OAuth redirect is received.
     * Replay 0: the code is consumed exactly once.
     */
    private val _authCodeFlow = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val authCodeFlow = _authCodeFlow.asSharedFlow()

    /** Generate and store a fresh PKCE code verifier. Returns the verifier. */
    fun generateAndStoreCodeVerifier(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        val verifier = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        codeVerifier = verifier
        return verifier
    }

    /** SHA-256 PKCE code challenge derived from the stored code verifier. */
    fun buildCodeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    /** Retrieve the stored code verifier (consumed once). */
    fun consumeCodeVerifier(): String? {
        val v = codeVerifier
        codeVerifier = null
        return v
    }

    /** Called from MainActivity.onNewIntent() when the OAuth redirect arrives. */
    fun onAuthCodeReceived(code: String) {
        _authCodeFlow.tryEmit(code)
    }
}
