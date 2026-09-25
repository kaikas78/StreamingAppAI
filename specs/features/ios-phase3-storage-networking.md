# Feature: iOS Phase 3 — Storage + Networking (Torneopal, YouTube, Local Config/Assets)

## Overview
- **Status:** In Progress — all Track A Swift code drafted (unbuilt) 2026-09-24: `TorneopalModels.swift`/`TorneopalMapper.swift`/`TorneopalClient.swift`, `YouTubeModels.swift`/`YouTubeOAuthClient.swift`/`YouTubeDataApiClient.swift`, and `ConfigModels.swift`/`KeychainConfigStore.swift`/`UserDefaultsConfigStore.swift`/`ConfigurationStore.swift`/`AdvertisementStore.swift`. `CFBundleURLTypes` added to `project.yml` for the OAuth redirect scheme. No unit/integration/E2E tests written yet (that's the tdd phase) and nothing has been built or run — same no-device caveat as Phases 1–2. The Prerequisite `java.time.LocalDate` fix below remains unapplied, awaiting Kari's go-ahead.
- **Created:** 2026-09-24
- **Affected Subsystems:** New iOS app target
  (`ios/FloorballStreamer/Sources/{Torneopal,YouTube,Storage}/`, new in this
  spec). Mirrors Android's `infrastructure/torneopal/`,
  `infrastructure/youtube/`, `infrastructure/storage/`. Touches (read-only
  for this spec — see the Prerequisite note below) `shared/src/commonMain/
  .../domain/port/outbound/{GameDataPort,YouTubeApiPort,ConfigurationPort,
  AssetStoragePort}.kt`, all four already KMP-ready from Phase 0.

## Problem Statement
An iOS build needs three things Phases 1–2 didn't touch at all: live game
data (Torneopal), YouTube broadcast management (OAuth2 + the Data API, so
the operator can pick a scheduled broadcast and have it go live/complete
automatically), and local persistence for settings, secrets, and saved
advertisements. Unlike Phases 1–2, none of this needs a physical device to
build and reason about correctly — no camera, no encoder, no RTMP socket —
so this is a lower-hardware-risk, higher-API-surface phase: the real risk
here is faithfully reproducing Torneopal's and YouTube's actual (and, for
Torneopal, only partially-documented — see Current Behavior) API contracts,
not iPhone-specific behavior.

## Current Behavior (Android, the reference implementation)
- **`TorneopalApiService`/`TorneopalApiAdapter`** (Retrofit + OkHttp,
  read in full for this spec): implements `GameDataPort`. Three real,
  live-tested endpoints — `getMatches` (by `team_id` only; the api_key
  rejects any other filter combination), `getMatch` (by `match_id` — full
  event log, used for both goals and penalties, there being no dedicated
  endpoint for either), `getTeam` (by `team_id` — full roster; rejects
  key-less requests outright via Cloudflare/WAF, confirmed by direct
  testing). Two other endpoints (`games/{gameId}`, `games/{gameId}/score`)
  are still called by `getGameDetail`/parts of the adapter but are NOT
  confirmed real the way the other three are — `getLiveScore`'s own code
  comment documents that the guessed score endpoint doesn't exist and
  routes through `getMatches` instead; `getGameDetail` carries no such
  disclaimer but was never called out as confirmed either. Client-side date
  filtering (Torneopal has no server-side date filter) with a 5-minute
  in-memory cache per `team_id`. `TorneopalMapper.kt` (287 lines) does all
  DTO→domain mapping and has real unit test coverage
  (`TorneopalApiAdapterGoalTest`, `TorneopalApiAdapterRosterTest`,
  `TorneopalMapperTest`).
- **`GoogleAuthService`/`YouTubeDataApiService`/`YouTubeApiAdapter`**
  (Retrofit): implements `YouTubeApiPort`. Standard OAuth2 PKCE flow
  (`buildAuthUrl` → browser → redirect → `exchangeCode`/`refreshToken`),
  YouTube Data API v3 `liveBroadcasts`/`liveStreams` (list + transition to
  `live`/`complete`, with `400 redundantTransition` treated as success).
  **`OAuthStateManager`** bridges the OAuth redirect: Android registers a
  custom URL scheme (`com.example.salibandystreamingapp:/oauth2callback`),
  `MainActivity.onNewIntent()` receives it and hands the auth code to this
  singleton via a `SharedFlow`, which `SettingsViewModel` collects.
- **`DataStoreConfigAdapter`** (350 lines): implements `ConfigurationPort`
  — every app setting (scoreboard colors, roster CSVs, poll intervals,
  camera source, etc.) as `DataStore<Preferences>` keys. Notably, this
  includes the YouTube stream key, Torneopal API key, and OAuth
  access/refresh tokens — all stored as **plain** `DataStore` string
  values, not encrypted. `floorball-streamer-architecture.md` §14 already
  flags this as an open risk ("Store key in Android Keystore, never in
  plain DataStore") that was never acted on.
- **`RoomAssetAdapter`** (43 lines): implements `AssetStoragePort` as a
  thin Room DAO wrapper — trivial CRUD, no business logic of its own.

### Prerequisite finding (flag, don't silently fix): `java.time.LocalDate` in commonMain
`GameDataPort.kt` — a `shared/src/commonMain` file, extracted in Phase 0 —
imports `java.time.LocalDate` for `getGamesForDate(date: LocalDate)`.
`java.time` is JVM-only; it does not exist for Kotlin/Native targets. This
compiles today only because `:shared` has no iOS target yet (that's Track
B). Phase 0's own AC0.1 ("domain layer has zero Android imports") checked
for `android.*` specifically and didn't catch this JVM-only leak — a real
gap in that check, found while researching this spec, not fixed here.
**This must be fixed before Track B can add `iosArm64()`/
`iosSimulatorArm64()` targets** — swap to `kotlinx-datetime`'s
`LocalDate` (a real KMP-compatible type, `toString()` already produces
ISO-8601 `YYYY-MM-DD`), which means: adding the `kotlinx-datetime`
dependency (not currently in `gradle/libs.versions.toml` — confirmed by
reading it), updating `GameDataPort.kt`'s signature, and updating
`TorneopalApiAdapter.kt`'s two call sites (`LocalDate.now()` →
`Clock.System.todayIn(TimeZone.currentSystemDefault())`,
`date.format(DateTimeFormatter.ISO_LOCAL_DATE)` → `date.toString()`).
This is a real, verifiable-without-a-device, low-risk fix — but it changes
a currently-working Android call site and a shared build file, so it's
listed here as a prerequisite for Kari to approve rather than applied
silently the way this session applied Phase 0's build changes (which were
explicitly requested).

## Proposed Change
Two tracks, same split as Phases 1–2 for the same reason: prove the
platform-specific integration works standalone before entangling it with
the (still Track-B-deferred) KMP wiring question.

**Track A — standalone Swift clients (this spec's scope).** Plain Swift,
not yet wired to `:shared`:
- `TorneopalClient` (`URLSession` + `Codable`) — implements only the
  **three confirmed-real** endpoints (`getMatches`, `getMatch`, `getTeam`).
  Deliberately does NOT port `games/{gameId}`/`games/{gameId}/score` — per
  Current Behavior, those were never confirmed real on Android either, so
  reproducing them on iOS would just carry over an existing, undiagnosed
  Android gap rather than fix or avoid it. `getGameDetail`/`getLiveScore`
  equivalents route through `getMatches`, matching what Android's own
  `getLiveScore` already had to do.
- `YouTubeOAuthClient` + `YouTubeDataApiClient` (`URLSession`) — same PKCE
  flow and Data API surface as Android, but the OAuth browser step uses
  `ASWebAuthenticationSession` with a custom URL scheme registered in
  `Info.plist` (`CFBundleURLTypes`), replacing Android's
  Activity-intent/`OAuthStateManager` mechanism — a different but
  equivalent platform primitive, not a behavioral change.
- `KeychainConfigStore` (secrets: YouTube stream key, Torneopal API key,
  OAuth access/refresh tokens) + `UserDefaultsConfigStore` (everything
  else), combined behind one `ConfigurationStore` protocol mirroring
  `ConfigurationPort`'s full surface. **Deliberate improvement over
  Android**, not just a port: secrets go in the iOS Keychain instead of
  plain storage, actually addressing the architecture doc's §14 risk #6 —
  on this platform, at least.
- `AdvertisementStore` — a JSON file in the app's Documents directory
  (array of `Advertisement`, matching `OverlayModels.swift`'s struct from
  Phase 2), mirroring `RoomAssetAdapter`'s trivial CRUD without pulling in
  Core Data or SQLite for something this simple.

**Track B — KMP wiring (separate spec, later, deferred — not started).**
The `ios-support.md` roadmap sketch says Torneopal/YouTube clients
eventually move into `:shared` via Ktor, replacing Retrofit/OkHttp, so
both platforms share one implementation. That is a real, worthwhile goal,
but it means rewriting currently-working, tested, production Android
networking code — a materially bigger and riskier change than anything
Track A does, and it deserves its own spec and migration plan once Track
A has proven the API contracts and OAuth flow work on iOS at all. Doing it
as a side effect of "adding iOS support" would be exactly the kind of
scope-creep this project's spec-driven workflow exists to prevent.

## Acceptance Criteria

### AC3.1: Fetch today's games
**Given** a configured Torneopal `team_id`
**When** `TorneopalClient.upcomingGames()` is called
**Then** it calls the confirmed `getMatches` endpoint, filters client-side
to today's date (device-local, matching Android's `LocalDate.now()`
behavior once the Prerequisite fix lands there too), and returns them
sorted by time — matching `TorneopalApiAdapter.getGamesForDate`'s
behavior, including its 5-minute per-`team_id` cache.
**Status:** 🟡 Drafted, unverified — `TorneopalClient.upcomingGames` calls
`getMatches`, filters by `isoDateFormatter`-formatted today, sorts by time,
and caches per `team_id` for 5 minutes, matching the Kotlin adapter
line-for-line. The Cloudflare/WAF edge-behavior risk noted in Risk
Assessment is unchanged by this port and has never been exercised from a
non-Android client.

### AC3.2: Fetch live score with no dedicated endpoint
**Given** a live game in progress
**When** `TorneopalClient.liveScore(gameId:)` is called
**Then** it calls `getMatches` (bypassing the cache, same as Android) and
picks the matching game out by id — there is no dedicated score endpoint,
confirmed on the Android side by live testing.
**Status:** 🟡 Drafted, unverified — `TorneopalClient.liveScore` bypasses
`matchesCache` via a direct `fetchMatches` call, matching Android's
documented cache-bypass behavior.

### AC3.3: Fetch last goal / last penalty from the event log
**Given** a game with at least one goal and one penalty recorded
**When** `TorneopalClient.lastGoal(gameId:)` / `.lastPenalty(gameId:)` are
called
**Then** both call `getMatch` and scan its event log the same way
`TorneopalApiAdapter`/`TorneopalMapper` do (goal = `"maali"` code + linked
`"syotto"` assist; penalty = the same heuristic penalty-code match) —
ported test-case-for-test-case from `TorneopalMapperTest`.
**Status:** 🟡 Drafted, unverified — `TorneopalMapper.mapGoalEvent`/
`mapPenaltyEvent`/`isPenaltyEvent` ported from `TorneopalMapper.kt`; the
actual `TorneopalMapperTest` test cases have not yet been ported to run
against this Swift code (that's the tdd phase, not done here).

### AC3.4: Fetch team roster
**Given** a configured team
**When** `TorneopalClient.teamRoster(teamId:)` is called
**Then** it calls `getTeam` and unwraps the nested `team.players` shape,
matching the real (not originally assumed) response structure Android's
adapter documents.
**Status:** 🟡 Drafted, unverified — `TorneopalClient.teamRoster` calls
`getTeam` with `roster=current` and unwraps `TeamDetailResponse.team`,
matching the nested-under-`team.players` shape Android's adapter
documents (not the originally-assumed flat shape).

### AC3.5: YouTube OAuth2 PKCE flow completes
**Given** a configured OAuth client ID
**When** the operator starts the connect-to-YouTube flow
**Then** `ASWebAuthenticationSession` opens the real Google consent
screen via `buildAuthUrl`, the redirect is captured via the registered
custom URL scheme, and `exchangeCodeForTokens` yields an access+refresh
token pair stored in `KeychainConfigStore` — not `UserDefaults`.
**Status:** 🟡 Drafted, unverified — this is the one piece of this phase
that is a genuinely different platform mechanism, not a same-behavior
port (see Risk Assessment). `YouTubeOAuthClient.signIn` is written against
real, standard `ASWebAuthenticationSession`/`ASWebAuthenticationPresentationContextProviding`
APIs (high confidence on the API surface itself), but the full round-trip
— real Google consent screen → redirect capture → token exchange — has
never run; there is no device to test it on.

### AC3.6: YouTube broadcasts list and transition correctly
**Given** valid tokens and at least one upcoming scheduled broadcast
**When** `YouTubeDataApiClient.upcomingBroadcasts()` is called, followed by
`transitionToLive`/`transitionToComplete`
**Then** broadcasts are returned with their bound stream key resolved
(including the same "de-duplicate by stream key, keep the oldest
broadcast" logic Android's adapter has), and a `redundantTransition` 400
is treated as success, matching `YouTubeApiAdapter` exactly.
**Status:** 🟡 Drafted, unverified — `YouTubeDataApiClient.getUpcomingBroadcasts`
resolves `boundStreamId`s to stream keys via a batched `liveStreams` call,
then groups by stream key and keeps the oldest `scheduledStartMs` per
group, matching `YouTubeApiAdapter.getUpcomingBroadcasts` exactly.
`transitionBroadcast` treats HTTP 400 with a `redundantTransition` body
substring as success, matching the Kotlin adapter's `HttpException`
handling. Never called against the real API.

### AC3.7: Configuration secrets live in the Keychain, not UserDefaults
**Given** a stream key, Torneopal API key, or OAuth token being saved
**When** `ConfigurationStore.save...` is called for any of those three
**Then** the value is written to `KeychainConfigStore`, never
`UserDefaultsConfigStore` — verified by a unit test asserting which
backing store each `ConfigurationPort`-mirrored method routes through, not
just that the round-trip works.
**Status:** 🟢 Satisfied by construction, unverified — `DefaultConfigurationStore`
routes exactly the 4 secret methods (stream key, Torneopal api key, OAuth
access/refresh tokens) to `KeychainConfigStore` and everything else to
`UserDefaultsConfigStore`; standard, stable platform APIs (`Security`
framework, `UserDefaults`), lower-risk than the Torneopal/YouTube network
code above. The unit test asserting this routing (not just a round-trip)
has not been written yet — that's the tdd phase.

### AC3.8: Advertisements persist across a relaunch
**Given** a saved advertisement
**When** the app is relaunched
**Then** `AdvertisementStore.getAdvertisements()` still returns it —
verified by writing then re-reading the JSON file, not just an in-memory
round-trip.
**Status:** 🟢 Drafted, unverified — `AdvertisementStore` reads/writes a
JSON array to a file in the app's Documents directory via standard
`FileManager`/`Codable`; no test written yet.

## Files to Modify
| File | Change Description |
|------|--------------------|
| `ios/FloorballStreamer/Sources/Torneopal/TorneopalModels.swift` | New — `Codable` DTOs for the three confirmed endpoints' real response shapes (mirrors `torneopal/dto/*.kt`). |
| `ios/FloorballStreamer/Sources/Torneopal/TorneopalClient.swift` | New — `URLSession`-based client implementing `getMatches`/`getMatch`/`getTeam` only; mirrors `TorneopalApiAdapter`'s caching and mapping logic. |
| `ios/FloorballStreamer/Sources/Torneopal/TorneopalMapper.swift` | New — port of `TorneopalMapper.kt`'s goal/penalty/roster/period-length extraction logic. |
| `ios/FloorballStreamer/Sources/YouTube/YouTubeModels.swift` | New — `Codable` DTOs mirroring `youtube/dto/YouTubeApiDtos.kt`. |
| `ios/FloorballStreamer/Sources/YouTube/YouTubeOAuthClient.swift` | New — PKCE flow via `ASWebAuthenticationSession`, mirrors `YouTubeApiAdapter`'s auth-URL/token-exchange logic and `OAuthStateManager`'s verifier/challenge generation. |
| `ios/FloorballStreamer/Sources/YouTube/YouTubeDataApiClient.swift` | New — broadcasts list/transition, mirrors `YouTubeApiAdapter`'s remaining methods including the stream-key de-duplication logic. |
| `ios/FloorballStreamer/Sources/Storage/KeychainConfigStore.swift` | New — Keychain-backed storage for the four secret values only. |
| `ios/FloorballStreamer/Sources/Storage/UserDefaultsConfigStore.swift` | New — `UserDefaults`-backed storage for every other `ConfigurationPort`-mirrored setting. |
| `ios/FloorballStreamer/Sources/Storage/ConfigurationStore.swift` | New — protocol mirroring `ConfigurationPort`'s full surface, combining the two stores above. |
| `ios/FloorballStreamer/Sources/Storage/AdvertisementStore.swift` | New — JSON-file-backed CRUD, mirrors `RoomAssetAdapter`. |
| `ios/FloorballStreamer.xcodeproj`'s `Info.plist` (via `project.yml`) | Done — `CFBundleURLTypes`/`CFBundleURLSchemes: [com.example.salibandystreamingapp.ios]` added to `project.yml`'s `info.properties` block, matching `YouTubeOAuthClient.redirectScheme`. Not yet run through `xcodegen generate` (no device to run it on). |
| `specs/features/ios-phase3-storage-networking.md` | This file — update status as ACs are met. |
| *(Prerequisite, needs Kari's go-ahead, not done in this spec)* `shared/build.gradle.kts`, `gradle/libs.versions.toml`, `.../domain/port/outbound/GameDataPort.kt`, `.../infrastructure/torneopal/TorneopalApiAdapter.kt` | Swap `java.time.LocalDate` for `kotlinx-datetime`'s, so Track B can eventually add iOS targets without a commonMain compile failure. |

## Risk Assessment
- **What could break:** nothing in the existing Android app or in Phases
  1–2's Swift code — purely additive, new files. The one change that
  *would* touch working Android code (the `LocalDate` prerequisite fix) is
  called out separately and not bundled into this spec's own scope.
- **Real risk:** Torneopal's Cloudflare/WAF edge behavior (documented in
  `TorneopalApiAdapter`'s own comments — it hard-blocks key-less `getTeam`
  requests, not just unauthorized ones) is server-side infrastructure and
  should behave identically regardless of client OS, but this has never
  been tested from a non-Android HTTP client — first real API call from
  iOS is the point to watch for a surprise here, not assume none exists.
- **Real risk:** the OAuth redirect mechanism is genuinely different
  (`ASWebAuthenticationSession` + `Info.plist` URL scheme vs. Android's
  Activity intent) — this is the one piece of this spec that isn't a
  same-behavior port to a different API, and deserves its own careful
  device test once available.
- **Rollback plan:** delete the three new `Sources/` subdirectories;
  nothing else is touched. The prerequisite `LocalDate` fix, if approved
  and applied separately, rolls back with a normal revert like any other
  Android change.
- **Dependencies:** a configured Torneopal `team_id` + api_key and a
  Google Cloud OAuth2 client ID (Desktop-app type) to test against real
  services — same credentials Android already uses, reusable for iOS
  testing without provisioning anything new.

## Testing Strategy

### Unit Tests
| Function | Test Case | Given | When | Then | Mocks |
|----------|-----------|-------|------|------|-------|
| `TorneopalMapper.mapGoalEvent` | happy path + no assist | ported test-case-for-test-case from `TorneopalMapperTest`/`TorneopalApiAdapterGoalTest` | mapper called | same output shape as the Kotlin tests assert | none — pure mapping |
| `TorneopalClient.upcomingGames` | cache hit vs. miss | a prior fetch within 5 minutes vs. one older | `upcomingGames()` called again | no second network call within the cache window, a real one after it expires | mock `URLProtocol` |
| `YouTubeOAuthClient` PKCE | verifier/challenge generation | — | `generateCodeVerifier()`/`buildCodeChallenge` called | challenge is the correct base64url-no-padding SHA-256 of the verifier, matching `OAuthStateManager`'s Kotlin output for a fixed test verifier | none |
| `YouTubeDataApiClient.upcomingBroadcasts` | stream-key de-duplication | two broadcasts sharing one stream key, different `scheduledStartMs` | `upcomingBroadcasts()` called | only the older broadcast is returned | mock `URLProtocol` |
| `ConfigurationStore` | secret routing | any of the 4 secret setters called | inspect which backing store received the write | `KeychainConfigStore` got it, `UserDefaultsConfigStore` did not (see AC3.7) | fake `KeychainConfigStore`/`UserDefaultsConfigStore` |
| `AdvertisementStore` | persistence round-trip | an ad saved, store re-instantiated (simulating relaunch) | `getAdvertisements()` called | the ad is still returned | real file I/O against a temp directory |

### Integration Tests
| Scenario | Method | Input | Expected Output | Status Code |
|----------|--------|-------|----------------|-------------|
| Real Torneopal call | `getMatches` | a real `team_id` | actual match list, matching what the Android app already shows for the same team | 200 |
| Real YouTube token exchange | `POST /token` | a real auth code from a completed consent flow | valid access+refresh token pair | 200 |

### E2E Tests (manual — no device farm available)
| User Journey | Steps | Expected Outcome |
|-------------|-------|-----------------|
| Connect YouTube account | 1. Tap "Connect YouTube" 2. Complete Google consent in the system browser sheet 3. Return to the app | Tokens stored in Keychain, upcoming broadcasts list populates |
| Live game data during a real match | 1. Configure a real `team_id` 2. Open the app during a live game | Score, last goal, and last penalty match what Torneopal's own live results page shows |

### Coverage Target
- Unit tests: `TorneopalMapper`'s coverage should match its Kotlin
  counterpart's test count, not just "some tests exist" — the whole point
  of a from-scratch port is not silently dropping an edge case the
  original test suite already caught once (e.g. the assist-linking logic,
  the heuristic penalty-code match).
- E2E: both manual scenarios are mandatory before AC3.5/AC3.6 are marked
  met — OAuth and live Torneopal data cannot be meaningfully faked.

### Test Data
- A disposable/test Google Cloud OAuth2 client ID, distinct from any
  production one, if Kari has one — otherwise the existing Android one is
  reusable since this is the same Google Cloud project.
- The same Torneopal `team_id`/api_key Android already uses.

## Related Documentation
- `specs/features/ios-support.md` — the parent spec; this is its Phase 3
- `specs/features/ios-phase1-camera-encoder-rtmp.md`,
  `specs/features/ios-phase2-overlay-compositor.md` — the Track A/Track B
  split pattern this spec follows
- `floorball-streamer-architecture.md` §14 (Open Questions & Risks,
  specifically risk #6 on secret storage and #1/#7 on Torneopal API
  documentation/rate limits)
- `app/src/main/java/.../infrastructure/torneopal/{TorneopalApiService,
  TorneopalApiAdapter,TorneopalMapper}.kt`,
  `app/src/test/.../infrastructure/torneopal/*Test.kt` — read in full for
  this spec
- `app/src/main/java/.../infrastructure/youtube/{GoogleAuthService,
  YouTubeDataApiService,YouTubeApiAdapter,OAuthStateManager}.kt` — read in
  full for this spec
- `app/src/main/java/.../infrastructure/storage/{DataStoreConfigAdapter,
  RoomAssetAdapter}.kt` — read for this spec
- `shared/src/commonMain/kotlin/.../domain/port/outbound/{GameDataPort,
  YouTubeApiPort,ConfigurationPort,AssetStoragePort}.kt` — the ports this
  spec's Swift code mirrors (not yet implements formally — that's Track B)
- `gradle/libs.versions.toml` — confirmed no `ktor`/`kotlinx-datetime`
  dependency exists yet (checked for this spec's Prerequisite note)
- `AGENTS.md` — spec/develop/tdd/review/audit workflow
