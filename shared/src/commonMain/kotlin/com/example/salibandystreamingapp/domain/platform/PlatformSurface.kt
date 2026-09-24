package com.example.salibandystreamingapp.domain.platform

/**
 * Opaque handle to a platform-native rendering target (the encoder's input
 * surface, the camera's preview target, etc.).
 *
 * On Android this is `android.view.Surface` — see the `androidMain` actual.
 * A future iOS target would supply an actual backed by e.g. a
 * `CVPixelBuffer` pool or `CAMetalLayer`, since iOS has no direct `Surface`
 * equivalent.
 */
expect class PlatformSurface
