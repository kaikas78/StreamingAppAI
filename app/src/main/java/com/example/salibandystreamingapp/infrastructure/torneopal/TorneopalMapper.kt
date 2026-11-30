package com.example.salibandystreamingapp.infrastructure.torneopal

import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.GoalEvent
import com.example.salibandystreamingapp.domain.model.PenaltyEvent
import com.example.salibandystreamingapp.domain.model.MatchTeamSide
import com.example.salibandystreamingapp.domain.model.Period
import com.example.salibandystreamingapp.domain.model.Player
import com.example.salibandystreamingapp.domain.model.Score
import com.example.salibandystreamingapp.domain.model.Team
import com.example.salibandystreamingapp.domain.model.TeamId
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.GameDto
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.LiveScoreDto
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.MatchEventDto
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.MatchDto
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.RosterPlayerDto
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.ScoreDto
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.TeamDto
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.TeamRosterDto
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

object TorneopalMapper {

    fun mapTeam(dto: TeamDto): Team = Team(
        id = TeamId(dto.id),
        name = dto.name,
        shortName = dto.shortName ?: dto.name.take(8).uppercase(),
        logoUri = dto.logoUrl
    )

    fun mapGame(dto: GameDto): Game = Game(
        id = GameId(dto.id),
        homeTeam = mapTeam(dto.homeTeam),
        awayTeam = mapTeam(dto.awayTeam),
        scheduledStart = dto.scheduledStart,
        venue = dto.venue ?: "",
        tournamentName = dto.tournamentName ?: ""
    )

    /** Finland-only league, so matches are always scheduled in Helsinki local time. */
    private val HELSINKI_ZONE = ZoneId.of("Europe/Helsinki")

    /** Maps a [MatchDto] from the real `getMatches` API into a domain [Game]. */
    fun mapMatch(dto: MatchDto): Game {
        val start = runCatching {
            LocalDate.parse(dto.date).atTime(LocalTime.parse(dto.time))
                .atZone(HELSINKI_ZONE)
                .toInstant()
                .toEpochMilli()
        }.getOrDefault(0L)

        return Game(
            id = GameId(dto.matchId),
            homeTeam = Team(
                id = TeamId(dto.teamAId),
                name = dto.teamAName,
                shortName = dto.teamAAbbrevation?.takeIf { it.isNotBlank() }
                    ?: dto.teamAName.take(8).uppercase(),
                logoUri = dto.clubACrest
            ),
            awayTeam = Team(
                id = TeamId(dto.teamBId),
                name = dto.teamBName,
                shortName = dto.teamBAbbrevation?.takeIf { it.isNotBlank() }
                    ?: dto.teamBName.take(8).uppercase(),
                logoUri = dto.clubBCrest
            ),
            scheduledStart = start,
            venue = dto.venueName ?: "",
            tournamentName = dto.competitionName ?: ""
        )
    }

    fun mapScore(dto: ScoreDto): Score = Score(
        homeGoals = dto.homeGoals,
        awayGoals = dto.awayGoals,
        period = mapPeriod(dto.period, dto.periodStatus),
        gameTimeSeconds = dto.gameTimeSeconds,
        fetchedAt = dto.fetchedAt
    )

    /**
     * Maps a [MatchDto] (as returned by `getMatches`, the same call the game
     * list uses) into a [Score]. Real Torneopal has no separate "live score"
     * endpoint that this integration could find — the running score is just
     * another field on the same match object the game list already fetches,
     * so live polling re-fetches `getMatches` and picks the match out by id.
     *
     * The "Fixture" (not started) and "Played" (finished, using `fs_A`/`fs_B`)
     * branches are confirmed against real data.
     *
     * CORRECTED (confirmed against a real live match, periods 2 and 3,
     * September 2026 — reported as "game clock always shows 0 from erä 2
     * onward"): [dto.liveTime] is NOT cumulative since kickoff. It's already
     * elapsed time WITHIN THE CURRENT PERIOD, resetting to "00:00" at the
     * start of every erä — exactly as [MatchDto.liveTime]'s own field KDoc
     * always said, and as the app's local per-erä clock model already
     * assumes everywhere else (see [StreamingUiState.maxRoundTimeSeconds]'s
     * KDoc). The previous version of this function assumed the opposite —
     * that Torneopal reported "20:00"–"40:00" while erä 2 played, not
     * "0:00"–"20:00" — and subtracted `(periodNumber - 1) * maxRoundSeconds`
     * to compensate. That assumption was never actually verified against a
     * live match (see the removed KDoc note that used to sit here); against
     * a real one it double-subtracted a whole erä's worth of time from an
     * already-per-erä value, sending every period after the first negative
     * and clamping the displayed clock to 0 for virtually the whole period.
     * [dto.liveTime] is now taken as-is, with no offset — no max-round-time
     * value is needed for this conversion at all any more.
     */
    fun mapMatchToScore(dto: MatchDto): Score {
        val (homeGoals, awayGoals, period) = when (dto.status) {
            "Fixture" -> Triple(0, 0, Period.NotStarted)
            "Played", "Walkover" -> Triple(
                dto.finalScoreA?.toIntOrNull() ?: 0,
                dto.finalScoreB?.toIntOrNull() ?: 0,
                Period.Finished
            )
            else -> {
                val periodNumber = dto.livePeriod?.toIntOrNull()?.takeIf { it > 0 }
                Triple(
                    dto.liveA?.toIntOrNull() ?: dto.finalScoreA?.toIntOrNull() ?: 0,
                    dto.liveB?.toIntOrNull() ?: dto.finalScoreB?.toIntOrNull() ?: 0,
                    if (periodNumber != null) Period.InProgress(periodNumber) else Period.NotStarted
                )
            }
        }
        val gameTimeSeconds = parseMmSsToSeconds(dto.liveTime)
        return Score(
            homeGoals = homeGoals,
            awayGoals = awayGoals,
            period = period,
            gameTimeSeconds = gameTimeSeconds,
            fetchedAt = System.currentTimeMillis()
        )
    }

    /**
     * Maps Torneopal `getScore` (uncached) into a [Score] carrying the
     * official clock's running state — see [liveClockSeconds] for how the
     * time is worked out. Goals/period follow exactly the same rules as
     * [mapMatchToScore], so switching data source doesn't change them.
     */
    fun mapLiveScoreToScore(dto: LiveScoreDto, nowMs: Long = System.currentTimeMillis()): Score {
        val (homeGoals, awayGoals, period) = when (dto.status) {
            "Fixture", "Planned" -> Triple(0, 0, Period.NotStarted)
            "Played", "Walkover" -> Triple(
                dto.finalScoreA?.toIntOrNull() ?: 0,
                dto.finalScoreB?.toIntOrNull() ?: 0,
                Period.Finished
            )
            else -> {
                val periodNumber = dto.livePeriod?.toIntOrNull()?.takeIf { it > 0 }
                Triple(
                    dto.liveA?.toIntOrNull() ?: dto.finalScoreA?.toIntOrNull() ?: 0,
                    dto.liveB?.toIntOrNull() ?: dto.finalScoreB?.toIntOrNull() ?: 0,
                    if (periodNumber != null) Period.InProgress(periodNumber) else Period.NotStarted
                )
            }
        }
        val running = dto.liveTimerOn?.trim() == "1"
        return Score(
            homeGoals = homeGoals,
            awayGoals = awayGoals,
            period = period,
            gameTimeSeconds = liveClockSeconds(dto, running, nowMs),
            fetchedAt = nowMs,
            clockRunning = running && period is Period.InProgress,
        )
    }

    /**
     * Official game-clock value (seconds into the current erä) at [nowMs].
     *
     * Base value: `live_time_mmss`, else `live_time` (HH:MM:SS or MM:SS).
     *
     * While the timer is running, Torneopal also gives the moment it was last
     * started (`live_timer_start`, venue local time) and the clock value at
     * that moment (`live_timer_start_time`). If those are present, the clock
     * is extrapolated as startValue + (now − startMoment), and the larger of
     * that and the base value is used — so this is right whether `live_time`
     * is computed live by the server or frozen at the last timer start (the
     * docs don't say which). The extrapolation is only trusted when the
     * elapsed time is plausible (0 s … [MAX_PLAUSIBLE_RUN_SECONDS]); anything
     * else (e.g. a timezone misread, phone clock badly off) falls back to the
     * base value.
     */
    internal fun liveClockSeconds(dto: LiveScoreDto, running: Boolean, nowMs: Long): Int {
        val base = parseClockToSeconds(dto.liveTimeMmss) ?: parseClockToSeconds(dto.liveTime) ?: 0
        if (!running) return base
        val startValue = parseClockToSeconds(dto.liveTimerStartTime) ?: return base
        val startMs = parseVenueDateTimeMs(dto.liveTimerStart, dto.venueTimeZoneOffset) ?: return base
        val elapsedSeconds = (nowMs - startMs) / 1_000L
        // Small negative tolerance: phone and server clocks are never exactly equal.
        if (elapsedSeconds < -5 || elapsedSeconds > MAX_PLAUSIBLE_RUN_SECONDS) return base
        val extrapolated = startValue + elapsedSeconds.coerceAtLeast(0).toInt()
        return maxOf(base, extrapolated)
    }

    /** "MM:SS" or "HH:MM:SS" → seconds; null for blank/unparseable. */
    internal fun parseClockToSeconds(value: String?): Int? {
        if (value.isNullOrBlank()) return null
        val parts = value.trim().split(":").map { it.toIntOrNull() ?: return null }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> null
        }
    }

    /**
     * "yyyy-MM-dd HH:mm:ss" in venue local time → epoch ms. Uses
     * [offset] ("+02:00") when given, else Europe/Helsinki (Torneopal is a
     * Finnish service). Null for blank, "0000-00-00 00:00:00" or unparseable.
     */
    internal fun parseVenueDateTimeMs(value: String?, offset: String?): Long? {
        if (value.isNullOrBlank() || value.startsWith("0000")) return null
        return runCatching {
            val local = java.time.LocalDateTime.parse(
                value.trim(), java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            )
            val zone: java.time.ZoneId = offset?.trim()?.takeIf { it.isNotEmpty() }
                ?.let { java.time.ZoneOffset.of(it) }
                ?: java.time.ZoneId.of("Europe/Helsinki")
            local.atZone(zone).toInstant().toEpochMilli()
        }.getOrNull()
    }

    /** Longest stretch the official timer can plausibly run without a restart (a full erä plus slack). */
    private const val MAX_PLAUSIBLE_RUN_SECONDS = 30 * 60L

    private fun parseMmSsToSeconds(value: String?): Int {
        if (value.isNullOrBlank()) return 0
        val parts = value.split(":")
        if (parts.size != 2) return 0
        return runCatching { parts[0].toInt() * 60 + parts[1].toInt() }.getOrDefault(0)
    }

    /**
     * Builds a [GoalEvent] from a "maali" (goal) [MatchEventDto] and its
     * paired "syotto" (assist) event, if any — see
     * [com.example.salibandystreamingapp.infrastructure.torneopal.dto.MatchEventDto]'s
     * KDoc for how the two are found and correlated within `match.events`.
     * [scoreA]/[scoreB] and [shirtNumber] all come back from the real API as
     * strings (and, for the score fields, sometimes as bare numbers instead —
     * see that same KDoc) so every numeric field here is parsed defensively
     * with `toIntOrNull()` rather than trusted to always be present/well-formed.
     */
    fun mapGoalEvent(goal: MatchEventDto, assist: MatchEventDto?): GoalEvent = GoalEvent(
        scorer = Player(
            number = goal.shirtNumber?.toIntOrNull() ?: 0,
            name = goal.playerName.orEmpty(),
        ),
        assist = assist?.playerName?.takeIf { it.isNotBlank() }?.let { name ->
            Player(assist.shirtNumber?.toIntOrNull() ?: 0, name)
        },
        homeGoals = goal.scoreA?.toIntOrNull() ?: 0,
        awayGoals = goal.scoreB?.toIntOrNull() ?: 0,
        period = goal.period?.toIntOrNull()?.takeIf { it > 0 }
            ?.let { Period.InProgress(it) } ?: Period.NotStarted,
        gameTimeSeconds = parseMmSsToSeconds(goal.time),
        // MatchEventDto.team is "A" (team_A / home) or "B" (team_B / away) —
        // see its KDoc. Team NAMES aren't known at this layer (getMatch
        // doesn't return them), so only the side is carried here; the
        // caller resolves it against the currently loaded Game's actual
        // team names for display.
        scoringTeam = when (goal.team) {
            "A" -> MatchTeamSide.HOME
            "B" -> MatchTeamSide.AWAY
            else -> null
        },
    )

    /**
     * Builds a [PenaltyEvent] from a penalty [MatchEventDto] within
     * `match.events` — there is no dedicated penalties endpoint, so this
     * reuses the same `getMatch` event log fetched for goal/assist lookups
     * (see [MatchEventDto]'s KDoc), filtered by [isPenaltyEvent].
     *
     * [reasonCode]/[reasonText] are Torneopal's own `code_fi`/`description_text`
     * values, shown verbatim (e.g. "2min (MRK)" / "Mailarike") rather than
     * translated or reformatted — the operator reads Finnish penalty codes
     * directly off the score sheet already, so matching Torneopal's own
     * wording avoids introducing a second, possibly inconsistent vocabulary.
     */
    fun mapPenaltyEvent(event: MatchEventDto): PenaltyEvent = PenaltyEvent(
        player = Player(
            number = event.shirtNumber?.toIntOrNull() ?: 0,
            name = event.playerName.orEmpty(),
        ),
        reasonCode = event.codeFi.orEmpty(),
        reasonText = event.descriptionText.orEmpty(),
        penalizedTeam = when (event.team) {
            "A" -> MatchTeamSide.HOME
            "B" -> MatchTeamSide.AWAY
            else -> null
        },
        period = event.period?.toIntOrNull()?.takeIf { it > 0 }
            ?.let { Period.InProgress(it) } ?: Period.NotStarted,
        gameTimeSeconds = parseMmSsToSeconds(event.time),
        eventId = event.eventId.orEmpty(),
    )

    /**
     * Whether a `match.events` entry represents a penalty ("jäähy").
     *
     * Only confirmed against a real 2-minute penalty (`code` == "2min",
     * live-tested September 2026 against match_id 951503). Torneopal is
     * assumed to code longer penalties the same way ("5min", "10min",
     * possibly a game misconduct code) but that is INFERRED from the "2min"
     * pattern, not directly observed — if a longer penalty doesn't show up
     * in the app, this heuristic is the first place to check.
     */
    fun isPenaltyEvent(event: MatchEventDto): Boolean =
        event.code?.endsWith("min") == true

    /**
     * Maps a single roster entry. `shirt_number` comes back from the real API
     * as a JSON string (e.g. `"7"`), not a bare number — parsed defensively
     * with `toIntOrNull()` so an unexpected format defaults to 0 rather than
     * failing the whole roster.
     */
    fun mapRosterPlayer(dto: RosterPlayerDto): Player = Player(
        number = dto.shirtNumber?.toIntOrNull() ?: 0,
        name = listOfNotNull(dto.firstName, dto.lastName)
            .joinToString(" ")
            .trim()
    )

    /**
     * Maps a `getTeam` roster response into the ordered list of CURRENT
     * players. A real response includes every player who was ever on the
     * team (past seasons included), so [isCurrentRosterPlayer] filters out
     * anyone marked removed or inactive before mapping — without this, the
     * roster CSV would come out padded with players who left the team.
     */
    fun mapRoster(dto: TeamRosterDto): List<Player> =
        dto.players.filter(::isCurrentRosterPlayer).map(::mapRosterPlayer)

    /**
     * A player counts as still on the roster when they haven't been marked
     * `inactive` and their `removed` date is empty or the API's "not set"
     * sentinel `0000-00-00 00:00:00` — confirmed against real data, where a
     * team's full player list includes past-season players with a real
     * `removed` timestamp.
     */
    private fun isCurrentRosterPlayer(dto: RosterPlayerDto): Boolean {
        val removedDate = dto.removed?.trim()
        val wasRemoved = !removedDate.isNullOrEmpty() && removedDate != "0000-00-00 00:00:00"
        val isInactive = dto.inactive == "1"
        return !wasRemoved && !isInactive
    }

    /**
     * Resolves a single "period max length" in seconds out of the
     * `period_lengths_sec` array on a `getMatch` response (see
     * [com.example.salibandystreamingapp.infrastructure.torneopal.dto.MatchDetailDto.periodLengthsSec]).
     *
     * Index 0 is a `0` placeholder, not a real period — the first genuine
     * length is whichever entry after it is actually positive. The app
     * models period length as a single value applied uniformly to every
     * period (see [com.example.salibandystreamingapp.presentation.streaming.StreamingUiState.maxRoundTimeSeconds]),
     * so this takes that first positive entry rather than returning the
     * whole list — if a later period ever turns out to have a different
     * length (e.g. overtime), this would need to become period-aware.
     *
     * Returns `null` when the array is empty or contains no positive value,
     * so the caller can fall back to whatever max round time is already
     * configured instead of overwriting it with a bogus 0.
     */
    fun resolvePeriodLengthSeconds(periodLengthsSec: List<Int>): Int? =
        periodLengthsSec.firstOrNull { it > 0 }

    private fun mapPeriod(periodNumber: Int, status: String?): Period = when {
        status == "finished" -> Period.Finished
        status == "intermission" -> Period.Intermission
        status == "not_started" || periodNumber == 0 -> Period.NotStarted
        else -> Period.InProgress(periodNumber)
    }
}
