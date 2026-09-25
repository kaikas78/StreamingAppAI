import Foundation
@testable import FloorballStreamer

/// Scriptable `TorneopalClientProtocol` fake — the "fake TorneopalClient"
/// named explicitly as the mock in ios-phase4-swiftui-operator-ui.md's
/// Testing Strategy table. Each method's return value is a settable
/// closure/array so a test can script a sequence of responses (needed for
/// the goal-banner retry-until-matches test, which must return a
/// non-matching event on early calls and a matching one later).
final class FakeTorneopalClient: TorneopalClientProtocol {
    var upcomingGamesResult: Result<[Game], Error> = .success([])
    var liveScoreResult: Result<Score, Error> = .failure(FakeTorneopalError.unconfigured)
    /// One entry consumed per call to `lastGoal`, in order; the last entry
    /// repeats once the queue is exhausted (so a test doesn't have to
    /// predict the exact call count).
    var lastGoalResults: [GoalEvent?] = [nil]
    var lastPenaltyResult: PenaltyEvent??
    var periodLengthSecondsResult: Int??
    var teamRosterResult: Result<[Player], Error> = .success([])

    private(set) var lastGoalCallCount = 0

    func upcomingGames(teamId: String, today: Date) async throws -> [Game] {
        try upcomingGamesResult.get()
    }

    func liveScore(gameId: String, teamId: String) async throws -> Score {
        try liveScoreResult.get()
    }

    func lastGoal(gameId: String) async throws -> GoalEvent? {
        defer { lastGoalCallCount += 1 }
        let index = min(lastGoalCallCount, lastGoalResults.count - 1)
        return lastGoalResults[index]
    }

    func lastPenalty(gameId: String) async throws -> PenaltyEvent? {
        lastPenaltyResult ?? nil
    }

    func periodLengthSeconds(gameId: String) async throws -> Int? {
        periodLengthSecondsResult ?? nil
    }

    func teamRoster(teamId: String) async throws -> [Player] {
        try teamRosterResult.get()
    }
}

enum FakeTorneopalError: Error {
    case unconfigured
}
