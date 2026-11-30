import SwiftUI

/// The operator console — this Phase 4 build's main screen, tying
/// `StreamingViewModel` (the state machine), `CameraPreviewView` (Phase 1),
/// `ScoreboardChipView`/`TeamEditDialogView`/etc. (StreamingScoreboardViews.swift)
/// and `GoalTrackerChipView`/`GoalBannerView`/etc.
/// (StreamingGoalPenaltyViews.swift) together. See
/// specs/features/ios-phase4-swiftui-operator-ui.md's Files to Modify
/// table entry for this file. Not compiled/verified — see
/// StreamingViewModel.swift's CONCURRENCY CAVEAT and this project's
/// standing "no Xcode toolchain in this session" limitation, which applies
/// doubly to SwiftUI layout code like this (view-builder type-checking
/// errors are notoriously easy to introduce and hard to spot without a
/// compiler).
struct StreamingView: View {
    @StateObject private var viewModel: StreamingViewModel
    /// Held as its OWN `@ObservedObject` here, in addition to
    /// `coordinator` holding the same instance — a nested
    /// `ObservableObject` accessed only via `coordinator.x` does
    /// NOT re-trigger this view's body on its own `@Published` changes
    /// (SwiftUI only subscribes to `objectWillChange` on properties
    /// actually wrapped with `@ObservedObject`/`@StateObject` in the
    /// view itself; `viewModel`'s own `objectWillChange` does not forward
    /// `coordinator`'s). Found while writing this phase's unit tests
    /// (see StreamingViewModelTests.swift's header) — without this, the
    /// camera preview, zoom level, and mic-mute icon would silently never
    /// update on screen after their first render, despite the underlying
    /// state being correct.
    @ObservedObject private var coordinator: StreamingCoordinator
    private let configStore: ConfigurationStore
    private let adsViewModel: AdvertisementsViewModel

    private enum StreamingDestination: Hashable {
        case settings
        case overlaySettings
    }
    @State private var activeDestination: StreamingDestination?

    /// Builds a fresh `StreamingCoordinator` for this screen's lifetime —
    /// matches the Files to Modify table's note that `StreamingView`
    /// constructs its own `StreamingViewModel`, which in turn owns the
    /// coordinator (see StreamingViewModel.swift's `init`). The SAME
    /// instance is also captured above as `coordinator` (see that
    /// property's comment for why both are needed).
    init(game: Game, torneopalClient: TorneopalClient, configStore: ConfigurationStore, dataApiClient: YouTubeDataApiClient, adsViewModel: AdvertisementsViewModel) {
        self.configStore = configStore
        self.adsViewModel = adsViewModel
        let coordinator = StreamingCoordinator()
        self.coordinator = coordinator
        _viewModel = StateObject(wrappedValue: StreamingViewModel(
            game: game,
            coordinator: coordinator,
            torneopalClient: torneopalClient,
            configStore: configStore,
            dataApiClient: dataApiClient,
            adsViewModel: adsViewModel
        ))
    }

    var body: some View {
        GeometryReader { geo in
            ZStack {
                CameraPreviewView(stream: coordinator.previewStream)
                    .ignoresSafeArea()

                VStack(spacing: 0) {
                    topBar
                    Spacer()
                    bannerStack
                    Spacer()
                    bottomBar
                }

                ScoreboardChipView(viewModel: viewModel, containerSize: geo.size)

                if viewModel.goalTrackerExpanded {
                    GoalTrackerChipView(viewModel: viewModel)
                        .position(x: geo.size.width / 2, y: geo.size.height / 2)
                }
                if viewModel.penaltyTrackerExpanded {
                    PenaltyTrackerChipView(viewModel: viewModel)
                        .position(x: geo.size.width / 2, y: geo.size.height / 2)
                }

                floatingControls(containerSize: geo.size)
            }
        }
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { toolbarContent }
        .navigationDestination(item: $activeDestination) { destination in
            switch destination {
            case .settings:
                SettingsView(viewModel: SettingsViewModel(configStore: configStore))
                    .environmentObject(adsViewModel)
            case .overlaySettings:
                OverlaySettingsView(viewModel: OverlaySettingsViewModel(configStore: configStore))
                    .environmentObject(adsViewModel)
            }
        }
        .alert(
            "Error",
            isPresented: Binding(
                get: { viewModel.errorMessage != nil },
                set: { isPresented in if !isPresented { viewModel.errorMessage = nil } }
            )
        ) {
            Button("OK") { viewModel.errorMessage = nil }
        } message: {
            Text(viewModel.errorMessage ?? "")
        }
        .onDisappear { viewModel.onDisappear() }
        .sheet(isPresented: Binding(
            get: { viewModel.savedReplaysExpanded },
            set: { isPresented in if !isPresented { viewModel.toggleSavedReplaysPanel() } }
        )) {
            SavedReplaysPanelView(viewModel: viewModel)
        }
    }

    // MARK: - Top bar

    private var topBar: some View {
        HStack(spacing: 12) {
            HStack(spacing: 6) {
                Circle().fill(statusColor).frame(width: 10, height: 10)
                Text(statusText).font(.caption).foregroundColor(.white)
            }
            .padding(.horizontal, 8)
            .padding(.vertical, 4)
            .background(Color.black.opacity(0.5))
            .cornerRadius(8)

            Spacer()

            Menu {
                ForEach(viewModel.availableAds, id: \.id) { ad in
                    Button(ad.name) { viewModel.showAd(ad) }
                }
                if viewModel.selectedAd != nil {
                    Button(viewModel.adVisible ? "Hide ad" : "Show ad") { viewModel.toggleSelectedAdVisible() }
                }
                Button(viewModel.adRotationActive ? "Stop ad rotation" : "Start ad rotation") { viewModel.toggleAdRotation() }
            } label: {
                Image(systemName: "photo.on.rectangle").foregroundColor(.white)
            }
            .disabled(viewModel.availableAds.isEmpty)

            Button {
                coordinator.setMicMuted(!coordinator.micMuted)
            } label: {
                Image(systemName: coordinator.micMuted ? "mic.slash.fill" : "mic.fill")
                    .foregroundColor(.white)
            }
        }
        .padding()
    }

    // MARK: - Banners

    @ViewBuilder
    private var bannerStack: some View {
        VStack(spacing: 8) {
            if viewModel.goalBannerVisible, let event = viewModel.lastGoalEvent {
                GoalBannerView(event: event, bgColorHex: viewModel.goalBannerBgColor, textColorHex: viewModel.goalBannerTextColor)
            }
            if viewModel.penaltyBannerVisible, let event = viewModel.lastPenaltyEvent {
                PenaltyBannerView(event: event, bgColorHex: viewModel.goalBannerBgColor, textColorHex: viewModel.goalBannerTextColor)
            }
        }
        .animation(.easeInOut, value: viewModel.goalBannerVisible)
        .animation(.easeInOut, value: viewModel.penaltyBannerVisible)
    }

    // MARK: - Bottom bar

    private var bottomBar: some View {
        HStack {
            Spacer()
            Button(isLiveOrConnecting ? "Stop Stream" : "Start Stream") {
                if isLiveOrConnecting {
                    viewModel.stopStream()
                } else {
                    viewModel.startStream()
                }
            }
            .buttonStyle(.borderedProminent)
            .tint(isLiveOrConnecting ? .red : .green)
            Spacer()
        }
        .padding(.bottom, 24)
    }

    // MARK: - Floating controls (zoom / camera / replay / goal / penalty)

    @ViewBuilder
    private func floatingControls(containerSize: CGSize) -> some View {
        VStack(spacing: 14) {
            if coordinator.maxZoomFactor > 1.01 {
                zoomControl
            }
            cameraSwitchButton
            replayButton
            savedReplaysButton
            penaltyButton
            goalButton
        }
        .padding(10)
        .background(Color.black.opacity(0.4))
        .cornerRadius(16)
        .position(x: containerSize.width - 40, y: containerSize.height / 2)
    }

    private var zoomControl: some View {
        VStack {
            Text(String(format: "%.1fx", coordinator.zoomFactor))
                .font(.caption2)
                .foregroundColor(.white)
            Slider(
                value: Binding(
                    get: { Double(coordinator.zoomFactor) },
                    set: { coordinator.setZoomFactor(CGFloat($0)) }
                ),
                in: 1...Double(coordinator.maxZoomFactor)
            )
            .frame(width: 100)
            .rotationEffect(.degrees(-90))
            .frame(height: 100)
        }
    }

    private var cameraSwitchButton: some View {
        Menu {
            Button("Automatic") { coordinator.setCameraSource(.auto) }
            Button("Back camera") { coordinator.setCameraSource(.builtInBack) }
            Button("Front camera") { coordinator.setCameraSource(.builtInFront) }
        } label: {
            Image(systemName: "arrow.triangle.2.circlepath.camera")
                .foregroundColor(.white)
                .font(.title3)
        }
    }

    /// Real Track B implementation. Tapping while idle starts a fresh
    /// instant replay of the last `replayDurationSeconds`; tapping again
    /// while one (or a saved-replay queue) is playing stops it and cuts
    /// back to live immediately — mirrors Android's identical
    /// `onReplayButtonPressed` toggle and `enabled = isLive` condition
    /// (StreamingScreen.kt's `ReplayButton`).
    private var replayButton: some View {
        Button {
            viewModel.onReplayButtonPressed()
        } label: {
            // While a delayed goal replay is waiting to start, show the
            // countdown instead of the icon; tapping cancels it (mirrors
            // StreamingScreen.kt's ReplayButton).
            if let secondsLeft = viewModel.replayStartsInSeconds {
                Text("\(secondsLeft)")
                    .font(.title3.bold())
                    .foregroundColor(.orange)
                    .accessibilityLabel("Replay starts in \(secondsLeft) seconds, tap to cancel")
            } else {
                Image(systemName: viewModel.replayJobActive ? "stop.circle.fill" : "arrow.uturn.backward.circle")
                    .foregroundColor(.white)
                    .font(.title3)
            }
        }
        .disabled(viewModel.status != .live)
        .opacity(viewModel.status == .live ? 1 : 0.35)
        // Attached here rather than next to the screen's error alert: two
        // `.alert`s on the same view can shadow each other in SwiftUI.
        .alert(
            viewModel.replayStartsInSeconds != nil ? "Cancel replay?" : "Stop replay?",
            isPresented: Binding(
                get: { viewModel.stopReplayConfirmationVisible },
                set: { isPresented in if !isPresented { viewModel.dismissStopReplayConfirmation() } }
            )
        ) {
            Button(viewModel.replayStartsInSeconds != nil ? "Cancel replay" : "Stop replay", role: .destructive) {
                viewModel.confirmStopReplay()
            }
            Button("Keep playing", role: .cancel) { viewModel.dismissStopReplayConfirmation() }
        } message: {
            Text(viewModel.replayStartsInSeconds != nil
                 ? "Cancel the upcoming replay? The live stream continues."
                 : "Stop the replay and go back to the live picture?")
        }
    }

    /// Long-press to open the Saved Replays panel — a lighter-weight
    /// affordance than Android's separate persistent panel/button, but
    /// functionally equivalent: browse, play, or delete a saved clip, or
    /// play every clip (optionally just one period's) back-to-back.
    private var savedReplaysButton: some View {
        Button {
            viewModel.toggleSavedReplaysPanel()
        } label: {
            Image(systemName: "list.bullet.rectangle")
                .foregroundColor(.white)
                .font(.title3)
        }
        .disabled(viewModel.savedReplays.isEmpty && !viewModel.savedReplaysExpanded)
    }

    private var penaltyButton: some View {
        Button {
            if viewModel.isTorneopalEnabled {
                viewModel.fetchLastPenaltyOnDemand()
            } else {
                viewModel.openPenaltyTracker()
            }
        } label: {
            Text("⚠️").font(.title3)
        }
    }

    private var goalButton: some View {
        Button {
            if viewModel.isTorneopalEnabled {
                viewModel.toggleGoalDetailPoll()
            } else {
                viewModel.openGoalTracker()
            }
        } label: {
            Text("⚽").font(.title3)
        }
        .overlay(alignment: .topTrailing) {
            if viewModel.goalPollActive {
                ProgressView().scaleEffect(0.6)
            }
        }
    }

    // MARK: - Toolbar

    @ToolbarContentBuilder
    private var toolbarContent: some ToolbarContent {
        ToolbarItem(placement: .primaryAction) {
            Menu {
                Button("Settings") { activeDestination = .settings }
                Button("Overlay Settings") { activeDestination = .overlaySettings }
            } label: {
                Image(systemName: "gearshape")
            }
        }
    }

    // MARK: - Status

    private var isLiveOrConnecting: Bool {
        switch viewModel.status {
        case .live, .connecting: return true
        default: return false
        }
    }

    private var statusColor: Color {
        switch viewModel.status {
        case .idle, .stopped: return .gray
        case .connecting: return .yellow
        case .live: return .red
        case .error: return .orange
        }
    }

    private var statusText: String {
        switch viewModel.status {
        case .idle: return "Idle"
        case .connecting: return viewModel.reconnectAttempt > 0 ? "Reconnecting (\(viewModel.reconnectAttempt))…" : "Connecting…"
        case .live: return "LIVE"
        case .stopped: return "Stopped"
        case .error(let message): return "Error: \(message)"
        }
    }
}

/// Browse/play/delete saved instant replays — deliberately simpler than
/// Android's equivalent panel (no period-grouping headers, just a flat
/// most-recent-first list with a "play all" action), while covering the
/// same functional surface: play one clip, play every saved clip back to
/// back, or delete one. Presented as a sheet from `StreamingView`'s
/// floating "list" button.
private struct SavedReplaysPanelView: View {
    @ObservedObject var viewModel: StreamingViewModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                if !viewModel.savedReplays.isEmpty {
                    Section {
                        Button("Play all (\(viewModel.savedReplays.count))") {
                            viewModel.playAllSavedReplays()
                            dismiss()
                        }
                        .disabled(viewModel.status != .live)
                    }
                }

                Section {
                    if viewModel.savedReplays.isEmpty {
                        Text("No replays saved yet this stream.")
                            .foregroundColor(.secondary)
                    } else {
                        ForEach(viewModel.savedReplays) { replay in
                            Button {
                                viewModel.playSavedReplay(replay)
                                dismiss()
                            } label: {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(replay.label)
                                    Text(replay.periodNumber.map { "Period \($0) · \(replay.durationMs / 1000)s" } ?? "\(replay.durationMs / 1000)s")
                                        .font(.caption)
                                        .foregroundColor(.secondary)
                                }
                            }
                            .disabled(viewModel.status != .live)
                        }
                        .onDelete { offsets in
                            for index in offsets {
                                viewModel.deleteSavedReplay(viewModel.savedReplays[index])
                            }
                        }
                    }
                } header: {
                    Text("Saved Replays")
                }
            }
            .navigationTitle("Saved Replays")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
        }
    }
}
