import Foundation

/// Port of `DataStoreConfigAdapter.kt`'s non-secret settings — every
/// `ConfigurationPort` value EXCEPT the four routed through
/// `KeychainConfigStore` (see that file). Backed by `UserDefaults.standard`
/// instead of Android's `DataStore<Preferences>`; key names are kept
/// identical to Android's for cross-reference even though the two storage
/// systems never actually interact. Default values match
/// `DataStoreConfigAdapter`'s `?:` fallbacks exactly.
final class UserDefaultsConfigStore {
    private let defaults: UserDefaults

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    private enum Key {
        static let scoreboardEnabled = "scoreboard_enabled"
        static let scoreboardPosition = "scoreboard_position"
        static let adsEnabled = "ads_enabled"
        static let adRotationInterval = "ad_rotation_interval"

        static let torneopalEnabled = "torneopal_enabled"
        static let torneopalTeamId = "torneopal_team_id"
        static let eventPollIntervalSecs = "event_poll_interval_seconds"

        static let goalEventMatchMaxAttempts = "goal_event_match_max_attempts"
        static let goalEventMatchRetryDelaySecs = "goal_event_match_retry_delay_seconds"
        static let goalPollMaxAttempts = "goal_poll_max_attempts"
        static let goalPollIntervalSecs = "goal_poll_interval_seconds"

        static let homeLogoUrl = "home_logo_url"
        static let awayLogoUrl = "away_logo_url"
        static let homeTeamBgColor = "home_team_bg_color"
        static let awayTeamBgColor = "away_team_bg_color"
        static let scoreClockBgColor = "score_clock_bg_color"
        static let scoreboardBgColor = "scoreboard_bg_color"
        static let scoreboardTextColor = "scoreboard_text_color"

        static let goalNotificationEnabled = "goal_notification_enabled"
        static let penaltyNotificationEnabled = "penalty_notification_enabled"
        static let goalBannerBgColor = "goal_banner_bg_color"
        static let goalBannerTextColor = "goal_banner_text_color"
        static let goalBannerDurationSecs = "goal_banner_duration_seconds"

        static let homeTeamRosterCsv = "home_team_roster_csv"
        static let awayTeamRosterCsv = "away_team_roster_csv"

        static let maxRoundTimeMinutes = "max_round_time_minutes"
        static let roundDisplayVisible = "round_display_visible"
        static let clockVisible = "clock_visible"
        static let gameClockShowTotalTime = "game_clock_show_total_time"

        static let replayDurationSeconds = "replay_duration_seconds"
        static let autoReplayOnGoal = "auto_replay_on_goal"
        static let goalReplayDelaySeconds = "goal_replay_delay_seconds"
        static let saveGoalReplayWithoutPlaying = "save_goal_replay_without_playing"

        static let youTubeOAuthClientId = "youtube_oauth_client_id"
        static let youTubeBroadcastId = "youtube_broadcast_id"

        static let cameraSource = "camera_source"
    }

    // MARK: - Overlay config

    var defaultOverlayConfig: OverlayConfig {
        get {
            let positionRaw = defaults.string(forKey: Key.scoreboardPosition)
            let position = positionRaw.flatMap { OverlayPosition(rawValue: $0) } ?? .bottomLeft
            return OverlayConfig(
                scoreboardEnabled: defaults.object(forKey: Key.scoreboardEnabled) as? Bool ?? true,
                scoreboardPosition: position,
                advertisementsEnabled: defaults.object(forKey: Key.adsEnabled) as? Bool ?? true,
                adRotationIntervalSeconds: defaults.object(forKey: Key.adRotationInterval) as? Int ?? 8
            )
        }
        set {
            defaults.set(newValue.scoreboardEnabled, forKey: Key.scoreboardEnabled)
            defaults.set(newValue.scoreboardPosition.rawValue, forKey: Key.scoreboardPosition)
            defaults.set(newValue.advertisementsEnabled, forKey: Key.adsEnabled)
            defaults.set(newValue.adRotationIntervalSeconds, forKey: Key.adRotationInterval)
        }
    }

    // MARK: - Torneopal

    // Default true so existing installs keep working unchanged (matches Android's comment).
    var isTorneopalEnabled: Bool {
        get { defaults.object(forKey: Key.torneopalEnabled) as? Bool ?? true }
        set { defaults.set(newValue, forKey: Key.torneopalEnabled) }
    }

    var torneopalTeamId: String? {
        get { defaults.string(forKey: Key.torneopalTeamId) }
        set { defaults.set(newValue, forKey: Key.torneopalTeamId) }
    }

    var eventPollIntervalSeconds: Int {
        get { defaults.object(forKey: Key.eventPollIntervalSecs) as? Int ?? 30 }
        set { defaults.set(clamp(newValue, 10, 120), forKey: Key.eventPollIntervalSecs) }
    }

    var goalEventMatchMaxAttempts: Int {
        get { defaults.object(forKey: Key.goalEventMatchMaxAttempts) as? Int ?? 4 }
        set { defaults.set(clamp(newValue, 1, 10), forKey: Key.goalEventMatchMaxAttempts) }
    }

    var goalEventMatchRetryDelaySeconds: Int {
        get { defaults.object(forKey: Key.goalEventMatchRetryDelaySecs) as? Int ?? 3 }
        set { defaults.set(clamp(newValue, 1, 15), forKey: Key.goalEventMatchRetryDelaySecs) }
    }

    var goalPollMaxAttempts: Int {
        get { defaults.object(forKey: Key.goalPollMaxAttempts) as? Int ?? 24 }
        set { defaults.set(clamp(newValue, 1, 120), forKey: Key.goalPollMaxAttempts) }
    }

    var goalPollIntervalSeconds: Int {
        get { defaults.object(forKey: Key.goalPollIntervalSecs) as? Int ?? 5 }
        set { defaults.set(clamp(newValue, 1, 30), forKey: Key.goalPollIntervalSecs) }
    }

    // MARK: - Scoreboard appearance

    var homeTeamLogoUrl: String {
        get { defaults.string(forKey: Key.homeLogoUrl) ?? "" }
        set { defaults.set(newValue, forKey: Key.homeLogoUrl) }
    }

    var awayTeamLogoUrl: String {
        get { defaults.string(forKey: Key.awayLogoUrl) ?? "" }
        set { defaults.set(newValue, forKey: Key.awayLogoUrl) }
    }

    var homeTeamBgColor: String {
        get { defaults.string(forKey: Key.homeTeamBgColor) ?? "" }
        set { defaults.set(newValue, forKey: Key.homeTeamBgColor) }
    }

    var awayTeamBgColor: String {
        get { defaults.string(forKey: Key.awayTeamBgColor) ?? "" }
        set { defaults.set(newValue, forKey: Key.awayTeamBgColor) }
    }

    var scoreClockBgColor: String {
        get { defaults.string(forKey: Key.scoreClockBgColor) ?? "" }
        set { defaults.set(newValue, forKey: Key.scoreClockBgColor) }
    }

    var scoreboardBgColor: String {
        get { defaults.string(forKey: Key.scoreboardBgColor) ?? "#CC000000" }
        set { defaults.set(newValue, forKey: Key.scoreboardBgColor) }
    }

    var scoreboardTextColor: String {
        get { defaults.string(forKey: Key.scoreboardTextColor) ?? "#FFFFFFFF" }
        set { defaults.set(newValue, forKey: Key.scoreboardTextColor) }
    }

    // MARK: - Game clock

    var maxRoundTimeMinutes: Int {
        get { defaults.object(forKey: Key.maxRoundTimeMinutes) as? Int ?? 20 }
        set { defaults.set(clamp(newValue, 10, 25), forKey: Key.maxRoundTimeMinutes) }
    }

    var isRoundDisplayVisible: Bool {
        get { defaults.object(forKey: Key.roundDisplayVisible) as? Bool ?? true }
        set { defaults.set(newValue, forKey: Key.roundDisplayVisible) }
    }

    var isClockVisible: Bool {
        get { defaults.object(forKey: Key.clockVisible) as? Bool ?? true }
        set { defaults.set(newValue, forKey: Key.clockVisible) }
    }

    var isTotalGameClockDisplayEnabled: Bool {
        get { defaults.object(forKey: Key.gameClockShowTotalTime) as? Bool ?? false }
        set { defaults.set(newValue, forKey: Key.gameClockShowTotalTime) }
    }

    // MARK: - Replay

    var replayDurationSeconds: Int {
        get { defaults.object(forKey: Key.replayDurationSeconds) as? Int ?? 10 }
        set { defaults.set(clamp(newValue, 5, 20), forKey: Key.replayDurationSeconds) }
    }

    var isAutoReplayOnGoalEnabled: Bool {
        get { defaults.object(forKey: Key.autoReplayOnGoal) as? Bool ?? true }
        set { defaults.set(newValue, forKey: Key.autoReplayOnGoal) }
    }

    var goalReplayDelaySeconds: Int {
        get { clamp(defaults.object(forKey: Key.goalReplayDelaySeconds) as? Int ?? 0, 0, 20) }
        set { defaults.set(clamp(newValue, 0, 20), forKey: Key.goalReplayDelaySeconds) }
    }

    var isSaveGoalReplayWithoutPlayingEnabled: Bool {
        get { defaults.object(forKey: Key.saveGoalReplayWithoutPlaying) as? Bool ?? false }
        set { defaults.set(newValue, forKey: Key.saveGoalReplayWithoutPlaying) }
    }

    // MARK: - Player rosters

    var homeTeamRosterCsv: String {
        get { defaults.string(forKey: Key.homeTeamRosterCsv) ?? "" }
        set { defaults.set(newValue, forKey: Key.homeTeamRosterCsv) }
    }

    var awayTeamRosterCsv: String {
        get { defaults.string(forKey: Key.awayTeamRosterCsv) ?? "" }
        set { defaults.set(newValue, forKey: Key.awayTeamRosterCsv) }
    }

    // MARK: - Goal / penalty banners

    var goalBannerDurationSeconds: Int {
        get { defaults.object(forKey: Key.goalBannerDurationSecs) as? Int ?? 15 }
        set { defaults.set(clamp(newValue, 5, 60), forKey: Key.goalBannerDurationSecs) }
    }

    var isGoalNotificationEnabled: Bool {
        get { defaults.object(forKey: Key.goalNotificationEnabled) as? Bool ?? true }
        set { defaults.set(newValue, forKey: Key.goalNotificationEnabled) }
    }

    var isPenaltyNotificationEnabled: Bool {
        get { defaults.object(forKey: Key.penaltyNotificationEnabled) as? Bool ?? true }
        set { defaults.set(newValue, forKey: Key.penaltyNotificationEnabled) }
    }

    var goalBannerBgColor: String {
        get { defaults.string(forKey: Key.goalBannerBgColor) ?? "" }
        set { defaults.set(newValue, forKey: Key.goalBannerBgColor) }
    }

    var goalBannerTextColor: String {
        get { defaults.string(forKey: Key.goalBannerTextColor) ?? "" }
        set { defaults.set(newValue, forKey: Key.goalBannerTextColor) }
    }

    // MARK: - YouTube OAuth (non-secret parts)

    var youTubeOAuthClientId: String {
        get { defaults.string(forKey: Key.youTubeOAuthClientId) ?? "" }
        set { defaults.set(newValue, forKey: Key.youTubeOAuthClientId) }
    }

    var youTubeBroadcastId: String? {
        get { defaults.string(forKey: Key.youTubeBroadcastId) }
        set { defaults.set(newValue, forKey: Key.youTubeBroadcastId) }
    }

    // MARK: - Camera

    var cameraSource: CameraSource {
        get {
            defaults.string(forKey: Key.cameraSource).flatMap { CameraSource(rawValue: $0) } ?? .auto
        }
        set { defaults.set(newValue.rawValue, forKey: Key.cameraSource) }
    }

    private func clamp(_ value: Int, _ lower: Int, _ upper: Int) -> Int {
        min(max(value, lower), upper)
    }
}
