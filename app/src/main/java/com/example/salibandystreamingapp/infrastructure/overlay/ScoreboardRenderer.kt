package com.example.salibandystreamingapp.infrastructure.overlay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.example.salibandystreamingapp.domain.model.Period
import com.example.salibandystreamingapp.domain.model.ScoreboardState

/**
 * Renders the scoreboard as a [Bitmap] that the OpenGL compositor uploads as
 * a 2-D overlay texture into the encoded YouTube stream.
 *
 * Layout (left → right):
 *   HOME  │  score  │  AWAY  │  Erä N  MM:SS
 *
 * Colors are driven by [ScoreboardState.bgColorHex] and [ScoreboardState.textColorHex]
 * so the user's Settings choices are reflected in the actual stream.
 */
class ScoreboardRenderer(
    private val width: Int  = 720,
    private val height: Int = 80
) {
    // Paints are recreated per render with the state's colors, so we keep
    // them as lateinit fields to avoid allocating new objects every frame.
    private val bgPaint       = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scorePaint    = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize  = 36f
        typeface  = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val teamPaint     = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 26f
        typeface = Typeface.DEFAULT_BOLD
    }
    private val periodLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize   = 22f
        typeface   = Typeface.DEFAULT_BOLD
        textAlign  = Paint.Align.LEFT
    }
    private val clockPaint    = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize  = 22f
        typeface  = Typeface.MONOSPACE
        textAlign = Paint.Align.LEFT
    }
    private val dividerPaint  = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1.5f
    }

    // Reusable geometry objects — allocated once so render() doesn't create
    // short-lived heap objects on every clock tick (30+ calls per minute).
    private val bgRect      = RectF(0f, 0f, width.toFloat(), height.toFloat())
    private val textBounds  = android.graphics.Rect()

    fun render(state: ScoreboardState): Bitmap {
        val bgColor   = parseHexColor(state.bgColorHex,   Color.argb(204, 0, 0, 0))
        val textColor = parseHexColor(state.textColorHex, Color.WHITE)

        // Update paint colors with the user-configured values
        bgPaint.color          = bgColor
        scorePaint.color       = textColor
        teamPaint.color        = textColor
        periodLabelPaint.color = textColor
        clockPaint.color       = textColor
        dividerPaint.color     = Color.argb(120,
            Color.red(textColor), Color.green(textColor), Color.blue(textColor))

        val bm     = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bm)
        val midY   = height / 2f

        canvas.drawRoundRect(bgRect, 12f, 12f, bgPaint)

        // ── Score section (left 490 px) ───────────────────────────────────
        // Layout:  [HOME name]  [N – N score centered]  [AWAY name]
        // Wider section gives enough room for 4–5 character team names next
        // to the score without any overlap.
        val scoreAreaRight = 490f
        val scoreCenterX   = scoreAreaRight / 2f      // 245

        val homeText = state.homeTeam.shortName
        val awayText = state.awayTeam.shortName
        val scoreText = "${state.score.homeGoals}  –  ${state.score.awayGoals}"

        val textBaseY = midY + teamPaint.textSize / 3f

        // Home name — left-aligned with padding
        teamPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(homeText, 16f, textBaseY, teamPaint)

        // Score — centred in the score section
        canvas.drawText(scoreText, scoreCenterX, midY + scorePaint.textSize / 3f, scorePaint)

        // Away name — right-aligned with padding
        teamPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(awayText, scoreAreaRight - 16f, textBaseY, teamPaint)
        teamPaint.textAlign = Paint.Align.LEFT   // reset

        // ── Period + clock section (right 230 px) ─────────────────────────
        val showRound = state.roundDisplayVisible
        val showClock = state.clockVisible

        if (showRound || showClock) {
            canvas.drawLine(scoreAreaRight, 8f, scoreAreaRight, height - 8f, dividerPaint)

            val sectionMid = scoreAreaRight + (width - scoreAreaRight) / 2f
            val gapPx      = 6f
            val textY      = midY + periodLabelPaint.textSize / 3f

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
                    clockPaint.textAlign = Paint.Align.LEFT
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
        is Period.NotStarted   -> "Erä 1"
    }

    private fun formatClock(totalSeconds: Int): String {
        val s = totalSeconds.coerceAtLeast(0)
        return "%d:%02d".format(s / 60, s % 60)
    }

    /**
     * Parse an ARGB hex string (#AARRGGBB or #RRGGBB) into an Android color int.
     * Falls back to [default] if parsing fails.
     */
    private fun parseHexColor(hex: String, default: Int): Int = try {
        Color.parseColor(hex.trim())
    } catch (_: Exception) {
        default
    }
}
