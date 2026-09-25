import Foundation

/// Port of `TorneopalMapper.kt`'s `MatchDto`/`MatchEventDto`/`RosterPlayerDto`
/// mapping functions (the ones needed for the three confirmed-real
/// endpoints only — see `TorneopalModels.swift`'s header note).
enum TorneopalMapper {
    /// Finland-only league, so matches are always scheduled in Helsinki
    /// local time — matches the Kotlin `ZoneId.of("Europe/Helsinki")`.
    static let helsinkiTimeZone = TimeZone(identifier: "Europe/Helsinki")!

    /// Maps a `MatchDto` (from `getMatches`) into a domain `Game`-shaped
    /// tuple. `OverlayModels.swift` doesn't define a `Game`/`GameId` type
    /// (Phases 1-2 never needed one) — this spec adds a minimal one here
    /// rather than in `OverlayModels.swift`, since it belongs to game
    /// data, not overlay rendering.
    static func mapMatch(_ dto: MatchDto) -> Game {
        let scheduledStart = parseHelsinkiDateTime(date: dto.date, time: dto.time)
        return Game(
            id: GameId(value: dto.matchId),
            homeTeam: Team(
                id: TeamId(value: dto.teamAId),
                name: dto.teamAName,
                shortName: (dto.teamAAbbrevation?.isEmpty == false ? dto.teamAAbbrevation! : String(dto.teamAName.prefix(8)).uppercased()),
                logoUri: dto.clubACrest
            ),
            awayTeam: Team(
                id: TeamId(value: dto.teamBId),
                name: dto.teamBName,
                shortName: (dto.teamBAbbrevation?.isEmpty == false ? dto.teamBAbbrevation! : String(dto.teamBName.prefix(8)).uppercased()),
                logoUri: dto.clubBCrest
            ),
            scheduledStart: scheduledStart,
            venue: dto.venueName ?? "",
            tournamentName: dto.competitionName ?? ""
        )
    }

    private static func parseHelsinkiDateTime(date: String, time: String) -> Int64 {
        let formatter = DateFormatter()
        formatter.dateFormat = "yyyy-MM-dd HH:mm:ss"
        formatter.timeZone = helsinkiTimeZone
        formatter.locale = Locale(identifier: "en_US_POSIX")
        guard let parsed = formatter.date(from: "\(date) \(time)") else { return 0 }
        return Int64(parsed.timeIntervalSince1970 * 1000)
    }

    /// Maps a `MatchDto` into a `Score` — there is no dedicated live-score
    /// endpoint, so this is called with whatever `getMatches` returns for
    /// the game in question. `liveTime` is elapsed time WITHIN THE CURRENT
    /// PERIOD (confirmed against a real live match on the Android side —
    /// see `MatchDto.liveTime`'s doc comment) — taken as-is, no offset.
    static func mapMatchToScore(_ dto: MatchDto) -> Score {
        let homeGoals: Int
        let awayGoals: Int
        let period: Period
        switch dto.status {
        case "Fixture":
            homeGoals = 0
            awayGoals = 0
            period = .notStarted
        case "Played", "Walkover":
            homeGoals = Int(dto.finalScoreA ?? "") ?? 0
            awayGoals = Int(dto.finalScoreB ?? "") ?? 0
            period = .finished
        default:
            let periodNumber = dto.livePeriod.flatMap { Int($0) }.flatMap { $0 > 0 ? $0 : nil }
            homeGoals = Int(dto.liveA ?? "") ?? Int(dto.finalScoreA ?? "") ?? 0
            awayGoals = Int(dto.liveB ?? "") ?? Int(dto.finalScoreB ?? "") ?? 0
            period = periodNumber.map { .inProgress(number: $0) } ?? .notStarted
        }
        return Score(
            homeGoals: homeGoals,
            awayGoals: awayGoals,
            period: period,
            gameTimeSeconds: parseMmSsToSeconds(dto.liveTime),
            fetchedAt: Int64(Date().timeIntervalSince1970 * 1000)
        )
    }

    static func parseMmSsToSeconds(_ value: String?) -> Int {
        guard let value, !value.isEmpty else { return 0 }
        let parts = value.split(separator: ":")
        guard parts.count == 2, let minutes = Int(parts[0]), let seconds = Int(parts[1]) else { return 0 }
        return minutes * 60 + seconds
    }

    /// Builds a `GoalEvent` from a "maali" event and its paired "syotto"
    /// (assist), if any.
    static func mapGoalEvent(goal: MatchEventDto, assist: MatchEventDto?) -> GoalEvent {
        let scorer = Player(number: goal.shirtNumber.flatMap { Int($0) } ?? 0, name: goal.playerName ?? "")
        let assistPlayer: Player? = {
            guard let assist, let name = assist.playerName, !name.isEmpty else { return nil }
            return Player(number: assist.shirtNumber.flatMap { Int($0) } ?? 0, name: name)
        }()
        let period: Period = {
            guard let periodNumber = goal.period.flatMap({ Int($0) }), periodNumber > 0 else { return .notStarted }
            return .inProgress(number: periodNumber)
        }()
        let scoringTeam: MatchTeamSide?
        switch goal.team {
        case "A": scoringTeam = .home
        case "B": scoringTeam = .away
        default: scoringTeam = nil
        }
        return GoalEvent(
            scorer: scorer,
            assist: assistPlayer,
            homeGoals: goal.scoreA.flatMap { Int($0.value) } ?? 0,
            awayGoals: goal.scoreB.flatMap { Int($0.value) } ?? 0,
            period: period,
            gameTimeSeconds: parseMmSsToSeconds(goal.time),
            scoringTeam: scoringTeam
        )
    }

    /// Builds a `PenaltyEvent` from a penalty entry in the same event log
    /// `mapGoalEvent` reads — there is no dedicated penalties endpoint.
    static func mapPenaltyEvent(_ event: MatchEventDto) -> PenaltyEvent {
        let player = Player(number: event.shirtNumber.flatMap { Int($0) } ?? 0, name: event.playerName ?? "")
        let period: Period = {
            guard let periodNumber = event.period.flatMap({ Int($0) }), periodNumber > 0 else { return .notStarted }
            return .inProgress(number: periodNumber)
        }()
        let penalizedTeam: MatchTeamSide?
        switch event.team {
        case "A": penalizedTeam = .home
        case "B": penalizedTeam = .away
        default: penalizedTeam = nil
        }
        return PenaltyEvent(
            player: player,
            reasonCode: event.codeFi ?? "",
            reasonText: event.descriptionText ?? "",
            penalizedTeam: penalizedTeam,
            period: period,
            gameTimeSeconds: parseMmSsToSeconds(event.time),
            eventId: event.eventId ?? ""
        )
    }

    /// Only confirmed against a real 2-minute penalty (`code == "2min"`,
    /// live-tested on Android against a real match) — longer penalties
    /// ("5min", "10min", a possible misconduct code) are ASSUMED to follow
    /// the same "...min" pattern, not directly observed. First place to
    /// check if a longer penalty doesn't show up.
    static func isPenaltyEvent(_ event: MatchEventDto) -> Bool {
        event.code?.hasSuffix("min") == true
    }

    static func mapRosterPlayer(_ dto: RosterPlayerDto) -> Player {
        let name = [dto.firstName, dto.lastName].compactMap { $0 }.joined(separator: " ")
            .trimmingCharacters(in: .whitespaces)
        return Player(number: dto.shirtNumber.flatMap { Int($0) } ?? 0, name: name)
    }

    /// Filters `getTeam`'s full player history down to the current roster
    /// (a real response includes every player ever on the team) before
    /// mapping — matches Android's `isCurrentRosterPlayer`.
    static func mapRoster(_ dto: TeamRosterDto) -> [Player] {
        dto.players.filter(isCurrentRosterPlayer).map(mapRosterPlayer)
    }

    private static func isCurrentRosterPlayer(_ dto: RosterPlayerDto) -> Bool {
        let removedDate = dto.removed?.trimmingCharacters(in: .whitespaces)
        let wasRemoved = !(removedDate?.isEmpty ?? true) && removedDate != "0000-00-00 00:00:00"
        let isInactive = dto.inactive == "1"
        return !wasRemoved && !isInactive
    }

    /// Resolves a single "period max length" in seconds out of
    /// `period_lengths_sec` — index 0 is a `0` placeholder, the first
    /// genuinely positive entry is the real per-period length. Returns nil
    /// when none is found, so the caller falls back to whatever max round
    /// time is already configured.
    static func resolvePeriodLengthSeconds(_ periodLengthsSec: [Int]) -> Int? {
        periodLengthsSec.first { $0 > 0 }
    }
}
