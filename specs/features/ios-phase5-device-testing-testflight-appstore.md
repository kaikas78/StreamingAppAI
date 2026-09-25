# Feature: iOS Phase 5 — Device Testing, TestFlight, App Store Submission

## Overview
- **Status:** Not started — blocked on prerequisites that don't exist in this session: a physical iPhone (Kari confirmed 2026-09-24 she doesn't have one right now) and, for the App Store Connect stages, Apple Developer Program membership + access to App Store Connect itself. This spec is a **process/checklist document, not a code-writing phase** — see ios-support.md's own one-line description of Phase 5. Where it does call for file changes (a privacy manifest, an app icon set, a couple of Info.plist keys), those are called out explicitly as the only Phase 5 deliverables Claude *could* produce without a device, and are still unwritten as of this spec's creation — see Files to Modify.
- **Created:** 2026-09-24
- **Affected Subsystems:** `ios/project.yml` (a few additional Info.plist keys), a new `ios/FloorballStreamer/Resources/PrivacyInfo.xcprivacy`, a new app icon asset catalog (`Assets.xcassets/AppIcon.appiconset`) — none of which exist yet — plus, entirely outside this repository, an Apple Developer Program account, an App Store Connect app record, and TestFlight tester groups.

## Problem Statement
Phases 0-4 produced a KMP `:shared` split (build-verified) and roughly 7,000 lines of Swift (Phases 1-4, all written to the same rigor as build-verified code but **never once compiled**, because this session's `device_bash` runs in a Linux sandbox bridged onto Kari's Mac and cannot invoke Xcode/`xcodebuild`/`swift` regardless of what's installed on the real machine). Every prior phase's spec has flagged this honestly rather than claiming false confidence. Before any of this reaches a real broadcast, it has to survive four things that have never happened yet, in order: a first successful compile, a first run on real camera/RTMP hardware, a beta test cycle with real Torneopal/YouTube data, and Apple's own App Review. This spec is the checklist for all four — written now, while the design decisions and known risk areas from Phases 1-4 are fresh, so whoever eventually sits down with a physical device has a concrete, prioritized list instead of starting from zero.

## Current Behavior (i.e., current state)
Nothing in this section describes running software — there is none yet. What exists: a `project.yml` XcodeGen spec (never run through `xcodegen generate` and never opened in Xcode), ~7,000 lines of Swift across Phases 1-4, and four prior specs whose Risk Assessment sections each already name the single highest-uncertainty thing to check first in that phase. This spec's Stage B below is a rollup of those, in the order they'd actually need to be checked (compile → capture → composite → network → UI).

## Proposed Change
A five-stage process, each stage gated on the previous one actually working — not a parallel checklist:

**Stage A — First build.** Install Xcode (a recent stable release; check Apple's current minimum Xcode/Swift version for App Store submission at submission time — see Related Documentation, since this shifts roughly yearly and this spec's knowledge cutoff is January 2026) and `xcodegen` (`brew install xcodegen`). Run `xcodegen generate` in `ios/`, open `FloorballStreamer.xcodeproj`, let Swift Package Manager resolve HaishinKit 1.9.9 (pinned in `project.yml`/`Package.resolved` — see Phase 1's AC1.1), set a signing team, and build for a physical device (the Simulator cannot exercise camera capture or RTMP publish — this app has no meaningful Simulator story). Expect real compile errors: every Phase 1-4 spec's Risk Assessment names specific API-shape guesses to check first (HaishinKit's `IOStreamDelegate` extension conformance, `Screen`/`ScreenObject.addChild`'s throwing-or-not, `RTMPPublisher`'s preview-session-reuse logic, the exact `HaishinKitSessionProtocol` split introduced in Phase 4). Fix compile errors in the order the specs already prioritize them, not alphabetically by file.

**Stage B — Functional verification against each phase's own flagged unknowns**, in dependency order (a later item's correctness can't be checked until an earlier one works):
1. Phase 1 AC1.1-AC1.6: camera preview renders, RTMP connects to a real YouTube ingest URL, stream shows up live on YouTube.
2. Phase 2 AC2.1 (the spec's own "first thing to check on a real device"): does adding children to `rtmpStream.screen` actually change the published output, or does `IOStream.videoMixerSettings.mode` need setting first? Everything else in Phase 2 (scoreboard/banner/ad rendering) is unobservable until this resolves.
3. Phase 4 AC4.8's preview-reuse question (the Phase 4 spec's own "first thing to verify on a real device alongside AC2.1"): does switching from an unconnected preview session to a connected publish work on the *same* `RTMPStream`/`RTMPConnection`, or does `RTMPPublisher`'s reuse logic need a fresh connection even for the first connect?
4. Phase 3's OAuth round-trip (`YouTubeOAuthClient.signIn` via `ASWebAuthenticationSession`) and a real `TorneopalClient.getTeam` call, specifically to observe the Cloudflare/WAF edge behavior the Phase 3 spec's Risk Assessment flagged as untested from a non-Android client.
5. Phase 4 AC4.9's clock/goal-banner mechanics — the Phase 4 spec already marks its unit tests (forward-only clock correction, goal-pause/resume via the two documented triggers only, retry-until-matches goal banners) as **mandatory before AC4.9 is considered met**, not optional; write and run them against a fake `TorneopalClient` before trusting this against a live game.
6. The three manual E2E scenarios in the Phase 4 spec's Testing Strategy (full Torneopal-mode game flow, manual-mode goal entry timing, reconnect resilience after a real network drop).

**Stage C — App Store Connect setup** (needs an active Apple Developer Program membership — $99/year as of this spec's knowledge cutoff, verify current pricing/terms at submission time):
- Register the bundle ID `com.example.salibandystreamingapp.ios` (currently a placeholder inherited from earlier phases — confirm with Kari whether this should change to Siili Solutions' actual bundle ID convention before first submission, since bundle IDs cannot be changed after an app record is created) and create the App Store Connect app record.
- **Privacy manifest.** Apple has required a `PrivacyInfo.xcprivacy` declaring approved reasons for "required-reason" API usage since May 1, 2024 (confirmed still in effect via Apple's own developer-news page as of this spec's research) — apps missing it are rejected at upload, not just at review. This app's own code doesn't obviously touch any of the currently-listed required-reason API categories (file timestamps, disk space, active keyboard, user-defaults are the usual culprits), but HaishinKit or any other SPM dependency might, and Apple's third-party-SDK list changes over time — a real Xcode build will surface this concretely (Xcode flags missing manifest entries at archive time), so treat "check whether HaishinKit's manifest exists and audit our own code against the current required-reason API list" as a Stage C task, not a guess made now without a compiler.
- **Export compliance.** This app only uses HTTPS/TLS (via `URLSession`/`ASWebAuthenticationSession` for Torneopal/YouTube/OAuth) and RTMP (H.264/AAC over TCP, unencrypted — RTMPS is not used per Phases 1-4's design) — no custom or proprietary cryptography. Per Apple's current export-compliance documentation, encryption limited to what's built into the OS (HTTPS/TLS) qualifies for the no-additional-documentation exemption; add `ITSAppUsesNonExemptEncryption: false` to `project.yml`'s Info.plist properties (currently absent, which would otherwise prompt the export-compliance question on every single upload) rather than answering it manually each time.
- **App icon.** No `Assets.xcassets`/`AppIcon.appiconset` exists anywhere in `ios/FloorballStreamer/` — checked directly during this spec's writing, not assumed. App Store Connect requires a 1024×1024 App Store icon at minimum plus the in-app icon set; this needs actual artwork from Kari/Siili Solutions, not something to invent here.
- **App privacy "nutrition label."** Declare data collection accurately: camera/microphone access (used, not collected/transmitted by this app itself beyond the RTMP stream the operator controls), no analytics SDK, no user accounts of its own (YouTube/Torneopal credentials are the operator's own, entered directly, stored in Keychain per Phase 3's AC3.7 — not transmitted to any server this app controls).
- **App Review notes.** This is an operator tool requiring a real Torneopal team ID/API key and a real YouTube channel enabled for live streaming to do anything meaningful — App Review will need either demo credentials or a clear note explaining the app's purpose and why a generic reviewer account can't fully exercise it (common for B2B/niche-audience utility apps; Apple's review guidelines have an explicit path for providing reviewer notes/demo accounts for exactly this situation — confirm the current submission-notes field's character limits and format at submission time).

**Stage D — TestFlight beta.**
- Create an **internal** testing group first (App Store Connect requires this before an external group can exist — confirmed via Apple's current TestFlight documentation) using Kari's own team's App Store Connect users; no Beta App Review needed for internal testing.
- Create an **external** group once internal testing looks stable. The first build submitted to an external group requires a full Beta App Review pass (separate from, and lighter-weight than, final App Review, but still a real Apple review — budget for review turnaround time); subsequent builds of the same version may skip full review. Up to 10,000 external testers per app; up to 6 build submissions per 24-hour period; builds expire (currently ~90 days per Apple's standard TestFlight policy — verify at submission time) and need refreshing.
- Recruit a handful of real Siili Solutions floorball-broadcast operators as external testers — this app's core value (Torneopal auto-sync, goal/penalty banners, ad rotation) can only be meaningfully judged during an actual live-streamed game, not a synthetic test.

**Stage E — App Store submission proper.** Only after Stage D's beta feedback is incorporated: final metadata (screenshots — from a real device, since this app is landscape-only per `project.yml`'s `UISupportedInterfaceOrientations`; description; keywords; support URL), age rating questionnaire, and submit for review. Common rejection risks specific to this app's category (live-streaming/broadcast utility): reviewers unable to test core functionality without real credentials (mitigated by Stage C's reviewer notes), crashes on first launch if Torneopal/YouTube aren't configured yet (verify the app's empty/unconfigured-state behavior is graceful, not a crash — nothing in Phases 1-4's specs explicitly calls out a "first launch, nothing configured yet" test case, which is worth adding to Stage B before submission).

## Acceptance Criteria

### AC5.1: First successful compile and device run
**Given** Xcode installed and a physical iPhone connected
**When** `xcodegen generate` is run and the project is built
**Then** the app compiles (after fixing whatever Stage A's real compile errors turn out to be) and launches on-device, showing the Game Selection screen (Phase 4's actual root as of `FloorballStreamerApp.swift`).
**Status:** 🔴 Not started — requires a physical device and Xcode, neither available in this session.

### AC5.2: Phase 1-4 risk items resolved
**Given** a working build on-device
**When** each item in Stage B's numbered list is checked against real hardware/network/APIs
**Then** each either passes as designed, or the design is corrected and the affected phase's spec is updated to reflect what was actually found (not silently patched with no record, matching this project's own documented practice in every prior phase).
**Status:** 🔴 Not started.

### AC5.3: Privacy manifest, export compliance, and app icon in place
**Given** Stage C's App Store Connect setup work
**When** the app is archived for the first time
**Then** Xcode's own archive-validation step passes without a missing-privacy-manifest or missing-icon error, and `ITSAppUsesNonExemptEncryption: false` is present in the generated Info.plist so export compliance doesn't prompt on every upload.
**Status:** 🔴 Not started — `PrivacyInfo.xcprivacy` and the app icon set do not exist in this repository as of this spec's writing (confirmed by directly listing `ios/FloorballStreamer/`, not assumed); `ITSAppUsesNonExemptEncryption` is not yet in `project.yml`.

### AC5.4: TestFlight internal and external testing complete
**Given** an App Store Connect app record
**When** an internal group tests the app, then an external group of real operators does
**Then** Beta App Review passes for the first external build, and feedback from at least one real live-streamed floorball game is incorporated before Stage E.
**Status:** 🔴 Not started.

### AC5.5: App Store submission accepted
**Given** Stage D's beta feedback incorporated
**When** the app is submitted for final App Review with accurate metadata and reviewer notes explaining how to exercise a Torneopal/YouTube-dependent operator tool
**Then** the app is approved and published (or rejected with actionable, addressed feedback — a first-submission rejection on a niche B2B utility app is common and not itself a failure of this spec).
**Status:** 🔴 Not started.

## Files to Modify

| File | Change Description |
|------|--------------------|
| `ios/project.yml` | Add `ITSAppUsesNonExemptEncryption: false` (HTTPS/TLS-only, no custom crypto — see Stage C); bundle ID may need to change from the placeholder `com.example.salibandystreamingapp.ios` pending Kari's confirmation of Siili Solutions' actual convention, before the App Store Connect app record is created (bundle IDs can't be changed after that point). |
| `ios/FloorballStreamer/Resources/PrivacyInfo.xcprivacy` | New — cannot be written correctly without a real Xcode build to surface which required-reason APIs (own code + HaishinKit) actually need declaring; drafting one blind now would be guessing at a compliance document, which is worse than leaving it for Stage C. |
| `ios/FloorballStreamer/Resources/Assets.xcassets/AppIcon.appiconset` | New — needs real artwork from Kari/Siili Solutions; does not exist anywhere in the repo today. |
| `specs/features/ios-phase5-device-testing-testflight-appstore.md` | This file — update Status/AC lines as each stage actually happens. |

## Risk Assessment
- **What could break:** nothing in the existing codebase — this phase is additive (a manifest file, an icon set, two Info.plist keys) plus external process, not a rewrite.
- **Real risk (compounding):** Phases 1-4 are ~7,000 lines of Swift that have never been compiled once. Stage A will surface an unknown number of real compile errors — every prior phase's "Not compiled/verified" caveat converges here. This is the single biggest unknown in the entire project, bigger than any individual API-shape guess, simply because of volume.
- **Real risk (product/scope):** the single-active-credential Settings simplification (Phase 4's Proposed Change #1), Instant Replay's non-functional Track A state, and the deferred stream-health watchdog (Phase 4's Proposed Change #7) are all real, operator-visible limitations relative to the Android app — worth Kari deciding, before wide beta distribution, whether Track B's gaps need closing first or whether Track A is an acceptable first release.
- **Real risk (Apple-specific, time-sensitive):** privacy manifest requirements, minimum Xcode/Swift versions for submission, and TestFlight/App Review policies (tester limits, review SLAs) all change on Apple's own schedule, sometimes with only a few months' notice. This spec's research reflects Apple's published policy as of 2026-09-24 (this session's date) against a January 2026 knowledge cutoff; re-verify anything time-sensitive (see Related Documentation) at actual submission time rather than trusting this spec's snapshot.
- **Rollback plan:** not applicable in the usual sense — this phase doesn't modify existing behavior. If App Review rejects the submission, the fix-and-resubmit cycle is itself Stage E's normal operation, not a rollback.
- **Dependencies:** a physical iPhone (blocking Stage A/B entirely); an Apple Developer Program membership and App Store Connect access (blocking Stage C/D/E); real Torneopal and YouTube credentials for a live game (Stage B/D); app icon artwork (Stage C); a small group of real operator testers (Stage D).

## Testing Strategy

### Unit Tests
Carried forward unchanged from the Phase 4 spec's Testing Strategy — this phase adds no new unit-testable logic. AC4.9's clock-mechanics and goal-banner-retry tests remain mandatory gates, now with an actual device/compiler available to run them for the first time.

### Integration Tests
| Scenario | Method | Input | Expected Output |
|----------|--------|-------|------------------|
| First archive/upload to App Store Connect | Xcode Organizer → Distribute App | a signed archive | Upload succeeds; no missing-privacy-manifest, missing-icon, or export-compliance-prompt errors |
| Beta App Review | TestFlight external group, first build | app + "what to test" notes | Passes Apple's Beta App Review (lighter-weight than final review) |

### E2E Tests (manual, needs a physical device and a real game)
| User Journey | Steps | Expected Outcome |
|-------------|-------|-------------------|
| Cold start, nothing configured | Fresh install, no Settings filled in, open the app | No crash; Game Selection's manual mode is usable, or a clear prompt to configure Settings first |
| First real broadcast | Full Stage B checklist end-to-end during an actual floorball game, Torneopal mode | Stream goes live on YouTube, scoreboard/goal/penalty overlays render correctly, stream stops cleanly |
| Beta operator feedback | At least one external tester runs a full game unsupervised | Feedback collected and triaged before Stage E |

### Coverage Target
- Stage B's six-item list is the actual coverage target for this phase — each item needs a pass/fail verdict recorded (in this spec, or in the phase spec it belongs to) before Stage C begins. Treat "we'll find out during App Review" as a failure of this phase's process, not an acceptable shortcut — App Review is not a substitute for the device testing Stages A/B exist to do.

### Test Data
- A real Torneopal `team_id`/API key and Google Cloud OAuth2 client ID (same as Phases 3-4).
- A YouTube channel enabled for live streaming with at least one scheduled broadcast.
- A real (or realistically scheduled) floorball game to broadcast during Stage B/D testing — synthetic data cannot exercise Torneopal's live polling/goal-banner timing meaningfully.

## Related Documentation
- `specs/features/ios-support.md` — the parent spec; this is its Phase 5, the last one
- `specs/features/ios-phase1-camera-encoder-rtmp.md`, `ios-phase2-overlay-compositor.md`, `ios-phase3-storage-networking.md`, `ios-phase4-swiftui-operator-ui.md` — each phase's own Risk Assessment section is the source for this spec's Stage B checklist; re-read them (not just this rollup) before actually doing Stage B
- [Privacy updates for App Store submissions](https://developer.apple.com/news/?id=3d8a9yyh) — Apple's own developer-news page confirming the May 1, 2024 mandatory privacy-manifest/required-reason-API requirement is still in effect; fetched for this spec on 2026-09-24
- [Third-party SDK requirements](https://developer.apple.com/support/third-party-SDK-requirements/) — the list of SDKs (may include HaishinKit or its transitive dependencies by submission time) that must ship their own privacy manifest and signature
- [Export compliance documentation for encryption](https://developer.apple.com/help/app-store-connect/reference/app-information/export-compliance-documentation-for-encryption/) — confirms HTTPS/TLS-only apps qualify for the no-additional-documentation exemption; fetched for this spec on 2026-09-24
- [Invite external testers — TestFlight](https://developer.apple.com/help/app-store-connect/test-a-beta-version/invite-external-testers/) — internal-group-first requirement, 10,000-tester cap, 6-builds-per-24h cap, Beta App Review requirement for the first external build; fetched for this spec on 2026-09-24
- `AGENTS.md` — spec/develop/tdd/review/audit workflow this project follows
