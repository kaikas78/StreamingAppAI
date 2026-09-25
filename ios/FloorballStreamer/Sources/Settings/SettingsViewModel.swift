import Foundation

/// Mirrors `SettingsViewModel.kt`'s field set, with the Track A
/// simplification described in ios-phase4-swiftui-operator-ui.md's
/// Proposed Change #1: ONE active YouTube stream key / Torneopal API
/// key+team ID, not Android's named multi-preset lists (Room-backed
/// "Saved Stream Keys"/"Saved API Keys"/"Saved Team IDs") — deferred to
/// Track B as a convenience layer, not a functional requirement.
///
/// Uses explicit `save()`, not Android's 500ms-debounced-autosave-of-every-
/// field (AC4.3) — a deliberate simplification, not an oversight.
@MainActor
final class SettingsViewModel: ObservableObject {
    // YouTube
    @Published var youtubeStreamKey: String
    @Published var youtubeOAuthClientId: String
    @Published private(set) var isYouTubeConnected: Bool
    @Published private(set) var isLoadingBroadcasts = false
    @Published private(set) var youtubeBroadcasts: [YouTubeBroadcast] = []
    @Published var youtubeBroadcastsError: String?
    @Published private(set) var selectedBroadcastId: String?

    // Torneopal
    @Published var torneopalEnabled: Bool
    @Published var torneopalApiKey: String
    @Published var torneopalTeamId: String

    // Scoreboard
    @Published var homeTeamLogoUrl: String
    @Published var awayTeamLogoUrl: String
    @Published var scoreboardBgColor: String
    @Published var scoreboardTextColor: String

    // Goal / penalty notification (penalty reuses the goal banner's colors
    // and duration — no separate penalty styling exists, matching Android).
    @Published var goalNotificationEnabled: Bool
    @Published var goalBannerBgColor: String
    @Published var goalBannerTextColor: String
    @Published var goalBannerDurationSeconds: Int
    @Published var penaltyNotificationEnabled: Bool

    // Game clock
    @Published var maxRoundTimeMinutes: Int
    @Published var roundDisplayVisible: Bool
    @Published var clockVisible: Bool
    @Published var showTotalGameClock: Bool

    // Instant replay (duration only — the mechanism itself is Track B)
    @Published var replayDurationSeconds: Int

    // Rosters (fallback/manual-mode defaults; Game Selection can override
    // per-game via the same ConfigurationStore keys)
    @Published var homeTeamRosterCsv: String
    @Published var awayTeamRosterCsv: String

    // Camera
    @Published var cameraSource: CameraSource

    @Published private(set) var isSaved: Bool = true
    @Published var errorMessage: String?

    private let configStore: ConfigurationStore
    private let oauthClient: YouTubeOAuthClient
    private let dataApiClient: YouTubeDataApiClient

    init(configStore: ConfigurationStore, oauthClient: YouTubeOAuthClient = YouTubeOAuthClient(), dataApiClient: YouTubeDataApiClient = YouTubeDataApiClient()) {
        self.configStore = configStore
        self.oauthClient = oauthClient
        self.dataApiClient = dataApiClient

        youtubeStreamKey = configStore.youTubeStreamKey() ?? ""
        youtubeOAuthClientId = configStore.youTubeOAuthClientId()
        isYouTubeConnected = !configStore.youTubeAccessToken().isEmpty
        selectedBroadcastId = configStore.youTubeBroadcastId()

        torneopalEnabled = configStore.isTorneopalEnabled()
        torneopalApiKey = configStore.torneopalApiKey() ?? ""
        torneopalTeamId = configStore.torneopalTeamId() ?? ""

        homeTeamLogoUrl = configStore.homeTeamLogoUrl()
        awayTeamLogoUrl = configStore.awayTeamLogoUrl()
        scoreboardBgColor = configStore.scoreboardBgColor()
        scoreboardTextColor = configStore.scoreboardTextColor()

        goalNotificationEnabled = configStore.isGoalNotificationEnabled()
        goalBannerBgColor = configStore.goalBannerBgColor()
        goalBannerTextColor = configStore.goalBannerTextColor()
        goalBannerDurationSeconds = configStore.goalBannerDurationSeconds().clamped(to: 5...20)
        penaltyNotificationEnabled = configStore.isPenaltyNotificationEnabled()

        maxRoundTimeMinutes = configStore.maxRoundTimeMinutes()
        roundDisplayVisible = configStore.isRoundDisplayVisible()
        clockVisible = configStore.isClockVisible()
        showTotalGameClock = configStore.isTotalGameClockDisplayEnabled()

        replayDurationSeconds = configStore.replayDurationSeconds()

        homeTeamRosterCsv = configStore.homeTeamRosterCsv()
        awayTeamRosterCsv = configStore.awayTeamRosterCsv()

        cameraSource = configStore.cameraSource()
    }

    func markDirty() {
        isSaved = false
    }

    func save() {
        configStore.saveYouTubeStreamKey(youtubeStreamKey)
        configStore.saveYouTubeOAuthClientId(youtubeOAuthClientId)
        configStore.setTorneopalEnabled(torneopalEnabled)
        configStore.saveTorneopalApiKey(torneopalApiKey)
        configStore.saveTorneopalTeamId(torneopalTeamId)
        configStore.saveHomeTeamLogoUrl(homeTeamLogoUrl)
        configStore.saveAwayTeamLogoUrl(awayTeamLogoUrl)
        configStore.saveScoreboardBgColor(scoreboardBgColor)
        configStore.saveScoreboardTextColor(scoreboardTextColor)
        configStore.setGoalNotificationEnabled(goalNotificationEnabled)
        configStore.saveGoalBannerBgColor(goalBannerBgColor)
        configStore.saveGoalBannerTextColor(goalBannerTextColor)
        goalBannerDurationSeconds = goalBannerDurationSeconds.clamped(to: 5...20)
        configStore.saveGoalBannerDurationSeconds(goalBannerDurationSeconds)
        configStore.setPenaltyNotificationEnabled(penaltyNotificationEnabled)
        maxRoundTimeMinutes = maxRoundTimeMinutes.clamped(to: 10...25)
        configStore.saveMaxRoundTimeMinutes(maxRoundTimeMinutes)
        configStore.setRoundDisplayVisible(roundDisplayVisible)
        configStore.setClockVisible(clockVisible)
        configStore.setTotalGameClockDisplayEnabled(showTotalGameClock)
        replayDurationSeconds = replayDurationSeconds.clamped(to: 5...20)
        configStore.saveReplayDurationSeconds(replayDurationSeconds)
        configStore.saveHomeTeamRosterCsv(homeTeamRosterCsv)
        configStore.saveAwayTeamRosterCsv(awayTeamRosterCsv)
        configStore.setCameraSource(cameraSource)
        isSaved = true
    }

    // MARK: - YouTube OAuth (Phase 3's YouTubeOAuthClient/YouTubeDataApiClient, called from real UI for the first time)

    func connectToYouTube() {
        guard !youtubeOAuthClientId.isEmpty else {
            youtubeBroadcastsError = "Enter an OAuth Client ID first."
            return
        }
        Task {
            do {
                let (accessToken, refreshToken) = try await oauthClient.signIn(clientId: youtubeOAuthClientId)
                configStore.saveYouTubeAccessToken(accessToken)
                configStore.saveYouTubeRefreshToken(refreshToken)
                isYouTubeConnected = true
                await refreshBroadcasts()
            } catch {
                youtubeBroadcastsError = error.localizedDescription
            }
        }
    }

    func disconnectYouTube() {
        configStore.clearYouTubeTokens()
        isYouTubeConnected = false
        youtubeBroadcasts = []
        selectedBroadcastId = nil
    }

    func refreshBroadcasts() async {
        guard isYouTubeConnected else { return }
        isLoadingBroadcasts = true
        youtubeBroadcastsError = nil
        defer { isLoadingBroadcasts = false }
        do {
            youtubeBroadcasts = try await dataApiClient.getUpcomingBroadcasts(accessToken: configStore.youTubeAccessToken())
        } catch {
            // One retry after a token refresh, matching Android's "one
            // access-token refresh attempt on first auth failure" pattern.
            do {
                let refreshed = try await oauthClient.refreshAccessToken(refreshToken: configStore.youTubeRefreshToken(), clientId: youtubeOAuthClientId)
                configStore.saveYouTubeAccessToken(refreshed)
                youtubeBroadcasts = try await dataApiClient.getUpcomingBroadcasts(accessToken: refreshed)
            } catch {
                youtubeBroadcastsError = error.localizedDescription
            }
        }
    }

    func selectBroadcast(_ broadcast: YouTubeBroadcast) {
        selectedBroadcastId = broadcast.id
        configStore.saveYouTubeBroadcastId(broadcast.id)
        youtubeStreamKey = broadcast.streamKey
        configStore.saveYouTubeStreamKey(broadcast.streamKey)
    }

    // MARK: - Camera
    //
    // Static list — no USB/UVC (`.external`) detection on iOS v1, per
    // ios-support.md's Phase 1 scope decision and RTMPPublisher's
    // `resolveCameraDevice` note.
    func availableCameras() -> [CameraOption] {
        [
            CameraOption(source: .auto, label: "Automatic"),
            CameraOption(source: .builtInBack, label: "Back camera"),
            CameraOption(source: .builtInFront, label: "Front camera"),
        ]
    }
}
