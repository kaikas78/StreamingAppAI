import Foundation

/// `Codable` DTOs for the three CONFIRMED-real Torneopal "Taso" REST API
/// endpoints only (`getMatches`, `getMatch`, `getTeam`) — mirrors
/// `torneopal/dto/{MatchDto,MatchDetailDto,TeamRosterDto}.kt` field-for-
/// field, including their real, live-tested quirks (documented per-field
/// below, copied from the Kotlin KDoc that recorded them). Deliberately
/// does NOT port `GameDto`/`ScoreDto`/`GamesResponse` — see
/// specs/features/ios-phase3-storage-networking.md's Current Behavior:
/// those back Android's `getGameDetail`/an old guessed score endpoint,
/// neither of which Android's own code comments treat as confirmed real.

struct TorneopalCallInfo: Codable {
    let status: String?
    let error: String?

    enum CodingKeys: String, CodingKey {
        case status, error
    }
}

/// A single match from `getMatches` (confirmed real; ~150 fields on the
/// actual response — only what the app needs is modeled, extras are
/// ignored automatically by `JSONDecoder`).
struct MatchDto: Codable {
    let matchId: String
    /// ISO date, e.g. "2026-09-13".
    let date: String
    /// 24h time, e.g. "15:00:00".
    let time: String
    let teamAId: String
    let teamAName: String
    let teamAAbbrevation: String?
    let clubACrest: String?
    let teamBId: String
    let teamBName: String
    let teamBAbbrevation: String?
    let clubBCrest: String?
    let venueName: String?
    let competitionName: String?
    /// "Fixture" (upcoming), "Played", "Walkover", etc.
    let status: String?
    let finalScoreA: String?
    let finalScoreB: String?
    /// Running score while live — confirmed against a real match, including periods 2/3.
    let liveA: String?
    let liveB: String?
    /// Current period number while live; "-1" before the match starts.
    let livePeriod: String?
    /// Elapsed time WITHIN THE CURRENT PERIOD, "mm:ss" — resets every erä,
    /// NOT cumulative since kickoff (confirmed against a real live match —
    /// see `TorneopalMapper.mapMatchToScore`'s comment for the bug this
    /// fixed on the Android side).
    let liveTime: String?

    enum CodingKeys: String, CodingKey {
        case matchId = "match_id"
        case date, time
        case teamAId = "team_A_id"
        case teamAName = "team_A_name"
        case teamAAbbrevation = "team_A_abbrevation"
        case clubACrest = "club_A_crest"
        case teamBId = "team_B_id"
        case teamBName = "team_B_name"
        case teamBAbbrevation = "team_B_abbrevation"
        case clubBCrest = "club_B_crest"
        case venueName = "venue_name"
        case competitionName = "competition_name"
        case status
        case finalScoreA = "fs_A"
        case finalScoreB = "fs_B"
        case liveA = "live_A"
        case liveB = "live_B"
        case livePeriod = "live_period"
        case liveTime = "live_time"
    }
}

/// Envelope for `getMatches`: `{"call": {...}, "matches": [...]}` — every
/// real Taso API method wraps its result this way (confirmed for
/// `getMatches`/`getTeam`/`getMatch` during Android's live testing).
struct MatchesResponse: Codable {
    let call: TorneopalCallInfo?
    let matches: [MatchDto]
}

/// A single entry in `getMatch`'s full event log (`match.events`). `code`
/// "maali" = goal, "syotto" = assist; an assist immediately follows its
/// goal and points back via `connectedEventId == goal.eventId`.
/// `scoreA`/`scoreB` are modeled as `String?` because the real API sends
/// them as a bare JSON number on a "maali" event but a quoted string on
/// its paired "syotto" — genuinely inconsistent typing, not a guess.
struct MatchEventDto: Codable {
    let eventId: String?
    let code: String?
    /// "A" (home) or "B" (away).
    let team: String?
    let playerName: String?
    let shirtNumber: String?
    /// Elapsed time within the period, "mm:ss".
    let time: String?
    let period: String?
    let connectedEventId: String?
    let scoreA: JSONFlexibleString?
    let scoreB: JSONFlexibleString?
    /// Finnish short code, e.g. "2min (MRK)" on a penalty.
    let codeFi: String?
    /// Human-readable reason, e.g. "Mailarike" on a penalty.
    let descriptionText: String?

    enum CodingKeys: String, CodingKey {
        case eventId = "event_id"
        case code, team
        case playerName = "player_name"
        case shirtNumber = "shirt_number"
        case time, period
        case connectedEventId = "connected_event_id"
        case scoreA = "s_A"
        case scoreB = "s_B"
        case codeFi = "code_fi"
        case descriptionText = "description_text"
    }
}

/// Decodes either a bare JSON number or a quoted JSON string into the same
/// `String` value — needed because `MatchEventDto.scoreA`/`scoreB` come
/// back as one or the other depending on which event carries them (see
/// that struct's doc comment). `Codable` alone can't express "String OR
/// Int" for one field, so this wraps the decode logic; `.value` gives the
/// plain string either way.
struct JSONFlexibleString: Codable {
    let value: String

    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        if let stringValue = try? container.decode(String.self) {
            value = stringValue
        } else if let intValue = try? container.decode(Int.self) {
            value = String(intValue)
        } else if let doubleValue = try? container.decode(Double.self) {
            value = String(doubleValue)
        } else {
            value = ""
        }
    }

    func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        try container.encode(value)
    }
}

struct MatchDetailDto: Codable {
    let teamAId: String?
    let teamBId: String?
    let events: [MatchEventDto]
    /// Index 0 is an unused `0` placeholder; real per-period lengths start
    /// at index 1, e.g. `[0, 900, 900, 900]` for three 15-minute periods.
    let periodLengthsSec: [Int]

    enum CodingKeys: String, CodingKey {
        case teamAId = "team_A_id"
        case teamBId = "team_B_id"
        case events
        case periodLengthsSec = "period_lengths_sec"
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        teamAId = try c.decodeIfPresent(String.self, forKey: .teamAId)
        teamBId = try c.decodeIfPresent(String.self, forKey: .teamBId)
        events = try c.decodeIfPresent([MatchEventDto].self, forKey: .events) ?? []
        periodLengthsSec = try c.decodeIfPresent([Int].self, forKey: .periodLengthsSec) ?? []
    }
}

/// Envelope for `getMatch`: `{"call": {...}, "match": {...}}`.
struct MatchDetailResponse: Codable {
    let call: TorneopalCallInfo?
    let match: MatchDetailDto?
}

/// A single roster entry within `getTeam`. Every scalar field comes back
/// as a JSON string even when it looks numeric/boolean (`"shirt_number":"4"`,
/// `"captain":""` for non-captain) — confirmed by live testing — so
/// everything here is `String?`, parsed defensively in `TorneopalMapper`.
struct RosterPlayerDto: Codable {
    let playerId: String?
    let firstName: String?
    let lastName: String?
    let shirtNumber: String?
    let captain: String?
    let position: String?
    /// Date removed from the team, or "0000-00-00 00:00:00"/blank while
    /// still current — a real response includes every player EVER on the
    /// team, so this is what filters down to the current roster.
    let removed: String?
    /// "1" = inactive; also excluded from the current roster.
    let inactive: String?

    enum CodingKeys: String, CodingKey {
        case playerId = "player_id"
        case firstName = "first_name"
        case lastName = "last_name"
        case shirtNumber = "shirt_number"
        case captain, position, removed, inactive
    }
}

struct TeamRosterDto: Codable {
    let id: String?
    let name: String?
    let players: [RosterPlayerDto]

    enum CodingKeys: String, CodingKey {
        case id = "team_id"
        case name = "team_name"
        case players
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id)
        name = try c.decodeIfPresent(String.self, forKey: .name)
        players = try c.decodeIfPresent([RosterPlayerDto].self, forKey: .players) ?? []
    }
}

/// Envelope for `getTeam`: `{"call": {...}, "team": {..., "players": [...]}}`.
struct TeamDetailResponse: Codable {
    let call: TorneopalCallInfo?
    let team: TeamRosterDto?
}
