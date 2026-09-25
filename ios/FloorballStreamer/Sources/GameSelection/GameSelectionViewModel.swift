import Foundation

/// Mirrors `GameSelectionViewModel.kt`. Android keeps several independent
/// `StateFlow`s alongside a sealed `GameSelectionUiState`; flattened into
/// one `ObservableObject` here, which is the idiomatic SwiftUI shape for
/// the same information (a deliberate difference, not a missed detail).
@MainActor
final class GameSelectionViewModel: ObservableObject {
    enum LoadState: Equatable {
        case loading
        case success([Game])
        case failure(String)
    }
    enum RosterFetchState: Equatable {
        case idle
        case loading
        case failure(String)
    }

    /// Placeholder substituted when an opponent roster fetch fails — the
    /// club's `api_key` routinely only authorizes their own teams. This is
    /// Android's deliberate (not accidental) UX choice, faithfully carried
    /// over; see ios-phase4-swiftui-operator-ui.md's AC4.1 status note for
    /// why it's flagged as worth an explicit product review rather than
    /// silently assumed correct forever.
    static let placeholderOpponentRosterCsv = "0,Jane Doe"

    @Published private(set) var loadState: LoadState = .loading
    @Published var torneopalEnabled: Bool
    @Published private(set) var selectedDate: Date
    @Published private(set) var savedTeams: [SavedTeam] = []
    @Published private(set) var homeRosterFetchState: RosterFetchState = .idle
    @Published private(set) var awayRosterFetchState: RosterFetchState = .idle

    // Manual-mode fields
    @Published var homeName = ""
    @Published var homeShortName = ""
    @Published var homeLogoPath: String?
    @Published var homeBgColor = ""
    @Published var homeRosterCsv = ""
    @Published var awayName = ""
    @Published var awayShortName = ""
    @Published var awayLogoPath: String?
    @Published var awayBgColor = ""
    @Published var awayRosterCsv = ""

    private let torneopalClient: TorneopalClient
    private let configStore: ConfigurationStore
    private let savedTeamStore: SavedTeamStore
    private static let todayStart = Calendar.current.startOfDay(for: Date())

    var isAtToday: Bool { selectedDate <= Self.todayStart }

    init(torneopalClient: TorneopalClient, configStore: ConfigurationStore, savedTeamStore: SavedTeamStore = SavedTeamStore()) {
        self.torneopalClient = torneopalClient
        self.configStore = configStore
        self.savedTeamStore = savedTeamStore
        self.selectedDate = Self.todayStart
        self.torneopalEnabled = configStore.isTorneopalEnabled()
        self.homeLogoPath = configStore.homeTeamLogoUrl().isEmpty ? nil : configStore.homeTeamLogoUrl()
        self.awayLogoPath = configStore.awayTeamLogoUrl().isEmpty ? nil : configStore.awayTeamLogoUrl()
        self.homeBgColor = configStore.homeTeamBgColor()
        self.awayBgColor = configStore.awayTeamBgColor()
        self.homeRosterCsv = configStore.homeTeamRosterCsv()
        self.awayRosterCsv = configStore.awayTeamRosterCsv()
        loadSavedTeams()
    }

    func onAppear() {
        // Re-read fresh, matching Android's "separate read of the same
        // underlying setting" with no live-update mechanism if Settings
        // changes it while this screen is backgrounded.
        torneopalEnabled = configStore.isTorneopalEnabled()
        if torneopalEnabled {
            Task { await loadGames() }
        }
    }

    func loadSavedTeams() {
        if case .success(let teams) = savedTeamStore.getAll() {
            savedTeams = teams
        }
    }

    func goToPreviousDay() {
        guard !isAtToday else { return } // never browse before today, matching Android
        selectedDate = Calendar.current.date(byAdding: .day, value: -1, to: selectedDate) ?? selectedDate
        Task { await loadGames() }
    }

    func goToNextDay() {
        selectedDate = Calendar.current.date(byAdding: .day, value: 1, to: selectedDate) ?? selectedDate
        Task { await loadGames() }
    }

    func goToToday() {
        selectedDate = Self.todayStart
        Task { await loadGames() }
    }

    func refresh() {
        Task { await loadGames() }
    }

    func loadGames() async {
        loadState = .loading
        guard let teamId = configStore.torneopalTeamId(), !teamId.isEmpty else {
            loadState = .failure("No Torneopal team ID configured — set it in Settings.")
            return
        }
        do {
            let games = try await torneopalClient.upcomingGames(teamId: teamId, today: selectedDate)
            loadState = .success(games)
            if let first = games.first {
                await fetchRosters(for: first)
            }
        } catch {
            loadState = .failure(error.localizedDescription)
        }
    }

    /// Auto-fetches both teams' rosters for `game` as soon as it's
    /// available — matches Android's `LaunchedEffect`-driven auto-fetch;
    /// the operator doesn't have to expand a roster card manually.
    func fetchRosters(for game: Game) async {
        homeRosterFetchState = .loading
        do {
            let roster = try await torneopalClient.teamRoster(teamId: game.homeTeam.id.value)
            homeRosterCsv = Self.rosterToCsv(roster)
            homeRosterFetchState = .idle
        } catch {
            homeRosterFetchState = .failure(error.localizedDescription)
        }

        awayRosterFetchState = .loading
        do {
            let roster = try await torneopalClient.teamRoster(teamId: game.awayTeam.id.value)
            awayRosterCsv = Self.rosterToCsv(roster)
            awayRosterFetchState = .idle
        } catch {
            awayRosterCsv = Self.placeholderOpponentRosterCsv
            awayRosterFetchState = .idle
        }
    }

    func saveRosters() {
        configStore.saveHomeTeamRosterCsv(homeRosterCsv)
        configStore.saveAwayTeamRosterCsv(awayRosterCsv)
    }

    private static func rosterToCsv(_ players: [Player]) -> String {
        players.map { "\($0.number),\($0.name)" }.joined(separator: "\n")
    }

    // MARK: - Manual mode

    func createManualGame() -> Game {
        configStore.saveHomeTeamLogoUrl(homeLogoPath ?? "")
        configStore.saveAwayTeamLogoUrl(awayLogoPath ?? "")
        configStore.saveHomeTeamBgColor(homeBgColor)
        configStore.saveAwayTeamBgColor(awayBgColor)
        configStore.saveHomeTeamRosterCsv(homeRosterCsv)
        configStore.saveAwayTeamRosterCsv(awayRosterCsv)

        let home = Team(id: TeamId(value: "manual-home"), name: homeName, shortName: resolvedShortName(homeShortName, homeName), logoUri: homeLogoPath, bgColorHex: homeBgColor.isEmpty ? nil : homeBgColor)
        let away = Team(id: TeamId(value: "manual-away"), name: awayName, shortName: resolvedShortName(awayShortName, awayName), logoUri: awayLogoPath, bgColorHex: awayBgColor.isEmpty ? nil : awayBgColor)
        return Game(id: GameId(value: "manual-\(UUID().uuidString)"), homeTeam: home, awayTeam: away, scheduledStart: Int64(Date().timeIntervalSince1970 * 1000), venue: "", tournamentName: "")
    }

    /// Auto-truncates to the first 8 characters of the full name when left
    /// blank, matching Android's `shortName.trim().ifBlank { name.trim().take(8) }`.
    private func resolvedShortName(_ shortName: String, _ name: String) -> String {
        let trimmed = shortName.trimmingCharacters(in: .whitespaces)
        return trimmed.isEmpty ? String(name.trimmingCharacters(in: .whitespaces).prefix(8)) : trimmed
    }

    func saveHomeAsTeam() {
        _ = savedTeamStore.upsert(SavedTeam(name: homeName, shortName: resolvedShortName(homeShortName, homeName), logoUri: homeLogoPath, rosterCsv: homeRosterCsv, bgColorHex: homeBgColor))
        loadSavedTeams()
    }

    func saveAwayAsTeam() {
        _ = savedTeamStore.upsert(SavedTeam(name: awayName, shortName: resolvedShortName(awayShortName, awayName), logoUri: awayLogoPath, rosterCsv: awayRosterCsv, bgColorHex: awayBgColor))
        loadSavedTeams()
    }

    func applySavedTeam(_ team: SavedTeam, toHome: Bool) {
        if toHome {
            homeName = team.name
            homeShortName = team.shortName
            homeLogoPath = team.logoUri
            homeRosterCsv = team.rosterCsv
            homeBgColor = team.bgColorHex
        } else {
            awayName = team.name
            awayShortName = team.shortName
            awayLogoPath = team.logoUri
            awayRosterCsv = team.rosterCsv
            awayBgColor = team.bgColorHex
        }
    }

    func deleteSavedTeam(_ id: String) {
        _ = savedTeamStore.deleteById(id)
        loadSavedTeams()
    }
}
