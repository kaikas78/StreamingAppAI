import Foundation

/// `Codable` mirrors of `youtube/dto/YouTubeApiDtos.kt` and
/// `domain/model/YouTubeBroadcast.kt`.

struct TokenResponseDto: Codable {
    let accessToken: String
    let refreshToken: String
    let expiresIn: Int
    let tokenType: String

    enum CodingKeys: String, CodingKey {
        case accessToken = "access_token"
        case refreshToken = "refresh_token"
        case expiresIn = "expires_in"
        case tokenType = "token_type"
    }

    init(accessToken: String = "", refreshToken: String = "", expiresIn: Int = 0, tokenType: String = "") {
        self.accessToken = accessToken
        self.refreshToken = refreshToken
        self.expiresIn = expiresIn
        self.tokenType = tokenType
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        accessToken = try c.decodeIfPresent(String.self, forKey: .accessToken) ?? ""
        refreshToken = try c.decodeIfPresent(String.self, forKey: .refreshToken) ?? ""
        expiresIn = try c.decodeIfPresent(Int.self, forKey: .expiresIn) ?? 0
        tokenType = try c.decodeIfPresent(String.self, forKey: .tokenType) ?? ""
    }
}

struct BroadcastSnippetDto: Codable {
    let title: String
    let scheduledStartTime: String
}

struct BroadcastStatusDto: Codable {
    let lifeCycleStatus: String
}

struct BroadcastContentDetailsDto: Codable {
    let boundStreamId: String
}

struct BroadcastItemDto: Codable {
    let id: String
    let snippet: BroadcastSnippetDto
    let status: BroadcastStatusDto
    let contentDetails: BroadcastContentDetailsDto
}

struct BroadcastListResponseDto: Codable {
    let items: [BroadcastItemDto]

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        items = try c.decodeIfPresent([BroadcastItemDto].self, forKey: .items) ?? []
    }

    enum CodingKeys: String, CodingKey { case items }
}

struct IngestionInfoDto: Codable {
    let streamName: String
}

struct LiveStreamCdnDto: Codable {
    let ingestionInfo: IngestionInfoDto
}

struct LiveStreamItemDto: Codable {
    let id: String
    let cdn: LiveStreamCdnDto
}

struct LiveStreamListResponseDto: Codable {
    let items: [LiveStreamItemDto]

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        items = try c.decodeIfPresent([LiveStreamItemDto].self, forKey: .items) ?? []
    }

    enum CodingKeys: String, CodingKey { case items }
}

/// Mirrors `domain/model/YouTubeBroadcast.kt`.
struct YouTubeBroadcast: Equatable {
    let id: String
    let title: String
    let scheduledStartMs: Int64
    let lifeCycleStatus: String
    let streamKey: String

    var isReady: Bool {
        ["ready", "testStarted", "live"].contains(lifeCycleStatus)
    }
}
