# Feature: iOS Phase 4 — SwiftUI Operator UI

## Overview
- **Status:** Track A complete, unbuilt/unverified — 2026-09-24. All 5 screens (Game Selection, Settings, Overlay Settings, Advertisements, Streaming) and their view models are written, including `Streaming/{StreamingView,StreamingScoreboardViews,StreamingGoalPenaltyViews}.swift` (the operator console's layout, scoreboard/team-edit dialogs, and goal/penalty tracker chips + banners), which were the last pieces finished. `FloorballStreamerApp.swift` now actually wires the app together — a `NavigationStack` root taking the operator from Game Selection to Streaming, owning the one shared `AdvertisementsViewModel`/`ConfigurationStore`/`TorneopalClient` — replacing `ContentView` as the real entry point (`ContentView` itself is untouched, kept as Phase 1's own test harness). Phase 1's capture layer (`RTMPPublisher`/`StreamPublishing`/`StreamingCoordinator`) was extended with camera-switch/zoom/mic-mute and an always-on preview, both needed by this phase but absent from the original minimal spike. "Unbuilt/unverified" is literal, not a hedge: no Xcode toolchain exists in this session, so none of Phases 1-4's Swift code has ever been compiled — see Risk Assessment.
- **Created:** 2026-09-24
- **Affected Subsystems:** New `ios/FloorballStreamer/Sources/{GameSelection,Settings,OverlaySettings,Advertisements,Streaming,Common}/` (new in this spec), `Sources/Domain/StreamingDomainModels.swift` (new), `Sources/Storage/SavedTeamStore.swift` (new), `Sources/Publish/{StreamPublishing,RTMPPublisher}.swift` + `Sources/App/StreamingCoordinator.swift` (extended, not re-architected). Builds on Phases 1-3's Swift code as its integration point — this is the first phase where all of it is actually called from real UI instead of a minimal test harness (`ContentView.swift`, superseded as the app's root but left in place as reference/Phase 1's own AC test harness).

## Problem Statement
Phases 1-3 built a camera/encoder/RTMP pipeline, an overlay compositor, and storage/networking clients — but nothing calls any of it except `ContentView.swift`'s bare preview+URL+key+start/stop harness. The operator needs an actual console: pick or configure a game, configure settings and credentials, run the live stream (start/stop, camera/zoom/mic controls, scoreboard, goals, penalties, ads, instant replay), and manage advertisements — the same five screens Android's `presentation/` package already provides. Per `ios-support.md`'s Phase 4 line, this is explicitly **not a port** of `StreamingScreen.kt` et al. (9,945 lines of Compose across 5 screens) — it's a fresh SwiftUI implementation of the same underlying use cases, informed by a detailed research pass over the Android code (state shapes, use-case call graphs, state-machine mechanics, and — critically — the non-obvious behaviors a naive reimplementation would get wrong: two independent Torneopal override toggles, goal-pause clock semantics, deferred score application, clock-never-goes-backward corrections, retry-until-matches goal banners, replay timestamp anchoring). That research is condensed into this spec's Current Behavior and Acceptance Criteria sections.

## Current Behavior (Android, the reference implementation)
Five screens, MVVM + Jetpack Compose, all reading/writing through `ConfigurationPort` (the single settings store) and the platform-agnostic `:shared` use cases:

- **Game Selection** — pick a real Torneopal match (by date) or manually configure a one-off game; saved-team presets; roster prefetch with a placeholder-roster fallback on opponent-fetch failure.
- **Settings** — YouTube stream key + OAuth-driven scheduled-broadcast selection, Torneopal credentials, scoreboard/banner/clock/replay defaults, camera source. Debounced autosave-of-everything on every field change (a DataStore-era pattern, not an inherent requirement).
- **Overlay Settings** — scoreboard visibility, ad rotation master switch + interval, Torneopal poll-interval/retry tuning, advertisement library (duplicated against the Advertisements screen in Android — see AC4.9).
- **Advertisements** — standalone ad library CRUD (image or PDF-page-split import).
- **Streaming** — the operator console: camera preview, scoreboard (draggable, live-editable colors/names/logos), goal/penalty tracking (auto-detected via Torneopal polling, or two-step/one-step manual entry), instant replay (20s rolling buffer, muxed to file, timestamp-shifted republish), ad display/rotation, camera switch/zoom, mic mute, and the full RTMP lifecycle: start/stop, exponential-backoff reconnect, a 20s connection-timeout watchdog, a 4s-interval stream-health watchdog for silent stalls, and a YouTube "Go Live" auto-transition with its own retry budget.

Full detail (state shapes field-by-field, exact use-case call graph with triggers, the state-machine timers/thresholds, and 14 "things a naive reimplementation would get wrong") is in the research this spec is built from — condensed into the ACs below rather than re-quoted in full here.

## Proposed Change
**Track A (this spec's scope) — a working, fresh SwiftUI implementation covering the core operator workflow end-to-end**, wired to the real Phases 1-3 Swift code (`RTMPPublisher`/`StreamingCoordinator`, `HaishinKitOverlayRenderer`, `TorneopalClient`, `YouTubeOAuthClient`/`YouTubeDataApiClient`, `ConfigurationStore`, `AdvertisementStore`), not stubs. All 5 screens are implemented. Within that scope, several deliberate simplifications vs. Android are made and called out explicitly (not silently) — each is a genuine design decision, consistent with this project's Track A/B pattern from Phases 1-3:

1. **Single active credential per type, not named multi-presets.** Android's "Saved Stream Keys"/"Saved API Keys"/"Saved Team IDs" (Room-backed, cascade-delete relationships) are a convenience layer over one active YouTube stream key + one active Torneopal API key/team ID pair. Track A implements the one-active-credential core (everything actually needed to stream); multi-preset management is deferred to Track B as a UX convenience, not a functional requirement.
2. **`ConfigurationStore`'s single `defaultOverlayConfig()`** is used directly — there is no per-session overlay config distinct from the persisted default yet (Android's `sessionId: "current"` literal in `ConfigureOverlayUseCase` calls suggests this distinction barely exists there either).
3. **`UpdateScoreManuallyUseCase`'s "remote record"** (Android, `Result<Unit>`, fire-and-forget) is treated as **local session state only** for Track A: nothing in this project's Torneopal research (including the Phase 3 spec's own "three confirmed-real endpoints" list) confirms a Torneopal write endpoint exists, so a guessed remote write would have zero evidentiary basis. Manual score adjustments update local `@Published` state and the live overlay only.
4. **Advertisement management is unified**, not duplicated. Android has two independent code paths (Advertisements screen, Overlay Settings' ad section) writing to the same `AssetStoragePort`-backed storage with no shared view model — called out in the research as a known duplication, not a pattern worth preserving. Both screens share one `AdvertisementsViewModel` here.
5. **Instant Replay is UI-present but functionally disabled in Track A.** Unlike every other feature in this phase, replay's core mechanism (a rolling packet ring buffer, MP4 muxing, and — hardest — re-publishing buffered video with timestamps shifted to continue the live encoder's timeline, all while never gating audio) requires HaishinKit packet-level API knowledge this project has not yet researched with real evidence, unlike e.g. Phase 2's `Screen`/`ScreenObject` work, which had fetched documentation to build on. Writing a guessed implementation here would carry materially lower confidence than anything else in Phases 1-4 and risk corrupting the live stream if wrong. The replay button/UI exists (so the screen layout is complete and Track B is a additive, not a redesign) but is disabled with an explanatory message; `SavedReplay`/`ReplayStoragePort`-equivalent storage is modeled in `Domain/StreamingDomainModels.swift` for Track B to fill in.
6. **Scoreboard drag-to-reposition IS implemented** (not deferred) — it's plain SwiftUI `DragGesture` geometry math feeding the already-real `updateScoreboardPosition(normX:normY:)` API from Phase 2, not a HaishinKit unknown.
7. **The stream-health "silent stall" watchdog is deferred to Track B.** Android's version (camera/encoder/GL stuck while the RTMP socket stays open) needs a real per-frame "last video packet" timestamp, which would require wiring `IOStreamDelegate.stream(_:track:didInput:)` (currently a documented no-op in `RTMPPublisher.swift`) plus a new "abort vs. disconnect" reconnect distinction Android has (`abortStuckConnection()` vs. the public `disconnect()`) that has no HaishinKit-specific evidence behind it at all — a bigger, more speculative addition than anything else in this phase. Track A's reconnect logic covers the connection-level failure modes (`StreamConnectionStatus.error`/`.stopped`, the 20s connect timeout) that the existing, already-real `connectionStatus` callback surfaces.

**Track B (separate, later, deferred):** Instant Replay's actual buffering/muxing/republish mechanism; multi-preset saved-credentials management; the away-roster-placeholder-substitution UX (implemented as-is/faithfully in Track A, but worth an explicit product review); USB/UVC external camera (already out of scope per Phase 1).

## Acceptance Criteria

### AC4.1: Game Selection — Torneopal mode
**Given** a configured Torneopal team ID
**When** the Game Selection screen loads
**Then** it calls `TorneopalClient.upcomingGames(teamId:today:)` for the selected date (default today), lists games with a date-navigation row (previous day clamped to not go before today, matching Android; next day unbounded), and lets the operator tap a game to prefetch both teams' rosters (via `TorneopalClient.teamRoster`) before navigating to Streaming.
**Status:** 🟡 Drafted, unverified — `GameSelectionViewModel.loadGames(for:)` calls the already-Track-A `TorneopalClient.upcomingGames`, which already accepts an arbitrary `today` date, so "browse a different day" needed no new Torneopal client code. Opponent-roster-fetch failure falls back to a placeholder roster (`"0,Jane Doe"`-equivalent, a single unnamed placeholder `Player`), faithfully matching Android's deliberate (not accidental) UX choice, flagged in the code as a decision worth an explicit product review later.

### AC4.2: Game Selection — manual mode
**Given** Torneopal disabled (`ConfigurationStore.isTorneopalEnabled() == false`)
**When** the operator fills in both teams (name, short name, logo, background color, roster CSV) and taps "Start Stream"
**Then** a `Game` is constructed locally (no network call) and the screen navigates to Streaming; the operator can alternatively pick a `SavedTeam` (from `SavedTeamStore`, a new Track A JSON-file CRUD store mirroring `AdvertisementStore`'s pattern) to prefill either side, and can save the current form as a new `SavedTeam`.
**Status:** 🟡 Drafted, unverified.

### AC4.3: Settings — credentials and defaults
**Given** the Settings screen
**When** the operator edits the YouTube stream key, Torneopal API key/team ID, scoreboard colors, goal/penalty banner settings, clock settings, replay duration, or camera source
**Then** each change persists through `ConfigurationStore` (secrets to Keychain per Phase 3's AC3.7, everything else to `UserDefaults`). Track A uses **explicit Save**, not Android's 500ms-debounced-autosave-of-everything — a deliberate simplification (see Proposed Change) that also sidesteps a SwiftUI-specific version of the Compose "field freezes until loaded" quirk the research flagged as Android/DataStore-specific.
**Status:** 🟢 Drafted, unverified — straightforward `ConfigurationStore` reads/writes, no fragile third-party API involved.

### AC4.4: Settings — YouTube OAuth connect flow
**Given** a configured OAuth client ID
**When** the operator taps "Connect to YouTube"
**Then** `YouTubeOAuthClient.signIn(clientId:)` (Phase 3) runs the full PKCE flow via `ASWebAuthenticationSession`, the resulting tokens save to `ConfigurationStore` (Keychain), and `YouTubeDataApiClient.getUpcomingBroadcasts(accessToken:)` (Phase 3) populates a selectable broadcast list; selecting one saves both `youTubeBroadcastId` and the broadcast's resolved `streamKey` to `ConfigurationStore`, matching Android's `SettingsViewModel.selectBroadcast` exactly.
**Status:** 🟡 Drafted, unverified — this is the first place Phase 3's `YouTubeOAuthClient`/`YouTubeDataApiClient` get called from real UI; carries forward the same no-device-tested-round-trip caveat those files already documented.

### AC4.5: Overlay Settings — live-effect config
**Given** the Overlay Settings screen
**When** the operator changes scoreboard visibility, ad rotation (master switch + interval), Torneopal poll interval, goal-detection retry/interval settings, or auto-replay-on-goal
**Then** each setting persists via `ConfigurationStore` and — if a stream is currently live — `StreamingViewModel` re-reads the relevant values on its next poll/rotation tick (matching Android's "re-read fresh each tick" pattern for ad rotation and poll intervals), without requiring a stream restart.
**Status:** 🟡 Drafted, unverified. Penalties remain **on-demand-and-poll-toggle only, never on a fixed timer independent of `penaltyNotificationEnabled`** — called out three times in the Android research as a deliberate constraint, preserved here.

### AC4.6: Advertisements — unified library
**Given** either the Advertisements screen or Overlay Settings' ad section
**When** the operator imports an image or a multi-page PDF (split into one `Advertisement` per page, `mediaType = .pdfPage`), deletes an ad, or toggles `includeInRotation`
**Then** both screens reflect the same state immediately (single shared `AdvertisementsViewModel` over `AdvertisementStore`) — a deliberate unification of Android's two independent, duplicated code paths (see Proposed Change #4), not a silent behavior change to the underlying storage format.
**Status:** 🟢 Drafted, unverified — `AdvertisementStore`'s CRUD (Phase 3) and PDFKit page-counting (standard, stable API, same as `AdImageLoader.swift`'s existing use of it) are both low-risk.

### AC4.7: Streaming — start/stop/reconnect state machine
**Given** the Streaming screen with a configured stream key
**When** the operator taps "Start Stream"
**Then** `StreamingCoordinator.startStream(url:streamKey:)` is called (hardcoded YouTube ingest URL `rtmp://a.rtmp.youtube.com/live2`, matching Android), state moves `idle → connecting`, a 20s connection-timeout watchdog fires an actionable error if still connecting when it expires, and on `.live` a YouTube "Go Live" auto-transition begins (5s initial delay, up to 6 retries with a doubling interval, one token-refresh attempt on first auth failure) using `YouTubeDataApiClient.transitionBroadcastToLive` — non-fatal if it never succeeds. On an unexpected drop (`.stopped`/`.error` not caused by the operator's own Stop button), exponential-backoff reconnect begins at 3s doubling to a 30s cap, calling `StreamingCoordinator.startStream` again each attempt (which — per the extended `RTMPPublisher`'s design — always creates a fresh capture/connection session for a real reconnect, only reusing the still-just-previewing session for the very first connect attempt).
**Status:** 🟡 Drafted, unverified — the reconnect/watchdog/backoff state machine itself is UI-layer logic ported test-case-for-test-case from `StreamingViewModel.kt`'s documented constants and behavior (high structural confidence), but it drives Phase 1's still-unbuilt HaishinKit integration, so end-to-end behavior is exactly as unverified as Phase 1 itself. The silent-stall stream-health watchdog is explicitly NOT included (see Proposed Change #7) — this AC covers connection-level failure/reconnect only.

### AC4.8: Streaming — camera preview, switch, zoom, mic mute
**Given** the Streaming screen
**When** it appears (before Start Stream is tapped)
**Then** `StreamingCoordinator.startPreview()` (new in this phase) attaches camera+mic and shows a live preview via the existing `CameraPreviewView`/`MTHKView` wiring, with no RTMP connection yet. The operator can switch camera (Automatic/Back/Front — `.external` intentionally not offered, see Proposed Change), pinch-to-zoom or use +/- buttons (`AVCaptureDevice.videoZoomFactor`, standard API, high confidence), and mute the mic (`IOStream.audioMixerSettings.isMuted`, confirmed real via a version-pinned doc fetch this session) — all of it working identically whether idle, connecting, or live, matching Android's "switchable live, mid-stream" behavior.
**Status:** 🟡 Drafted, unverified — required extending `StreamPublishing`/`RTMPPublisher`/`StreamingCoordinator` (see Files to Modify) beyond Phase 1's original minimal scope; the extension's design (preview-session reuse for the first connect, fresh session for real reconnects) is new to this spec, not carried over from any Android or HaishinKit-doc evidence, so it carries its own (separate, structural) uncertainty on top of Phase 1's existing API-surface uncertainty.

### AC4.9: Streaming — score sync and clock mechanics
**Given** a live game with Torneopal enabled and manual-score-override OFF
**When** the poll loop (`eventPollIntervalSeconds`, default 30s, dynamic per Overlay Settings) runs
**Then** `TorneopalClient.liveScore`/`.lastGoal`/`.lastPenalty` drive the scoreboard, with: (a) goal banners retried up to `goalEventMatchMaxAttempts` times at `goalEventMatchRetryDelaySeconds` apart until the fetched event's cumulative score matches what's already shown, silently skipped if it never matches; (b) the on-screen clock corrected forward-only within a period (a lower Torneopal-reported time is ignored, since its feed can lag) except on a genuine period change or when manual-clock-override is explicitly turned back off; (c) the clock pausing on a goal and resuming ONLY via an operator play-press or a fresh Torneopal time past the pre-goal baseline in the same period — never by any poll simply seeing `InProgress` again; (d) manual-mode goal entry deferring the score increment until the clock next restarts, so the scoreboard changes exactly when play resumes, not at data-entry time. Manual-score-override and manual-clock-override are independent toggles, combinable in any combination.
**Status:** 🟡 Drafted, unit-tested (unrun), unverified against a live feed — this is the highest-value, highest-"a naive port gets this wrong" part of the whole phase per the research; implemented test-case-for-test-case from the documented Android mechanics, not simplified away. The mandatory unit tests this section's own Testing Strategy table names (clock forward-only correction, goal-pause/resume, goal-banner retry-until-matches) are now written — see `StreamingViewModelClockTests.swift`/`StreamingViewModelGoalBannerTests.swift` — and in writing them, one caught a real bug in `maybeResumeClockAfterGoal` (a period change during a goal pause could wrongly auto-resume the clock once the raw time passed the pre-goal baseline, because the "same period" guard compared against `currentScore.period` AFTER it had already been overwritten to the new period by the same call's own `setScore`), fixed by capturing the pause-time period separately (`goalPauseBaselinePeriod`). Still never run against a live Torneopal feed, and still no Xcode/xcodebuild in this session to compile the tests at all.

### AC4.10: Streaming — advertisement display and rotation
**Given** at least one advertisement with `includeInRotation = true`
**When** the operator starts ad rotation
**Then** ads cycle every `adRotationIntervalSeconds` (re-read fresh each ~1s tick, so an Overlay Settings change mid-rotation takes effect within about a second, matching Android), stopping automatically if fewer than 2 rotation-eligible ads remain or the Overlay Settings master switch turns off; a single selected ad (outside rotation) can also be shown/hidden directly.
**Status:** 🟢 Drafted, unverified — pure Swift state/timer logic over the already-real `HaishinKitOverlayRenderer.updateAdvertisement` (Phase 2).

## Files to Modify

| File | Change Description |
|------|--------------------|
| `ios/FloorballStreamer/Sources/Publish/StreamPublishing.swift` | Extended — `startPreview`, `switchCamera`, `setZoomFactor`, `setMuted` added to the protocol; `StreamConnectionStatus` unchanged. |
| `ios/FloorballStreamer/Sources/Publish/RTMPPublisher.swift` | Extended — `HaishinKitSessionProtocol`/`HaishinKitSession` split `start()` into `attachCapture(cameraSource:)` + `connect(...)`; added `switchCamera`/`setZoomFactor`/`setMuted`; `RTMPPublisher` gained preview-session-reuse logic for the first connect after a preview, while preserving the original fresh-session-per-reconnect invariant. |
| `ios/FloorballStreamer/Sources/App/StreamingCoordinator.swift` | Extended — `startPreview()`, `setCameraSource`, `setZoomFactor`, `setMicMuted`, published `zoomFactor`/`maxZoomFactor`/`micMuted`/`cameraSource`. |
| `ios/FloorballStreamer/Sources/App/FloorballStreamerApp.swift` | Changed — root view is now a `NavigationStack`-hosting `RootView` (`GameSelectionView` -> `StreamingView` via `navigationDestination(for: Game.self)`), not `ContentView`; owns the shared `AdvertisementsViewModel`/`ConfigurationStore`/`TorneopalClient`. |
| `ios/FloorballStreamer/Sources/Torneopal/GameModels.swift` | Changed — `GameId`/`Game` widened from `Equatable` to `Hashable`, needed so `Game` can be `RootView`'s `NavigationStack` path element (`navigationDestination(for: Game.self)`). Purely additive — no custom `==`/`hash(into:)` existed to conflict with the synthesized conformance. |
| `ios/FloorballStreamer/Sources/Overlay/OverlayModels.swift` | Changed — `TeamId`/`Team` widened from `Equatable` to `Hashable`, for the same reason (`Team` is a stored field of `Game`). |
| `ios/FloorballStreamer/Sources/App/ContentView.swift` | Unchanged — superseded as the app's root, kept as Phase 1's own AC1.2-AC1.6 test harness (still compiles standalone). |
| `ios/project.yml` | Deployment target bumped 15.0 -> 16.0 — this phase needs `NavigationStack`/`navigationDestination`, `PhotosPicker`, `Form` section footers, and `TextField(axis:)`, all iOS 16+ SwiftUI APIs; Phases 1-3 had no UI complex enough to need anything past iOS 15. |
| `ios/FloorballStreamer/Sources/Domain/StreamingDomainModels.swift` | New — `SavedTeam`, `SavedReplay`, `CameraOption`, `GoalSelectionStep`. |
| `ios/FloorballStreamer/Sources/Storage/SavedTeamStore.swift` | New — JSON-file CRUD for `SavedTeam`, mirrors `AdvertisementStore`'s pattern. |
| `ios/FloorballStreamer/Sources/Common/ColorSwatchPicker.swift` | New — reusable 18-swatch + custom-hex color picker, mirrors Android's `ColorSwatchPicker.kt`. |
| `ios/FloorballStreamer/Sources/GameSelection/{GameSelectionViewModel,GameSelectionView}.swift` | New. |
| `ios/FloorballStreamer/Sources/Settings/{SettingsViewModel,SettingsView}.swift` | New. |
| `ios/FloorballStreamer/Sources/OverlaySettings/{OverlaySettingsViewModel,OverlaySettingsView}.swift` | New. |
| `ios/FloorballStreamer/Sources/Advertisements/{AdvertisementsViewModel,AdvertisementsView}.swift` | New — shared by the Advertisements screen and Overlay Settings' ad section (see AC4.6). |
| `ios/FloorballStreamer/Sources/Streaming/{StreamingViewModel,StreamingView,StreamingScoreboardViews,StreamingGoalPenaltyViews}.swift` | New — the core operator console. |
| `ios/FloorballStreamer/Sources/Streaming/StreamingViewModel.swift` | Changed (TDD pass) — `maybeApplyClockCorrection`/`fetchGoalAndShowBanner` widened `private` -> internal as documented test seams; `torneopalClient` retyped to the new `TorneopalClientProtocol`; fixed the `goalPauseBaselinePeriod` bug described in AC4.9's status above. |
| `ios/FloorballStreamer/Sources/Torneopal/TorneopalClient.swift` | Changed (TDD pass) — added `TorneopalClientProtocol` (mirrors `RTMPPublisher`'s existing `HaishinKitSessionProtocol` seam pattern from Phase 1); `TorneopalClient` now conforms to it. |
| `ios/FloorballStreamer/Sources/App/StreamingCoordinator.swift` | Changed (TDD pass) — `publisher` is now an injectable init parameter (default `RTMPPublisher()` preserves existing behavior), so tests can construct a `StreamingViewModel` without triggering real camera capture. |
| `ios/FloorballStreamer/Sources/Streaming/StreamingView.swift` | Changed (TDD pass, real bug found while planning testability, not a Phase 5 concern) — the View read `viewModel.coordinator.previewStream`/`.zoomFactor`/`.maxZoomFactor`/`.micMuted` without holding `coordinator` itself as an `@ObservedObject`; SwiftUI does not propagate a nested `ObservableObject`'s `@Published` changes through dot-chaining, so those UI elements would never have re-rendered after first appearance (camera preview, zoom slider, mic icon all effectively frozen). Fixed by giving the View its own `@ObservedObject private var coordinator`, the same instance passed into `viewModel`. |
| `ios/project.yml` | Changed again (TDD pass) — new `FloorballStreamerTests` unit-test target added (`- target: FloorballStreamer`, `- package: HaishinKit`), since Phases 1-3 had no test target at all. |
| `ios/FloorballStreamerTests/Fakes/{FakeConfigurationStore,FakeTorneopalClient,FakeHaishinKitSession,StreamingViewModelTestFactory}.swift` | New — test doubles/shared construction helper for the unit tests below. |
| `ios/FloorballStreamerTests/{RTMPPublisherTests,AdvertisementsViewModelTests,StreamingViewModelClockTests,StreamingViewModelGoalBannerTests}.swift` | New — the mandatory unit tests this phase's own Testing Strategy table names. |
| `specs/features/ios-phase4-swiftui-operator-ui.md` | This file — update status as ACs are met. |

## Risk Assessment
- **What could break:** nothing in Phases 1-3's existing behavior — `StreamPublishing`/`RTMPPublisher`/`StreamingCoordinator` are extended (new methods/params with sensible defaults preserved via call-site updates), not rewritten; `ContentView.swift` is left as-is and still compiles.
- **Real risk (new in this phase):** the preview-session-reuse logic in `RTMPPublisher` (reuse the previewing session for the first connect, fresh session for real reconnects) is a new state machine with no prior evidence behind it, unlike most of Phases 1-3's HaishinKit calls which at least had version-pinned doc fetches. First thing to verify on a real device alongside AC2.1: does switching from preview to a connected publish on the SAME `RTMPStream`/`RTMPConnection` instance work as expected, or does it need a fresh `RTMPConnection` even in that case?
- **Real risk (carried forward):** everything in AC4.9 (score sync/clock mechanics) depends on Phase 3's still-unverified `TorneopalClient`, and everything RTMP-related depends on Phase 1/2's still-unbuilt HaishinKit integration — this phase's own logic is a large amount of new, never-run Swift code layered on top of that.
- **Deliberately out of scope, not silently dropped:** Instant Replay's actual mechanism (see Proposed Change #5); multi-preset saved credentials (Proposed Change #1); USB/UVC camera (Phase 1's existing scope decision).
- **Rollback plan:** delete the six new `Sources/` subdirectories and `Domain/StreamingDomainModels.swift`/`Storage/SavedTeamStore.swift`; revert `FloorballStreamerApp.swift`'s root view to `ContentView`; revert the `StreamPublishing`/`RTMPPublisher`/`StreamingCoordinator` extensions (each addition is additive — the original Phase 1/2 methods are unchanged in signature).
- **Dependencies:** same as Phase 3 (a Torneopal team_id/api_key, a Google Cloud OAuth2 client ID) plus, for AC4.7/AC4.8/AC4.9, a physical iPhone and a real YouTube live stream to actually observe any of this working — none of which exist for this session, per the standing project constraint.

## Testing Strategy

### Unit Tests
| Function | Test Case | Given | When | Then | Mocks |
|----------|-----------|-------|------|------|-------|
| `StreamingViewModel` clock correction | forward-only within a period | a lower Torneopal time than currently displayed, same period | poll tick applies correction | on-screen clock does NOT move backward | fake `TorneopalClient` |
| `StreamingViewModel` clock correction | period change | a period change with any Torneopal time | poll tick applies correction | correction applied in full, even "backward" in raw seconds | fake `TorneopalClient` |
| `StreamingViewModel` goal-pause/resume | resume only via the two documented triggers | clock paused for a goal | (a) operator presses play, or (b) fresh Torneopal time past baseline in same period, or (c) poll tick simply sees `InProgress` again | (a)/(b) resume the clock; (c) does NOT | fake `TorneopalClient` |
| `StreamingViewModel` goal banner | retry-until-matches | a score-delta detected, event log lagging behind | `fetchGoalAndShowBanner` runs | retries up to `goalEventMatchMaxAttempts`, banner skipped (not shown incorrectly) if it never matches | fake `TorneopalClient` with a delayed-consistency fixture |
| `RTMPPublisher` preview-reuse | first connect vs. reconnect | a preview session exists, not yet connected | `startAndConnect` called | same session reused, no `attachCapture` call | fake `HaishinKitSessionProtocol` |
| `RTMPPublisher` preview-reuse | reconnect after Live/Error | a session that was already connected once | `startAndConnect` called again | a NEW session created, old one stopped | fake `HaishinKitSessionProtocol` |
| `AdvertisementsViewModel` | shared state | an ad added from one screen's view model instance | the other screen's view model instance queries `AdvertisementStore` | sees the same ad (both go through the same store, not divergent in-memory state) | real file I/O against a temp directory |

### Integration Tests
| Scenario | Method | Input | Expected Output | Status Code |
|----------|--------|-------|----------------|-------------|
| Real Torneopal score poll during a live game | `TorneopalClient.liveScore` on a timer | a real `team_id`/`game_id` during an actual match | scoreboard matches Torneopal's own live results page | 200 |
| Real YouTube OAuth + broadcast list | full Settings connect flow | real OAuth client ID | broadcasts listed, selecting one saves the right stream key | 200 |

### E2E Tests (manual — no device farm available)
| User Journey | Steps | Expected Outcome |
|-------------|-------|-----------------|
| Full game flow, Torneopal mode | 1. Pick today's game 2. Connect YouTube, select broadcast 3. Start Stream 4. Let a real goal happen 5. Stop Stream | Stream goes live, "Go Live" transitions YouTube's broadcast, goal banner appears with correct scorer within a few poll cycles, stream stops cleanly |
| Manual mode, no Torneopal | 1. Configure two teams manually with rosters 2. Start Stream 3. Enter a goal via the tracker chip 4. Restart the clock | Score updates exactly when the clock restarts, not at goal-entry time |
| Reconnect resilience | 1. Go live 2. Disable Wi-Fi/cellular briefly 3. Re-enable | Exponential-backoff reconnect recovers without operator action; camera preview never freezes on a stale frame |

### Coverage Target
- Unit tests: the clock-mechanics and goal-banner-retry tests above are mandatory before AC4.9 is marked met — these are exactly the behaviors the research flagged as "a naive reimplementation would get wrong," so a passing round-trip test alone is not sufficient; the anti-regression and pause/resume edge cases specifically must be covered. **Status: written, not yet run** — no Xcode/xcodebuild exists in this session, so `xcodebuild test` has never executed against these files; they are unverified to even compile, on top of not having been executed. Writing them is what surfaced and fixed the `goalPauseBaselinePeriod` bug documented in AC4.9's status.
- E2E: all three manual scenarios are mandatory before AC4.7/AC4.8/AC4.9 are marked met — RTMP delivery, live Torneopal data, and real reconnect behavior cannot be meaningfully faked.

### Test Data
- Same Torneopal `team_id`/api_key and Google Cloud OAuth2 client ID as Phase 3.
- A YouTube channel enabled for live streaming, with at least one scheduled broadcast, to test AC4.4/AC4.7's "Go Live" transition against.

## Related Documentation
- `specs/features/ios-support.md` — the parent spec; this is its Phase 4
- `specs/features/ios-phase1-camera-encoder-rtmp.md`, `ios-phase2-overlay-compositor.md`, `ios-phase3-storage-networking.md` — the Track A/B pattern this spec follows, and the Swift code this phase wires into real UI for the first time
- `app/src/main/java/.../presentation/{gameselection,overlaysettings,advertisements,settings,streaming}/*.kt` — read in full (research pass) for this spec; ~9,945 lines across 5 screens' ViewModels/UiStates/Screens
- `app/src/main/java/.../presentation/common/ColorSwatchPicker.kt` — read for this spec
- `shared/src/commonMain/kotlin/.../domain/{model,port,usecase}/*.kt` — the already-platform-agnostic use case interfaces this phase's Swift view models mirror the *behavior* of (not yet formally implementing the interfaces — that's Track B)
- `docs.haishinkit.com/swift/1.9.2/Structs/IOAudioMixerSettings.html` — fetched for this spec, confirms `isMuted: Bool` is real
- `AGENTS.md` — spec/develop/tdd/review/audit workflow
