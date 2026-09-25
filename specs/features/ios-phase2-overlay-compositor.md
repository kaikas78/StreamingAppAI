# Feature: iOS Phase 2 — Overlay Compositor (Scoreboard, Ads, Goal/Penalty Banners)

## Overview
- **Status:** In Progress — AC2.1 substantially de-risked 2026-09-24 with real evidence (`IOStream.screen: Screen`, `attachCamera(_:track:configuration:)`'s `track` parameter matching `VideoTrackScreenObject.track`, `IOVideoMixerSettings.mainTrack`/`.mode`); `HorizontalAlignment`/`VerticalAlignment` case names confirmed (`.left/.center/.right`, `.top/.middle/.bottom`), so AC2.2's positioning approach is now built on confirmed enum cases rather than a guess. All Overlay/ Swift files drafted (unbuilt) — see Files to Modify.
- **Created:** 2026-09-24
- **Affected Subsystems:** New iOS app target (`ios/FloorballStreamer/Sources/Overlay/`,
  new in this spec). Mirrors Android's `infrastructure/overlay/OpenGlOverlayAdapter.kt`
  and its renderer helpers (`ScoreboardRenderer`, `GoalBannerRenderer`,
  `PenaltyBannerRenderer`, `LocalAdRenderer`, `TeamLogoLoader`). Builds on
  Phase 1's `RTMPPublisher`/`HaishinKitSession` — this spec **re-scopes** the
  originally-planned "bespoke Metal compositor" (see `ios-support.md`'s
  Phase 2 line) to HaishinKit's own `Screen`/`ScreenObject` compositing
  system instead, per the discovery documented in
  `ios-phase1-camera-encoder-rtmp.md`'s AC1.1 section.

## Problem Statement
The Android app's stream is never just the raw camera feed — every game
overlays a scoreboard (team names/logos, score, clock, period), and
conditionally a rotating advertisement, a goal banner, a penalty banner, and
a "REPLAY" badge, all composited live into the encoded video before it's
published. This is one of the app's most visible, most game-critical
features (operators watch the scoreboard constantly to confirm it's
correct), so iOS parity is not optional the way, say, background thermal
tuning might be. Phase 1 proved (on paper — still unbuilt) that HaishinKit
can own capture/encode/publish; this phase decides how the same overlay
information gets onto the stream when HaishinKit — not our own code — is
compositing frames.

## Current Behavior (Android, the reference implementation)
`OpenGlOverlayAdapter.kt` (read in full for this spec, ~470 lines) is a
single OpenGL ES 2.0 compositor:
- Owns its own EGL context on a dedicated `HandlerThread`. Camera2 targets a
  `SurfaceTexture` (OES texture); every `onFrameAvailable` callback triggers
  a full render pass that is pushed to the encoder's input `Surface` via
  `eglSwapBuffers`.
- Each overlay (scoreboard, ad, goal banner, penalty banner, replay badge)
  is rendered off the GL thread as an Android `Bitmap` (via `Canvas`/`Paint`
  in `ScoreboardRenderer`/`GoalBannerRenderer`/`PenaltyBannerRenderer`, or
  loaded from a local file/PDF page in `LocalAdRenderer`), then uploaded as
  a single 2-D GL texture (`texImage2D`/`texSubImage2D`) and drawn as an
  alpha-blended quad over the camera pass.
- Positioning is pixel-precise: `updateScoreboardPosition(normX, normY)`
  takes a continuous 0..1 fraction of the phone screen and rebuilds the
  scoreboard's vertex buffer at the corresponding stream-pixel offset — this
  is how operators drag the scoreboard to a custom spot in
  `OverlaySettingsScreen.kt`. The other overlays (ad, goal/penalty banners,
  replay badge) have fixed positions (full-screen, bottom-centre stacked,
  upper-left).
- `OverlayRendererPort` (the outbound port, in `shared/src/commonMain`) is
  the contract: `initialize`, `getCameraInputSurface`, five `updateXxx`
  methods, `updateScoreboardPosition`, `renderFrame` (no-op — rendering is
  driven internally), `release`.

## Proposed Change
Re-scoped from the original "bespoke Metal compositor" plan, based on what
Phase 1's research confirmed: HaishinKit 1.9.x ships its own offscreen
compositing system — `Screen` (a render target with `size`, `frameRate`,
`backgroundColor`, and `addChild`/`removeChild`) holding a tree of
`ScreenObject`s, including `TextScreenObject` (a `string` + `NSAttributedString`
`attributes`), `ImageScreenObject` (a `cgImage: CGImage?`), and
`VideoTrackScreenObject` (a `track: UInt8`, for compositing a live video
track). These are real, current-version APIs (confirmed via
`docs.haishinkit.com/swift/1.9.0/Classes/{Screen,ScreenObject,
TextScreenObject,ImageScreenObject,VideoTrackScreenObject}.html` — see
Related Documentation), not a guess — but the docs pages fetched do not
show *how* a `Screen` is wired to an `RTMPStream`'s published output, or
how `VideoTrackScreenObject`'s `track` number maps to `attachCamera`'s
capture device. That connection is the single open question this spec
must resolve first (AC2.1), the same way Phase 1 had to resolve AC1.1
before writing real `RTMPPublisher` code.

**Design decision (judgment call, not verified — flag for device testing):**
rather than decomposing each overlay into many child `ScreenObject`s (which
would mean re-implementing `ScoreboardRenderer`'s layout logic as a tree of
`TextScreenObject`/`ImageScreenObject` positioned via `horizontalAlignment`/
`verticalAlignment`/`layoutMargin`), each overlay is rendered off-screen to
a single `CGImage` — via Core Graphics/Core Text, one Swift renderer per
Android renderer (`ScoreboardRenderer` → `ScoreboardCGRenderer`, etc.) — and
displayed as **one `ImageScreenObject` per overlay layer**. This is the
most direct, lowest-risk port of the Android architecture (which also
renders each overlay to a single bitmap/texture, not a live text/image
tree) and avoids depending on undocumented behavior of composing many
`ScreenObject`s. The cost: HaishinKit's built-in text/image compositing
features (e.g. GPU-accelerated text re-layout) go unused — acceptable,
since Android's own approach has the same trade-off and is proven to work.

Positioning `normX`/`normY` (Android's continuous drag-to-position) has no
direct HaishinKit equivalent — `ScreenObject` positions via
`horizontalAlignment`/`verticalAlignment` (edge/center-relative) plus
`layoutMargin` (`NSEdgeInsets`), not free x/y coordinates. The intended
mapping (AC2.2, unverified): fix `horizontalAlignment = .left`,
`verticalAlignment = .top`, and set `layoutMargin.left = normX * frameWidth`,
`layoutMargin.top = normY * frameHeight` on the scoreboard's
`ImageScreenObject`, then call `invalidateLayout()` (confirmed real
method) — equivalent in spirit to Android's vertex-buffer rebuild, but the
actual interaction between alignment and margin insets is inferred from
the property doc-comments, not confirmed against real rendered output.

## Acceptance Criteria

### AC2.1: HaishinKit's Screen compositor actually reaches the published stream
**Given** an `RTMPStream` already publishing camera video via `attachCamera`
(Phase 1's confirmed approach)
**When** a `Screen` with at least one child `ScreenObject` is created and
associated with that stream
**Then** the published RTMP output shows the composited result (camera +
overlay), not just the raw camera feed.
**Status:** 🟡 Substantially de-risked, not fully confirmed — code drafted
in `HaishinKitOverlayRenderer.swift` against real evidence, not a guess:
- `IOStream.screen: Screen` is a real, documented property ("The offscreen
  rendering object") — `RTMPStream` is-a `IOStream`, so `rtmpStream.screen`
  is valid.
- `attachCamera(_:track:configuration:)` takes a `track: UInt8` parameter,
  and `VideoTrackScreenObject.track: UInt8` ("the track number how the
  displays the visual content") is the same kind of value — attaching the
  camera on `HaishinKitTrack.camera` and building a `VideoTrackScreenObject`
  with that same track number is the mechanism relied on here.
- `IOStream.videoMixerSettings: IOVideoMixerSettings` has a `mode` ("the
  image rendering mode") and `mainTrack: UInt8`, strongly suggesting a
  mixer mode governs whether `screen`'s composite or the raw main track is
  what actually gets published — but the `Mode` enum's case names were not
  found in the docs fetched for this spec.
This is real, confirmed evidence chained together, not a guess pulled from
nothing — but it is still not a working example, and the `videoMixerSettings.mode`
question in particular is unresolved. **First thing to verify on a real
device**: does adding children to `rtmpStream.screen` change the published
output at all, or does `mode` need to be set first? See
`HaishinKitOverlayRenderer.swift`'s header comment for the full chain.

### AC2.2: Scoreboard renders with correct content and position
**Given** a `ScoreboardState` (teams, score, clock, period, colors — same
shape as Android's model) and a target `normX`/`normY` position
**When** `updateScoreboard(state)` is called, followed by
`updateScoreboardPosition(normX, normY)`
**Then** a bordered scoreboard image (team names, logos where cached, score,
clock respecting `showTotalGameClock`, all colors from `bgColorHex`/
`textColorHex`/`scoreClockBgColorHex`) appears in the stream at the
corresponding pixel offset, matching Android's `ScoreboardRenderer` output
as closely as `Core Graphics` allows.

### AC2.3: Team logos load asynchronously without blocking the render loop
**Given** a team with a `logoUri` not yet cached
**When** `updateScoreboard` is called
**Then** the scoreboard renders immediately without the logo, a background
load is kicked off (mirroring Android's `TeamLogoLoader`/`ioScope.launch`
pattern), and a follow-up `updateScoreboard(state)` call fires once the
logo finishes loading — without recursing into a second load.

### AC2.4: Advertisement overlay shows and rotates
**Given** an `Advertisement` (image or PDF-page source) with
`includeInRotation = true`
**When** `updateAdvertisement(ad)` is called
**Then** a full-screen ad image appears over the camera feed (mirroring
Android's `LocalAdRenderer`); `updateAdvertisement(null)` hides it.

### AC2.5: Goal and penalty banners stack correctly
**Given** a `GoalEvent` and, independently, a `PenaltyEvent`
**When** `updateGoalBanner(event, teamName)` and/or
`updatePenaltyBanner(event, teamName)` are called
**Then** the goal banner appears bottom-centre and the penalty banner
appears stacked directly above it when both are visible simultaneously,
matching Android's fixed-offset layout (goal banner bottom margin 30pt,
penalty banner bottom margin 150pt, scaled to the iOS frame size).

### AC2.6: Replay indicator toggles instantly
**Given** a replay starting or ending
**When** `updateReplayIndicator(true)` then `updateReplayIndicator(false)`
is called
**Then** a "REPLAY" badge appears in the upper-left corner while true and
disappears when false, with no perceptible delay (this one has no
async loading dependency, unlike the scoreboard's logos).

### AC2.7: release() leaves no dangling state
**Given** an active `Screen` with overlay children and a running stream
**When** `release()` is called (mirroring Android's careful
teardown-without-killing-the-thread pattern — see `OpenGlOverlayAdapter`'s
comment on why it never calls `glThread.quitSafely()`)
**Then** all child `ScreenObject`s are removed, cached `CGImage`s are
released, and a subsequent `initialize()` + overlay update call sequence
works cleanly (no crash, no stale image from the previous session).

## Files to Modify
| File | Change Description |
|------|--------------------|
| `ios/FloorballStreamer/Sources/Overlay/OverlayModels.swift` | Drafted, unbuilt — plain Swift mirrors of the Kotlin domain models needed here (`Team`, `Score`, `Period`, `ScoreboardState`, `Player`, `MatchTeamSide`, `GoalEvent`, `PenaltyEvent`, `Advertisement`), same approach as Phase 1's standalone Swift protocols — not wired to `:shared` (that's Track B). |
| `ios/FloorballStreamer/Sources/Overlay/OverlayRendering.swift` | Drafted, unbuilt — Swift protocol mirroring `OverlayRendererPort`'s five `updateXxx` methods, `updateScoreboardPosition`, `initialize`/`release`. Deliberately **drops** `getCameraInputSurface()` — HaishinKit's `attachCamera` already owns capture (see Phase 1 AC1.1); there is no separate "camera input surface" concept to expose on iOS. This is a documented architectural divergence, not an oversight. |
| `ios/FloorballStreamer/Sources/Overlay/HaishinKitOverlayRenderer.swift` | Drafted, unbuilt — implements `OverlayRendering` by owning `rtmpStream.screen`, building one `VideoTrackScreenObject` (camera, bottom layer) plus one `ImageScreenObject` per overlay layer (scoreboard, ad, goal banner, penalty banner, replay badge), added once at `initialize` and toggled via `isVisible`. See its header comment for the full AC2.1 evidence chain. |
| `ios/FloorballStreamer/Sources/Overlay/ScoreboardCGRenderer.swift` | Drafted, unbuilt — Core Graphics/UIKit port of `ScoreboardRenderer.kt`; renders a `ScoreboardState` to a `CGImage`. |
| `ios/FloorballStreamer/Sources/Overlay/GoalBannerCGRenderer.swift` | Drafted, unbuilt — Core Graphics/UIKit port of `GoalBannerRenderer.kt`. |
| `ios/FloorballStreamer/Sources/Overlay/PenaltyBannerCGRenderer.swift` | Drafted, unbuilt — Core Graphics/UIKit port of `PenaltyBannerRenderer.kt`. |
| `ios/FloorballStreamer/Sources/Overlay/TeamLogoLoader.swift` | Drafted, unbuilt — async image loader + cache, mirroring the Android class of the same name (URLSession/local-file load instead of Android's `content://` resolution). |
| `ios/FloorballStreamer/Sources/Overlay/AdImageLoader.swift` | Drafted, unbuilt — added beyond this table's original scope while implementing: port of `LocalAdRenderer.kt` (image + PDF-page via PDFKit), needed for `updateAdvertisement` to have something to load from. |
| `ios/FloorballStreamer/Sources/Publish/RTMPPublisher.swift` | Corrected — `attachCamera`/`attachAudio` calls fixed to the confirmed 1.9.9 signature (`track:` parameter, no `onError` closure); added `IOStreamDelegate` conformance for device/format errors; added the `HaishinKitTrack` constants Phase 2's camera `VideoTrackScreenObject` reuses. See the file's header note. |
| `ios/FloorballStreamer/Sources/App/StreamingCoordinator.swift` | Extended — owns a `HaishinKitOverlayRenderer`, rebuilt alongside `previewStream` on every reconnect (a fresh `RTMPStream` per `RTMPPublisher.startAndConnect` call), and forwards scoreboard/ad/banner update calls to it. |
| `specs/features/ios-phase2-overlay-compositor.md` | This file — update status and AC checkmarks as they're resolved. |

## Risk Assessment
- **What could break:** nothing in the existing Android app or in Phase 1's
  camera/RTMP code — this is additive, new Swift files plus an extension of
  `StreamingCoordinator`.
- **Real risk:** AC2.1 is a hard blocker discovered by this spec's own
  research, not just a nice-to-verify item — if HaishinKit's `Screen`
  cannot in fact be composited into the *same* `RTMPStream` that
  `attachCamera` is already publishing (for example, if `Screen` is only
  usable as an alternative video *source*, replacing `attachCamera`
  entirely, rather than a post-capture compositing stage), a real chunk of
  this spec's design changes: overlays would need to be drawn into the
  `Screen` and the *camera* would need to enter via a
  `VideoTrackScreenObject`, with `Screen` itself becoming the thing
  `attachCamera`/`attachVideo` publishes — plausible from the docs, but
  unconfirmed. This should be the very first thing checked once a device
  and Xcode session are available, before writing any of the CGImage
  renderer files, so a wrong assumption doesn't get built on for five
  files instead of one.
- **Secondary risk:** the `normX`/`normY` → `layoutMargin` position mapping
  (AC2.2) is inferred, not confirmed; if `ScreenObject` layout doesn't
  behave as expected, the fallback is to bake the position directly into
  the rendered `CGImage`'s canvas (draw the scoreboard at an offset within
  a full-frame-sized image) — more Android-like (pixel math, no reliance on
  alignment semantics) at the cost of a larger CGImage per update.
- **Rollback plan:** delete the new `Overlay/` directory and the
  `StreamingCoordinator` extension; Phase 1's plain camera+RTMP stream
  keeps working unmodified.
- **Dependencies:** Phase 1 must be built and verified on a physical
  device first (unbuilt as of this spec's creation) — there is no point
  compositing overlays onto a camera pipeline that hasn't been confirmed
  to publish at all. A physical iPhone and a disposable YouTube Live test
  key, same as Phase 1.

## Testing Strategy

### Unit Tests
| Function | Test Case | Given | When | Then | Mocks |
|----------|-----------|-------|------|------|-------|
| `ScoreboardCGRenderer.render` | renders all fields | a full `ScoreboardState` with both logos cached | `render(state)` called | returns a non-nil `CGImage` of the expected pixel size with no crash | `TeamLogoLoader` (pre-seeded cache) |
| `ScoreboardCGRenderer.render` | missing logo | `logoUri` set but not cached | `render(state)` called | renders without the logo, no crash, no placeholder garbage pixel data | `TeamLogoLoader` (empty cache) |
| `HaishinKitOverlayRenderer.updateScoreboard` | async logo follow-up | logo not cached | `updateScoreboard` called, then logo load completes | a second internal render is triggered with the same state, logo now present | mock `TeamLogoLoader` with a controllable async load |
| `HaishinKitOverlayRenderer.updateGoalBanner` / `updatePenaltyBanner` | stacking | both banners visible | both `updateXxx` called | penalty banner's screen object has a smaller (higher) `layoutMargin.bottom` than the goal banner's | none |
| `HaishinKitOverlayRenderer.release` | clean teardown | overlay active with all 5 layers visible | `release()` called | `Screen.childCounts == 0`, a subsequent `initialize()` succeeds | mock `Screen` |

### Integration Tests
| Scenario | Method | Input | Expected Output | Status Code |
|----------|--------|-------|----------------|-------------|
| N/A — no network/API layer in this spec; "integration" here means device-level, covered under E2E below | — | — | — | — |

### E2E Tests (manual — no device farm available)
| User Journey | Steps | Expected Outcome |
|-------------|-------|-----------------|
| Scoreboard visible on stream | 1. Start stream (Phase 1) 2. Call `updateScoreboard` with a real game's state 3. View the YouTube Live output | Scoreboard appears correctly positioned and legible in the actual published stream, not just in a local preview |
| Drag-to-reposition parity | 1. Set `normX=0.1, normY=0.1` 2. Confirm position 3. Set `normX=0.6, normY=0.8` | Scoreboard visibly moves to the new position in the published stream, matching the Android app's behavior for the same inputs |
| Goal + penalty banner stacking | 1. Trigger a goal banner 2. While still visible, trigger a penalty banner | Both banners visible simultaneously, penalty banner directly above goal banner, no overlap |
| Ad rotation | 1. Configure 2+ ads with `includeInRotation = true` 2. Let the app's rotation timer run | Ads alternate on the stream at the configured interval, matching `adRotationIntervalSeconds` behavior from `OverlayConfig` |

### Coverage Target
- Unit tests: the CGImage renderers (`ScoreboardCGRenderer` etc.) should
  reach the same scenario coverage as a from-scratch task, since Android's
  own `ScoreboardRenderer`/`GoalBannerRenderer`/`PenaltyBannerRenderer` have
  existing tests to mirror test-case-for-test-case.
- E2E: the four manual scenarios above are mandatory before any AC in this
  spec is marked done — there is no way to automate a real YouTube Live
  visual check, and this feature is inherently visual.

### Test Data
- A disposable/test YouTube Live stream key (same one Phase 1 uses).
- A test game with two teams that have cached logos, to exercise both the
  logo-present and logo-loading-async paths.

## Related Documentation
- `specs/features/ios-support.md` — the parent spec; this is its Phase 2
  (re-scoped from a bespoke Metal compositor to HaishinKit's own Screen
  system based on this spec's own research)
- `specs/features/ios-phase1-camera-encoder-rtmp.md` — Phase 1, in
  particular its AC1.1 section documenting the HaishinKit 1.9.9 version
  confirmation and the `docs.haishinkit.com` fetch that first surfaced the
  Screen/ScreenObject system
- `floorball-streamer-architecture.md` §9 (Overlay Compositing Pipeline),
  §167 (Overlay Model)
- `app/src/main/java/.../infrastructure/overlay/OpenGlOverlayAdapter.kt` —
  read in full for this spec, along with `ScoreboardRenderer`,
  `GoalBannerRenderer`, `PenaltyBannerRenderer`
- `shared/src/commonMain/kotlin/.../domain/port/outbound/OverlayRendererPort.kt`,
  `domain/model/{OverlayConfig,ScoreboardState,GoalEvent,PenaltyEvent,Advertisement}.kt`
- HaishinKit 1.9.0 docs (version-pinned URLs, all fetched successfully for
  this spec — generic `docs.haishinkit.com` URLs without a version path
  have repeatedly failed to fetch in this environment):
  `docs.haishinkit.com/swift/1.9.0/Classes/{Screen,ScreenObject,
  ScreenObjectContainer,TextScreenObject,ImageScreenObject,
  VideoTrackScreenObject,IOStream}.html`,
  `docs.haishinkit.com/swift/1.9.0/Classes/ScreenObject/
  {HorizontalAlignment,VerticalAlignment}.html`,
  `docs.haishinkit.com/swift/1.9.0/Protocols/IOStreamDelegate.html`,
  `docs.haishinkit.com/swift/1.9.0/Structs/IOVideoMixerSettings.html`
- `AGENTS.md` — spec/develop/tdd/review/audit workflow
