import Foundation
@testable import FloorballStreamer

/// In-memory `ConfigurationStore` fake for unit tests — a plain-property
/// implementation of every method the real `DefaultConfigurationStore`
/// (Storage/ConfigurationStore.swift) exposes, so `StreamingViewModel`'s
/// tests can configure exactly the handful of values a given test cares
/// about without touching Keychain/UserDefaults at all. Added for Phase 4's
/// TDD pass (specs/features/ios-phase4-swiftui-operator-ui.md's Testing
/// Strategy table).
final class FakeConfigurationStore: ConfigurationStore {
    var overlayConfig = OverlayConfig()
    var streamKey: String? = "fake-stream-key"
    var apiKey: String? = "fake-api-key"
    var torneopalEnabled = true
    var teamId: String? = "fake-team-id"
    var eventPollInterval = 30
    var goalMatchMaxAttempts = 3
    var goalMatchRetryDelaySeconds = 1
    var goalPollMaxAttemptsValue = 5
    var goalPollIntervalSecondsValue = 1
    var homeLogoUrl = ""
    var awayLogoUrl = ""
    var homeBgColor = ""
    var awayBgColor = ""
    var scoreClockBgColorValue = ""
    var scoreboardBgColorValue = "#CC000000"
    var scoreboardTextColorValue = "#FFFFFFFF"
    var maxRoundTimeMinutesValue = 20
    var roundDisplayVisibleValue = true
    var clockVisibleValue = true
    var totalGameClockEnabled = false
    var replayDurationSecondsValue = 15
    var autoReplayOnGoalEnabled = false
    var goalReplayDelaySecondsValue = 0
    var saveGoalReplayWithoutPlayingEnabled = false
    var homeRosterCsv = "10,Test Home Player"
    var awayRosterCsv = "20,Test Away Player"
    var goalBannerDurationSecondsValue = 8
    var goalNotificationEnabledValue = true
    var penaltyNotificationEnabledValue = true
    var goalBannerBgColorValue = "#CC000000"
    var goalBannerTextColorValue = "#FFFFFFFF"
    var oauthClientId = ""
    var broadcastId: String?
    var accessToken = ""
    var refreshToken = ""
    var cameraSourceValue: CameraSource = .auto

    func defaultOverlayConfig() -> OverlayConfig { overlayConfig }
    func saveDefaultOverlayConfig(_ config: OverlayConfig) { overlayConfig = config }

    func youTubeStreamKey() -> String? { streamKey }
    func saveYouTubeStreamKey(_ key: String) { streamKey = key }
    func torneopalApiKey() -> String? { apiKey }
    func saveTorneopalApiKey(_ key: String) { apiKey = key }
    func isTorneopalEnabled() -> Bool { torneopalEnabled }
    func setTorneopalEnabled(_ enabled: Bool) { torneopalEnabled = enabled }
    func torneopalTeamId() -> String? { teamId }
    func saveTorneopalTeamId(_ teamId: String) { self.teamId = teamId }
    func eventPollIntervalSeconds() -> Int { eventPollInterval }
    func setEventPollIntervalSeconds(_ seconds: Int) { eventPollInterval = seconds }

    func goalEventMatchMaxAttempts() -> Int { goalMatchMaxAttempts }
    func setGoalEventMatchMaxAttempts(_ attempts: Int) { goalMatchMaxAttempts = attempts }
    func goalEventMatchRetryDelaySeconds() -> Int { goalMatchRetryDelaySeconds }
    func setGoalEventMatchRetryDelaySeconds(_ seconds: Int) { goalMatchRetryDelaySeconds = seconds }
    func goalPollMaxAttempts() -> Int { goalPollMaxAttemptsValue }
    func setGoalPollMaxAttempts(_ attempts: Int) { goalPollMaxAttemptsValue = attempts }
    func goalPollIntervalSeconds() -> Int { goalPollIntervalSecondsValue }
    func setGoalPollIntervalSeconds(_ seconds: Int) { goalPollIntervalSecondsValue = seconds }

    func homeTeamLogoUrl() -> String { homeLogoUrl }
    func saveHomeTeamLogoUrl(_ url: String) { homeLogoUrl = url }
    func awayTeamLogoUrl() -> String { awayLogoUrl }
    func saveAwayTeamLogoUrl(_ url: String) { awayLogoUrl = url }
    func homeTeamBgColor() -> String { homeBgColor }
    func saveHomeTeamBgColor(_ color: String) { homeBgColor = color }
    func awayTeamBgColor() -> String { awayBgColor }
    func saveAwayTeamBgColor(_ color: String) { awayBgColor = color }
    func scoreClockBgColor() -> String { scoreClockBgColorValue }
    func saveScoreClockBgColor(_ color: String) { scoreClockBgColorValue = color }
    func scoreboardBgColor() -> String { scoreboardBgColorValue }
    func saveScoreboardBgColor(_ color: String) { scoreboardBgColorValue = color }
    func scoreboardTextColor() -> String { scoreboardTextColorValue }
    func saveScoreboardTextColor(_ color: String) { scoreboardTextColorValue = color }

    func maxRoundTimeMinutes() -> Int { maxRoundTimeMinutesValue }
    func saveMaxRoundTimeMinutes(_ minutes: Int) { maxRoundTimeMinutesValue = minutes }
    func isRoundDisplayVisible() -> Bool { roundDisplayVisibleValue }
    func setRoundDisplayVisible(_ visible: Bool) { roundDisplayVisibleValue = visible }
    func isClockVisible() -> Bool { clockVisibleValue }
    func setClockVisible(_ visible: Bool) { clockVisibleValue = visible }
    func isTotalGameClockDisplayEnabled() -> Bool { totalGameClockEnabled }
    func setTotalGameClockDisplayEnabled(_ enabled: Bool) { totalGameClockEnabled = enabled }

    func replayDurationSeconds() -> Int { replayDurationSecondsValue }
    func saveReplayDurationSeconds(_ seconds: Int) { replayDurationSecondsValue = seconds }
    func isAutoReplayOnGoalEnabled() -> Bool { autoReplayOnGoalEnabled }
    func setAutoReplayOnGoalEnabled(_ enabled: Bool) { autoReplayOnGoalEnabled = enabled }
    func goalReplayDelaySeconds() -> Int { goalReplayDelaySecondsValue }
    func setGoalReplayDelaySeconds(_ seconds: Int) { goalReplayDelaySecondsValue = seconds }
    func isSaveGoalReplayWithoutPlayingEnabled() -> Bool { saveGoalReplayWithoutPlayingEnabled }
    func setSaveGoalReplayWithoutPlayingEnabled(_ enabled: Bool) { saveGoalReplayWithoutPlayingEnabled = enabled }

    func homeTeamRosterCsv() -> String { homeRosterCsv }
    func saveHomeTeamRosterCsv(_ csv: String) { homeRosterCsv = csv }
    func awayTeamRosterCsv() -> String { awayRosterCsv }
    func saveAwayTeamRosterCsv(_ csv: String) { awayRosterCsv = csv }

    func goalBannerDurationSeconds() -> Int { goalBannerDurationSecondsValue }
    func saveGoalBannerDurationSeconds(_ seconds: Int) { goalBannerDurationSecondsValue = seconds }
    func isGoalNotificationEnabled() -> Bool { goalNotificationEnabledValue }
    func setGoalNotificationEnabled(_ enabled: Bool) { goalNotificationEnabledValue = enabled }
    func isPenaltyNotificationEnabled() -> Bool { penaltyNotificationEnabledValue }
    func setPenaltyNotificationEnabled(_ enabled: Bool) { penaltyNotificationEnabledValue = enabled }
    func goalBannerBgColor() -> String { goalBannerBgColorValue }
    func saveGoalBannerBgColor(_ color: String) { goalBannerBgColorValue = color }
    func goalBannerTextColor() -> String { goalBannerTextColorValue }
    func saveGoalBannerTextColor(_ color: String) { goalBannerTextColorValue = color }

    func youTubeOAuthClientId() -> String { oauthClientId }
    func saveYouTubeOAuthClientId(_ clientId: String) { oauthClientId = clientId }
    func youTubeBroadcastId() -> String? { broadcastId }
    func saveYouTubeBroadcastId(_ id: String) { broadcastId = id }
    func youTubeAccessToken() -> String { accessToken }
    func saveYouTubeAccessToken(_ token: String) { accessToken = token }
    func youTubeRefreshToken() -> String { refreshToken }
    func saveYouTubeRefreshToken(_ token: String) { refreshToken = token }
    func clearYouTubeTokens() { accessToken = ""; refreshToken = "" }

    func cameraSource() -> CameraSource { cameraSourceValue }
    func setCameraSource(_ source: CameraSource) { cameraSourceValue = source }
}
