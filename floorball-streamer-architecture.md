# Floorball Game Streamer — Architectural Design

**Platform:** Android (Kotlin, Phase 1) · iOS (future Phase 2)
**Streaming target:** YouTube Live (RTMP)
**Architecture pattern:** Hexagonal (Ports & Adapters)
**Development methodology:** Test-Driven Development (TDD)
**Date:** 2026-04-03

---

## Table of Contents

1. [Vision & Goals](#1-vision--goals)
2. [High-Level Architecture](#2-high-level-architecture)
3. [Domain Model](#3-domain-model)
4. [Ports (Interfaces)](#4-ports-interfaces)
   - 4.1 Inbound Ports (Use Cases)
   - 4.2 Outbound Ports (Infrastructure)
5. [Adapters](#5-adapters)
   - 5.1 Driving Adapters (UI / External Triggers)
   - 5.2 Driven Adapters (Infrastructure)
6. [Module & Package Structure](#6-module--package-structure)
7. [Technology Stack](#7-technology-stack)
8. [Data Flow — Live Streaming Sequence](#8-data-flow--live-streaming-sequence)
9. [Overlay Compositing Pipeline](#9-overlay-compositing-pipeline)
10. [Torneopal Integration](#10-torneopal-integration)
11. [TDD Strategy](#11-tdd-strategy)
12. [Implementation Task Breakdown](#12-implementation-task-breakdown)
13. [Future iOS Extension Points](#13-future-ios-extension-points)
14. [Open Questions & Risks](#14-open-questions--risks)

---

## 1. Vision & Goals

The app allows a single operator to point an Android device at a floorball court and broadcast a professional-looking live stream to YouTube. Key capabilities:

- **Live capture** — record via the device rear camera (or external USB camera in later phase)
- **Real-time overlays** — scoreboard, clock, team names, sponsor advertisements rendered on top of the video
- **Live score sync** — scores are fetched in real time from the [Torneopal](https://www.torneopal.fi) REST API and reflected immediately on the scoreboard overlay
- **YouTube Live delivery** — encoded video stream pushed via RTMP to YouTube Live
- **Offline-resilient** — temporary network loss should queue and recover gracefully
- **Extensible** — adding new overlay types, new score providers, or a new streaming target (e.g. Twitch) must not require changes to domain logic

---

## 2. High-Level Architecture

The application follows the **Hexagonal Architecture** (also called Ports & Adapters), coined by Alistair Cockburn. The key principle is:

> The domain core has zero dependencies on frameworks, libraries, or I/O. Everything external is reached through well-defined interfaces (ports), and the wiring is done by adapters.

```
╔══════════════════════════════════════════════════════════════════╗
║                     DRIVING SIDE (Primary)                       ║
║  ┌────────────────┐  ┌──────────────────┐  ┌──────────────────┐ ║
║  │  Compose UI    │  │  StreamingVM     │  │  GameSelectionVM │ ║
║  │  (Screens)     │  │  (ViewModel)     │  │  (ViewModel)     │ ║
║  └───────┬────────┘  └────────┬─────────┘  └────────┬─────────┘ ║
╚══════════│══════════════════════│═══════════════════════│═════════╝
           │                    │                       │
           │      Inbound Ports (Use Case Interfaces)   │
╔══════════▼════════════════════▼═══════════════════════▼═════════╗
║                         APPLICATION CORE                         ║
║                                                                  ║
║   ┌──────────────────────────────────────────────────────────┐  ║
║   │                     DOMAIN MODEL                          │  ║
║   │  Game · Score · Team · StreamSession · OverlayConfig     │  ║
║   │  Advertisement · Scoreboard · Period · GameTime           │  ║
║   └──────────────────────────────────────────────────────────┘  ║
║                                                                  ║
║   ┌──────────────────────────────────────────────────────────┐  ║
║   │                     USE CASES                             │  ║
║   │  StartStream · StopStream · SyncScore · UpdateScore       │  ║
║   │  SelectGame · ConfigureOverlay · ManageAdvertisements     │  ║
║   └──────────────────────────────────────────────────────────┘  ║
╚══════════════════════════════════════════════════════════════════╝
           │
           │      Outbound Ports (Infrastructure Interfaces)
╔══════════▼══════════════════════════════════════════════════════╗
║                     DRIVEN SIDE (Secondary)                      ║
║                                                                  ║
║  ┌──────────┐ ┌──────────┐ ┌──────────┐ ┌────────┐ ┌────────┐  ║
║  │ Camera2  │ │MediaCodec│ │   RTMP   │ │Torneo- │ │OpenGL  │  ║
║  │ Adapter  │ │ Adapter  │ │ Adapter  │ │pal API │ │Overlay │  ║
║  │          │ │          │ │          │ │Adapter │ │Adapter │  ║
║  └──────────┘ └──────────┘ └──────────┘ └────────┘ └────────┘  ║
║  ┌──────────┐ ┌──────────┐                                       ║
║  │  Room DB │ │DataStore │                                       ║
║  │ Adapter  │ │ Adapter  │                                       ║
║  └──────────┘ └──────────┘                                       ║
╚═════════════════════════════════════════════════════════════════╝
```

---

## 3. Domain Model

All classes in the domain are plain Kotlin data classes / sealed classes with **no Android or library imports**.

### Entities

```kotlin
// Identifies a game in the Torneopal system
data class GameId(val value: String)

data class TeamId(val value: String)

data class Team(
    val id: TeamId,
    val name: String,
    val shortName: String,           // displayed on scoreboard (e.g. "HFT")
    val logoUri: String?             // local URI to cached team logo
)

data class Game(
    val id: GameId,
    val homeTeam: Team,
    val awayTeam: Team,
    val scheduledStart: Long,        // epoch millis
    val venue: String,
    val tournamentName: String
)

data class Score(
    val homeGoals: Int,
    val awayGoals: Int,
    val period: Period,
    val gameTimeSeconds: Int,        // elapsed seconds within current period
    val fetchedAt: Long              // epoch millis of last successful Torneopal fetch
)

sealed class Period {
    object NotStarted : Period()
    data class InProgress(val number: Int) : Period()   // 1, 2, 3 or overtime
    object Intermission : Period()
    object Finished : Period()
}
```

### Streaming Session

```kotlin
data class RtmpTarget(
    val url: String,             // e.g. "rtmp://a.rtmp.youtube.com/live2"
    val streamKey: String
)

sealed class StreamStatus {
    object Idle : StreamStatus()
    object Connecting : StreamStatus()
    object Live : StreamStatus()
    data class Error(val message: String, val retryCount: Int) : StreamStatus()
    object Stopped : StreamStatus()
}

data class StreamSession(
    val id: String,
    val game: Game,
    val target: RtmpTarget,
    val status: StreamStatus,
    val startedAt: Long?,
    val overlayConfig: OverlayConfig
)
```

### Overlay Model

```kotlin
data class OverlayConfig(
    val scoreboardEnabled: Boolean = true,
    val scoreboardPosition: OverlayPosition = OverlayPosition.BOTTOM_LEFT,
    val advertisementsEnabled: Boolean = true,
    val adRotationIntervalSeconds: Int = 30
)

enum class OverlayPosition {
    TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, TOP_CENTER, BOTTOM_CENTER
}

data class Advertisement(
    val id: String,
    val name: String,
    val localImagePath: String,
    val durationSeconds: Int = 30,
    val order: Int
)

data class ScoreboardState(
    val homeTeam: Team,
    val awayTeam: Team,
    val score: Score,
    val currentAdIndex: Int,
    val ads: List<Advertisement>
)
```

---

## 4. Ports (Interfaces)

### 4.1 Inbound Ports — Use Case Interfaces

These are the entry points into the application core. ViewModels talk to these interfaces.

```kotlin
interface StartStreamUseCase {
    suspend fun execute(game: Game, target: RtmpTarget, config: OverlayConfig): Result<StreamSession>
}

interface StopStreamUseCase {
    suspend fun execute(sessionId: String): Result<Unit>
}

interface SyncScoreUseCase {
    /** Starts polling Torneopal at the given interval; emits Score updates */
    fun execute(gameId: GameId, intervalSeconds: Int = 30): Flow<Score>
}

interface UpdateScoreManuallyUseCase {
    /** Operator manual override (e.g. Torneopal is delayed) */
    suspend fun execute(sessionId: String, homeGoals: Int, awayGoals: Int): Result<Unit>
}

interface SelectGameUseCase {
    /** Returns list of today's upcoming / live games from Torneopal */
    suspend fun execute(): Result<List<Game>>
}

interface ConfigureOverlayUseCase {
    suspend fun execute(sessionId: String, config: OverlayConfig): Result<Unit>
}

interface ManageAdvertisementsUseCase {
    suspend fun getAll(): Result<List<Advertisement>>
    suspend fun add(ad: Advertisement): Result<Unit>
    suspend fun remove(adId: String): Result<Unit>
    suspend fun reorder(adIds: List<String>): Result<Unit>
}
```

### 4.2 Outbound Ports — Infrastructure Interfaces

The domain core calls these; infrastructure adapters implement them.

```kotlin
/** Controls the device camera — driven by the streaming pipeline */
interface VideoCapturePort {
    fun startPreview(surface: Surface)
    fun stopPreview()
    val frames: Flow<VideoFrame>          // raw YUV or Surface-backed frames
    val availableResolutions: List<VideoResolution>
    fun setResolution(resolution: VideoResolution)
}

/** Encodes raw video + audio frames to H.264/AAC */
interface VideoEncoderPort {
    fun configure(config: EncoderConfig)
    fun start()
    fun stop()
    fun queueFrame(frame: VideoFrame)
    val encodedPackets: Flow<EncodedPacket>
}

/** Publishes an RTMP stream */
interface StreamPublisherPort {
    suspend fun connect(target: RtmpTarget): Result<Unit>
    suspend fun disconnect()
    fun publish(packet: EncodedPacket)
    val connectionStatus: Flow<StreamStatus>
}

/** Fetches game data and live scores from Torneopal */
interface GameDataPort {
    suspend fun getUpcomingGames(): Result<List<Game>>
    suspend fun getLiveScore(gameId: GameId): Result<Score>
    suspend fun getGameDetail(gameId: GameId): Result<Game>
}

/** Renders overlay layers onto a video surface */
interface OverlayRendererPort {
    fun initialize(outputSurface: Surface, width: Int, height: Int)
    fun updateScoreboard(state: ScoreboardState)
    fun updateAdvertisement(ad: Advertisement?)
    fun renderFrame(inputTexture: Int)    // OpenGL texture id
    fun release()
}

/** Persists advertisement assets */
interface AssetStoragePort {
    suspend fun saveAdvertisement(ad: Advertisement): Result<Unit>
    suspend fun getAdvertisements(): Result<List<Advertisement>>
    suspend fun deleteAdvertisement(adId: String): Result<Unit>
}

/** Persists app-level configuration */
interface ConfigurationPort {
    suspend fun getDefaultOverlayConfig(): OverlayConfig
    suspend fun saveDefaultOverlayConfig(config: OverlayConfig)
    suspend fun getYouTubeStreamKey(): String?
    suspend fun saveYouTubeStreamKey(key: String)
    suspend fun getTorneopalApiKey(): String?
    suspend fun saveTorneopalApiKey(key: String)
}
```

---

## 5. Adapters

### 5.1 Driving Adapters (UI)

| Class | Responsibility |
|---|---|
| `StreamingScreen` (Compose) | Camera preview + streaming controls + scoreboard preview |
| `GameSelectionScreen` (Compose) | Browse/filter Torneopal games |
| `OverlaySettingsScreen` (Compose) | Position, style, and ad management |
| `SettingsScreen` (Compose) | YouTube stream key, API credentials |
| `StreamingViewModel` | Bridges UI state to `StartStreamUseCase`, `StopStreamUseCase`, `SyncScoreUseCase`, `UpdateScoreManuallyUseCase` |
| `GameSelectionViewModel` | Bridges UI to `SelectGameUseCase` |
| `OverlaySettingsViewModel` | Bridges UI to `ConfigureOverlayUseCase`, `ManageAdvertisementsUseCase` |

### 5.2 Driven Adapters (Infrastructure)

| Adapter | Implements | Technology |
|---|---|---|
| `Camera2Adapter` | `VideoCapturePort` | Android Camera2 API |
| `MediaCodecAdapter` | `VideoEncoderPort` | Android MediaCodec (H.264 HW encoder) |
| `RtmpStreamAdapter` | `StreamPublisherPort` | `rtmp-rtsp-stream-client-java` library |
| `TorneopalApiAdapter` | `GameDataPort` | Retrofit2 + OkHttp3 + Kotlin serialization |
| `OpenGlOverlayAdapter` | `OverlayRendererPort` | OpenGL ES 2.0, `GLSurfaceView`, `SurfaceTexture` |
| `RoomAssetAdapter` | `AssetStoragePort` | Room Database |
| `DataStoreConfigAdapter` | `ConfigurationPort` | Jetpack DataStore (Proto) |

---

## 6. Module & Package Structure

```
app/
├── domain/                             ← Pure Kotlin, no Android deps
│   ├── model/
│   │   ├── Game.kt
│   │   ├── Score.kt
│   │   ├── Team.kt
│   │   ├── Period.kt
│   │   ├── StreamSession.kt
│   │   ├── OverlayConfig.kt
│   │   └── Advertisement.kt
│   ├── port/
│   │   ├── inbound/                    ← Use case interfaces
│   │   │   ├── StartStreamUseCase.kt
│   │   │   ├── StopStreamUseCase.kt
│   │   │   ├── SyncScoreUseCase.kt
│   │   │   ├── UpdateScoreManuallyUseCase.kt
│   │   │   ├── SelectGameUseCase.kt
│   │   │   ├── ConfigureOverlayUseCase.kt
│   │   │   └── ManageAdvertisementsUseCase.kt
│   │   └── outbound/                   ← Infrastructure interfaces
│   │       ├── VideoCapturePort.kt
│   │       ├── VideoEncoderPort.kt
│   │       ├── StreamPublisherPort.kt
│   │       ├── GameDataPort.kt
│   │       ├── OverlayRendererPort.kt
│   │       ├── AssetStoragePort.kt
│   │       └── ConfigurationPort.kt
│   └── usecase/                        ← Use case implementations
│       ├── StartStreamUseCaseImpl.kt
│       ├── StopStreamUseCaseImpl.kt
│       ├── SyncScoreUseCaseImpl.kt
│       ├── UpdateScoreManuallyUseCaseImpl.kt
│       ├── SelectGameUseCaseImpl.kt
│       ├── ConfigureOverlayUseCaseImpl.kt
│       └── ManageAdvertisementsUseCaseImpl.kt
│
├── infrastructure/                     ← Android-specific adapters
│   ├── camera/
│   │   ├── Camera2Adapter.kt
│   │   └── VideoResolutionMapper.kt
│   ├── encoder/
│   │   ├── MediaCodecAdapter.kt
│   │   └── EncoderConfig.kt
│   ├── streaming/
│   │   ├── RtmpStreamAdapter.kt
│   │   └── ReconnectionPolicy.kt
│   ├── torneopal/
│   │   ├── TorneopalApiAdapter.kt
│   │   ├── TorneopalApiService.kt      ← Retrofit interface
│   │   ├── dto/                        ← API response DTOs
│   │   └── TorneopalMapper.kt          ← DTO → Domain mapping
│   ├── overlay/
│   │   ├── OpenGlOverlayAdapter.kt
│   │   ├── ScoreboardRenderer.kt
│   │   ├── AdRenderer.kt
│   │   └── shaders/
│   │       ├── vertex_shader.glsl
│   │       └── fragment_shader.glsl
│   ├── storage/
│   │   ├── RoomAssetAdapter.kt
│   │   ├── db/
│   │   │   ├── AppDatabase.kt
│   │   │   └── AdvertisementEntity.kt
│   │   └── DataStoreConfigAdapter.kt
│   └── di/                             ← Hilt modules
│       ├── DomainModule.kt
│       ├── InfrastructureModule.kt
│       └── NetworkModule.kt
│
├── presentation/
│   ├── streaming/
│   │   ├── StreamingScreen.kt
│   │   ├── StreamingViewModel.kt
│   │   └── StreamingUiState.kt
│   ├── gameselection/
│   │   ├── GameSelectionScreen.kt
│   │   ├── GameSelectionViewModel.kt
│   │   └── GameSelectionUiState.kt
│   ├── overlaysettings/
│   │   ├── OverlaySettingsScreen.kt
│   │   ├── OverlaySettingsViewModel.kt
│   │   └── OverlaySettingsUiState.kt
│   └── settings/
│       ├── SettingsScreen.kt
│       └── SettingsViewModel.kt
│
└── MainActivity.kt
```

---

## 7. Technology Stack

| Concern | Technology | Rationale |
|---|---|---|
| Language | Kotlin 2.x | Best-in-class Android language, coroutine-native |
| UI | Jetpack Compose | Declarative, testable, modern Android standard |
| DI | Hilt (Dagger) | Google-recommended, compile-time safe |
| Async | Coroutines + Flow | First-class Kotlin async; Flow suits streaming data |
| Camera | Camera2 API | Low-level access required for SurfaceTexture/MediaCodec pipeline |
| Video encoding | MediaCodec | Hardware H.264/H.265 encoder, lowest latency |
| RTMP streaming | `rtmp-rtsp-stream-client-java` | Proven Android RTMP library |
| Overlay rendering | OpenGL ES 2.0 | GPU-accelerated compositing, no frame copy overhead |
| HTTP client | Retrofit2 + OkHttp3 | Standard; supports interceptors for auth/logging |
| JSON | Kotlin Serialization | Coroutine-compatible, no reflection overhead |
| Local DB | Room | Type-safe, Flow-compatible, integrates with Hilt |
| Config storage | Jetpack DataStore (Proto) | Type-safe preferences, coroutine-native |
| Testing (unit) | JUnit 5 + MockK | Idiomatic Kotlin mocking |
| Testing (Flow) | Turbine | Turbine library by Cash App for Flow assertions |
| Testing (Android) | Robolectric + Espresso | Instrumented & ViewModel testing |
| CI | GitHub Actions | Standard; supports Android emulator tests |
| Code quality | Detekt + ktlint | Enforces architecture rules via custom rules |

---

## 8. Data Flow — Live Streaming Sequence

```
User presses "Go Live"
        │
        ▼
StreamingViewModel.startStream()
        │
        ▼
StartStreamUseCaseImpl
  ├── calls ConfigurationPort.getYouTubeStreamKey()
  ├── calls VideoCapturePort.startPreview(encoderInputSurface)
  ├── calls VideoEncoderPort.configure(EncoderConfig) + .start()
  ├── calls OverlayRendererPort.initialize(encoderInputSurface)
  ├── calls StreamPublisherPort.connect(RtmpTarget)
  └── returns StreamSession (Connecting → Live)
        │
        ▼
SyncScoreUseCaseImpl starts polling loop (Flow)
  └── every N seconds:
        ├── GameDataPort.getLiveScore(gameId)
        ├── emits Score
        └── OverlayRendererPort.updateScoreboard(newState)
        │
        ▼
Video pipeline (continuous):
  Camera2Adapter
    └── produces VideoFrame via SurfaceTexture
          │
          ▼
  OpenGlOverlayAdapter.renderFrame()
    ├── renders video texture
    ├── draws ScoreboardRenderer on top
    └── draws AdRenderer on top (rotates every N seconds)
          │
          ▼
  MediaCodecAdapter
    └── encodes composited frame → EncodedPacket
          │
          ▼
  RtmpStreamAdapter.publish(packet)
    └── sends to YouTube Live endpoint
```

---

## 9. Overlay Compositing Pipeline

The overlay system uses an **OpenGL ES 2.0 pipeline** to avoid CPU-side frame copies:

```
Camera2 → SurfaceTexture (OES texture) → GL program
                                              ├── video quad (full screen)
                                              ├── scoreboard quad (positioned)
                                              │     └── drawn from Bitmap → GL texture
                                              └── advertisement quad (positioned)
                                                    └── drawn from Bitmap → GL texture
                                                          │
                                              Output Surface (connected to MediaCodec)
```

**Scoreboard Bitmap** is rendered using Android `Canvas` API into a `Bitmap`, then uploaded to an OpenGL texture whenever the score changes. This keeps GPU work minimal — the texture is only updated on score events, not every frame.

**Advertisement Bitmap** is pre-loaded on app start, rotated by a timer driven by the use case layer.

---

## 10. Torneopal Integration

### Base URL
```
https://www.torneopal.fi/taso/rest/
```

### Authentication
Torneopal uses an API key passed as a query parameter or header (confirm with Torneopal docs). The `TorneopalApiAdapter` wraps this in an OkHttp `Interceptor`:

```kotlin
class TorneopalAuthInterceptor(private val configPort: ConfigurationPort) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val apiKey = runBlocking { configPort.getTorneopalApiKey() }
        val newRequest = chain.request().newBuilder()
            .addHeader("X-Api-Key", apiKey ?: "")
            .build()
        return chain.proceed(newRequest)
    }
}
```

### Key API Endpoints (to be confirmed against Torneopal docs)

| Endpoint | Purpose |
|---|---|
| `GET /games?date=TODAY` | List today's games for game selection |
| `GET /games/{gameId}` | Full game detail including team info |
| `GET /games/{gameId}/score` | Live score, period, game time |

### Score Polling Strategy

The `SyncScoreUseCaseImpl` uses a `Flow`-based polling loop:

```kotlin
override fun execute(gameId: GameId, intervalSeconds: Int): Flow<Score> = flow {
    while (currentCoroutineContext().isActive) {
        gameDataPort.getLiveScore(gameId)
            .onSuccess { emit(it) }
            .onFailure { /* log, do not crash — game may be in intermission */ }
        delay(intervalSeconds * 1000L)
    }
}
```

If Torneopal supports WebSocket or Server-Sent Events in the future, only the `TorneopalApiAdapter` needs to change — the domain and use case code remains identical.

---

## 11. TDD Strategy

### Principles

1. **Red → Green → Refactor** for every feature
2. Domain and use case layers must reach **100% unit test coverage**
3. Infrastructure adapters have **integration tests** (or instrumented tests where Android APIs are required)
4. ViewModels have **unit tests** using `TestCoroutineDispatcher` and fake use case implementations
5. UI has **smoke tests** using Compose UI testing

### Test Layers

```
┌─────────────────────────────────────────────────────┐
│  UI Tests (Compose)          — happy path flows      │  ← slowest
├─────────────────────────────────────────────────────┤
│  ViewModel Tests (JUnit5)    — state machine logic   │
├─────────────────────────────────────────────────────┤
│  Use Case Tests (JUnit5)     — core business rules   │
├─────────────────────────────────────────────────────┤
│  Domain Model Tests (JUnit5) — value objects, logic  │  ← fastest
└─────────────────────────────────────────────────────┘
```

### Example: SyncScoreUseCase test (using Turbine)

```kotlin
@Test
fun `should emit updated score every polling interval`() = runTest {
    val fakeGameDataPort = FakeGameDataPort()
    fakeGameDataPort.stubbedScore = Score(homeGoals = 0, awayGoals = 1, ...)
    val useCase = SyncScoreUseCaseImpl(fakeGameDataPort)

    useCase.execute(GameId("123"), intervalSeconds = 1).test {
        val first = awaitItem()
        assertEquals(0, first.homeGoals)
        assertEquals(1, first.awayGoals)

        fakeGameDataPort.stubbedScore = Score(homeGoals = 1, awayGoals = 1, ...)
        val second = awaitItem()
        assertEquals(1, second.homeGoals)
        cancelAndIgnoreRemainingEvents()
    }
}
```

### Fake vs Mock

- **Domain tests:** Use **fake implementations** of ports (hand-written stubs) — no mocking framework needed
- **ViewModel tests:** Use **MockK** to mock use case interfaces
- **Adapter tests:** Use real implementations against in-memory/emulated systems where possible

---

## 12. Implementation Task Breakdown

Each task follows the TDD cycle: write failing test → implement → refactor. Tasks are ordered by dependency.

---

### Phase 1 — Domain Foundation

#### Task 1.1 — Domain Model
**Goal:** Define all domain data classes.
**Files:** `domain/model/*.kt`
**Tests:** Property-based tests for `Period` sealed class transitions, `Score` validity.
**Acceptance criteria:** All model classes compile with no Android imports; unit tests pass.

#### Task 1.2 — Outbound Port Interfaces
**Goal:** Define all 7 outbound port interfaces as pure Kotlin interfaces.
**Files:** `domain/port/outbound/*.kt`
**Tests:** Interface contracts verified via fake implementations in test sources.

#### Task 1.3 — Inbound Port Interfaces (Use Case Contracts)
**Goal:** Define all 7 use case interfaces.
**Files:** `domain/port/inbound/*.kt`
**Tests:** N/A — interfaces only; tested implicitly by use case implementation tests.

#### Task 1.4 — SelectGameUseCase (TDD)
**Goal:** Implement game listing, wrapping `GameDataPort.getUpcomingGames()`.
**Tests first:**
- Returns mapped game list on success
- Returns `Result.failure` on port error
- Filters out already-finished games

#### Task 1.5 — SyncScoreUseCase (TDD)
**Goal:** Implement polling loop that emits `Score` from `GameDataPort`.
**Tests first:**
- Emits score on first poll
- Continues emitting on subsequent polls
- Does not cancel on single fetch error
- Cancels cleanly when Flow collector cancels

#### Task 1.6 — StartStreamUseCase (TDD)
**Goal:** Orchestrate camera start, encoder start, overlay init, RTMP connect.
**Tests first:**
- Returns `StreamSession` with status `Connecting` → `Live`
- Returns `Result.failure` if RTMP connect fails
- Calls ports in correct order

#### Task 1.7 — StopStreamUseCase (TDD)
**Goal:** Gracefully stop all ports.
**Tests first:**
- Calls `StreamPublisherPort.disconnect()`, `VideoEncoderPort.stop()`, `VideoCapturePort.stopPreview()`
- Updates session status to `Stopped`

#### Task 1.8 — UpdateScoreManuallyUseCase (TDD)
**Goal:** Allow operator to override score on the overlay.
**Tests first:**
- Updates `ScoreboardState` with new goals
- Calls `OverlayRendererPort.updateScoreboard()`

#### Task 1.9 — ConfigureOverlayUseCase (TDD)
**Goal:** Update overlay config for an active or future session.
**Tests first:**
- Persists config via `ConfigurationPort`
- Applies changes to running session via `OverlayRendererPort`

#### Task 1.10 — ManageAdvertisementsUseCase (TDD)
**Goal:** CRUD for advertisement assets.
**Tests first:**
- Add, list, remove, reorder advertisements via `AssetStoragePort`
- Reorder respects order field

---

### Phase 2 — Infrastructure: Camera & Encoding

#### Task 2.1 — Camera2Adapter
**Goal:** Implement `VideoCapturePort` using Camera2.
**Tests:** Instrumented test — open camera, verify frame flow emits frames, close.
**Key implementation notes:**
- Open `CameraDevice` with `ImageReader` or `SurfaceTexture`
- Expose `Flow<VideoFrame>` using `callbackFlow`

#### Task 2.2 — MediaCodecAdapter
**Goal:** Implement `VideoEncoderPort` with hardware H.264 encoder.
**Tests:** Instrumented test — feed synthetic frames, verify encoded packets flow.
**Key implementation notes:**
- Configure `MediaFormat` for H.264: 1080p @ 4 Mbps, B-frames disabled (low latency)
- Use `MediaCodec.CONFIGURE_FLAG_ENCODE`
- Expose `Flow<EncodedPacket>` via `callbackFlow`

#### Task 2.3 — OpenGlOverlayAdapter (Skeleton)
**Goal:** Create GL context, render video texture pass-through (no overlay yet).
**Tests:** Instrumented test — verify output surface receives rendered frames.

#### Task 2.4 — Scoreboard Renderer
**Goal:** Implement `ScoreboardRenderer` that draws scoreboard `Bitmap` via Canvas and uploads to GL texture.
**Tests:** Unit test Canvas drawing output (verify pixel region using `Bitmap.getPixel`)

#### Task 2.5 — Advertisement Renderer
**Goal:** Implement `AdRenderer` — loads ad `Bitmap` from file, renders in GL layer.
**Tests:** Unit test Bitmap loading and rotation logic.

#### Task 2.6 — OpenGlOverlayAdapter (Full)
**Goal:** Combine video, scoreboard, and ad rendering into full pipeline.
**Tests:** Instrumented render test with screenshot comparison.

---

### Phase 3 — Infrastructure: Streaming

#### Task 3.1 — RtmpStreamAdapter
**Goal:** Implement `StreamPublisherPort` using `rtmp-rtsp-stream-client-java`.
**Tests:**
- Unit test: `connectionStatus` Flow emits `Connecting` → `Live`
- Unit test: `disconnect()` triggers status `Stopped`
- Integration test (optional): test against local RTMP server (nginx-rtmp)

#### Task 3.2 — Reconnection Policy
**Goal:** Implement exponential backoff retry logic for RTMP disconnects.
**Tests:**
- Retries up to N times with increasing delay
- Emits `StreamStatus.Error` after max retries

---

### Phase 4 — Infrastructure: Torneopal API

#### Task 4.1 — Torneopal API DTOs & Retrofit Service
**Goal:** Define data transfer objects matching Torneopal REST API responses and the Retrofit service interface.
**Tests:** Unit test DTO deserialization with sample JSON fixtures.

#### Task 4.2 — TorneopalMapper
**Goal:** Map Torneopal DTOs → domain model objects.
**Tests:**
- Full game DTO → `Game` mapping
- Score DTO → `Score` with correct `Period` mapping
- Handles missing/null fields gracefully

#### Task 4.3 — TorneopalApiAdapter
**Goal:** Implement `GameDataPort` using the Retrofit service.
**Tests:**
- Unit tests using MockWebServer (OkHttp MockWebServer)
- Returns correct `Result.success` on 200
- Returns `Result.failure` on 4xx/5xx
- Auth header is added by interceptor

---

### Phase 5 — Infrastructure: Storage

#### Task 5.1 — Room Database — Advertisements
**Goal:** `AppDatabase`, `AdvertisementEntity`, `AdvertisementDao`.
**Tests:** Unit test using in-memory Room database.

#### Task 5.2 — RoomAssetAdapter
**Goal:** Implement `AssetStoragePort` wrapping the DAO.
**Tests:** Same in-memory Room tests.

#### Task 5.3 — DataStoreConfigAdapter
**Goal:** Implement `ConfigurationPort` using DataStore Proto.
**Tests:** Unit test with in-process DataStore using `TestDataStore`.

---

### Phase 6 — Dependency Injection

#### Task 6.1 — Hilt DI Modules
**Goal:** Wire all ports → adapters and use case interfaces → implementations via Hilt.
**Files:** `infrastructure/di/*.kt`
**Tests:** Build test — Hilt component graph compiles without missing bindings.

---

### Phase 7 — Presentation Layer

#### Task 7.1 — StreamingViewModel (TDD)
**Goal:** Expose `StreamingUiState` driven by use cases.
**Tests:**
- Initial state is `Idle`
- Pressing start transitions to `Connecting` then `Live`
- Score updates reflected in state
- Error state on RTMP failure

#### Task 7.2 — GameSelectionViewModel (TDD)
**Goal:** Load and expose game list from `SelectGameUseCase`.
**Tests:**
- Loading state shown while fetching
- Error state on failure
- Game list populated on success

#### Task 7.3 — OverlaySettingsViewModel (TDD)
**Goal:** Manage overlay config and advertisement list.

#### Task 7.4 — Game Selection Screen (Compose)
**Goal:** List and filter games; navigate to streaming screen.
**Tests:** Compose UI test — list renders, item click triggers navigation.

#### Task 7.5 — Streaming Screen (Compose)
**Goal:** Camera preview, start/stop button, live score display, stream status indicator.
**Tests:** Compose UI test — buttons trigger correct ViewModel calls.

#### Task 7.6 — Overlay Settings Screen (Compose)
**Goal:** Position picker, ad management (add/remove/reorder).

#### Task 7.7 — Settings Screen (Compose)
**Goal:** YouTube stream key entry, Torneopal API key entry.

---

### Phase 8 — Quality & Resilience

#### Task 8.1 — Background streaming resilience
**Goal:** Keep stream alive when app moves to background using a `ForegroundService`.
**Tests:** Instrumented test — simulate background, verify stream continues.

#### Task 8.2 — Network change handling
**Goal:** Reconnect RTMP stream on network switch (WiFi → LTE).
**Tests:** Unit test reconnection policy with simulated network events.

#### Task 8.3 — Detekt architecture rules
**Goal:** Add custom Detekt rules preventing domain from importing Android classes.
**Tests:** Detekt rule test — domain class with Android import fails lint.

#### Task 8.4 — CI Pipeline (GitHub Actions)
**Goal:** Automated: unit tests, lint, instrumented tests on emulator, build APK.

---

### Phase 9 — YouTube OAuth (Optional Enhancement)

#### Task 9.1 — YouTube Data API integration
**Goal:** Allow operator to browse their YouTube Live streams and select a stream key without manual copy-paste.
**Notes:** Requires Google Sign-In + YouTube Data API v3. Out of scope for MVP.

---

## 13. Future iOS Extension Points

The hexagonal architecture is explicitly designed to support iOS. The domain layer (`domain/`) is **pure Kotlin Multiplatform (KMP) compatible** — it contains no Android imports.

To add iOS:
1. Move `domain/` into a **Kotlin Multiplatform shared module**
2. Write Swift/SwiftUI adapters implementing the same port interfaces (via `expect`/`actual` or Swift protocols)
3. Replace Android adapters: Camera → AVFoundation, MediaCodec → VideoToolbox, RTMP → same library or HaishinKit
4. Use cases and domain logic are **reused as-is**

---

## 14. Open Questions & Risks

| # | Question / Risk | Mitigation |
|---|---|---|
| 1 | Torneopal REST API documentation & rate limits not confirmed | Request API docs from Torneopal early; implement exponential backoff |
| 2 | RTMP latency may be 5–30s on YouTube | Expected and acceptable for live sports; document for users |
| 3 | OpenGL overlay adds complexity; alternative: Canvas-on-Surface | Start with OpenGL; fall back to Canvas if latency issues arise |
| 4 | Device-specific camera quirks (Samsung, Xiaomi) | Test on multiple devices; add device-specific workarounds in `Camera2Adapter` |
| 5 | Battery and thermal throttling during long games | Monitor CPU/GPU usage; offer "performance mode" with lower bitrate |
| 6 | YouTube Live stream key security (hardcoded in settings) | Store key in Android Keystore, never in plain DataStore |
| 7 | Torneopal score update frequency unknown | Implement configurable polling interval (default 15–30s) |
| 8 | `rtmp-rtsp-stream-client-java` maintenance status | Evaluate alternatives (e.g. custom ExoPlayer extension, SRT protocol) |

---

*Document version 1.0 — ready for implementation agent handoff*
