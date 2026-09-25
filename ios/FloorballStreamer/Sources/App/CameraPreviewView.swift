import SwiftUI
import HaishinKit

/// Wraps HaishinKit's `MTHKView` (its Metal-backed preview view for
/// `RTMPStream`, confirmed API for the 1.9.9 line pinned in
/// Package.resolved) so SwiftUI can show the live camera feed HaishinKit
/// itself is capturing — see the AC1.1 decision in
/// specs/features/ios-phase1-camera-encoder-rtmp.md for why this replaced
/// our own AVCaptureVideoPreviewLayer wrapper.
///
/// Not compiled/verified. `attachStream` not yet called when `stream` is
/// nil (e.g. before Start Stream is tapped) — shows a black view until
/// then, matching this Track A spike's minimal scope (no persistent
/// idle-preview requirement yet).
struct CameraPreviewView: UIViewRepresentable {
    let stream: RTMPStream?

    func makeUIView(context: Context) -> MTHKView {
        let view = MTHKView(frame: .zero)
        view.videoGravity = .resizeAspectFill
        return view
    }

    func updateUIView(_ uiView: MTHKView, context: Context) {
        if let stream = stream {
            uiView.attachStream(stream)
        }
    }
}
