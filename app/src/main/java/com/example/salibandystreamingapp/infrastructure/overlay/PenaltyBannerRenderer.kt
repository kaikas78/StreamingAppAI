package com.example.salibandystreamingapp.infrastructure.overlay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.example.salibandystreamingapp.domain.model.PenaltyEvent

/**
 * Renders the penalty ("jäähy") banner into a [Bitmap] that the OpenGL
 * compositor uploads as a 2-D overlay, stacked directly above the goal
 * banner at the bottom-center of the encoded stream.
 *
 * Layout (centred horizontally):
 *   Jäähy O2JKL (2min (MRK), Mailarike)
 *   #6  Hokkanen Oliver
 */
class PenaltyBannerRenderer(
    private val width: Int  = 720,
    private val height: Int = 110,
) {
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 0, 0, 0)
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color     = Color.WHITE
        textSize  = 38f
        typeface  = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val playerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color     = Color.WHITE
        textSize  = 30f
        typeface  = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    /**
     * @param penalizedTeamShortName  The penalized side's short team name
     *   (e.g. "O2JKL"), resolved by the caller — [PenaltyEvent] itself only
     *   knows which SIDE was penalized ([PenaltyEvent.penalizedTeam]), not
     *   team names. Null omits it, falling back to a bare "Jäähy" header.
     */
    fun render(event: PenaltyEvent, penalizedTeamShortName: String? = null): Bitmap {
        val bm     = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bm)
        val cx     = width / 2f

        canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), 14f, 14f, bgPaint)

        val player = event.player
        val reason = listOf(event.reasonCode, event.reasonText)
            .filter { it.isNotBlank() }
            .joinToString(", ")
        val header = "Jäähy" + (penalizedTeamShortName?.takeIf { it.isNotBlank() }?.let { " $it" } ?: "")
        val title  = if (reason.isBlank()) header else "$header ($reason)"

        if (player.name.isNotBlank()) {
            canvas.drawText(title, cx, 48f, titlePaint)
            canvas.drawText("#${player.number}  ${player.name}", cx, 88f, playerPaint)
        } else {
            canvas.drawText(title, cx, height / 2f + titlePaint.textSize / 3f, titlePaint)
        }

        return bm
    }
}
