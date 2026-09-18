package com.example.salibandystreamingapp.infrastructure.overlay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.example.salibandystreamingapp.domain.model.GoalEvent

/**
 * Renders the goal banner (MAALI! + scorer + optional assist) into a [Bitmap]
 * that the OpenGL compositor uploads as a 2-D overlay at the bottom-center of
 * the encoded stream.
 *
 * Layout (centred horizontally):
 *   MAALI!
 *   #7  Mäkinen  (#15 Virtanen)
 */
class GoalBannerRenderer(
    private val width: Int  = 720,
    private val height: Int = 110,
) {
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 0, 0, 0)
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color     = Color.WHITE
        textSize  = 46f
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
     * @param scoringTeamShortName  The scoring side's short team name (e.g.
     *   "O2JKL"), resolved by the caller — [GoalEvent] itself only knows
     *   which SIDE scored ([GoalEvent.scoringTeam]), not team names. Null
     *   omits it, falling back to a bare "MAALI!" header.
     */
    fun render(event: GoalEvent, scoringTeamShortName: String? = null): Bitmap {
        val bm     = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bm)
        val cx     = width / 2f

        canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), 14f, 14f, bgPaint)

        val scorer     = event.scorer
        val assist     = event.assist
        val hasAssist  = assist != null
        val title      = if (scoringTeamShortName.isNullOrBlank()) "MAALI!" else "MAALI! $scoringTeamShortName"

        if (hasAssist) {
            // Two lines: MAALI! [TEAM] on top, player info below
            canvas.drawText(title, cx, 52f, titlePaint)
            val playerLine = "#${scorer.number}  ${scorer.name}  (#${assist!!.number} ${assist.name})"
            canvas.drawText(playerLine, cx, 90f, playerPaint)
        } else if (scorer.name.isNotBlank()) {
            // Two lines: MAALI! [TEAM] + scorer only
            canvas.drawText(title, cx, 52f, titlePaint)
            canvas.drawText("#${scorer.number}  ${scorer.name}", cx, 90f, playerPaint)
        } else {
            // Single line: just MAALI! [TEAM] centred vertically
            canvas.drawText(title, cx, height / 2f + titlePaint.textSize / 3f, titlePaint)
        }

        return bm
    }
}
