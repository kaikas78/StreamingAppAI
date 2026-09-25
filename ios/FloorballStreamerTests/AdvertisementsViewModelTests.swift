import XCTest
@testable import FloorballStreamer

/// Covers the "AdvertisementsViewModel shared state" row in
/// ios-phase4-swiftui-operator-ui.md's Testing Strategy table, using real
/// file I/O against a temp directory (as that table specifies) rather than
/// a mock — this is exactly the AC4.6 unification the Phase 4 spec's
/// Proposed Change #4 describes: the standalone Advertisements screen and
/// Overlay Settings' ad section are two SEPARATE `AdvertisementsViewModel`
/// instances in the real app, but both are handed the SAME shared instance
/// via `.environmentObject` per `FloorballStreamerApp.swift` — what
/// actually needs to be provably shared is the underlying
/// `AdvertisementStore`, since that's what would silently regress into
/// Android's original two-independent-code-paths bug if a future change
/// ever gave each screen its own view model instance again. These tests
/// exercise that lower layer directly: two independent
/// `AdvertisementsViewModel` instances over the SAME on-disk store,
/// proving the storage itself, not just object identity, is the single
/// source of truth.
///
/// STILL UNRUN: no Xcode/xcodebuild in this session — see
/// project.yml's FloorballStreamerTests target comment.
@MainActor
final class AdvertisementsViewModelTests: XCTestCase {
    private var tempDirectory: URL!

    override func setUpWithError() throws {
        tempDirectory = FileManager.default.temporaryDirectory
            .appendingPathComponent("AdvertisementsViewModelTests-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tempDirectory, withIntermediateDirectories: true)
    }

    override func tearDownWithError() throws {
        try? FileManager.default.removeItem(at: tempDirectory)
    }

    func test_adAddedFromOneInstance_isVisibleFromAnother_afterRefresh() {
        let viewModelA = AdvertisementsViewModel(store: AdvertisementStore(directory: tempDirectory))
        let viewModelB = AdvertisementsViewModel(store: AdvertisementStore(directory: tempDirectory))

        XCTAssertTrue(viewModelA.ads.isEmpty)
        XCTAssertTrue(viewModelB.ads.isEmpty)

        viewModelA.addFromUrl(name: "Sponsor A", imageUrlString: "https://example.com/a.png")

        XCTAssertEqual(viewModelA.ads.count, 1, "the adding instance sees its own ad immediately")
        XCTAssertTrue(viewModelB.ads.isEmpty, "the other instance hasn't refreshed yet -- this is real on-disk storage, not a shared in-memory array")

        viewModelB.refresh()

        XCTAssertEqual(viewModelB.ads.count, 1, "after refresh, the other instance sees the same on-disk ad -- the AC4.6 unification")
        XCTAssertEqual(viewModelB.ads.first?.name, "Sponsor A")
    }

    func test_deleteFromOneInstance_isReflectedInAnother_afterRefresh() {
        let viewModelA = AdvertisementsViewModel(store: AdvertisementStore(directory: tempDirectory))
        let viewModelB = AdvertisementsViewModel(store: AdvertisementStore(directory: tempDirectory))

        viewModelA.addFromUrl(name: "Sponsor A", imageUrlString: "https://example.com/a.png")
        viewModelB.refresh()
        XCTAssertEqual(viewModelB.ads.count, 1)

        guard let adId = viewModelA.ads.first?.id else {
            return XCTFail("expected an ad to exist after addFromUrl")
        }
        viewModelA.delete(adId)
        viewModelB.refresh()

        XCTAssertTrue(viewModelB.ads.isEmpty)
    }

    func test_setIncludeInRotation_persistsAcrossInstances() {
        let viewModelA = AdvertisementsViewModel(store: AdvertisementStore(directory: tempDirectory))
        let viewModelB = AdvertisementsViewModel(store: AdvertisementStore(directory: tempDirectory))

        viewModelA.addFromUrl(name: "Sponsor A", imageUrlString: "https://example.com/a.png")
        guard let adId = viewModelA.ads.first?.id else {
            return XCTFail("expected an ad to exist after addFromUrl")
        }

        viewModelA.setIncludeInRotation(adId, false)
        viewModelB.refresh()

        XCTAssertEqual(viewModelB.ads.first?.includeInRotation, false)
    }
}
