# Feature: iOS Phase 1 — Camera Capture + Encoder + RTMP Publish Spike

## Overview
- **Status:** In Progress — AC1.1 resolved 2026-09-24: HaishinKit (pinned exact 1.9.9) owns capture+encode+publish via `attachCamera`/`attachAudio`/`publish`; RTMPPublisher, CameraPreviewView, StreamingCoordinator, ContentView rewritten against the confirmed 1.9.x API. AVCaptureAdapter/VideoToolboxEncoder/AVFoundationAudioEncoder are now superseded (kept as reference). All Swift code still unbuilt — no physical iPhone available yet to compile or run it.
- **Created:** 2026-09-24
- **Affected Subsystems:** New iOS app target (does not exist yet). Mirrors
  Android's `infrastructure/camera/Camera2Adapter.kt`,
  `infrastructure/encoder/{MediaCodecAdapter,MediaCodecAudioAdapter}.kt`,
  `infrastructure/streaming/RtmpStreamAdapter.kt`. Overlay compositing
  (`infrastructure/overlay/`) is explicitly **out of scope** — see
  `ios-support.md` Phase 2.

## Problem Statement
Phase 0 (done — see `ios-support.md`) proved the domain layer can be
extracted into a KMP module. The single highest-risk, most specialized part
of bringing this app to iOS is the low-level media pipeline: capture a
camera frame, hardware-encode it to H.264/AAC, and publish it over RTMP to
YouTube Live — reliably, with reconnect handling, at an acceptable latency.
Nothing else in the iOS effort (UI, storage, Torneopal sync) is nearly as
likely to hide a platform-specific surprise. Before writing a line of
SwiftUI or wiring this into the shared domain layer, that pipeline needs to
be proven standalone, on a real iPhone, streaming to a real YouTube Live
endpoint.

## Current Behavior (Android, the reference implementation)
- `Camera2Adapter.kt` (363 lines): opens the camera via Camera2, directs
  frames to one or more `Surface`s (preview + encoder input).
- `MediaCodecAdapter.kt` / `MediaCodecAudioAdapter.kt` (369 lines
  combined): configure a hardware `MediaCodec` encoder in surface-input
  mode, emit `EncodedPacket`s and the SPS/PPS `videoInfo` pair via `Flow`.
- `RtmpStreamAdapter.kt` (393 lines, read in full for this spec): wraps
  `com.pedro.rtmp.rtmp.RtmpClient` — confirmed by reading the source that
  this is a **muxer/publisher only**. It does not capture or encode
  anything itself; it takes already-encoded packets (`sendVideo`/
  `sendAudio`), the SPS/PPS decoder-config record (`setVideoInfo`), and AAC
  params (`setAudioInfo`), and handles the RTMP handshake, socket I/O, and
  reconnection. It also implements a "key-frame gate" (drop delta frames
  until the first IDR after (re)connect — YouTube requires this) and a
  generation-counter pattern to safely abandon a wedged reconnect attempt
  without blocking the next one.
- This 3-way split (capture / encode / publish) is exactly why the domain
  layer has 3 separate outbound ports (`VideoCapturePort`, `VideoEncoderPort`
  + `AudioEncoderPort`, `StreamPublisherPort`) instead of one — the overlay
  compositor (Phase 2) sits between capture and encode, so encode and
  publish have to be independently replaceable.

## Proposed Change
Two tracks, deliberately kept separate:

**Track A — native pipeline spike (this spec's scope).** A minimal iOS app
(plain camera preview, no overlay, no scoreboard, hardcoded or
simply-entered RTMP URL/key) that proves: `AVCaptureSession` →
`VTCompressionSession` (VideoToolbox H.264) → RTMP publish → visible, stable
video on a YouTube Live test stream, for at least a 30-minute continuous
run (matching a real floorball period + intermission). Three plain Swift
protocols shape the pipeline the same way the domain ports do, but are
**not** yet wired to the actual `:shared` KMP module:
```swift
protocol VideoCapturing { /* mirrors VideoCapturePort */ }
protocol VideoEncoding  { /* mirrors VideoEncoderPort */ }
protocol StreamPublishing { /* mirrors StreamPublisherPort */ }
```
This keeps the KMP/Swift interop question (real, but a separate concern —
bridging Kotlin coroutines/Flow to Swift async/await, name mangling,
exporting `:shared` as an XCFramework) from blocking the harder question of
whether the media pipeline itself works at all.

**Track B — KMP wiring (separate spec, later).** Once Track A is proven:
add `iosArm64()` / `iosSimulatorArm64()` / `iosX64()` targets to
`shared/build.gradle.kts`, export `:shared` as an XCFramework, and either
make the Swift types in Track A formally satisfy the Kotlin `expect`/actual
port contracts, or wrap them in a thin adapter layer that does. This is
intentionally deferred — it needs its own spec and shouldn't gate proving
the pipeline works.

### AC1.1 decision (resolved 2026-09-24, with caveats — see below)
Android's `StreamPublisherPort` is deliberately muxer-only (see Current
Behavior): it takes already-encoded frames, it doesn't capture or encode.
Whether HaishinKit supports that same muxer-only shape was researched
across several attempts: two direct documentation fetches
(`docs.haishinkit.com`, a GitHub issue thread) both failed on a
provenance-approval timeout rather than giving a real answer, so this was
not confirmed against a primary source. What WAS found: HaishinKit's
README documents itself as a camera/microphone capture library first;
search turned up an old `rtmpStream.appendSampleBuffer(buffer, withType:
.video)` API (GitHub issue #222 on the library) suggesting a raw-frame
append path exists, but nothing confirmed it accepts already-*compressed*
H.264, as opposed to raw frames HaishinKit encodes itself — and it's unclear
whether that API is even still current given the library's move to Swift 6
strict concurrency for its 2.2.0+ releases (Xcode 26+ requirement, found
earlier).

**Decision:** don't keep guessing at an unsupported/unconfirmed internal
seam. Use HaishinKit's primary, officially-documented path instead —
`RTMPStream` owns camera+microphone capture AND encoding directly
(`attachCamera`/`attachAudio`), rather than our own
`AVCaptureAdapter`/`VideoToolboxEncoder`/`AVFoundationAudioEncoder` feeding
it pre-encoded frames. This is the fallback option (a) from the original
open question. Consequences:
- `Capture/AVCaptureAdapter.swift`, `Encode/VideoToolboxEncoder.swift`,
  `Encode/AVFoundationAudioEncoder.swift` are **superseded** for the live
  publish path — HaishinKit needs to own the `AVCaptureSession` itself (an
  `AVCaptureDevice` can't be attached to two sessions at once), so our own
  capture/encode adapters can't run alongside it. Kept in the repo,
  clearly marked, in case HaishinKit turns out not to work out and Option
  (b) — a muxer-only library or hand-rolled RTMP publisher — is needed
  after all.
- Phase 2's overlay compositor is re-scoped: instead of a bespoke Metal
  pipeline sitting between our own capture and encode, it now needs to go
  through HaishinKit's own `ScreenObject`/mixer system (assuming that
  supports everything the scoreboard/banner/ad overlay needs — itself
  unconfirmed, and now Phase 2's first open question).
- **This decision is a judgment call, not a verified fact.** Confidence:
  medium — it's the lower-risk of two unconfirmed paths, not a
  known-working one.

**Update, same session:** Kari had already run `xcodegen generate` and
opened the project in Xcode, which successfully resolved HaishinKit via
SPM — `Package.resolved` confirms **1.9.9**, not the 2.x/Swift 6 line this
spec worried about above. That let a docs fetch to the version-specific
page (`https://docs.haishinkit.com/swift/1.9.0/`, rather than the generic
`docs.haishinkit.com` that kept failing on provenance approval) succeed.
Confirmed from that page: `RTMPConnection`/`RTMPStream` with
`attachCamera()`/`attachAudio()`/`publish()` (matches what was already
guessed), `MTHKView` as the Metal preview view (also matches), and —
important for Phase 2 — a real overlay/composition system already exists
in this version: `Screen`, `ScreenObject`, `TextScreenObject`,
`ImageScreenObject`, `VideoTrackScreenObject`, `AssetScreenObject`,
`VideoEffect`, integrated via `stream.screen`. `RTMPPublisher.swift`
(renamed internals: `HaishinKitSession`, not `HaishinKitRTMPClient`) and
`CameraPreviewView.swift` have been rewritten against this confirmed API —
still not compiled/run, but meaningfully higher confidence than the
original guess (see those files' headers). `project.yml` now pins
`exact: "1.9.9"` instead of a loose `from:` range so a future SPM resolve
can't silently jump to the incompatible 2.x line.

### Hard tooling constraint — read before starting implementation
This spec can be written and reviewed without any iOS tooling, but
**no Swift/Xcode build can be attempted or verified from this Cowork
session**, for two independent reasons: (1) as of Phase 0, this session's
sandboxed shell has no network egress, so it can't fetch SPM/CocoaPods
dependencies even if Xcode were reachable; (2) more fundamentally, that
sandboxed shell is a Linux environment bridged onto Kari's Mac's files —
Xcode, `xcodebuild`, and `swift` are macOS-native and cannot run inside it
at all, regardless of what's installed on the actual Mac. Every Track A
build/run/test has to happen in Xcode, on the Mac, by Kari — the same
build-and-report-back loop that worked well for Phase 0's Gradle build,
except here Claude cannot attempt the build even once before handing it
over. Bootstrapping the initial `.xcodeproj` also needs a decision Claude
can't make alone (see the question asked alongside this spec).

## Acceptance Criteria

### AC1.1: HaishinKit capability confirmed (or fallback chosen) — ✅ decided (see the decision above); code drafted, unbuilt
(`HaishinKitRTMPClient` in `RTMPPublisher.swift` is a stub that calls `fatalError()` on connect until this is resolved)
**Given** HaishinKit's current documentation/source
**When** checked for CMSampleBuffer-level or raw-encoded-frame publish APIs
**Then** either confirmed as sufficient for a muxer-only usage matching
`RtmpStreamAdapter`, or a fallback approach is chosen and documented here

### AC1.2: Camera preview works — ⚠️ drafted, unbuilt (`CameraPreviewView.swift` via HaishinKit's `MTHKView`; `AVCaptureAdapter.swift` is superseded, see its header)
**Given** the iOS app launched on a physical iPhone
**When** camera permission is granted
**Then** a live camera preview renders on screen with no visible added
latency beyond normal viewfinder delay

### AC1.3: H.264 hardware encode produces valid output — ⚠️ re-scoped: HaishinKit now owns encoding internally (`VideoToolboxEncoder.swift` is superseded, see its header), so this AC becomes "trust HaishinKit's encoder, verify its *output* reaches YouTube decodeable" rather than verifying our own VTCompressionSession code
**Given** the camera is running
**When** frames are fed into a `VTCompressionSession` configured for
H.264, matching `MediaCodecAdapter`'s bitrate/keyframe-interval defaults
**Then** the session emits valid SPS/PPS on start and a keyframe at the
configured interval, verified by saving encoded output locally and
confirming it plays back in QuickTime/VLC before attempting RTMP publish

### AC1.4: RTMP publish reaches YouTube Live — ⚠️ drafted, unbuilt; needs a physical device + YouTube Live test key to verify
**Given** a YouTube Live test stream key
**When** the encoded H.264/AAC output is published over RTMP
**Then** YouTube's stream health dashboard shows the stream as active with
video and audio present, for a continuous 30-minute run with no manual
intervention

### AC1.5: Reconnect on network drop — ⚠️ generation-counter state machine drafted in `RTMPPublisher.swift`; needs a device to exercise a real drop
**Given** a live, connected stream
**When** the network is interrupted (e.g. airplane mode toggled) for under
60 seconds
**Then** the app detects the drop and re-establishes the RTMP connection
without a crash or requiring the user to restart the stream — mirroring
`RtmpStreamAdapter`'s generation-counter pattern for abandoning a wedged
reconnect attempt

### AC1.6: Key-frame gate matches Android's YouTube-compatibility behavior — 🔄 SUPERSEDED: deliberately dropped from our own code since HaishinKit owns encoding and is assumed to handle IDR sequencing internally as part of its supported publish path (see `RTMPPublisher.swift`'s header). This is an assumption, not a verified fact — first thing to check if a stream looks corrupted right after a reconnect.
**Given** a fresh or re-established RTMP connection
**When** the first video packets are sent
**Then** delta frames are held back until the first IDR/keyframe is sent
(same rule `RtmpStreamAdapter.publish()` enforces, including a timeout
fallback so the gate can't wedge the stream open forever)

## Files to Modify
| File | Change Description |
|------|--------------------|
| `ios/FloorballStreamer/Sources/Capture/{VideoCapturing,AVCaptureAdapter}.swift` | **Superseded** — `AVCaptureAdapter.swift` can't run alongside HaishinKit's own capture session (a capture device can't be attached to two sessions at once). Kept as reference/fallback only; see its header notice. |
| `ios/FloorballStreamer/Sources/Encode/{VideoEncoding,VideoToolboxEncoder}.swift` | **Superseded** — HaishinKit owns H.264 encoding internally now. Kept as reference/fallback only; see its header notice. |
| `ios/FloorballStreamer/Sources/Encode/{AudioEncoding,AVFoundationAudioEncoder}.swift` | **Superseded** — HaishinKit owns AAC encoding internally now. Kept as reference/fallback only; see its header notice. |
| `ios/FloorballStreamer/Sources/Publish/{StreamPublishing,RTMPPublisher}.swift` | Rewritten — `RTMPPublisher` now wraps a `HaishinKitSession` that calls HaishinKit's real 1.9.9 API directly (`RTMPConnection`, `RTMPStream`, `attachCamera`/`attachAudio`/`publish`, `.rtmpStatus`/`.ioError` events). Generation-counter reconnect logic kept; the key-frame gate from `RtmpStreamAdapter.kt` was deliberately dropped (assumed handled internally by HaishinKit — flagged as unverified). Drafted, unbuilt. |
| `ios/FloorballStreamer/Sources/App/CameraPreviewView.swift` | Rewritten — now a thin `UIViewRepresentable` around HaishinKit's `MTHKView`, replacing the session-based preview layer. Drafted, unbuilt. |
| `ios/FloorballStreamer/Sources/App/StreamingCoordinator.swift` | Rewritten — simplified since HaishinKit owns capture+encode; exposes `@Published var previewStream: RTMPStream?` for the preview view. Drafted, unbuilt. |
| `ios/FloorballStreamer/Sources/App/{FloorballStreamerApp,ContentView}.swift` | `ContentView` updated to pass `coordinator.previewStream` into `CameraPreviewView`; `FloorballStreamerApp` unchanged. Drafted, unbuilt. |
| `ios/project.yml` | XcodeGen spec — run `xcodegen generate` in `ios/` to produce `FloorballStreamer.xcodeproj` (needs `brew install xcodegen`, already done by Kari). HaishinKit dependency pinned `exact: "1.9.9"` (was `from: "1.0.0"`), matching the version Kari's Xcode project actually resolved to. |
| `specs/features/ios-phase1-camera-encoder-rtmp.md` | This file — update status as ACs are met |

## Risk Assessment
- **What could break:** nothing in the existing Android app — this is a
  wholly new, separate iOS target with zero shared build artifacts with
  `:app`/`:shared` in Track A.
- **Real risk:** this is the phase most likely to reveal that the estimate
  in `ios-support.md` was optimistic — VideoToolbox surface-input
  equivalents, iOS background-mode entitlements for camera+network while
  the screen may be locked between periods, and thermal throttling on long
  streams are all real unknowns with no Android equivalent already solved.
- **Rollback plan:** delete the new iOS project directory; nothing else is
  touched.
- **Dependencies:** HaishinKit (or fallback, see open question above);
  Xcode + a physical iPhone (simulator can't exercise the real camera or
  realistic thermal/network conditions) for AC1.2–AC1.6; a YouTube Live
  test stream key for AC1.4–AC1.6.

## Testing Strategy

### Unit Tests
| Function | Test Case | Given | When | Then | Mocks |
|----------|-----------|-------|------|------|-------|
| `RTMPPublisher.publish(_:)` | drops delta frames until first keyframe | fresh connection, `waitingForKeyFrame = true` | a delta frame is published | frame is dropped, no crash | fake RTMP client |
| `RTMPPublisher.publish(_:)` | keyframe-gate timeout fallback | gate armed > timeout, no IDR arrived | a delta frame is published | frame is let through (matches `RtmpStreamAdapter`'s documented tradeoff) | fake RTMP client, injectable clock |
| `RTMPPublisher` reconnect | abandoned attempt's late callback ignored | generation N abandoned, generation N+1 active | generation N's callback fires late | state is untouched (mirrors the generation-counter pattern) | fake RTMP client |

### Integration Tests
| Scenario | Given | When | Then |
|----------|-------|------|------|
| Encode → publish, no network | `VTCompressionSession` running, RTMP disconnected | encoded packets are produced | packets are safely discarded, no crash, no unbounded buffering |
| Reconnect after drop | live connection, network interrupted then restored within 60s | `RTMPPublisher` detects the drop | reconnects and resumes publishing without a fresh keyframe request hanging forever (see AC1.5's timeout requirement) |

### E2E Tests (manual — no device farm available)
| User Journey | Steps | Expected Outcome |
|-------------|-------|-----------------|
| 30-minute continuous stream | 1. Launch app 2. Enter test stream key 3. Start stream 4. Leave running 30 min | YouTube shows continuous healthy video+audio for the full run |
| Network blip recovery | 1. Start stream 2. Toggle airplane mode for 15s 3. Disable airplane mode | Stream resumes automatically within a few seconds of connectivity returning |

### Coverage Target
- Unit tests: the `RTMPPublisher` state machine (keyframe gate, generation
  counter) should be as thoroughly tested as `RtmpStreamAdapter`'s Android
  behavior is *not* today (that adapter has zero existing tests — this is
  a chance to not repeat that gap on a from-scratch implementation).
- E2E: both manual scenarios above are mandatory before AC1.4/AC1.5 are
  marked met — there is no way to automate a real YouTube Live check.

### Test Data
- A disposable/test YouTube Live stream key (not the production one used
  for real games).

## Related Documentation
- `specs/features/ios-support.md` — the parent spec; this is its Phase 1
- `floorball-streamer-architecture.md` §7, §13, §14
- `app/src/main/java/.../infrastructure/streaming/RtmpStreamAdapter.kt` —
  read in full for this spec; every behavior it documents in its own
  comments (generation counter, key-frame gate, cached codec params) needs
  an iOS equivalent, not just the happy path
- `AGENTS.md` — spec/develop/tdd/review/audit workflow
