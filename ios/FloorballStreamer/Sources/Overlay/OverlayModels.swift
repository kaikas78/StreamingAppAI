import Foundation

/// Plain Swift mirrors of the `:shared` KMP domain models
/// (`shared/src/commonMain/kotlin/.../domain/model/*.kt`), the same way
/// Phase 1's `StreamConnectionStatus` mirrors `RtmpStreamAdapter`'s state
/// shape instead of consuming the Kotlin type directly. Track B (exporting
/// `:shared` as an XCFramework) will eventually replace these with the real
/// generated Kotlin/Swift types — see ios-support.md. Field names/shapes
/// are kept identical to their Kotlin counterparts so that swap is close to
/// mechanical.

struct TeamId: Hashable {
    let value: String
}

struct Team: Hashable {
    let id: TeamId
    let name: String
    let shortName: String
    /// `http(s)://` URL or a local file path — see `TeamLogoLoader`.
    let logoUri: String?
    /// ARGB hex color (e.g. "#CC1976D2"), same format as Android's.
    let bgColorHex: String?

    init(id: TeamId, name: String, shortName: String, logoUri: String? = nil, bgColorHex: String? = nil) {
        self.id = id
        self.name = name
        self.shortName = shortName
        self.logoUri = logoUri
        self.bgColorHex = bgColorHex
    }
}

/// Mirrors Kotlin's `sealed class Period` as a Swift enum with an
/// associated value on the one case that carries data.
enum Period: Equatable {
    case notStarted
    case inProgress(number: Int)
    case intermission
    case finished
}

struct Score: Equatable {
    let homeGoals: Int
    let awayGoals: Int
    let period: Period
    let gameTimeSeconds: Int
    let fetchedAt: Int64
}

/// Mirrors `MatchTeamSide` — which side ("A"/"B" in Torneopal terms) an
/// event belongs to.
enum MatchTeamSide: Equatable {
    case home
    case away
}

struct Player: Equatable {
    let number: Int
    let name: String
}

struct GoalEvent: Equatable {
    let scorer: Player
    let assist: Player?
    let homeGoals: Int
    let awayGoals: Int
    let period: Period
    let gameTimeSeconds: Int
    let scoringTeam: MatchTeamSide?

    init(scorer: Player, assist: Player? = nil, homeGoals: Int, awayGoals: Int, period: Period, gameTimeSeconds: Int, scoringTeam: MatchTeamSide? = nil) {
        self.scorer = scorer
        self.assist = assist
        self.homeGoals = homeGoals
        self.awayGoals = awayGoals
        self.period = period
        self.gameTimeSeconds = gameTimeSeconds
        self.scoringTeam = scoringTeam
    }
}

struct PenaltyEvent: Equatable {
    let player: Player
    let reasonCode: String
    let reasonText: String
    let penalizedTeam: MatchTeamSide?
    let period: Period
    let gameTimeSeconds: Int
    let eventId: String

    init(player: Player, reasonCode: String, reasonText: String, penalizedTeam: MatchTeamSide? = nil, period: Period, gameTimeSeconds: Int, eventId: String = "") {
        self.player = player
        self.reasonCode = reasonCode
        self.reasonText = reasonText
        self.penalizedTeam = penalizedTeam
        self.period = period
        self.gameTimeSeconds = gameTimeSeconds
        self.eventId = eventId
    }
}

enum AdvertisementMediaType: String, Equatable {
    case image = "IMAGE"
    case pdfPage = "PDF_PAGE"
}

struct Advertisement: Equatable, Codable {
    let id: String
    let name: String
    /// Local file path (Android's `content://` URI has no iOS equivalent —
    /// use a plain file URL string here instead).
    let sourceUri: String
    let mediaType: AdvertisementMediaType
    let pageIndex: Int
    let durationSeconds: Int
    let order: Int
    let includeInRotation: Bool

    init(id: String, name: String, sourceUri: String, mediaType: AdvertisementMediaType, pageIndex: Int = 0, durationSeconds: Int = 30, order: Int, includeInRotation: Bool = true) {
        self.id = id
        self.name = name
        self.sourceUri = sourceUri
        self.mediaType = mediaType
        self.pageIndex = pageIndex
        self.durationSeconds = durationSeconds
        self.order = order
        self.includeInRotation = includeInRotation
    }
}

struct ScoreboardState: Equatable {
    let homeTeam: Team
    let awayTeam: Team
    let score: Score
    let currentAdIndex: Int
    let ads: [Advertisement]
    let roundDisplayVisible: Bool
    let clockVisible: Bool
    let showTotalGameClock: Bool
    let maxRoundTimeSeconds: Int
    let bgColorHex: String
    let textColorHex: String
    let scoreClockBgColorHex: String?

    init(
        homeTeam: Team,
        awayTeam: Team,
        score: Score,
        currentAdIndex: Int = 0,
        ads: [Advertisement] = [],
        roundDisplayVisible: Bool = true,
        clockVisible: Bool = true,
        showTotalGameClock: Bool = false,
        maxRoundTimeSeconds: Int = 1200,
        bgColorHex: String = "#CC000000",
        textColorHex: String = "#FFFFFFFF",
        scoreClockBgColorHex: String? = nil
    ) {
        self.homeTeam = homeTeam
        self.awayTeam = awayTeam
        self.score = score
        self.currentAdIndex = currentAdIndex
        self.ads = ads
        self.roundDisplayVisible = roundDisplayVisible
        self.clockVisible = clockVisible
        self.showTotalGameClock = showTotalGameClock
        self.maxRoundTimeSeconds = maxRoundTimeSeconds
        self.bgColorHex = bgColorHex
        self.textColorHex = textColorHex
        self.scoreClockBgColorHex = scoreClockBgColorHex
    }
}
