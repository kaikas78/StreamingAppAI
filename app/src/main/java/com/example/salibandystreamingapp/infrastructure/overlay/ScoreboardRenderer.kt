package com.example.salibandystreamingapp.infrastructure.overlay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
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
 * Background is drawn as four zones — home, score, away, period/clock —
 * each with its own color (home/away from [ScoreboardState.homeTeam]/
 * [ScoreboardState.awayTeam].bgColorHex, score+clock from
 * [ScoreboardState.scoreClockBgColorHex]), all falling back to
 * [ScoreboardState.bgColorHex] when not set, so a scoreboard with no colors
 * configured looks exactly like a single flat bar as before. The whole bar
 * is clipped to a rounded-rect shape first so the zone boundaries inside
 * stay sharp while the overall outline keeps rounded corners.
 *
 * Text color is driven by [ScoreboardState.textColorHex] so the user's
 * Settings choice is reflected in the actual stream.
 */
class ScoreboardRenderer(
    private val width: Int  = 720,
    private val height: Int = 80
) {
    companion object {
        // Team-name text shrinks to fit its colored zone rather than
        // spilling into the neighbouring score zone, but never gets
        // smaller than this so long short names stay legible.
        private const val MIN_TEAM_TEXT_SIZE = 15f
        // Small gap kept between team-name text and the score band so a
        // fitted name never touches the zone boundary.
        private const val TEAM_TEXT_EDGE_PAD = 6f
    }

    // Paints are recreated per render with the state's colors, so we keep
    // them as lateinit fields to avoid allocating new objects every frame.
    private val bgPaint       = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scorePaint    = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize  = 36f
        typeface  = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val baseTeamTextSize = 26f
    private val teamPaint     = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = baseTeamTextSize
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
    private val logoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    // Reusable geometry objects — allocated once so render() doesn't create
    // short-lived heap objects on every clock tick (30+ calls per minute).
    private val bgRect      = RectF(0f, 0f, width.toFloat(), height.toFloat())
    private val bgClipPath  = Path().apply { addRoundRect(bgRect, 12f, 12f, Path.Direction.CW) }
    private val textBounds  = android.graphics.Rect()

    /**
     * [homeLogo]/[awayLogo] are whatever is currently cached by
     * [TeamLogoLoader] for the team's logo URL/URI — null draws no logo
     * (not yet loaded, load failed, or none set). The caller is responsible
     * for kicking off the async load; this method never touches disk/network.
     */
    fun render(state: ScoreboardState, homeLogo: Bitmap? = null, awayLogo: Bitmap? = null): Bitmap {
        val defaultBgColor = parseHexColor(state.bgColorHex,   Color.argb(204, 0, 0, 0))
        val textColor      = parseHexColor(state.textColorHex, Color.WHITE)
        val homeBgColor    = state.homeTeam.bgColorHex?.takeIf { it.isNotBlank() }
            ?.let { parseHexColor(it, defaultBgColor) } ?: defaultBgColor
        val awayBgColor    = state.awayTeam.bgColorHex?.takeIf { it.isNotBlank() }
            ?.let { parseHexColor(it, defaultBgColor) } ?: defaultBgColor
        val scoreClockBgColor = state.scoreClockBgColorHex?.takeIf { it.isNotBlank() }
            ?.let { parseHexColor(it, defaultBgColor) } ?: defaultBgColor

        // Update paint colors with the user-configured values
        scorePaint.color       = textColor
        teamPaint.color        = textColor
        periodLabelPaint.color = textColor
        clockPaint.color       = textColor
        dividerPaint.color     = Color.argb(120,
            Color.red(textColor), Color.green(textColor), Color.blue(textColor))

        val bm     = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bm)
        val midY   = height / 2f

        // ── Score section (left 490 px) ───────────────────────────────────
        // Layout:  [HOME name]  [N – N score centered]  [AWAY name]
        // Wider section gives enough room for 4–5 character team names next
        // to the score without any overlap.
        val scoreAreaRight = 490f
        val scoreCenterX   = scoreAreaRight / 2f      // 245

        // Background zones: home | score | away | period/clock. Clip to the
        // overall rounded shape first so the zone edges inside stay sharp
        // while the outer corners of the bar stay rounded.
        val scoreBandHalfWidth = 60f
        val scoreBandLeft  = scoreCenterX - scoreBandHalfWidth
        val scoreBandRight = scoreCenterX + scoreBandHalfWidth

        canvas.save()
        canvas.clipPath(bgClipPath)
        bgPaint.color = homeBgColor
        canvas.drawRect(0f, 0f, scoreBandLeft, height.toFloat(), bgPaint)
        bgPaint.color = scoreClockBgColor
        canvas.drawRect(scoreBandLeft, 0f, scoreBandRight, height.toFloat(), bgPaint)
        bgPaint.color = awayBgColor
        canvas.drawRect(scoreBandRight, 0f, scoreAreaRight, height.toFloat(), bgPaint)
        bgPaint.color = scoreClockBgColor
        canvas.drawRect(scoreAreaRight, 0f, width.toFloat(), height.toFloat(), bgPaint)
        canvas.restore()

        val homeText = state.homeTeam.shortName
        val awayText = state.awayTeam.shortName
        val scoreText = "${state.score.homeGoals}  –  ${state.score.awayGoals}"

        val textBaseY = midY + teamPaint.textSize / 3f

        // Team logos, when loaded — square icons inset from the top/bottom
        // edge, pushing the team name text inward to make room for them.
        val logoSize = height - 16f
        val logoPad  = 8f
        var homeTextX      = 16f
        var awayTextRight  = scoreAreaRight - 16f

        if (homeLogo != null) {
            val dst = RectF(logoPad, logoPad, logoPad + logoSize, logoPad + logoSize)
            canvas.drawBitmap(homeLogo, null, dst, logoPaint)
            homeTextX = logoPad + logoSize + 8f
        }
        if (awayLogo != null) {
            val dst = RectF(
                scoreAreaRight - logoPad - logoSize, logoPad,
                scoreAreaRight - logoPad, logoPad + logoSize
            )
            canvas.drawBitmap(awayLogo, null, dst, logoPaint)
            awayTextRight = scoreAreaRight - logoPad - logoSize - 8f
        }

        // Home name — left-aligned with padding. Shrunk to fit the home
        // zone's own width so a long short name never spills across the
        // score-band boundary onto the score's background color (visible on
        // the actual stream even when it looked fine in the on-phone chip,
        // which simply grows its box to whatever width the text needs).
        teamPaint.textAlign = Paint.Align.LEFT
        teamPaint.textSize  = fitTeamTextSize(homeText, scoreBandLeft - homeTextX - TEAM_TEXT_EDGE_PAD)
        canvas.drawText(homeText, homeTextX, textBaseY, teamPaint)

        // Score — centred in the score section
        canvas.drawText(scoreText, scoreCenterX, midY + scorePaint.textSize / 3f, scorePaint)

        // Away name — right-aligned with padding, same shrink-to-fit as home.
        teamPaint.textAlign = Paint.Align.RIGHT
        teamPaint.textSize  = fitTeamTextSize(awayText, awayTextRight - scoreBandRight - TEAM_TEXT_EDGE_PAD)
        canvas.drawText(awayText, awayTextRight, textBaseY, teamPaint)
        teamPaint.textAlign = Paint.Align.LEFT   // reset
        teamPaint.textSize  = baseTeamTextSize   // reset for next frame/draw

        // ── Period + clock section (right 230 px) ─────────────────────────
        val showRound = state.roundDisplayVisible
        val showClock = state.clockVisible

        if (showRound || showClock) {
            canvas.drawLine(scoreAreaRight, 8f, scoreAreaRight, height - 8f, dividerPaint)

            val sectionMid = scoreAreaRight + (width - scoreAreaRight) / 2f
            val gapPx      = 6f
            val textY      = midY + periodLabelPaint.textSize / 3f

            val periodText = if (showRound) periodLabel(state.score.period) else ""
            val clockText  = if (showClock) formatClock(displayClockSeconds(state)) else ""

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

    /**
     * Returns the largest text size (capped at [baseTeamTextSize], floored
     * at [MIN_TEAM_TEXT_SIZE]) at which [text] measures within [maxWidth]
     * using [teamPaint]'s current typeface. Keeps a team's name inside its
     * own colored zone instead of drawing over the neighbouring one.
     */
    private fun fitTeamTextSize(text: String, maxWidth: Float): Float {
        teamPaint.textSize = baseTeamTextSize
        if (maxWidth <= 0f) return MIN_TEAM_TEXT_SIZE
        val measuredWidth = teamPaint.measureText(text)
        if (measuredWidth <= maxWidth) return baseTeamTextSize
        // measureText scales ~linearly with textSize, so solve for the size
        // that would exactly fit, then shave a hair off for rounding safety.
        val fitted = baseTeamTextSize * (maxWidth / measuredWidth) * 0.97f
        return fitted.coerceAtLeast(MIN_TEAM_TEXT_SIZE)
    }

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
     * [ScoreboardState.score]'s gameTimeSeconds is always per-erä elapsed
     * time (0..maxRoundTimeSeconds) — see [com.example.salibandystreamingapp.infrastructure.torneopal.TorneopalMapper].
     * When [ScoreboardState.showTotalGameClock] is on, add back the time
     * from every completed prior erä so the broadcast overlay shows the
     * same cumulative total Torneopal itself reports.
     */
    private fun displayClockSeconds(state: ScoreboardState): Int {
        if (!state.showTotalGameClock) return state.score.gameTimeSeconds
        val periodNumber = (state.score.period as? Period.InProgress)?.number ?: 1
        return state.score.gameTimeSeconds + (periodNumber - 1).coerceAtLeast(0) * state.maxRoundTimeSeconds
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
