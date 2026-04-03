package com.example.trainingapplication.infrastructure.overlay

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import android.view.Surface
import com.example.trainingapplication.domain.model.Advertisement
import com.example.trainingapplication.domain.model.ScoreboardState
import com.example.trainingapplication.domain.port.outbound.OverlayRendererPort
import javax.inject.Inject

/**
 * OpenGL ES 2.0 overlay adapter.
 *
 * Pipeline:
 *   Camera2 SurfaceTexture (OES) → GL vertex/fragment shaders
 *     ├── full-screen video quad
 *     ├── scoreboard quad (Bitmap → GL texture, updated on score change)
 *     └── advertisement quad (Bitmap → GL texture, rotated by timer)
 *   → Output Surface (connected to MediaCodec input)
 */
class OpenGlOverlayAdapter @Inject constructor() : OverlayRendererPort {

    private var outputSurface: Surface? = null
    private var width: Int = 0
    private var height: Int = 0

    private val scoreboardRenderer = ScoreboardRenderer()
    private val adRenderer = AdRenderer()

    private var scoreboardTextureId = 0
    private var adTextureId = 0

    override fun initialize(outputSurface: Surface, width: Int, height: Int) {
        this.outputSurface = outputSurface
        this.width = width
        this.height = height
        initTextures()
    }

    override fun updateScoreboard(state: ScoreboardState) {
        val bitmap = scoreboardRenderer.render(state)
        uploadBitmapToTexture(bitmap, scoreboardTextureId)
        bitmap.recycle()
    }

    override fun updateAdvertisement(ad: Advertisement?) {
        if (ad != null) {
            val bitmap = adRenderer.loadAdvertisement(ad)
            if (bitmap != null) uploadBitmapToTexture(bitmap, adTextureId)
        }
    }

    override fun renderFrame(inputTexture: Int) {
        // Full GL render pass:
        // 1. bindInputTexture(inputTexture) and drawFullScreenQuad()  ← camera video
        // 2. blendMode(ALPHA) and drawQuad(scoreboardTextureId, position, size)
        // 3. if (adEnabled) drawQuad(adTextureId, adPosition, adSize)
        // 4. eglSwapBuffers()
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
    }

    override fun release() {
        val textures = intArrayOf(scoreboardTextureId, adTextureId)
        GLES20.glDeleteTextures(textures.size, textures, 0)
        adRenderer.release()
        outputSurface = null
    }

    private fun initTextures() {
        val ids = IntArray(2)
        GLES20.glGenTextures(2, ids, 0)
        scoreboardTextureId = ids[0]
        adTextureId = ids[1]
        listOf(scoreboardTextureId, adTextureId).forEach { id ->
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }
    }

    private fun uploadBitmapToTexture(bitmap: Bitmap, textureId: Int) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
    }
}
