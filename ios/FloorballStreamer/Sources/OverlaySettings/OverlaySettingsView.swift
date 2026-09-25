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
            } header: {
                Text("Instant Replay")
            } footer: {
                // See ios-phase4 spec's Proposed Change #5 — replay itself
                // is not yet functional in this build.
                Text("Instant replay is not yet implemented on iOS — see the Phase 4 spec's Track B notes.")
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
