package com.example.salibandystreamingapp.infrastructure.torneopal

import com.example.salibandystreamingapp.domain.model.Period
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.LiveScoreDto
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.OffsetDateTime

/** Official game clock from Torneopal getScore — see TorneopalMapper.mapLiveScoreToScore. */
class TorneopalLiveClockMapperTest {

    /** 2026-11-29 18:10:00 at +02:00 (Finnish winter time). */
    private val nowMs = OffsetDateTime.parse("2026-11-29T18:10:00+02:00").toInstant().toEpochMilli()

    private fun live(
        timerOn: String = "1",
        mmss: String? = "12:00",
        liveTime: String? = "00:12:00",
        timerStart: String? = "2026-11-29 18:08:00",
        timerStartTime: String? = "00:10:00",
        tz: String? = "+02:00",
    ) = LiveScoreDto(
        status = "Live", livePeriod = "2", liveA = "3", liveB = "1",
        liveTime = liveTime, liveTimeMmss = mmss, liveTimerOn = timerOn,
        liveTimerStart = timerStart, liveTimerStartTime = timerStartTime, venueTimeZoneOffset = tz,
    )

    @Test
    fun `running timer is extrapolated from its start moment`() {
        // Started at 10:00 two minutes ago, live_time frozen at 10:00 → 12:00 now.
        val score = TorneopalMapper.mapLiveScoreToScore(live(mmss = "10:00", liveTime = "00:10:00"), nowMs)
        assertEquals(12 * 60, score.gameTimeSeconds)
        assertEquals(true, score.clockRunning)
        assertEquals(Period.InProgress(2), score.period)
        assertEquals(3, score.homeGoals)
    }

    @Test
    fun `server-computed live time ahead of extrapolation wins`() {
        val score = TorneopalMapper.mapLiveScoreToScore(live(mmss = "12:05"), nowMs)
        assertEquals(12 * 60 + 5, score.gameTimeSeconds)
    }

    @Test
    fun `stopped timer uses live time as is`() {
        val score = TorneopalMapper.mapLiveScoreToScore(live(timerOn = "0", mmss = "07:42"), nowMs)
        assertEquals(7 * 60 + 42, score.gameTimeSeconds)
        assertEquals(false, score.clockRunning)
    }

    @Test
    fun `implausible start moment falls back to live time`() {
        // Wrong timezone → looks like the timer started 2 h ago; ignore it.
        val score = TorneopalMapper.mapLiveScoreToScore(live(mmss = "10:00", tz = "+00:00"), nowMs)
        assertEquals(10 * 60, score.gameTimeSeconds)
    }

    @Test
    fun `missing timezone offset assumes Europe Helsinki`() {
        val score = TorneopalMapper.mapLiveScoreToScore(live(mmss = "10:00", tz = null), nowMs)
        assertEquals(12 * 60, score.gameTimeSeconds)
    }

    @Test
    fun `HH MM SS live time is parsed when mmss is empty`() {
        val score = TorneopalMapper.mapLiveScoreToScore(live(timerOn = "0", mmss = "", liveTime = "00:15:30"), nowMs)
        assertEquals(15 * 60 + 30, score.gameTimeSeconds)
    }

    @Test
    fun `finished or not started matches never report a running clock`() {
        assertFalse(TorneopalMapper.mapLiveScoreToScore(live().copy(status = "Played"), nowMs).clockRunning!!)
        assertFalse(TorneopalMapper.mapLiveScoreToScore(live().copy(livePeriod = "-1"), nowMs).clockRunning!!)
    }

    @Test
    fun `clock parsing`() {
        assertEquals(754, TorneopalMapper.parseClockToSeconds("12:34"))
        assertEquals(3600 + 754, TorneopalMapper.parseClockToSeconds("01:12:34"))
        assertNull(TorneopalMapper.parseClockToSeconds(""))
        assertNull(TorneopalMapper.parseClockToSeconds("abc"))
        assertNull(TorneopalMapper.parseVenueDateTimeMs("0000-00-00 00:00:00", "+02:00"))
        assertTrue(TorneopalMapper.parseVenueDateTimeMs("2026-11-29 18:08:00", "+02:00")!! < nowMs)
    }
}
