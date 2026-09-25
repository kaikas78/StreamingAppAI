import Foundation

enum TorneopalError: LocalizedError {
    case noTeamIdConfigured
    case noScoreData(gameId: String)
    case httpError(code: Int, body: String)
    /// Torneopal's real failure mode for an unauthorized/nonexistent
    /// `team_id`: HTTP 200 with a raw PHP `var_dump()` string
    /// ("array(...)") instead of JSON or a `{"call":{"status":"error"}}`
    /// body — confirmed by Android's live testing (`TorneopalErrorInterceptor.kt`).
    /// Left undetected, this would otherwise reach `JSONDecoder` as a
    /// cryptic "the data isn't in the correct format" error.
    case unusableResponse(preview: String)

    var errorDescription: String? {
        switch self {
        case .noTeamIdConfigured:
            return "No Torneopal team ID configured — set your team's Torneopal team ID in Settings."
        case .noScoreData(let gameId):
            return "No score data for game \(gameId)"
        case .httpError(let code, let body):
            return "Torneopal API error \(code): \(body)"
        case .unusableResponse(let preview):
            return "Torneopal did not return usable data for this request — this usually " +
                "means the team_id isn't accessible with this api_key (a different club's " +
                "team, or a team_id that doesn't exist). Raw response: \(preview)"
        }
    }
}

/// Isolates `TorneopalClient`'s real network calls behind a protocol so
/// `StreamingViewModel`'s score-sync/clock/goal-banner logic can be unit
/// tested with a fake — added for Phase 4's TDD pass
/// (specs/features/ios-phase4-swiftui-operator-ui.md's Testing Strategy
/// table already named "fake TorneopalClient" as the mock for those tests;
/// this protocol is what makes that literally possible). Mirrors
/// `HaishinKitSessionProtocol`'s existing role for `RTMPPublisher` in
/// Publish/RTMPPublisher.swift — same pattern, same reason. Purely
/// additive: `TorneopalClient` conforming to this changes no behavior,
/// since its method signatures already match exactly.
protocol TorneopalClientProtocol {
    func upcomingGames(teamId: String, today: Date) async throws -> [Game]
    func liveScore(gameId: String, teamId: String) async throws -> Score
    func lastGoal(gameId: String) async throws -> GoalEvent?
    func lastPenalty(gameId: String) async throws -> PenaltyEvent?
    func periodLengthSeconds(gameId: String) async throws -> Int?
    func teamRoster(teamId: String) async throws -> [Player]
}

/// URLSession-based client for the three CONFIRMED-real Torneopal "Taso"
/// REST API endpoints (`getMatches`/`getMatch`/`getTeam`) — mirrors
/// `TorneopalApiService`/`TorneopalApiAdapter`/`TorneopalAuthInterceptor`/
/// `TorneopalErrorInterceptor.kt` combined into one class, since iOS has no
/// direct Retrofit/OkHttp-interceptor equivalent to split those across.
final class TorneopalClient: TorneopalClientProtocol {
    private static let baseURL = URL(string: "https://salibandy-api.torneopal.net/taso/rest/")!

    private let session: URLSession
    private let apiKeyProvider: () -> String?

    /// `getMatches` has no useful server-side date filter — it always
    /// returns the team's entire match history/schedule. Cached per
    /// `team_id` for 5 minutes, matching `TorneopalApiAdapter`'s cache
    /// exactly (confirmed on Android: a single call for one team_id
    /// returned 210+ matches spanning over a decade).
    private var matchesCache: (teamId: String, matches: [MatchDto], fetchedAt: Date)?
    private let matchesCacheTtl: TimeInterval = 5 * 60

    init(session: URLSession = .shared, apiKeyProvider: @escaping () -> String?) {
        self.session = session
        self.apiKeyProvider = apiKeyProvider
    }

    // MARK: - Public API

    func upcomingGames(teamId: String, today: Date = Date()) async throws -> [Game] {
        let dateStr = isoDateFormatter.string(from: today)
        let matches = try await allMatches(teamId: teamId)
        return matches
            .filter { $0.date == dateStr }
            .sorted { $0.time < $1.time }
            .map(TorneopalMapper.mapMatch)
    }

    /// Bypasses the cache — a live scoreboard needs fresher data than the
    /// 5-minute window that's fine for day-browsing, matching Android's
    /// `getLiveScore` comment exactly.
    func liveScore(gameId: String, teamId: String) async throws -> Score {
        guard !teamId.isEmpty else { throw TorneopalError.noTeamIdConfigured }
        let matches = try await fetchMatches(teamId: teamId)
        guard let match = matches.first(where: { $0.matchId == gameId }) else {
            throw TorneopalError.noScoreData(gameId: gameId)
        }
        return TorneopalMapper.mapMatchToScore(match)
    }

    func lastGoal(gameId: String) async throws -> GoalEvent? {
        let events = try await fetchMatchDetail(matchId: gameId)?.events ?? []
        guard let goal = events.last(where: { $0.code == "maali" }) else { return nil }
        let assist = events.first { $0.code == "syotto" && $0.connectedEventId == goal.eventId }
        return TorneopalMapper.mapGoalEvent(goal: goal, assist: assist)
    }

    func lastPenalty(gameId: String) async throws -> PenaltyEvent? {
        let events = try await fetchMatchDetail(matchId: gameId)?.events ?? []
        guard let penalty = events.last(where: TorneopalMapper.isPenaltyEvent) else { return nil }
        return TorneopalMapper.mapPenaltyEvent(penalty)
    }

    func periodLengthSeconds(gameId: String) async throws -> Int? {
        guard let detail = try await fetchMatchDetail(matchId: gameId) else { return nil }
        return TorneopalMapper.resolvePeriodLengthSeconds(detail.periodLengthsSec)
    }

    func teamRoster(teamId: String) async throws -> [Player] {
        let response: TeamDetailResponse = try await get("getTeam", query: ["team_id": teamId, "roster": "current"])
        guard let team = response.team else {
            throw TorneopalError.noScoreData(gameId: teamId)
        }
        return TorneopalMapper.mapRoster(team)
    }

    // MARK: - Private

    private func allMatches(teamId: String) async throws -> [MatchDto] {
        if let cache = matchesCache, cache.teamId == teamId, Date().timeIntervalSince(cache.fetchedAt) < matchesCacheTtl {
            return cache.matches
        }
        return try await fetchMatches(teamId: teamId)
    }

    private func fetchMatches(teamId: String) async throws -> [MatchDto] {
        let response: MatchesResponse = try await get("getMatches", query: ["team_id": teamId])
        matchesCache = (teamId, response.matches, Date())
        return response.matches
    }

    private func fetchMatchDetail(matchId: String) async throws -> MatchDetailDto? {
        let response: MatchDetailResponse = try await get("getMatch", query: ["match_id": matchId])
        return response.match
    }

    private func get<T: Decodable>(_ path: String, query: [String: String]) async throws -> T {
        var components = URLComponents(url: Self.baseURL.appendingPathComponent(path), resolvingAgainstBaseURL: false)!
        var items = query.map { URLQueryItem(name: $0.key, value: $0.value) }
        // API key as both a query param and a header — different Torneopal
        // endpoint versions use different conventions, per
        // TorneopalAuthInterceptor.kt's comment.
        if let apiKey = apiKeyProvider(), !apiKey.isEmpty {
            items.append(URLQueryItem(name: "api_key", value: apiKey))
        }
        components.queryItems = items

        var request = URLRequest(url: components.url!)
        if let apiKey = apiKeyProvider(), !apiKey.isEmpty {
            request.setValue(apiKey, forHTTPHeaderField: "X-Api-Key")
        }

        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse else {
            throw TorneopalError.httpError(code: 0, body: "no HTTP response")
        }
        guard (200...299).contains(http.statusCode) else {
            let body = String(data: data, encoding: .utf8) ?? ""
            throw TorneopalError.httpError(code: http.statusCode, body: body)
        }

        // Guard against Torneopal's HTTP-200-but-not-actually-JSON failure
        // mode (see TorneopalError.unusableResponse's doc comment) before
        // handing the body to JSONDecoder.
        let preview = String(data: data.prefix(2048), encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if let first = preview.first, first != "{", first != "[" {
            throw TorneopalError.unusableResponse(preview: String(preview.prefix(200)))
        }

        return try JSONDecoder().decode(T.self, from: data)
    }

    private var isoDateFormatter: DateFormatter {
        let formatter = DateFormatter()
        formatter.dateFormat = "yyyy-MM-dd"
        formatter.timeZone = TorneopalMapper.helsinkiTimeZone
        formatter.locale = Locale(identifier: "en_US_POSIX")
        return formatter
    }
}
