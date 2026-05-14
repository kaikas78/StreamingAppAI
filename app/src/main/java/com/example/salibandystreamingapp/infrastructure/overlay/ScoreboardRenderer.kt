package com.example.salibandystreamingapp.infrastructure.overlay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.example.salibandystreamingapp.domain.model.Period
import com.example.salibandystreamingapp.domain.model.ScoreboardState

class ScoreboardRenderer(
    private val width: Int = 480,
    private val height: Int = 110
) {
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 0, 0, 0)
    }
    private val scorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 52f
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val teamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.LTGRAY
        textSize = 30f
        typeface = Typeface.DEFAULT_BOLD
    }
    private val periodPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.GRAY
        textSize = 22f
        typeface = Typeface.DEFAULT
        textAlign = Paint.Align.CENTER
    }

    fun render(state: ScoreboardState): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), 14f, 14f, backgroundPaint)

        canvas.drawText(state.homeTeam.shortName, 20f, 44f, teamPaint)

        val scoreText = "${state.score.homeGoals}  -  ${state.score.awayGoals}"
        canvas.drawText(scoreText, width / 2f, 60f, scorePaint)

        val awayBounds = android.graphics.Rect()
        teamPaint.getTextBounds(state.awayTeam.shortName, 0, state.awayTeam.shortName.length, awayBounds)
        canvas.drawText(state.awayTeam.shortName, width - 20f - awayBounds.width(), 44f, teamPaint)

        val periodText = when (val p = state.score.period) {
            is Period.InProgress -> "P${p.number}"
            is Period.Intermission -> "INT"
            is Period.Finished -> "FINAL"
            is Period.NotStarted -> ""
        }
        canvas.drawText(periodText, width / 2f, 92f, periodPaint)

        return bitmap
    }
}
