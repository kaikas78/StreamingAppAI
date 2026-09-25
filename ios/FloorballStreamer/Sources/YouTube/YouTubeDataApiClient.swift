import Foundation

enum YouTubeDataApiError: LocalizedError {
    case httpError(code: Int, body: String)
    case noHttpResponse

    var errorDescription: String? {
        switch self {
        case .httpError(let code, let body):
            return "YouTube Data API error \(code): \(body)"
        case .noHttpResponse:
            return "No HTTP response from the YouTube Data API."
        }
    }
}

/// URLSession-based client for the YouTube Data API v3 endpoints used by the
/// app — mirrors `YouTubeDataApiService`/`YouTubeApiAdapter.kt`'s
/// broadcast-listing and lifecycle-transition methods. Token acquisition/
/// refresh lives in `YouTubeOAuthClient`; this class only calls the
/// `liveBroadcasts`/`liveStreams` endpoints once a valid access token is in
/// hand, exactly like `YouTubeApiAdapter` only calls
/// `YouTubeDataApiService` (token exchange is `GoogleAuthService` there).
final class YouTubeDataApiClient {
    private static let baseURL = URL(string: "https://www.googleapis.com/youtube/v3/")!

    private let session: URLSession

    init(session: URLSession = .shared) {
        self.session = session
    }

    // MARK: - Public API (mirrors YouTubeApiAdapter.kt)

    /// Lists the caller's upcoming broadcasts, resolves each broadcast's
    /// bound `LiveStream` to its ingestion stream key, and de-duplicates by
    /// stream key.
    ///
    /// When multiple broadcasts share the same stream key (e.g. a past
    /// scheduled broadcast that was never cleaned up alongside a new one),
    /// YouTube's ingestion pipeline is bound to the oldest broadcast. Only
    /// the oldest (lowest `scheduledStartMs`) broadcast per stream key is
    /// kept, so the app always selects and transitions the correct
    /// broadcast — same rule as `YouTubeApiAdapter.getUpcomingBroadcasts`.
    func getUpcomingBroadcasts(accessToken: String) async throws -> [YouTubeBroadcast] {
        let bearer = "Bearer \(accessToken)"
        let broadcastResponse: BroadcastListResponseDto = try await get(
            "liveBroadcasts",
            bearer: bearer,
            query: [
                "part": "snippet,status,contentDetails",
                "broadcastStatus": "upcoming",
                "mine": "true",
                "maxResults": "20",
            ]
        )

        // Collect all distinct boundStreamIds so we can batch-fetch stream keys.
        let streamIds = Array(Set(
            broadcastResponse.items
                .map { $0.contentDetails.boundStreamId }
                .filter { !$0.isEmpty }
        ))

        var streamKeyById: [String: String] = [:]
        if !streamIds.isEmpty {
            let streamResponse: LiveStreamListResponseDto = try await get(
                "liveStreams",
                bearer: bearer,
                query: [
                    "part": "cdn",
                    "id": streamIds.joined(separator: ","),
                    "mine": "true",
                ]
            )
            for item in streamResponse.items {
                streamKeyById[item.id] = item.cdn.ingestionInfo.streamName
            }
        }

        let broadcasts = broadcastResponse.items.map { item -> YouTubeBroadcast in
            let scheduledMs = Self.parseInstantMs(item.snippet.scheduledStartTime)
            return YouTubeBroadcast(
                id: item.id,
                title: item.snippet.title,
                scheduledStartMs: scheduledMs,
                lifeCycleStatus: item.status.lifeCycleStatus,
                streamKey: streamKeyById[item.contentDetails.boundStreamId] ?? ""
            )
        }

        let groupedByStreamKey = Dictionary(grouping: broadcasts) { $0.streamKey }
        return groupedByStreamKey.values
            .compactMap { group in group.min { $0.scheduledStartMs < $1.scheduledStartMs } }
            .sorted { $0.scheduledStartMs < $1.scheduledStartMs }
    }

    func transitionBroadcastToLive(accessToken: String, broadcastId: String) async throws {
        try await transitionBroadcast(accessToken: accessToken, broadcastId: broadcastId, targetStatus: "live")
    }

    func transitionBroadcastToComplete(accessToken: String, broadcastId: String) async throws {
        try await transitionBroadcast(accessToken: accessToken, broadcastId: broadcastId, targetStatus: "complete")
    }

    // MARK: - Private

    /// Calls the YouTube `liveBroadcasts.transition` API.
    ///
    /// A `400 redundantTransition` response means the broadcast is already
    /// in the requested state — that is treated as success so the caller
    /// doesn't keep retrying unnecessarily, matching
    /// `YouTubeApiAdapter.transitionBroadcast`'s exact handling.
    private func transitionBroadcast(accessToken: String, broadcastId: String, targetStatus: String) async throws {
        var components = URLComponents(url: Self.baseURL.appendingPathComponent("liveBroadcasts/transition"), resolvingAgainstBaseURL: false)!
        components.queryItems = [
            URLQueryItem(name: "broadcastStatus", value: targetStatus),
            URLQueryItem(name: "id", value: broadcastId),
            URLQueryItem(name: "part", value: "status"),
        ]
        var request = URLRequest(url: components.url!)
        request.httpMethod = "POST"
        request.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")

        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse else {
            throw YouTubeDataApiError.noHttpResponse
        }
        guard !(200...299).contains(http.statusCode) else {
            return
        }

        let body = String(data: data, encoding: .utf8) ?? ""
        // redundantTransition = already in this state → treat as success,
        // matching Android's HttpException handling in YouTubeApiAdapter.kt.
        if http.statusCode == 400 && body.contains("redundantTransition") {
            return
        }
        throw YouTubeDataApiError.httpError(code: http.statusCode, body: body)
    }

    private func get<T: Decodable>(_ path: String, bearer: String, query: [String: String]) async throws -> T {
        var components = URLComponents(url: Self.baseURL.appendingPathComponent(path), resolvingAgainstBaseURL: false)!
        components.queryItems = query.map { URLQueryItem(name: $0.key, value: $0.value) }

        var request = URLRequest(url: components.url!)
        request.setValue(bearer, forHTTPHeaderField: "Authorization")

        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse else {
            throw YouTubeDataApiError.noHttpResponse
        }
        guard (200...299).contains(http.statusCode) else {
            let body = String(data: data, encoding: .utf8) ?? ""
            throw YouTubeDataApiError.httpError(code: http.statusCode, body: body)
        }
        return try JSONDecoder().decode(T.self, from: data)
    }

    /// YouTube's `scheduledStartTime` is RFC 3339/ISO 8601, sometimes with
    /// fractional seconds (e.g. `2026-09-24T18:00:00.000Z`) and sometimes
    /// without — mirrors Android's `Instant.parse(...)`, which accepts
    /// both, falling back to `0` (matching `runCatching { ... }.getOrDefault(0L)`
    /// in `YouTubeApiAdapter.kt`) if neither parses.
    private static let iso8601FormatterWithFractionalSeconds: ISO8601DateFormatter = {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return formatter
    }()

    private static let iso8601Formatter: ISO8601DateFormatter = {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime]
        return formatter
    }()

    private static func parseInstantMs(_ value: String) -> Int64 {
        if let date = iso8601FormatterWithFractionalSeconds.date(from: value) ?? iso8601Formatter.date(from: value) {
            return Int64(date.timeIntervalSince1970 * 1000)
        }
        return 0
    }
}
