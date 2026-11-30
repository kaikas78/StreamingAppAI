package com.example.salibandystreamingapp.infrastructure.torneopal

import android.util.Log
import com.example.salibandystreamingapp.domain.model.Game
import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.GoalEvent
import com.example.salibandystreamingapp.domain.model.PenaltyEvent
import com.example.salibandystreamingapp.domain.model.Period
import com.example.salibandystreamingapp.domain.model.Player
import com.example.salibandystreamingapp.domain.model.Score
import com.example.salibandystreamingapp.domain.model.Team
import com.example.salibandystreamingapp.domain.model.TeamId
import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import com.example.salibandystreamingapp.domain.port.outbound.GameDataPort
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.MatchDto
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject

class TorneopalApiAdapter @Inject constructor(
    private val apiService: TorneopalApiService,
    private val configurationPort: ConfigurationPort
) : GameDataPort {

    override suspend fun getUpcomingGames(): Result<List<Game>> =
        getGamesForDate(LocalDate.now())

    override suspend fun getGamesForDate(date: LocalDate): Result<List<Game>> {
        if (!configurationPort.isTorneopalEnabled()) return Result.success(MockData.games)
        val teamId = configurationPort.getTorneopalTeamId()
        if (teamId.isNullOrBlank()) {
            return Result.failure(
                IllegalStateException(
                    "No Torneopal team ID configured — set your team's Torneopal team ID in Settings."
                )
            )
        }
        return runCatching {
            val dateStr = date.format(DateTimeFormatter.ISO_LOCAL_DATE)
            allMatchesForTeam(teamId)
                .filter { it.date == dateStr }
                .sortedBy { it.time }
                .map { TorneopalMapper.mapMatch(it) }
        }
    }

    /**
     * Real Torneopal `getMatches` has no useful server-side date filter — it
     * always returns the team's entire match history/schedule across every
     * season (confirmed by live testing: a single call for team_id=4758
     * returned 210 matches spanning 2016-2027). Since the day-stepper calls
     * this once per day the operator browses to, cache the full list briefly
     * per team_id rather than re-fetching all 210+ matches on every step.
     */
    private var matchesCache: Pair<String, List<MatchDto>>? = null
    private var matchesCacheFetchedAtMs: Long = 0L
    private val matchesCacheTtlMs = 5 * 60_000L // 5 minutes

    private suspend fun allMatchesForTeam(teamId: String): List<MatchDto> {
        val cached = matchesCache
        val isFresh = (System.currentTimeMillis() - matchesCacheFetchedAtMs) < matchesCacheTtlMs
        if (cached != null && cached.first == teamId && isFresh) {
            return cached.second
        }
        val matches = apiService.getMatches(teamId)?.matches.orEmpty()
        matchesCache = teamId to matches
        matchesCacheFetchedAtMs = System.currentTimeMillis()
        return matches
    }

    override suspend fun getLiveScore(gameId: GameId): Result<Score> {
        if (!configurationPort.isTorneopalEnabled()) {
            return Result.success(MockData.score(gameId))
        }
        // The guessed `games/{gameId}/score` REST endpoint this used to call
        // doesn't exist on the real Taso API (same class of bug as the game
        // list — see getGamesForDate). There is no dedicated live-score call
        // either: the running score is just fields on the same match object
        // `getMatches` already returns, so poll that and pick the match out
        // by id. Deliberately bypasses the day-list cache in
        // allMatchesForTeam() — that cache is up to 5 minutes stale, which is
        // fine for browsing days but not for a scoreboard that's supposed to
        // update every 30 seconds during a live game.
        // Preferred source: getScore — uncached and carries the official
        // clock's running state (see TorneopalApiService.getScore). getMatches
        // below is cached by Torneopal for up to a minute, which is why the
        // scoreboard clock used to drift between goals. Falls back to it if
        // getScore fails (e.g. the api_key isn't authorised for it).
        val live = runCatching { apiService.getScore(gameId.value)?.score }
            .onFailure { e -> Log.w("ClockSync", "getScore failed, falling back to getMatches: ${e.message}") }
            .getOrNull()
        if (live != null) {
            val score = TorneopalMapper.mapLiveScoreToScore(live)
            Log.d(
                "ClockSync",
                "getScore: status=${live.status} period=${live.livePeriod} live_time=${live.liveTime} " +
                    "mmss=${live.liveTimeMmss} timer_on=${live.liveTimerOn} timer_start=${live.liveTimerStart} " +
                    "timer_start_time=${live.liveTimerStartTime} tz=${live.venueTimeZoneOffset} " +
                    "-> ${score.gameTimeSeconds}s running=${score.clockRunning}"
            )
            return Result.success(score)
        }

        val teamId = configurationPort.getTorneopalTeamId()
        if (teamId.isNullOrBlank()) {
            return Result.failure(
                IllegalStateException(
                    "No Torneopal team ID configured — set your team's Torneopal team ID in Settings."
                )
            )
        }
        return runCatching {
            val match = apiService.getMatches(teamId)?.matches.orEmpty()
                .find { it.matchId == gameId.value }
                ?: return Result.failure(IllegalStateException("No score data for game ${gameId.value}"))
            // liveTime from Torneopal is already elapsed time WITHIN the
            // current period (confirmed against a real live match — see
            // mapMatchToScore's KDoc), so no max-round-time conversion is
            // needed here any more.
            TorneopalMapper.mapMatchToScore(match)
        }
    }

    override suspend fun getGameDetail(gameId: GameId): Result<Game> {
        if (!configurationPort.isTorneopalEnabled()) {
            return Result.success(MockData.games.first { it.id == gameId })
        }
        return runCatching {
            val dto = apiService.getGameDetail(gameId.value)
                ?: return Result.failure(IllegalStateException("No game data for game ${gameId.value}"))
            TorneopalMapper.mapGame(dto)
        }
    }

    override suspend fun getLastGoal(gameId: GameId): Result<GoalEvent?> {
        // When Torneopal is disabled there is no API to query — return null (no player info).
        if (!configurationPort.isTorneopalEnabled()) return Result.success(null)
        return runCatching {
            // There is no dedicated "goals" endpoint on the real API (see
            // getMatch's KDoc) — goal events live inside the match's full
            // event log, one "maali" entry per goal, each optionally
            // followed by a "syotto" (assist) entry pointing back at it via
            // connected_event_id.
            val events = apiService.getMatch(gameId.value)?.match?.events.orEmpty()
            val lastGoal = events.lastOrNull { it.code == "maali" } ?: return@runCatching null
            val assist = events.firstOrNull { it.code == "syotto" && it.connectedEventId == lastGoal.eventId }
            TorneopalMapper.mapGoalEvent(lastGoal, assist)
        }
    }

    override suspend fun getLastPenalty(gameId: GameId): Result<PenaltyEvent?> {
        if (!configurationPort.isTorneopalEnabled()) return Result.success(null)
        return runCatching {
            // Same event log as getLastGoal — there is no dedicated
            // penalties endpoint either. See TorneopalMapper.isPenaltyEvent
            // for the (heuristic, "2min"-confirmed-only) penalty-code match.
            val events = apiService.getMatch(gameId.value)?.match?.events.orEmpty()
            val lastPenalty = events.lastOrNull { TorneopalMapper.isPenaltyEvent(it) } ?: return@runCatching null
            TorneopalMapper.mapPenaltyEvent(lastPenalty)
        }
    }

    override suspend fun getPeriodLengthSeconds(gameId: GameId): Result<Int?> {
        if (!configurationPort.isTorneopalEnabled()) return Result.success(null)
        return runCatching {
            // Same getMatch call getLastGoal/getLastPenalty already use —
            // no separate lightweight endpoint exposes period_lengths_sec,
            // it's only on the full match detail response.
            val match = apiService.getMatch(gameId.value)?.match ?: return@runCatching null
            TorneopalMapper.resolvePeriodLengthSeconds(match.periodLengthsSec)
        }
    }

    override suspend fun getTeamRoster(teamId: TeamId): Result<List<Player>> {
        if (!configurationPort.isTorneopalEnabled()) {
            return Result.success(MockData.roster(teamId))
        }
        return runCatching {
            // getTeam's real response nests the roster one level deeper than
            // the old code assumed — {"call":..., "team": {..., "players": [...]}}
            // — so unwrap ".team" here rather than treating the top-level
            // response itself as the roster.
            //
            // NOTE on opponent rosters: this api_key only authorizes our own
            // club's teams (see getTeam's KDoc) — any other club's team_id
            // gets rejected. A key-less fallback was tried and reverted: it
            // looked promising because the public tulospalvelu.salibandy.fi
            // results site itself calls getTeam with no api_key and gets a
            // normal response — but confirmed by direct testing (September
            // 2026), Torneopal's Cloudflare-based edge protection blocks ANY
            // key-less getTeam request outright (a hard "blocked" page, not
            // an app-level rejection) — including for our OWN team_id, not
            // just foreign ones. That's an edge/WAF rule a native HTTP client
            // cannot satisfy (it's not a browser-only CORS restriction, which
            // was the original, wrong theory), so there's no working
            // automatic path to an opponent's roster via this API. Fetching
            // one still works manually (ask for it and it gets scraped from
            // the public results site instead) — see chat history.
            val dto = apiService.getTeam(teamId.value)?.team
                ?: return Result.failure(IllegalStateException("No roster data for team ${teamId.value}"))
            TorneopalMapper.mapRoster(dto)
        }
    }

    // ── Mock data used when Torneopal is disabled ──────────────────────────
    private object MockData {
        private fun team(id: String, name: String, short: String) =
            Team(TeamId(id), name, short, logoUri = null)

        val games: List<Game> = listOf(
            Game(
                id = GameId("mock-1"),
                homeTeam = team("t1", "Classic Helsinki", "CLA"),
                awayTeam = team("t2", "SB-Pro Tampere", "SBP"),
                scheduledStart = System.currentTimeMillis(),
                venue = "Helsinki Ice Hall",
                tournamentName = "Salibandyliiga [MOCK]"
            ),
            Game(
                id = GameId("mock-2"),
                homeTeam = team("t3", "EräViikingit", "EV"),
                awayTeam = team("t4", "Westend Indians", "WIN"),
                scheduledStart = System.currentTimeMillis() + 3_600_000L,
                venue = "Espoo Sportspark",
                tournamentName = "Salibandyliiga [MOCK]"
            ),
            Game(
                id = GameId("mock-3"),
                homeTeam = team("t5", "Happee Jyväskylä", "HAP"),
                awayTeam = team("t6", "FBC Turku", "FBC"),
                scheduledStart = System.currentTimeMillis() + 7_200_000L,
                venue = "Jyväskylä Arena",
                tournamentName = "Salibandyliiga [MOCK]"
            )
        )

        fun score(gameId: GameId): Score = Score(
            homeGoals = 0,
            awayGoals = 0,
            period = Period.NotStarted,
            gameTimeSeconds = 0,
            fetchedAt = System.currentTimeMillis()
        )

        fun roster(teamId: TeamId): List<Player> = listOf(
            Player(1, "Maalivahti [MOCK]"),
            Player(7, "Mäkinen [MOCK]"),
            Player(15, "Virtanen [MOCK]"),
        )
    }
}
