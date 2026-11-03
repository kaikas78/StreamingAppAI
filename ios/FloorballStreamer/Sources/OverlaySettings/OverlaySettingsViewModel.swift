import Foundation

/// Mirrors `OverlaySettingsViewModel.kt`'s config surface. Each setter
/// saves immediately through `ConfigurationStore` (no debounced-autosave
/// mechanic here — that pattern is specific to Android's `SettingsViewModel`,
/// see AC4.3) and, per AC4.5, is re-read fresh by `StreamingViewModel` on
/// its next poll/rotation tick if a stream is live — this view model does
/// not itself talk to any live session.
@MainActor
final class OverlaySettingsViewModel: ObservableObject {
    @Published var scoreboardEnabled: Bool
    @Published var adRotationEnabled: Bool
    @Published var adRotationIntervalSeconds: Int
    @Published var autoReplayOnGoalEnabled: Bool
    @Published var replayDurationSeconds: Int
    @Published var goalReplayDelaySeconds: Int
    @Published var saveGoalReplayWithoutPlaying: Bool
    @Published var eventPollIntervalSeconds: Int
    @Published var goalEventMatchMaxAttempts: Int
    @Published var goalEventMatchRetryDelaySeconds: Int
    @Published var goalPollMaxAttempts: Int
    @Published var goalPollIntervalSeconds: Int

    private let configStore: ConfigurationStore

    init(configStore: ConfigurationStore) {
        self.configStore = configStore
        let config = configStore.defaultOverlayConfig()
        self.scoreboardEnabled = config.scoreboardEnabled
        self.adRotationEnabled = config.advertisementsEnabled
        self.adRotationIntervalSeconds = config.adRotationIntervalSeconds
        self.autoReplayOnGoalEnabled = configStore.isAutoReplayOnGoalEnabled()
        self.replayDurationSeconds = configStore.replayDurationSeconds()
        self.goalReplayDelaySeconds = configStore.goalReplayDelaySeconds()
        self.saveGoalReplayWithoutPlaying = configStore.isSaveGoalReplayWithoutPlayingEnabled()
        self.eventPollIntervalSeconds = configStore.eventPollIntervalSeconds()
        self.goalEventMatchMaxAttempts = configStore.goalEventMatchMaxAttempts()
        self.goalEventMatchRetryDelaySeconds = configStore.goalEventMatchRetryDelaySeconds()
        self.goalPollMaxAttempts = configStore.goalPollMaxAttempts()
        self.goalPollIntervalSeconds = configStore.goalPollIntervalSeconds()
    }

    func setScoreboardEnabled(_ enabled: Bool) {
        scoreboardEnabled = enabled
        persistOverlayConfig()
    }

    func setAdRotationEnabled(_ enabled: Bool) {
        adRotationEnabled = enabled
        persistOverlayConfig()
    }

    /// Clamped 1-3600s, matching `ConfigurationPort`'s documented range.
    func setAdRotationIntervalSeconds(_ seconds: Int) {
        adRotationIntervalSeconds = seconds.clamped(to: 1...3600)
        persistOverlayConfig()
    }

    func setAutoReplayOnGoalEnabled(_ enabled: Bool) {
        autoReplayOnGoalEnabled = enabled
        configStore.setAutoReplayOnGoalEnabled(enabled)
    }

    /// Clamped 5-20s, matching `ConfigurationStore.replayDurationSeconds`'s
    /// documented range — though see ReplayBuffer.swift's header: iOS's own
    /// ring buffer additionally hard-caps at `ReplayBuffer.maxDurationSeconds`
    /// (12s) regardless of what's set here, because it buffers much more
    /// memory-expensive raw frames than Android does. A value above 12
    /// here is accepted (matches Android's own persisted range) but a
    /// triggered replay will still only show up to 12s until that ring
    /// buffer's cap is revisited.
    func setReplayDurationSeconds(_ seconds: Int) {
        replayDurationSeconds = seconds.clamped(to: 5...20)
        configStore.saveReplayDurationSeconds(replayDurationSeconds)
    }

    /// Only applies while auto replay on goal is off. Mirrors
    /// `setSaveGoalReplayWithoutPlayingEnabled` in OverlaySettingsViewModel.kt.
    func setSaveGoalReplayWithoutPlayingEnabled(_ enabled: Bool) {
        saveGoalReplayWithoutPlaying = enabled
        configStore.setSaveGoalReplayWithoutPlayingEnabled(enabled)
    }

    /// Clamped 0-20s. Re-read by `StreamingViewModel` on every goal press,
    /// so a mid-game change applies to the next goal. Mirrors
    /// `setGoalReplayDelaySeconds` in OverlaySettingsViewModel.kt.
    func setGoalReplayDelaySeconds(_ seconds: Int) {
        goalReplayDelaySeconds = seconds.clamped(to: 0...20)
        configStore.setGoalReplayDelaySeconds(goalReplayDelaySeconds)
    }

    /// Clamped 10-120s.
    func setEventPollIntervalSeconds(_ seconds: Int) {
        eventPollIntervalSeconds = seconds.clamped(to: 10...120)
        configStore.setEventPollIntervalSeconds(eventPollIntervalSeconds)
    }

    /// Clamped 1-10.
    func setGoalEventMatchMaxAttempts(_ attempts: Int) {
        goalEventMatchMaxAttempts = attempts.clamped(to: 1...10)
        configStore.setGoalEventMatchMaxAttempts(goalEventMatchMaxAttempts)
    }

    /// Clamped 1-15s.
    func setGoalEventMatchRetryDelaySeconds(_ seconds: Int) {
        goalEventMatchRetryDelaySeconds = seconds.clamped(to: 1...15)
        configStore.setGoalEventMatchRetryDelaySeconds(goalEventMatchRetryDelaySeconds)
    }

    /// Clamped 1-120.
    func setGoalPollMaxAttempts(_ attempts: Int) {
        goalPollMaxAttempts = attempts.clamped(to: 1...120)
        configStore.setGoalPollMaxAttempts(goalPollMaxAttempts)
    }

    /// Clamped 1-30s.
    func setGoalPollIntervalSeconds(_ seconds: Int) {
        goalPollIntervalSeconds = seconds.clamped(to: 1...30)
        configStore.setGoalPollIntervalSeconds(goalPollIntervalSeconds)
    }

    private func persistOverlayConfig() {
        configStore.saveDefaultOverlayConfig(OverlayConfig(
            scoreboardEnabled: scoreboardEnabled,
            scoreboardPosition: .bottomLeft,
            advertisementsEnabled: adRotationEnabled,
            adRotationIntervalSeconds: adRotationIntervalSeconds
        ))
    }
}

extension Comparable {
    /// Client-side clamping, matching `ConfigurationPort`'s Android
    /// implementations which all `.coerceIn(...)` before persisting so the
    /// stored value is always valid even if the store itself isn't validated.
    func clamped(to range: ClosedRange<Self>) -> Self {
        min(max(self, range.lowerBound), range.upperBound)
    }
}
