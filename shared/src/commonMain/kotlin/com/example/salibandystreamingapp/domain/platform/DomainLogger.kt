package com.example.salibandystreamingapp.domain.platform

/**
 * Minimal logging hook so use cases can emit diagnostic warnings without the
 * domain layer depending on `android.util.Log` (which doesn't exist outside
 * Android). Keep this to warnings/errors worth surfacing in production
 * Logcat (or the iOS equivalent) — anything more structured should go
 * through a proper outbound port.
 */
expect fun logWarning(tag: String, message: String, throwable: Throwable? = null)
