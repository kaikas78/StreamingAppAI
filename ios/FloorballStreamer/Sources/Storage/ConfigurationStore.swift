import Foundation

/// Mirrors `ConfigurationPort`'s full surface (shared/src/commonMain/.../
/// domain/port/outbound/ConfigurationPort.kt). Android's own methods are
/// all `suspend fun`, since `DataStore` reads/writes are technically async;
/// `UserDefaults`/Keychain reads on iOS are synchronous in practice, so
/// this protocol exposes them as plain (non-`async`) methods — a
/// deliberate, low-risk simplification, not an oversight.
protocol ConfigurationStore: AnyObject {
    func defaultOverlayConfig() -> OverlayConfig
    func saveDefaultOverlayConfig(_ config: OverlayConfig)

    func youTubeStreamKey() -> String?
    func saveYouTubeStreamKey(_ key: String)
    func torneopalApiKey() -> String?
    func saveTorneopalApiKey(_ key: String)
    func isTorneopalEnabled() -> Bool
    func setTorneopalEnabled(_ enabled: Bool)
    func torneopalTeamId() -> String?
    func saveTorneopalTeamId(_ teamId: String)
    func eventPollIntervalSeconds() -> Int
    func setEventPollIntervalSeconds(_ seconds: Int)

    func goalEventMatchMaxAttempts() -> Int
    func setGoalEventMatchMaxAttempts(_ attempts: Int)
    func goalEventMatchRetryDelaySeconds() -> Int
    func setGoalEventMatchRetryDelaySeconds(_ seconds: Int)
    func goalPollMaxAttempts() -> Int
    func setGoalPollMaxAttempts(_ attempts: Int)
    func goalPollIntervalSeconds() -> Int
    func setGoalPollIntervalSeconds(_ seconds: Int)

    func homeTeamLogoUrl() -> String
    func saveHomeTeamLogoUrl(_ url: String)
    func awayTeamLogoUrl() -> String
    func saveAwayTeamLogoUrl(_ url: String)
    func homeTeamBgColor() -> String
    func saveHomeTeamBgColor(_ color: String)
    func awayTeamBgColor() -> String
    func saveAwayTeamBgColor(_ color: String)
    func scoreClockBgColor() -> String
    func saveScoreClockBgColor(_ color: String)
    func scoreboardBgColor() -> String
    func saveScoreboardBgColor(_ color: String)
    func scoreboardTextColor() -> String
    func saveScoreboardTextColor(_ color: String)

    func maxRoundTimeMinutes() -> Int
    func saveMaxRoundTimeMinutes(_ minutes: Int)
    func isRoundDisplayVisible() -> Bool
    func setRoundDisplayVisible(_ visible: Bool)
    func isClockVisible() -> Bool
    func setClockVisible(_ visible: Bool)
    func isTotalGameClockDisplayEnabled() -> Bool
    func setTotalGameClockDisplayEnabled(_ enabled: Bool)

    func replayDurationSeconds() -> Int
    func saveReplayDurationSeconds(_ seconds: Int)
    func isAutoReplayOnGoalEnabled() -> Bool
    func setAutoReplayOnGoalEnabled(_ enabled: Bool)
    /// Seconds (0-20) to wait after the goal button press before the
    /// automatic goal replay starts — the clip itself is still the
    /// `replayDurationSeconds` before the press. Mirrors
    /// `ConfigurationPort.getGoalReplayDelaySeconds` on Android. Default 0.
    func goalReplayDelaySeconds() -> Int
    func setGoalReplayDelaySeconds(_ seconds: Int)
    /// Only used while auto replay on goal is off: the goal button still
    /// saves the goal clip to Saved Replays without playing it, for the
    /// operator to start manually. Mirrors
    /// `ConfigurationPort.isSaveGoalReplayWithoutPlayingEnabled`. Default false.
    func isSaveGoalReplayWithoutPlayingEnabled() -> Bool
    func setSaveGoalReplayWithoutPlayingEnabled(_ enabled: Bool)

    func homeTeamRosterCsv() -> String
    func saveHomeTeamRosterCsv(_ csv: String)
    func awayTeamRosterCsv() -> String
    func saveAwayTeamRosterCsv(_ csv: String)

    func goalBannerDurationSeconds() -> Int
    func saveGoalBannerDurationSeconds(_ seconds: Int)
    func isGoalNotificationEnabled() -> Bool
    func setGoalNotificationEnabled(_ enabled: Bool)
    func isPenaltyNotificationEnabled() -> Bool
    func setPenaltyNotificationEnabled(_ enabled: Bool)
    func goalBannerBgColor() -> String
    func saveGoalBannerBgColor(_ color: String)
    func goalBannerTextColor() -> String
    func saveGoalBannerTextColor(_ color: String)

    func youTubeOAuthClientId() -> String
    func saveYouTubeOAuthClientId(_ clientId: String)
    func youTubeBroadcastId() -> String?
    func saveYouTubeBroadcastId(_ id: String)
    func youTubeAccessToken() -> String
    func saveYouTubeAccessToken(_ token: String)
    func youTubeRefreshToken() -> String
    func saveYouTubeRefreshToken(_ token: String)
    func clearYouTubeTokens()

    func cameraSource() -> CameraSource
    func setCameraSource(_ source: CameraSource)
}

/// Routes the four `ConfigurationPort` secrets through `KeychainConfigStore`
/// and everything else through `UserDefaultsConfigStore` — see AC3.7 in
/// specs/features/ios-phase3-storage-networking.md.
final class DefaultConfigurationStore: ConfigurationStore {
    private let keychain: KeychainConfigStore
    private let defaults: UserDefaultsConfigStore

    init(keychain: KeychainConfigStore = KeychainConfigStore(), defaults: UserDefaultsConfigStore = UserDefaultsConfigStore()) {
        self.keychain = keychain
        self.defaults = defaults
    }

    func defaultOverlayConfig() -> OverlayConfig { defaults.defaultOverlayConfig }
    func saveDefaultOverlayConfig(_ config: OverlayConfig) { defaults.defaultOverlayConfig = config }

    // MARK: - Secrets (Keychain)

    func youTubeStreamKey() -> String? { keychain.get(KeychainConfigStore.Key.youTubeStreamKey) }
    func saveYouTubeStreamKey(_ key: String) { keychain.set(key, forKey: KeychainConfigStore.Key.youTubeStreamKey) }

    func torneopalApiKey() -> String? { keychain.get(KeychainConfigStore.Key.torneopalApiKey) }
    func saveTorneopalApiKey(_ key: String) { keychain.set(key, forKey: KeychainConfigStore.Key.torneopalApiKey) }

    func youTubeAccessToken() -> String { keychain.getOrEmpty(KeychainConfigStore.Key.youTubeAccessToken) }
    func saveYouTubeAccessToken(_ token: String) { keychain.set(token, forKey: KeychainConfigStore.Key.youTubeAccessToken) }

    func youTubeRefreshToken() -> String { keychain.getOrEmpty(KeychainConfigStore.Key.youTubeRefreshToken) }
    func saveYouTubeRefreshToken(_ token: String) { keychain.set(token, forKey: KeychainConfigStore.Key.youTubeRefreshToken) }

    func clearYouTubeTokens() {
        keychain.delete(KeychainConfigStore.Key.youTubeAccessToken)
        keychain.delete(KeychainConfigStore.Key.youTubeRefreshToken)
    }

    // MARK: - Everything else (UserDefaults)

    func isTorneopalEnabled() -> Bool { defaults.isTorneopalEnabled }
    func setTorneopalEnabled(_ enabled: Bool) { defaults.isTorneopalEnabled = enabled }
    func torneopalTeamId() -> String? { defaults.torneopalTeamId }
    func saveTorneopalTeamId(_ teamId: String) { defaults.torneopalTeamId = teamId }
    func eventPollIntervalSeconds() -> Int { defaults.eventPollIntervalSeconds }
    func setEventPollIntervalSeconds(_ seconds: Int) { defaults.eventPollIntervalSeconds = seconds }

    func goalEventMatchMaxAttempts() -> Int { defaults.goalEventMatchMaxAttempts }
    func setGoalEventMatchMaxAttempts(_ attempts: Int) { defaults.goalEventMatchMaxAttempts = attempts }
    func goalEventMatchRetryDelaySeconds() -> Int { defaults.goalEventMatchRetryDelaySeconds }
    func setGoalEventMatchRetryDelaySeconds(_ seconds: Int) { defaults.goalEventMatchRetryDelaySeconds = seconds }
    func goalPollMaxAttempts() -> Int { defaults.goalPollMaxAttempts }
    func setGoalPollMaxAttempts(_ attempts: Int) { defaults.goalPollMaxAttempts = attempts }
    func goalPollIntervalSeconds() -> Int { defaults.goalPollIntervalSeconds }
    func setGoalPollIntervalSeconds(_ seconds: Int) { defaults.goalPollIntervalSeconds = seconds }

    func homeTeamLogoUrl() -> String { defaults.homeTeamLogoUrl }
    func saveHomeTeamLogoUrl(_ url: String) { defaults.homeTeamLogoUrl = url }
    func awayTeamLogoUrl() -> String { defaults.awayTeamLogoUrl }
    func saveAwayTeamLogoUrl(_ url: String) { defaults.awayTeamLogoUrl = url }
    func homeTeamBgColor() -> String { defaults.homeTeamBgColor }
    func saveHomeTeamBgColor(_ color: String) { defaults.homeTeamBgColor = color }
    func awayTeamBgColor() -> String { defaults.awayTeamBgColor }
    func saveAwayTeamBgColor(_ color: String) { defaults.awayTeamBgColor = color }
    func scoreClockBgColor() -> String { defaults.scoreClockBgColor }
    func saveScoreClockBgColor(_ color: String) { defaults.scoreClockBgColor = color }
    func scoreboardBgColor() -> String { defaults.scoreboardBgColor }
    func saveScoreboardBgColor(_ color: String) { defaults.scoreboardBgColor = color }
    func scoreboardTextColor() -> String { defaults.scoreboardTextColor }
    func saveScoreboardTextColor(_ color: String) { defaults.scoreboardTextColor = color }

    func maxRoundTimeMinutes() -> Int { defaults.maxRoundTimeMinutes }
    func saveMaxRoundTimeMinutes(_ minutes: Int) { defaults.maxRoundTimeMinutes = minutes }
    func isRoundDisplayVisible() -> Bool { defaults.isRoundDisplayVisible }
    func setRoundDisplayVisible(_ visible: Bool) { defaults.isRoundDisplayVisible = visible }
    func isClockVisible() -> Bool { defaults.isClockVisible }
    func setClockVisible(_ visible: Bool) { defaults.isClockVisible = visible }
    func isTotalGameClockDisplayEnabled() -> Bool { defaults.isTotalGameClockDisplayEnabled }
    func setTotalGameClockDisplayEnabled(_ enabled: Bool) { defaults.isTotalGameClockDisplayEnabled = enabled }

    func replayDurationSeconds() -> Int { defaults.replayDurationSeconds }
    func saveReplayDurationSeconds(_ seconds: Int) { defaults.replayDurationSeconds = seconds }
    func isAutoReplayOnGoalEnabled() -> Bool { defaults.isAutoReplayOnGoalEnabled }
    func setAutoReplayOnGoalEnabled(_ enabled: Bool) { defaults.isAutoReplayOnGoalEnabled = enabled }
    func goalReplayDelaySeconds() -> Int { defaults.goalReplayDelaySeconds }
    func setGoalReplayDelaySeconds(_ seconds: Int) { defaults.goalReplayDelaySeconds = seconds }
    func isSaveGoalReplayWithoutPlayingEnabled() -> Bool { defaults.isSaveGoalReplayWithoutPlayingEnabled }
    func setSaveGoalReplayWithoutPlayingEnabled(_ enabled: Bool) { defaults.isSaveGoalReplayWithoutPlayingEnabled = enabled }

    func homeTeamRosterCsv() -> String { defaults.homeTeamRosterCsv }
    func saveHomeTeamRosterCsv(_ csv: String) { defaults.homeTeamRosterCsv = csv }
    func awayTeamRosterCsv() -> String { defaults.awayTeamRosterCsv }
    func saveAwayTeamRosterCsv(_ csv: String) { defaults.awayTeamRosterCsv = csv }

    func goalBannerDurationSeconds() -> Int { defaults.goalBannerDurationSeconds }
    func saveGoalBannerDurationSeconds(_ seconds: Int) { defaults.goalBannerDurationSeconds = seconds }
    func isGoalNotificationEnabled() -> Bool { defaults.isGoalNotificationEnabled }
    func setGoalNotificationEnabled(_ enabled: Bool) { defaults.isGoalNotificationEnabled = enabled }
    func isPenaltyNotificationEnabled() -> Bool { defaults.isPenaltyNotificationEnabled }
    func setPenaltyNotificationEnabled(_ enabled: Bool) { defaults.isPenaltyNotificationEnabled = enabled }
    func goalBannerBgColor() -> String { defaults.goalBannerBgColor }
    func saveGoalBannerBgColor(_ color: String) { defaults.goalBannerBgColor = color }
    func goalBannerTextColor() -> String { defaults.goalBannerTextColor }
    func saveGoalBannerTextColor(_ color: String) { defaults.goalBannerTextColor = color }

    func youTubeOAuthClientId() -> String { defaults.youTubeOAuthClientId }
    func saveYouTubeOAuthClientId(_ clientId: String) { defaults.youTubeOAuthClientId = clientId }
    func youTubeBroadcastId() -> String? { defaults.youTubeBroadcastId }
    func saveYouTubeBroadcastId(_ id: String) { defaults.youTubeBroadcastId = id }

    func cameraSource() -> CameraSource { defaults.cameraSource }
    func setCameraSource(_ source: CameraSource) { defaults.cameraSource = source }
}
