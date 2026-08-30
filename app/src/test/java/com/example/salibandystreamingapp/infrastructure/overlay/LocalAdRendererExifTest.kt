package com.example.salibandystreamingapp.infrastructure.overlay

import androidx.exifinterface.media.ExifInterface
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Tests the pure EXIF-orientation-to-transform mapping used to fix advertisement
 * photos rendering sideways/upside down during streaming (the GL overlay pipeline
 * uploads raw bitmap pixels and ignores EXIF metadata, unlike the Coil-based
 * ad-picker preview). No Android runtime/Robolectric needed — [ExifInterface]'s
 * ORIENTATION_* constants are plain compile-time ints.
 */
class LocalAdRendererExifTest {

    @Test
    fun `normal orientation is identity`() {
        val transform = exifTransformFor(ExifInterface.ORIENTATION_NORMAL)
        assertTrue(transform.isIdentity)
    }

    @Test
    fun `undefined orientation is treated as identity`() {
        val transform = exifTransformFor(ExifInterface.ORIENTATION_UNDEFINED)
        assertTrue(transform.isIdentity)
    }

    @Test
    fun `rotate 90 maps to 90 degree rotation with no flip`() {
        val transform = exifTransformFor(ExifInterface.ORIENTATION_ROTATE_90)
        assertEquals(90, transform.rotationDegrees)
        assertFalse(transform.flipHorizontal)
        assertFalse(transform.flipVertical)
        assertFalse(transform.isIdentity)
    }

    @Test
    fun `rotate 180 maps to 180 degree rotation`() {
        val transform = exifTransformFor(ExifInterface.ORIENTATION_ROTATE_180)
        assertEquals(180, transform.rotationDegrees)
    }

    @Test
    fun `rotate 270 maps to 270 degree rotation`() {
        val transform = exifTransformFor(ExifInterface.ORIENTATION_ROTATE_270)
        assertEquals(270, transform.rotationDegrees)
    }

    @Test
    fun `flip horizontal maps to horizontal flip with no rotation`() {
        val transform = exifTransformFor(ExifInterface.ORIENTATION_FLIP_HORIZONTAL)
        assertEquals(0, transform.rotationDegrees)
        assertTrue(transform.flipHorizontal)
        assertFalse(transform.flipVertical)
    }

    @Test
    fun `flip vertical maps to vertical flip with no rotation`() {
        val transform = exifTransformFor(ExifInterface.ORIENTATION_FLIP_VERTICAL)
        assertEquals(0, transform.rotationDegrees)
        assertTrue(transform.flipVertical)
    }

    @Test
    fun `transpose maps to 90 degree rotation plus horizontal flip`() {
        val transform = exifTransformFor(ExifInterface.ORIENTATION_TRANSPOSE)
        assertEquals(90, transform.rotationDegrees)
        assertTrue(transform.flipHorizontal)
    }

    @Test
    fun `transverse maps to 270 degree rotation plus horizontal flip`() {
        val transform = exifTransformFor(ExifInterface.ORIENTATION_TRANSVERSE)
        assertEquals(270, transform.rotationDegrees)
        assertTrue(transform.flipHorizontal)
    }

    @Test
    fun `unknown orientation value falls back to identity`() {
        val transform = exifTransformFor(orientation = 999)
        assertTrue(transform.isIdentity)
    }
}
