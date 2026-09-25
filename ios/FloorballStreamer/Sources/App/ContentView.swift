import SwiftUI

/// Minimal Track A UI: preview + RTMP URL/key entry + start/stop. No
/// overlay, no scoreboard, no game selection — see Phase 2/4 in
/// ios-support.md for those. Exists only to exercise AC1.2-AC1.6 in
/// specs/features/ios-phase1-camera-encoder-rtmp.md.
struct ContentView: View {
    @StateObject private var coordinator = StreamingCoordinator()
    @State private var rtmpURL: String = "rtmp://a.rtmp.youtube.com/live2"
    @State private var streamKey: String = ""

    var body: some View {
        ZStack {
            CameraPreviewView(stream: coordinator.previewStream)
                .ignoresSafeArea()

            VStack {
                Spacer()
                VStack(spacing: 12) {
                    Text(statusText)
                        .foregroundColor(.white)
                        .padding(6)
                        .background(Color.black.opacity(0.5))
                        .cornerRadius(6)
                    TextField("RTMP URL", text: $rtmpURL)
                        .textFieldStyle(.roundedBorder)
                        .autocorrectionDisabled()
                        .padding(.horizontal)
                    SecureField("Stream key", text: $streamKey)
                        .textFieldStyle(.roundedBorder)
                        .padding(.horizontal)
                    Button(isLiveOrConnecting ? "Stop Stream" : "Start Stream") {
                        if isLiveOrConnecting {
                            coordinator.stopStream()
                        } else {
                            coordinator.startStream(url: rtmpURL, streamKey: streamKey)
                        }
                    }
                    .buttonStyle(.borderedProminent)
                    .disabled(streamKey.isEmpty && !isLiveOrConnecting)
                }
                .padding(.bottom, 32)
            }
        }
    }

    private var isLiveOrConnecting: Bool {
        switch coordinator.status {
        case .live, .connecting: return true
        default: return false
        }
    }

    private var statusText: String {
        switch coordinator.status {
        case .idle: return "Idle"
        case .connecting: return "Connecting…"
        case .live: return "🔴 Live"
        case .stopped: return "Stopped"
        case .error(let message): return "Error: \(message)"
        }
    }
}
