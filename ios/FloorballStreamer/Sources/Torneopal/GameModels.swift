import Foundation

/// Mirrors `domain/model/Game.kt` — needed by `TorneopalClient`/
/// `TorneopalMapper` but not by anything in Phases 1-2, so it lives here
/// rather than in Phase 2's `OverlayModels.swift`.
struct GameId: Hashable {
    let value: String
}

struct Game: Hashable {
    let id: GameId
    let homeTeam: Team
    let awayTeam: Team
    /// Epoch milliseconds, matching Android's `Long` (`System.currentTimeMillis()`-style).
    let scheduledStart: Int64
    let venue: String
    let tournamentName: String
}
