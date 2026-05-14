package com.example.salibandystreamingapp.infrastructure.overlay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.example.salibandystreamingapp.domain.model.Period
import com.example.salibandystreamingapp.domain.model.ScoreboardState
import androidx.core.graphics.createBitmap

/**
 * Renders the scoreboard as a [Bitmap] that the OpenGL compositor uploads as
 * a 2-D overlay texture into the encoded YouTube stream.
 *
 * Layout (left → right):
 *   HOME  │  score  │  AWAY  │  Erä N  MM:SS
 *
 * The board is wider than the original (560 px) so the period + clock fit
 * on the same row without overlap.
 */
class ScoreboardRenderer(
    private val width: Int  = 560,
    private val height: Int = 72
) {
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 0, 0, 0)
    }
    private val scorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color     = Color.WHITE
        textSize  = 40f
        typeface  = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val teamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color    = Color.LTGRAY
        textSize = 26f
        typeface = Typeface.DEFAULT_BOLD
    }
    // "Erä N" label
    private val periodLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color     = Color.WHITE
        textSize  = 22f
        typeface  = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.RIGHT
    }
    // "MM:SS" clock
    private val clockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color     = Color.WHITE
        textSize  = 22f
        typeface  = Typeface.MONOSPACE
        textAlign = Paint.Align.LEFT
    }
    // Thin divider between score area and period/clock area
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color       = Color.argb(120, 255, 255, 255)
        strokeWidth = 1.5f
    }

    fun render(state: ScoreboardState): Bitmap {
        val bm     = createBitmap(width, height)
        val canvas = Canvas(bm)

        // Background
        canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), 12f, 12f, bgPaint)

        val midY = height / 2f

        // ── Score section (left 370 px) ──────────────────────────────────
        val scoreAreaRight = 370f

        // Home team name — left-aligned
        canvas.drawText(state.homeTeam.shortName, 16f, midY + teamPaint.textSize / 3f, teamPaint)

        // Score centred in score area
        val scoreText = "${state.score.homeGoals}  –  ${state.score.awayGoals}"
        canvas.drawText(scoreText, scoreAreaRight / 2f, midY + scorePaint.textSize / 3f, scorePaint)

        // Away team name — right-aligned inside score area
        val awayBounds = android.graphics.Rect()
        teamPaint.getTextBounds(state.awayTeam.shortName, 0, state.awayTeam.shortName.length, awayBounds)
        canvas.drawText(
            state.awayTeam.shortName,
            scoreAreaRight - 16f - awayBounds.width(),
            midY + teamPaint.textSize / 3f,
            teamPaint
        )

        // Only draw the right-hand section if at least one of the flags is on
        val showRound = state.roundDisplayVisible
        val showClock = state.clockVisible

        if (showRound || showClock) {
            canvas.drawLine(scoreAreaRight, 8f, scoreAreaRight, height - 8f, dividerPaint)

            val sectionMid = scoreAreaRight + (width - scoreAreaRight) / 2f
            val gapPx      = 6f
            val textY      = midY + periodLabelPaint.textSize / 3f

            // Build the strings to display based on visibility flags
            val periodText = if (showRound) periodLabel(state.score.period) else ""
            val clockText  = if (showClock) formatClock(state.score.gameTimeSeconds) else ""

            when {
                periodText.isNotEmpty() && clockText.isNotEmpty() -> {
                    val periodW = periodLabelPaint.measureText(periodText)
                    val clockW  = clockPaint.measureText(clockText)
                    val startX  = sectionMid - (periodW + gapPx + clockW) / 2f
                    periodLabelPaint.textAlign = Paint.Align.LEFT
                    canvas.drawText(periodText, startX, textY, periodLabelPaint)
                    canvas.drawText(clockText, startX + periodW + gapPx, textY, clockPaint)
                }
                periodText.isNotEmpty() -> {
                    periodLabelPaint.textAlign = Paint.Align.CENTER
                    canvas.drawText(periodText, sectionMid, textY, periodLabelPaint)
                }
                clockText.isNotEmpty() -> {
                    clockPaint.textAlign = Paint.Align.CENTER
                    canvas.drawText(clockText, sectionMid, textY, clockPaint)
                    clockPaint.textAlign = Paint.Align.LEFT  // reset
                }
            }
        }

        return bm
    }

    // ── Helpers ───────────────────────────────────────────────────────────

    private fun periodLabel(period: Period): String = when (period) {
        is Period.InProgress   -> "Erä ${period.number}"
        is Period.Intermission -> "Tauko"
        is Period.Finished     -> "Loppu"
        is Period.NotStarted   -> "Erä 1"   // show default so the overlay isn't blank
    }

    /** Format seconds as "M:SS" or "MM:SS". */
    private fun formatClock(totalSeconds: Int): String {
        if (totalSeconds < 0) return "0:00"
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return "%d:%02d".format(minutes, seconds)
    }
}
