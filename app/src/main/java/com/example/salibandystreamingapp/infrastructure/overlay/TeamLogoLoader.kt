package com.example.salibandystreamingapp.infrastructure.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject

private const val TAG = "TeamLogoLoader"

/**
 * Loads and caches team-logo bitmaps for the GL stream overlay
 * ([ScoreboardRenderer]/[OpenGlOverlayAdapter]).
 *
 * The on-phone preview (Compose's `TeamLogo` + Coil) and the actual encoded
 * stream overlay are two entirely separate rendering paths — Coil has no
 * part in what gets muxed into the outgoing video. Without this class the
 * stream overlay never loaded a logo image at all (it only ever drew team
 * names/score/clock text), which is why logos could show on the phone but
 * never in the YouTube output.
 *
 * Supports both a `content://`/`file://` URI (a photo picked on the phone)
 * and a plain `http://`/`https://` URL (typed into the logo field), since
 * a team's logo can be set either way.
 *
 * All loading methods are blocking — always call them from an IO thread.
 * [OpenGlOverlayAdapter.updateScoreboard] is invoked from the main thread
 * roughly once a second (clock tick) plus on score/name changes, so it
 * never calls [loadBitmap] directly; it only ever reads whatever is already
 * cached via [getCached] and fires a background [loadBitmap] the first time
 * a given URI is seen, exactly mirroring how [LocalAdRenderer] is used for
 * advertisement images. The logo then simply appears on the next overlay
 * push once decoding finishes, the same "shows up once ready" behaviour the
 * Compose preview already has.
 */
class TeamLogoLoader @Inject constructor(
    @ApplicationContext private val context: Context
) {
    // Only successful decodes are cached (key present => Bitmap). A failed
    // attempt is NOT cached — a permission grant that hadn't propagated yet,
    // a transient network hiccup, or an app restart racing the SAF permission
    // being (re)persisted would otherwise wedge that URI as "tried and
    // failed" forever, since OpenGlOverlayAdapter/this loader live for the
    // whole app process. Not caching failures means updateScoreboard() just
    // keeps retrying on every tick until it succeeds — cheap, since there are
    // only ever one or two logo URIs in play at a time.
    private val cache = mutableMapOf<String, Bitmap>()

    /** Non-blocking cache lookup — safe to call from any thread. */
    fun getCached(uriString: String): Bitmap? = cache[uriString]

    /** Whether [uriString] has already been successfully decoded and cached. */
    fun isCached(uriString: String): Boolean = cache.containsKey(uriString)

    /**
     * Decodes and caches the logo at [uriString]. Blocking — call from an IO
     * thread/dispatcher only. Returns null (without caching) on failure so a
     * later call can retry.
     */
    fun loadBitmap(uriString: String): Bitmap? {
        cache[uriString]?.let { return it }
        val bitmap = try {
            val uri = Uri.parse(uriString)
            when (uri.scheme?.lowercase()) {
                "http", "https" -> loadFromNetwork(uriString)
                else             -> loadFromContentResolver(uri)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load team logo from $uriString (will retry)", e)
            null
        }
        if (bitmap != null) cache[uriString] = bitmap
        return bitmap
    }

    private fun loadFromContentResolver(uri: Uri): Bitmap? =
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }

    private fun loadFromNetwork(urlString: String): Bitmap? {
        val connection = URL(urlString).openConnection() as HttpURLConnection
        connection.connectTimeout = 5000
        connection.readTimeout = 5000
        connection.instanceFollowRedirects = true
        return try {
            connection.inputStream.use { BitmapFactory.decodeStream(it) }
        } finally {
            connection.disconnect()
        }
    }

    fun release() {
        cache.values.forEach { it.recycle() }
        cache.clear()
    }
}
