# Feature: iOS Support

## Overview
- **Status:** Phase 0 Done (domain extraction to KMP, build-verified 2026-09-24); Phase 1 In Progress (native camera/encoder/RTMP spike drafted, unbuilt — see its own spec); Phase 2 In Progress (overlay compositor drafted, unbuilt, re-scoped to HaishinKit's Screen system — see its own spec); Phase 3 In Progress (storage + networking, all Track A Swift code drafted 2026-09-24, unbuilt — re-scoped away from an immediate Ktor/:shared rewrite — see its own spec); Phases 4-5 not started
- **Created:** 2026-09-24
- **Affected Subsystems:** Domain layer (now `shared/`), Camera capture (`infrastructure/camera/`), Encoding (`infrastructure/encoder/`), RTMP streaming (`infrastructure/streaming/`), Overlay compositing (`infrastructure/overlay/`), Local storage (`infrastructure/storage/`), Presentation/UI (`presentation/`), DI wiring (`infrastructure/di/`)

## Problem Statement
The app currently only runs on Android. The original architecture doc
(`floorball-streamer-architecture.md` §13, "Future iOS Extension Points")
already anticipated an iOS build and asked for the domain layer to be kept
pure Kotlin so it could become a Kotlin Multiplatform (KMP) module. That
intent was never carried out — the project was a single `:app` Android
Gradle module, and the domain layer had a few small Android leaks
(`android.view.Surface`, `android.util.Log`). We want a real iOS app
(operator streams a floorball game from an iPhone the same way they do
from Android today), and the first, low-risk step is validating that the
domain layer really can be shared before committing to the much larger
native iOS build.

## Current Behavior
- Single Gradle module (`:app`), Android-only, Kotlin + Jetpack Compose.
- `domain/` (models, ports, use cases) was 1,501 lines, 96% pure Kotlin
  except: `OverlayRendererPort.kt`, `VideoEncoderPort.kt`,
  `VideoCapturePort.kt` (each imported `android.view.Surface`) and
  `SyncScoreUseCaseImpl.kt` (imported `android.util.Log` for a temporary
  "ClockSync" diagnostic — see `docs/learnings.md` context, still an open
  investigation).
- All 11 use case impls used `@Inject constructor` (`javax.inject.Inject`),
  bound into Hilt via `@Binds` in `infrastructure/di/DomainModule.kt`.
- Camera capture (Camera2 API), encoding (MediaCodec), RTMP publish
  (`com.github.pedroSG94.RootEncoder`), and overlay compositing (OpenGL ES)
  are all Android-only libraries/APIs with no cross-platform equivalent —
  these have to be reimplemented natively for iOS, not shared.
- No test coverage beyond ~10 unit test files; no instrumented/UI tests.

## Proposed Change
Move iOS support forward in phases, each independently shippable/testable,
rather than one big-bang rewrite:

- **Phase 0 (this change): extract `domain/` into a KMP `:shared` module.**
  Fix the 4 Android leaks, drop the `javax.inject` dependency from the
  domain layer (a DI-framework dependency doesn't belong in the domain
  layer of a hexagonal architecture regardless of iOS, and it can't compile
  on non-JVM KMP targets), and wire Hilt explicitly via `@Provides` instead
  of `@Binds`/`@Inject constructor`. `:shared` builds only for
  `androidTarget()` today — no iOS target is declared yet, since that needs
  Xcode installed on the build machine.
- **Phase 1: camera + encoder + RTMP pipeline in Swift.** New Xcode
  project/target. AVFoundation for capture, VideoToolbox for H.264 encode,
  HaishinKit (or equivalent) for RTMP publish. USB/UVC external-camera
  support (`UsbUvcCameraAdapter.kt`) is out of scope for v1 — iOS has no
  practical equivalent.
- **Phase 2: overlay compositor.** See `specs/features/ios-phase2-overlay-compositor.md`
  (Draft, 2026-09-24) — re-scoped from a bespoke Metal compositor to
  HaishinKit's own `Screen`/`ScreenObject` system, discovered while
  resolving Phase 1's AC1.1. Mirrors `OpenGlOverlayAdapter.kt` + the
  scoreboard/goal/penalty/ad renderers.
- **Phase 3: storage + networking.** See
  `specs/features/ios-phase3-storage-networking.md` (In Progress, Track A
  drafted 2026-09-24, unbuilt) — re-scoped, same Track A/B split as Phases
  1-2: Track A is standalone Swift clients (URLSession-based Torneopal/
  YouTube clients, Keychain for secrets, UserDefaults for settings, a JSON
  file for ads); moving Torneopal/YouTube clients into `:shared` via Ktor
  (the original one-line plan here) is deferred to a separate Track B
  spec, since it means rewriting working, tested Android networking code.
  That spec also flags a real `java.time.LocalDate` KMP-incompatibility
  already sitting in `GameDataPort.kt` (shared/commonMain) that must be
  fixed before Track B can add iOS targets at all — still unapplied,
  awaiting Kari's go-ahead.
- **Phase 4: SwiftUI operator UI.** Not a port of `StreamingScreen.kt` —
  a fresh SwiftUI implementation of the same use cases (game selection,
  live streaming controls, overlay settings, advertisement management).
  See `specs/features/ios-phase4-swiftui-operator-ui.md` — Track A
  complete, unbuilt/unverified, 2026-09-24.
- **Phase 5: device testing, TestFlight, App Store submission.** See
  `specs/features/ios-phase5-device-testing-testflight-appstore.md` — a
  process/checklist spec, not code; not started, blocked on a physical
  device and Apple Developer Program access, neither available in this
  session.

This spec covers Phase 0 in full (acceptance criteria below) and phases
1-5 at a planning level of detail — each should get its own spec before
implementation, per the `spec` workflow in AGENTS.md.

## Acceptance Criteria

### AC0.1: Domain layer has zero Android imports
**Given** the `shared/src/commonMain` source set
**When** any file under it is inspected for `import android.*`
**Then** no matches are found (previously: `OverlayRendererPort.kt`,
`VideoEncoderPort.kt`, `VideoCapturePort.kt`, `SyncScoreUseCaseImpl.kt`)

### AC0.2: Domain layer has no DI-framework dependency
**Given** the `shared/src/commonMain` source set
**When** any file under it is inspected for `javax.inject`
**Then** no matches are found; Hilt wiring instead lives entirely in
`app/.../infrastructure/di/DomainModule.kt` via `@Provides`

### AC0.3: Android app behavior is unchanged — ✅ verified (build succeeded 2026-09-24)
**Given** the app before this change
**When** `:app` is built after this change
**Then** it compiles against `:shared` with no behavior change — every
existing use case, port, and model keeps its public API and semantics
(including the "ClockSync" Logcat tag used by the open clock-sync
investigation, now emitted via `domain/platform/DomainLogger.kt` instead
of a direct `Log.w` call)

### AC0.4: Existing domain unit tests still pass
**Given** the 4 use case test files (`FetchTeamRosterUseCaseTest`,
`SelectGameUseCaseTest`, `StartStreamUseCaseTest`, `SyncScoreUseCaseTest`)
**When** run from their new location (`shared/src/androidUnitTest`)
**Then** all pass unchanged — they test behavior, not location

### AC0.5: `:shared` is structured for an iOS target to be added later
**Given** `shared/build.gradle.kts`
**When** Xcode is available and iOS support work (Phase 1) begins
**Then** adding `iosArm64()` / `iosSimulatorArm64()` / `iosX64()` plus an
`iosMain` source set with actuals for `PlatformSurface` and `logWarning`
is the only structural change needed — no further domain-layer rework

## Files to Modify

| File | Change Description |
|------|--------------------|
| `app/src/main/java/.../domain/**` (52 files) | Moved to `shared/src/commonMain/kotlin/.../domain/**` (`git mv`, package unchanged) |
| `app/src/test/java/.../domain/usecase/*Test.kt` (4 files) | Moved to `shared/src/androidUnitTest/kotlin/.../domain/usecase/` |
| `shared/src/commonMain/.../domain/port/outbound/{OverlayRendererPort,VideoEncoderPort,VideoCapturePort}.kt` | `android.view.Surface` → `domain.platform.PlatformSurface` |
| `shared/src/commonMain/.../domain/usecase/SyncScoreUseCaseImpl.kt` | `android.util.Log` → `domain.platform.logWarning`; `@Inject` removed |
| `shared/src/commonMain/.../domain/usecase/*.kt` (11 files) | `@Inject constructor` → `constructor` (plain, no DI annotation) |
| `shared/src/commonMain/.../domain/platform/{PlatformSurface,DomainLogger}.kt` | New — `expect` declarations |
| `shared/src/androidMain/.../domain/platform/{PlatformSurface,DomainLogger}.android.kt` | New — Android `actual`s |
| `app/src/main/java/.../infrastructure/di/DomainModule.kt` | Rewritten: `@Binds` abstract class → `@Provides` object, explicit constructor calls |
| `shared/build.gradle.kts` | New — KMP module, `androidTarget()` only for now |
| `settings.gradle.kts` | `include(":shared")` |
| `build.gradle.kts` (root) | Register `kotlin-multiplatform` and `android-library` plugins (`apply false`) |
| `gradle/libs.versions.toml` | Add `kotlin-multiplatform` and `android-library` plugin aliases |
| `app/build.gradle.kts` | `implementation(project(":shared"))` |

## Risk Assessment
- **What could break:** Hilt dependency graph if a `@Provides` signature
  in the rewritten `DomainModule.kt` doesn't exactly match a use case's
  constructor — would surface as a Dagger compile error, not a runtime
  bug, so low risk of silently shipping broken. Overriding methods in
  `Camera2Adapter`/`OpenGlOverlayAdapter`/`MediaCodecAdapter`/
  `StreamingViewModel` that implement the 3 changed ports rely on Kotlin
  typealias transparency (`PlatformSurface` = `android.view.Surface` on
  Android) — if that assumption is wrong, it's a compile error, not a
  runtime one.
- **Build verification:** the sandboxed shell used to make these edits has
  no network access (Gradle distribution / Maven Central both blocked), so
  the build could not be run from there. Kari built it in Android Studio on
  2026-09-24 — **build succeeded.** One new warning appeared
  (`expect`/`actual classes are in Beta`, on `PlatformSurface.kt`) — this is
  a known, harmless warning for this exact KMP pattern; suppressed via
  `-Xexpect-actual-classes` in `shared/build.gradle.kts`. The other warnings
  in that build log (`kotlinOptions` deprecated, `createCaptureSession`
  deprecated, two coroutines opt-in warnings, `LocalLifecycleOwner`
  deprecated) are pre-existing, in files this change didn't touch — out of
  scope here.
- **Rollback plan:** every file move used `git mv`, and all edits are
  uncommitted in the working tree — `git checkout .` (or reviewing/reverting
  individual files) fully reverts Phase 0 with no history loss.
- **Dependencies:** none external; no API contracts changed.

## Testing Strategy

### Unit Tests
| Function | Test Case | Given | When | Then | Mocks |
|----------|-----------|-------|------|------|-------|
| `SelectGameUseCaseImpl` | existing behavior preserved | moved test file, unchanged assertions | `useCase.execute(...)` called | same result as before the move | `GameDataPort` (mockk) |
| `SyncScoreUseCaseImpl` | existing behavior preserved, logging still fires | moved test file, unchanged assertions | `gameDataPort.getLiveScore` fails | `logWarning` invoked with tag "ClockSync" (not directly asserted today, but must not throw) | `GameDataPort` (mockk) |
| `StartStreamUseCaseImpl` | existing behavior preserved | moved test file, unchanged assertions | `useCase.execute(...)` called | same result as before the move | `VideoEncoderPort`, `StreamPublisherPort` (mockk) |
| `FetchTeamRosterUseCaseImpl` | existing behavior preserved | moved test file, unchanged assertions | `useCase.execute(...)` called | same result as before the move | `GameDataPort` (mockk) |

### Integration Tests
Not applicable for Phase 0 (pure refactor, no I/O behavior change). Phase 1
onward will need integration tests against a mock RTMP/Torneopal endpoint
on both platforms.

### E2E Tests
Not applicable for Phase 0. Phase 4/5 will need a manual (or Maestro-based)
E2E pass on a real iPhone: start stream, verify overlay renders, verify
YouTube receives video, verify Torneopal score sync.

### Coverage Target
- Phase 0: no regression — same 4 test files, same assertions, passing
  from their new location.
- Critical paths (Phase 1+): camera→encode→publish pipeline and overlay
  compositor need dedicated tests before this ships; today's Android
  equivalents have none either (`Camera2Adapter`, `OpenGlOverlayAdapter`,
  `RtmpStreamAdapter` are untested) — this is pre-existing debt, not new
  from this change, but worth closing before iOS makes it 2x the surface.

### Test Data
- No new fixtures needed for Phase 0.

## Related Documentation
- `floorball-streamer-architecture.md` §7 (Technology Stack), §13 (Future
  iOS Extension Points), §14 (Open Questions & Risks)
- `docs/learnings.md` — "Advertisement images render sideways/upside down"
  (adjacent overlay-pipeline context) and the open "ClockSync" diagnostic
  referenced in AC0.3
- `AGENTS.md` — spec/develop/tdd/review/audit workflow this spec follows
