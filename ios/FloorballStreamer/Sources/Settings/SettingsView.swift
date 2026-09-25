import SwiftUI

struct SettingsView: View {
    @ObservedObject var viewModel: SettingsViewModel
    @EnvironmentObject var adsViewModel: AdvertisementsViewModel

    var body: some View {
        Form {
            youtubeLiveSection
            youtubeBroadcastsSection
            torneopalSection
            scoreboardSection
            goalNotificationSection
            penaltyNotificationSection
            gameClockSection
            replaySection
            rosterSection
            cameraSection
            Section {
                NavigationLink("Advertisements") {
                    AdvertisementsView(viewModel: adsViewModel)
                }
            }
            Section {
                Button(viewModel.isSaved ? "Saved!" : "Save Settings") {
                    viewModel.save()
                }
            }
        }
        .navigationTitle("Settings")
        .task {
            if viewModel.isYouTubeConnected {
                await viewModel.refreshBroadcasts()
            }
        }
        .alert("YouTube error", isPresented: .constant(viewModel.youtubeBroadcastsError != nil), presenting: viewModel.youtubeBroadcastsError) { _ in
            Button("OK") { viewModel.youtubeBroadcastsError = nil }
        } message: { Text($0) }
    }

    private var youtubeLiveSection: some View {
        Section("YouTube Live") {
            SecureField("Stream Key", text: bind(\.youtubeStreamKey))
        }
    }

    private var youtubeBroadcastsSection: some View {
        Section {
            TextField("OAuth Client ID", text: bind(\.youtubeOAuthClientId))
                .autocorrectionDisabled()
            Text("Create a Desktop-app OAuth client in Google Cloud Console and paste its Client ID here.")
                .font(.caption)
                .foregroundStyle(.secondary)

            if viewModel.isYouTubeConnected {
                Label("Connected to YouTube", systemImage: "checkmark.circle.fill")
                    .foregroundStyle(.green)
                HStack {
                    Button("Refresh") { Task { await viewModel.refreshBroadcasts() } }
                    Spacer()
                    Button("Disconnect", role: .destructive) { viewModel.disconnectYouTube() }
                }
                if viewModel.isLoadingBroadcasts {
                    ProgressView()
                } else if viewModel.youtubeBroadcasts.isEmpty {
                    Text("No upcoming broadcasts found.").foregroundStyle(.secondary)
                } else {
                    ForEach(viewModel.youtubeBroadcasts, id: \.id) { broadcast in
                        Button {
                            viewModel.selectBroadcast(broadcast)
                        } label: {
                            HStack {
                                VStack(alignment: .leading) {
                                    Text(broadcast.title)
                                    Text(broadcast.lifeCycleStatus).font(.caption).foregroundStyle(.secondary)
                                }
                                Spacer()
                                if broadcast.streamKey == viewModel.youtubeStreamKey {
                                    Image(systemName: "checkmark")
                                }
                            }
                        }
                    }
                }
            } else {
                Button("Connect to YouTube") { viewModel.connectToYouTube() }
            }
        } header: {
            Text("YouTube Scheduled Broadcasts")
        }
    }

    private var torneopalSection: some View {
        Section("Torneopal API") {
            Toggle("Use Torneopal", isOn: bind(\.torneopalEnabled))
            TextField("API Key", text: bind(\.torneopalApiKey))
            TextField("Team ID", text: bind(\.torneopalTeamId))
        }
    }

    private var scoreboardSection: some View {
        Section("Scoreboard") {
            TextField("Home team logo URL", text: bind(\.homeTeamLogoUrl))
            TextField("Away team logo URL", text: bind(\.awayTeamLogoUrl))
            VStack(alignment: .leading) {
                Text("Background color")
                ColorSwatchPicker(selectedHex: bind(\.scoreboardBgColor))
            }
            VStack(alignment: .leading) {
                Text("Text color")
                ColorSwatchPicker(selectedHex: bind(\.scoreboardTextColor))
            }
        }
    }

    private var goalNotificationSection: some View {
        Section("Goal Notification") {
            Toggle("Show goal banner", isOn: bind(\.goalNotificationEnabled))
            ColorSwatchPicker(selectedHex: bind(\.goalBannerBgColor))
            ColorSwatchPicker(selectedHex: bind(\.goalBannerTextColor))
            Stepper("Banner visible for: \(viewModel.goalBannerDurationSeconds)s", value: bind(\.goalBannerDurationSeconds), in: 5...20)
        }
    }

    private var penaltyNotificationSection: some View {
        Section {
            Toggle("Auto-show penalty banner", isOn: bind(\.penaltyNotificationEnabled))
        } header: {
            Text("Penalty Notification")
        } footer: {
            Text("Penalty banners reuse the goal banner's colors and duration.")
        }
    }

    private var gameClockSection: some View {
        Section("Game Clock") {
            Stepper("Max round time: \(viewModel.maxRoundTimeMinutes) min", value: bind(\.maxRoundTimeMinutes), in: 10...25)
            Toggle("Show round number (Erä N)", isOn: bind(\.roundDisplayVisible))
            Toggle("Show game clock (MM:SS)", isOn: bind(\.clockVisible))
            Toggle("Show total game time", isOn: bind(\.showTotalGameClock))
        }
    }

    private var replaySection: some View {
        Section("Instant Replay") {
            Stepper("Replay duration: \(viewModel.replayDurationSeconds)s", value: bind(\.replayDurationSeconds), in: 5...20)
        }
    }

    private var rosterSection: some View {
        Section("Default Rosters") {
            TextField("Home roster (number,name per line)", text: bind(\.homeTeamRosterCsv), axis: .vertical)
                .lineLimit(3...6)
            TextField("Away roster (number,name per line)", text: bind(\.awayTeamRosterCsv), axis: .vertical)
                .lineLimit(3...6)
        }
    }

    private var cameraSection: some View {
        Section {
            Picker("Camera", selection: bind(\.cameraSource)) {
                ForEach(viewModel.availableCameras()) { option in
                    Text(option.label).tag(option.source)
                }
            }
            .pickerStyle(.segmented)
        } header: {
            Text("Camera")
        } footer: {
            Text("External USB cameras are not supported on iOS.")
        }
    }

    /// Two-way binding that also marks the form dirty, so "Saved!" reverts
    /// to "Save Settings" as soon as anything changes (Track A has no
    /// autosave — see AC4.3).
    private func bind<T>(_ keyPath: ReferenceWritableKeyPath<SettingsViewModel, T>) -> Binding<T> {
        Binding(
            get: { viewModel[keyPath: keyPath] },
            set: { viewModel[keyPath: keyPath] = $0; viewModel.markDirty() }
        )
    }
}
