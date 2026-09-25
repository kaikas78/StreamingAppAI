import SwiftUI

@main
struct FloorballStreamerApp: App {
    var body: some Scene {
        WindowGroup {
            RootView()
        }
    }
}

/// The app's real root as of Phase 4 (specs/features/ios-phase4-swiftui-operator-ui.md):
/// one `NavigationStack` taking the operator from Game Selection to the
/// Streaming console. `ContentView` (Phase 1's standalone camera/RTMP test
/// harness — no game selection, no overlay, no scoreboard) is deliberately
/// left unchanged and unused here, per the Phase 4 spec's Files to Modify
/// table; it still exists purely to exercise AC1.2-AC1.6 in
/// specs/features/ios-phase1-camera-encoder-rtmp.md if run directly.
///
/// Owns the handful of dependencies genuinely shared across screens: ONE
/// `AdvertisementsViewModel` (see AC4.6 — both the standalone Advertisements
/// screen and Overlay Settings' embedded ad section must observe the same
/// instance), ONE `ConfigurationStore`, and ONE `TorneopalClient` (each
/// screen that needs Torneopal wraps the same client rather than
/// constructing its own, since `TorneopalApiKeyProvider` reads live from
/// `configStore` on every call anyway — a fresh client would behave
/// identically, this just avoids the redundant allocation).
///
/// Not compiled/verified, like every other file in this project — see
/// StreamingViewModel.swift's CONCURRENCY CAVEAT. `Game`/`GameId`/`Team`/
/// `TeamId` were widened from `Equatable` to `Hashable` (Torneopal/GameModels.swift,
/// Overlay/OverlayModels.swift) specifically so `Game` could be used as this
/// `NavigationStack`'s path element — the same kind of small, additive
/// conformance change Phase 4 already made once for `CameraSource`
/// (see project.yml's neighbor, Storage/ConfigModels.swift).
struct RootView: View {
    @StateObject private var adsViewModel = AdvertisementsViewModel()
    @State private var path: [Game] = []

    private let configStore: ConfigurationStore = DefaultConfigurationStore()
    private let torneopalClient: TorneopalClient
    private let dataApiClient = YouTubeDataApiClient()

    init() {
        let store = configStore
        // `TorneopalClient`'s `apiKeyProvider` reads live rather than
        // capturing a snapshot, so an API key entered/changed in Settings
        // takes effect on the very next call — matches `TorneopalMapper`'s
        // own "always read the current key" contract described in
        // ios-phase3-storage-networking.md.
        torneopalClient = TorneopalClient(apiKeyProvider: { store.torneopalApiKey() })
    }

    var body: some View {
        NavigationStack(path: $path) {
            GameSelectionView(
                viewModel: GameSelectionViewModel(torneopalClient: torneopalClient, configStore: configStore),
                onGameSelected: { game in path.append(game) }
            )
            .navigationDestination(for: Game.self) { game in
                StreamingView(
                    game: game,
                    torneopalClient: torneopalClient,
                    configStore: configStore,
                    dataApiClient: dataApiClient,
                    adsViewModel: adsViewModel
                )
            }
        }
        .environmentObject(adsViewModel)
    }
}
