import Foundation

/// Plain Swift mirrors of the remaining `:shared` KMP domain models Phase 4
/// needs that no earlier phase already defined (`Game`/`Team`/`Score`/etc.
/// live in `Torneopal/GameModels.swift` and `Overlay/OverlayModels.swift`;
/// `OverlayConfig`/`CameraSource` live in `Storage/ConfigModels.swift`).
/// Same approach as those: field-for-field mirrors, not yet wired to
/// `:shared` — see specs/features/ios-phase4-swiftui-operator-ui.md.

/// Mirrors Android's `SavedTeam` Room entity (a name/logo/roster/color
/// preset the operator can reuse across games), used by Game Selection's
/// "saved teams" picker and Streaming's live team-swap editor.
struct SavedTeam: Equatable, Identifiable, Codable {
    let id: String
    var name: String
    var shortName: String
    var logoUri: String?
    var rosterCsv: String
    var bgColorHex: String

    init(id: String = UUID().uuidString, name: String, shortName: String, logoUri: String? = nil, rosterCsv: String = "", bgColorHex: String = "") {
        self.id = id
        self.name = name
        self.shortName = shortName
        self.logoUri = logoUri
        self.rosterCsv = rosterCsv
        self.bgColorHex = bgColorHex
    }
}

/// Mirrors Android's `SavedReplay` — metadata for a replay clip muxed to
/// its own file during a stream, for later "play saved replay" browsing.
struct SavedReplay: Equatable, Identifiable {
    let id: String
    let fileURL: URL
    let createdAt: Date
    let durationMs: Int
    let label: String
    let periodNumber: Int?

    init(id: String = UUID().uuidString, fileURL: URL, createdAt: Date = Date(), durationMs: Int, label: String, periodNumber: Int? = nil) {
        self.id = id
        self.fileURL = fileURL
        self.createdAt = createdAt
        self.durationMs = durationMs
        self.label = label
        self.periodNumber = periodNumber
    }
}

/// Mirrors Android's `CameraOption` — one selectable entry in the camera
/// picker. Only `.auto`/`.builtInBack`/`.builtInFront` are ever produced on
/// iOS (see `CameraSource`'s doc comment in `ConfigModels.swift` and
/// `RTMPPublisher.resolveCameraDevice`'s note on `.external` being
/// unsupported).
struct CameraOption: Equatable, Identifiable {
    let source: CameraSource
    let label: String
    var id: String { source.rawValue }
}

/// Mirrors Android's `GoalSelectionStep` — the two-step manual goal-entry
/// flow's current step (Torneopal-disabled mode only; see
/// `StreamingViewModel`'s goal-tracker chip in the Phase 4 spec).
enum GoalSelectionStep: Equatable {
    case idle
    case selectingScorer
    case selectingPasser
}

// MARK: - Copy-with helpers (Phase 4)
//
// `Game`/`Team` (Torneopal/GameModels.swift, Overlay/OverlayModels.swift)
// are immutable value types with no memberwise "with" helper of their own
// — Streaming's live team-name/color/logo editing (AC4.7-adjacent, see
// ios-phase4-swiftui-operator-ui.md §5h in the research) needs to replace
// one field of a nested `Team` inside `Game` repeatedly, so these small
// helpers avoid re-typing every field at each call site.
extension Game {
    func withHomeTeam(_ team: Team) -> Game {
        Game(id: id, homeTeam: team, awayTeam: awayTeam, scheduledStart: scheduledStart, venue: venue, tournamentName: tournamentName)
    }
    func withAwayTeam(_ team: Team) -> Game {
        Game(id: id, homeTeam: homeTeam, awayTeam: team, scheduledStart: scheduledStart, venue: venue, tournamentName: tournamentName)
    }
}
