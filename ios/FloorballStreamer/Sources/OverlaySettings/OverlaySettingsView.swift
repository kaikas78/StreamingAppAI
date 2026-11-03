import SwiftUI

struct OverlaySettingsView: View {
    @ObservedObject var viewModel: OverlaySettingsViewModel
    @EnvironmentObject var adsViewModel: AdvertisementsViewModel

    var body: some View {
        Form {
            Section("Scoreboard") {
                Toggle("Show scoreboard overlay", isOn: Binding(
                    get: { viewModel.scoreboardEnabled },
                    set: { viewModel.setScoreboardEnabled($0) }
                ))
            }

            Section {
                Toggle("Auto-start replay when opening goal panel", isOn: Binding(
                    get: { viewModel.autoReplayOnGoalEnabled },
                    set: { viewModel.setAutoReplayOnGoalEnabled($0) }
                ))
                Stepper("Replay length: \(viewModel.replayDurationSeconds)s", value: Binding(
                    get: { viewModel.replayDurationSeconds },
                    set: { viewModel.setReplayDurationSeconds($0) }
                ), in: 5...20)
                if !viewModel.autoReplayOnGoalEnabled {
                    Toggle("Save goal clip without playing", isOn: Binding(
                        get: { viewModel.saveGoalReplayWithoutPlaying },
                        set: { viewModel.setSaveGoalReplayWithoutPlayingEnabled($0) }
                    ))
                }
                Stepper(
                    viewModel.goalReplayDelaySeconds == 0
                        ? "Goal replay start delay: instant"
                        : "Goal replay start delay: \(viewModel.goalReplayDelaySeconds)s",
                    value: Binding(
                        get: { viewModel.goalReplayDelaySeconds },
                        set: { viewModel.setGoalReplayDelaySeconds($0) }
                    ),
                    in: 0...20
                )
                .disabled(!viewModel.autoReplayOnGoalEnabled)
            } header: {
                Text("Instant Replay")
            } footer: {
                // Real Track B implementation — see
                // specs/features/ios-phase4-swiftui-operator-ui.md's Track B
                // section for the confidence/risk caveats (never compiled
                // or run; raw-frame buffering is more memory-hungry than
                // Android's, so this ring buffer hard-caps at 12s
                // regardless of the value set here — see
                // ReplayBuffer.swift's header).
                Text("Replay footage is captured continuously while the camera is on. Clips longer than about 12 seconds may be trimmed — this build buffers more memory per second of replay than the Android app does. Goal replay start delay keeps the live celebration on air before the goal replay starts; the replay still shows the seconds before the goal button press. Tap the replay button during the wait to cancel it. With auto-start off, \"Save goal clip without playing\" stores the seconds before the goal press in Saved Replays so you can start it yourself later.")
            }

            Section {
                Stepper("Poll interval: \(viewModel.eventPollIntervalSeconds)s", value: Binding(
                    get: { viewModel.eventPollIntervalSeconds },
                    set: { viewModel.setEventPollIntervalSeconds($0) }
                ), in: 10...120)
            } header: {
                Text("Live Data")
            } footer: {
                Text("How often to check Torneopal for score/clock updates (10-120 seconds).")
            }

            Section {
                Stepper("Retries: \(viewModel.goalEventMatchMaxAttempts)", value: Binding(
                    get: { viewModel.goalEventMatchMaxAttempts },
                    set: { viewModel.setGoalEventMatchMaxAttempts($0) }
                ), in: 1...10)
                Stepper("Seconds apart: \(viewModel.goalEventMatchRetryDelaySeconds)", value: Binding(
                    get: { viewModel.goalEventMatchRetryDelaySeconds },
                    set: { viewModel.setGoalEventMatchRetryDelaySeconds($0) }
                ), in: 1...15)
                Stepper("⚽ button checks: \(viewModel.goalPollMaxAttempts)", value: Binding(
                    get: { viewModel.goalPollMaxAttempts },
                    set: { viewModel.setGoalPollMaxAttempts($0) }
                ), in: 1...120)
                Stepper("⚽ button seconds apart: \(viewModel.goalPollIntervalSeconds)", value: Binding(
                    get: { viewModel.goalPollIntervalSeconds },
                    set: { viewModel.setGoalPollIntervalSeconds($0) }
                ), in: 1...30)
            } header: {
                Text("Goal Detection")
            } footer: {
                // Called out three times in the Android research as a
                // deliberate constraint — preserved here, not an oversight.
                Text("Penalties are only checked on-demand or while the ⚽ button's catch-up poll is active — never on a fixed timer.")
            }

            Section("Advertisements") {
                Toggle("Auto-rotate ads during stream", isOn: Binding(
                    get: { viewModel.adRotationEnabled },
                    set: { viewModel.setAdRotationEnabled($0) }
                ))
                if viewModel.adRotationEnabled {
                    Stepper("Show each ad for: \(viewModel.adRotationIntervalSeconds)s", value: Binding(
                        get: { viewModel.adRotationIntervalSeconds },
                        set: { viewModel.setAdRotationIntervalSeconds($0) }
                    ), in: 1...3600)
                }
            }

            Section {
                AdvertisementsView(viewModel: adsViewModel, showRotationToggle: viewModel.adRotationEnabled, isStandaloneScreen: false)
            }
        }
        .navigationTitle("Overlay Settings")
    }
}
