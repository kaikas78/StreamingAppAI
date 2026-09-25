import Foundation
@testable import FloorballStreamer

/// Shared construction helper for the `StreamingViewModel` test files
/// (StreamingViewModelClockTests.swift, StreamingViewModelGoalBannerTests.swift)
/// covering ios-phase4-swiftui-operator-ui.md's Testing Strategy table.
///
/// `StreamingViewModel.init` unconditionally calls `coordinator.startPreview()`
/// (real camera capture on a real `RTMPPublisher`/HaishinKit session) and,
/// when Torneopal is enabled, kicks off an async period-length fetch — both
/// harmless here only because the coordinator is built over a
/// `FakeHaishinKitSession` and the client is a `FakeTorneopalClient`. Every
/// call site owns its own temp-directory-backed `AdvertisementStore` (never
/// the real Documents directory) so tests can't see each other's ads or the
/// developer's own saved ones.
@MainActor
enum StreamingViewModelTestFactory {
    static func makeGame() -> Game {
        Game(
            id: GameId(value: "test-game-1"),
            homeTeam: Team(id: TeamId(value: "home-id"), name: "Home Team", shortName: "HOM"),
            awayTeam: Team(id: TeamId(value: "away-id"), name: "Away Team", shortName: "AWY"),
            scheduledStart: 0,
            venue: "Test Arena",
            tournamentName: "Test Tournament"
        )
    }

    static func makeViewModel(
        configStore: FakeConfigurationStore,
        torneopalClient: FakeTorneopalClient,
        adTempDirectory: URL
    ) -> StreamingViewModel {
        let coordinator = StreamingCoordinator(publisher: RTMPPublisher(makeSession: { FakeHaishinKitSession() }))
        let adsViewModel = AdvertisementsViewModel(store: AdvertisementStore(directory: adTempDirectory))
        return StreamingViewModel(
            game: makeGame(),
            coordinator: coordinator,
            torneopalClient: torneopalClient,
            configStore: configStore,
            dataApiClient: YouTubeDataApiClient(),
            adsViewModel: adsViewModel
        )
    }
}
