import XCTest
@testable import FloorballStreamer

/// Covers the "RTMPPublisher preview-reuse" rows in
/// ios-phase4-swiftui-operator-ui.md's Testing Strategy table — the new
/// state machine this phase added to `RTMPPublisher` (reuse the
/// still-just-previewing session for the very first connect; always
/// create a fresh session for a genuine reconnect). This logic is plain
/// Swift with no HaishinKit-specific behavior in it (the fake session
/// never touches AVFoundation/HaishinKit at all), so these assertions are
/// as close to "verified" as anything in this project gets without a
/// compiler — the actual HaishinKit call shapes inside `HaishinKitSession`
/// remain entirely unverified, tracked separately (see that file's own
/// header caveats).
///
/// STILL UNRUN: no Xcode/xcodebuild in this session — see
/// project.yml's FloorballStreamerTests target comment.
final class RTMPPublisherTests: XCTestCase {
    func test_startAndConnect_reusesPreviewSession_onFirstConnect() {
        var createdSessions: [FakeHaishinKitSession] = []
        let publisher = RTMPPublisher(makeSession: {
            let session = FakeHaishinKitSession()
            createdSessions.append(session)
            return session
        })

        publisher.startPreview(cameraSource: .auto)
        XCTAssertEqual(createdSessions.count, 1)
        XCTAssertEqual(createdSessions[0].attachCaptureCallCount, 1)

        publisher.startAndConnect(url: "rtmp://example.com/live", streamKey: "key", bitrate: 4_000_000, keyFrameIntervalSeconds: 2, cameraSource: .auto)

        XCTAssertEqual(createdSessions.count, 1, "the still-just-previewing session should be reused, not replaced")
        XCTAssertEqual(createdSessions[0].attachCaptureCallCount, 1, "attachCapture must not be called again on reuse")
        XCTAssertEqual(createdSessions[0].connectCallCount, 1)
        XCTAssertEqual(createdSessions[0].lastConnectURL, "rtmp://example.com/live")
        XCTAssertEqual(createdSessions[0].lastStreamKey, "key")
    }

    func test_startAndConnect_createsFreshSession_onReconnectAfterConnected() {
        var createdSessions: [FakeHaishinKitSession] = []
        let publisher = RTMPPublisher(makeSession: {
            let session = FakeHaishinKitSession()
            createdSessions.append(session)
            return session
        })

        publisher.startAndConnect(url: "rtmp://example.com/live", streamKey: "key1", bitrate: 4_000_000, keyFrameIntervalSeconds: 2, cameraSource: .auto)
        XCTAssertEqual(createdSessions.count, 1)

        // A second startAndConnect after the first has already connected
        // once — the reconnect path (Live/Error/Stopped -> retry), NOT the
        // preview-then-first-connect path.
        publisher.startAndConnect(url: "rtmp://example.com/live", streamKey: "key2", bitrate: 4_000_000, keyFrameIntervalSeconds: 2, cameraSource: .auto)

        XCTAssertEqual(createdSessions.count, 2, "a genuine reconnect must get a brand-new session")
        XCTAssertEqual(createdSessions[0].stopCallCount, 1, "the old session must be stopped when replaced")
        XCTAssertEqual(createdSessions[1].attachCaptureCallCount, 1)
        XCTAssertEqual(createdSessions[1].connectCallCount, 1)
        XCTAssertEqual(createdSessions[1].lastStreamKey, "key2")
    }

    func test_startAndConnect_withNoPriorPreview_attachesCaptureOnNewSession() {
        var createdSessions: [FakeHaishinKitSession] = []
        let publisher = RTMPPublisher(makeSession: {
            let session = FakeHaishinKitSession()
            createdSessions.append(session)
            return session
        })

        // No startPreview() call first — the operator could in principle
        // reach Start Stream without a preview ever having run.
        publisher.startAndConnect(url: "rtmp://example.com/live", streamKey: "key", bitrate: 4_000_000, keyFrameIntervalSeconds: 2, cameraSource: .builtInBack)

        XCTAssertEqual(createdSessions.count, 1)
        XCTAssertEqual(createdSessions[0].attachCaptureCallCount, 1, "no preview existed, so attachCapture must happen as part of connect")
        XCTAssertEqual(createdSessions[0].lastCameraSource, .builtInBack)
    }

    func test_disconnect_stopsSessionAndReportsStopped() {
        let session = FakeHaishinKitSession()
        let publisher = RTMPPublisher(makeSession: { session })
        var statuses: [StreamConnectionStatus] = []
        publisher.connectionStatus = { statuses.append($0) }

        publisher.startAndConnect(url: "rtmp://example.com/live", streamKey: "key", bitrate: 4_000_000, keyFrameIntervalSeconds: 2, cameraSource: .auto)
        publisher.disconnect()

        XCTAssertEqual(session.stopCallCount, 1)
        XCTAssertEqual(statuses.last, .stopped)
    }

    func test_startPreview_isANoOp_whenAlreadyPreviewing() {
        var createdSessions: [FakeHaishinKitSession] = []
        let publisher = RTMPPublisher(makeSession: {
            let session = FakeHaishinKitSession()
            createdSessions.append(session)
            return session
        })

        publisher.startPreview(cameraSource: .auto)
        publisher.startPreview(cameraSource: .builtInFront)

        XCTAssertEqual(createdSessions.count, 1, "a second startPreview while already previewing must not create another session")
    }
}
