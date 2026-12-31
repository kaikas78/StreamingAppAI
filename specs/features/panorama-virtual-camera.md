# Feature: Two-Phone Panorama with AI-Driven Virtual Camera

## Overview
- **Status:** In Progress (Phase A code written 2026-12-15, unbuilt / unrun)
- **Created:** 2026-12-15
- **Project:** StreamingAppAI (fork of StreamingApp)
- **Affected Subsystems:** overlay compositor (`infrastructure/overlay`), camera capture
  (`infrastructure/camera`), new `infrastructure/remotecamera`, new `infrastructure/ai`,
  new `domain/panorama` (shared), streaming screen (`presentation/streaming`), new
  `presentation/panorama`, new `presentation/cameraphone`.

## Problem Statement
A single phone can't cover a whole floorball court in enough detail, and nobody wants
to pan a camera for a full game. Kari wants two phones on **one tripod** at the
centre line: one aimed at the home half, one at the away half. The app should stitch
both views into a single seamless panorama. A virtual camera (a moving crop window)
then follows the play automatically, ideally the ball and whoever has it, and that
crop is what goes to YouTube with the existing scoreboard and banners.

## Current Behavior
`Camera2Adapter` → `OpenGlOverlayAdapter` (one OES texture drawn full-frame, then
scoreboard/ad/goal/penalty/replay quads) → `MediaCodecAdapter` (1080p30 H.264) →
`RtmpStreamAdapter`. See `floorball-streamer-architecture.md`. Only one camera is ever
composited, and framing is fixed (manual zoom only).

## Proposed Change

### Physical setup (assumed by the geometry model)
Both phones are in landscape on one tripod bar, as close together as possible, so they
share almost the same optical centre. They differ mainly by **yaw** (one turned left,
one right), plus small pitch/roll errors. Because of that, the two views are related by
a pure rotation, and a cylindrical panorama needs only a few parameters: horizontal FOV,
yaw separation, and the remote phone's pitch and roll trim. No feature matching or
homography solving is needed at runtime.

### Roles
- **Main phone**: runs the normal streaming app. It films its own half, receives the
  other phone's video over local Wi-Fi, stitches, runs the AI, crops and streams.
- **Camera phone**: runs the new "Camera phone" screen. It only captures, encodes
  H.264 (1080p30, 8 Mbit/s, 1 s GOP) and sends it to the main phone over TCP.

### Phase A — this change (foundation, end-to-end path)
1. **Remote camera link** (`infrastructure/remotecamera`): a small custom TCP protocol
   (`domain/panorama/VideoLinkProtocol.kt`) carrying META (resolution, rotation, FOV),
   CONFIG (SPS/PPS) and VIDEO (Annex-B access units). The main phone listens on port
   47800. The camera phone connects to the IP shown on the main phone and reconnects
   automatically. The receiver can ask the sender for a keyframe (`'K'` byte).
   Using no third-party library keeps it dependency-free and easy to debug.
2. **Panorama compositor mode** (`OpenGlOverlayAdapter`, new `PanoramaCompositorPort`):
   a second OES texture/SurfaceTexture for the decoded remote video, and a stitching
   fragment shader. The shader maps each output pixel to a virtual-camera rect, then to
   panorama coordinates, then to the cylindrical direction of each camera, samples
   both, and feathers the overlap. Overlays are drawn on top exactly as today.
   Every 3rd frame, the full panorama is also rendered into a small FBO
   (1280 px wide) and read back as an `AnalysisFrame` for the AI and the operator's
   mini-map.
3. **AI director** (`presentation/panorama/PanoramaSession.kt` + `domain/panorama/*`):
   - `MotionActivityAnalyzer`: frame-difference "where is the action" profile. Needs
     no model and always works.
   - `ObjectDetectorPort` → `LiteRtYoloDetector`: runs an Ultralytics YOLO
     (v8/11) TFLite model from `app/src/main/assets/models/detector.tflite`, if
     present, with tiling over the wide panorama. Uses classes person/player and
     sports ball/ball from `detector_labels.txt`. With no model file, the detector
     reports `isAvailable = false` and motion-only following is used.
   - `ActionFocusEstimator`: ball, if seen in the last 1 s → otherwise the median of
     on-court players blended with motion → otherwise motion → otherwise hold.
     Also suggests the crop width (tighter around the ball, wider for spread play).
   - `VirtualCameraController`: dead zone, critically damped spring, maximum pan speed
     and clamping, so the crop moves like a calm human operator. Manual tap-to-aim
     overrides auto-follow for 5 s.
4. **Operator UI**: a "PANO" chip on the streaming screen opens a panel with an on/off
   switch (applies at the next stream start), the main phone's IP:port, remote status,
   a live panorama mini-map with the virtual-camera rectangle (tap to aim), an
   auto-follow switch, and calibration sliders (main phone left/right, yaw separation,
   FOV, remote pitch, remote roll). A "Camera phone" button on the game selection
   screen opens the sender screen.

### Later phases (not in this change)
- **Phase B — capture quality and pre-live setup:** 4K capture on both phones (the
  crop currently has only ~1.8× panorama-to-output headroom at 1080p), ultra-wide
  lens selection (zoom < 1.0), a calibration preview before going live (an offscreen
  compositor output), saving calibration presets, remote-feed latency compensation
  (delay the local texture by the measured remote latency), and a remote battery and
  temperature display.
- **Phase C — floorball model:** record raw panorama analysis frames during games,
  label players and the ball (for example in Roboflow), and train a 2-class YOLO11n at
  higher input resolution with tiles. Track the ball across frames (Kalman filter) and
  pick the ball carrier as the player nearest the ball.
- **Phase D — production polish:** automatic replay framing, goal-area zoom on shots,
  and a camera-phone-only "wide" fallback if the link drops.

## Acceptance Criteria

### AC1: Camera phone streams to main phone
**Given** both phones are on the same Wi-Fi or hotspot, and the main phone is live with
panorama enabled
**When** the operator enters the main phone's IP on the camera phone and taps Connect
**Then** the panel on the main phone shows "Connected" within 3 s, and the remote half
appears in the mini-map.

### AC2: Seamless stitched output
**Given** both feeds are running and calibration is roughly right
**When** the virtual camera pans across the centre line
**Then** the YouTube output shows one continuous image with a feathered seam (no hard
cut and no black gap). Adjusting yaw, pitch or roll in the panel visibly aligns the
seam within one frame.

### AC3: Auto-follow without a model
**Given** no `detector.tflite` exists in assets
**When** play moves from one end of the court to the other
**Then** the crop follows the motion centre smoothly (no jitter while play stays inside
the dead zone, no pan faster than the configured limit), and the panel shows
source "MOTION".

### AC4: Auto-follow with a model
**Given** a YOLO TFLite model and labels are in assets
**When** the ball is detected
**Then** the crop centres on the ball (source "BALL"). When the ball is lost for more
than 1 s, it falls back to players ("PLAYERS").

### AC5: Manual override
**Given** auto-follow is on
**When** the operator taps a point on the mini-map
**Then** the crop moves there, and auto-follow resumes 5 s later.

### AC6: Remote loss is safe
**Given** a live stream in panorama mode
**When** the camera phone disconnects
**Then** the stream continues using only the main camera (the remote area renders
black and the focus target is clamped to the main half). The camera phone reconnects
automatically when it comes back.

### AC7: Panorama off = unchanged app
**Given** the panorama switch is off (the default)
**When** a stream is started
**Then** the pipeline behaves exactly as before this change.

## Files to Modify / Add

| File | Change |
|------|--------|
| `shared/.../domain/panorama/PanoramaModels.kt` | NEW: params, rect, analysis frame, detection, focus target, remote state/info |
| `shared/.../domain/panorama/PanoramaGeometry.kt` | NEW: cylindrical stitching math (Kotlin mirror of the shader) + virtual-camera rect fitting |
| `shared/.../domain/panorama/VirtualCameraController.kt` | NEW: smoothing / dead zone / speed limit / manual override |
| `shared/.../domain/panorama/ActionFocusEstimator.kt` | NEW: ball → players → motion target selection |
| `shared/.../domain/panorama/MotionActivityAnalyzer.kt` | NEW: frame-difference activity profile |
| `shared/.../domain/panorama/VideoLinkProtocol.kt` | NEW: TCP framing, META/CONFIG codecs |
| `shared/.../domain/port/outbound/PanoramaPorts.kt` | NEW: `PanoramaCompositorPort`, `RemoteCameraReceiverPort`, `RemoteCameraSenderPort`, `ObjectDetectorPort` |
| `shared/src/androidUnitTest/.../domain/panorama/*Test.kt` | NEW: unit tests (below) |
| `app/.../infrastructure/overlay/OpenGlOverlayAdapter.kt` | `@Singleton`; implements `PanoramaCompositorPort`; remote OES texture, stitching program, analysis FBO readback |
| `app/.../infrastructure/remotecamera/TcpRemoteCameraReceiver.kt` | NEW: server socket + MediaCodec decoder → compositor surface |
| `app/.../infrastructure/remotecamera/TcpRemoteCameraSender.kt` | NEW: MediaCodec encoder + client socket with auto-reconnect |
| `app/.../infrastructure/remotecamera/NetworkAddresses.kt` | NEW: local IPv4 list for display |
| `app/.../infrastructure/camera/CameraFovEstimator.kt` | NEW: HFOV from Camera2 sensor size and focal length |
| `app/.../infrastructure/ai/LiteRtYoloDetector.kt` | NEW: optional YOLO TFLite detector with tiling and NMS |
| `app/.../infrastructure/storage/PanoramaSettingsStore.kt` | NEW: DataStore-backed panorama settings (kept out of `ConfigurationPort` to avoid touching every fake) |
| `app/.../infrastructure/di/PanoramaModule.kt` | NEW: Hilt bindings |
| `app/.../presentation/panorama/PanoramaSession.kt` | NEW: main-phone orchestrator (receiver + compositor + AI loop) |
| `app/.../presentation/panorama/PanoramaViewModel.kt`, `PanoramaPanel.kt` | NEW: operator panel |
| `app/.../presentation/cameraphone/CameraPhoneViewModel.kt`, `CameraPhoneScreen.kt` | NEW: sender screen |
| `app/.../presentation/streaming/StreamingViewModel.kt` | Start/stop `PanoramaSession` around the compositor lifecycle |
| `app/.../presentation/streaming/StreamingScreen.kt` | Host `PanoramaPanel` |
| `app/.../presentation/gameselection/GameSelectionScreen.kt`, `MainActivity.kt` | "Camera phone" entry and route |
| `gradle/libs.versions.toml`, `app/build.gradle.kts` | LiteRT dependency (`com.google.ai.edge.litert:litert:1.4.2`, Interpreter API) |

## Risk Assessment
- **What could break:** the compositor is shared by every stream. Panorama code paths
  are only taken after `enablePanorama()`, and `release()` resets them, so AC7 holds
  if the guards are right. `OpenGlOverlayAdapter` gains `@Singleton` so both of its
  interfaces resolve to one instance (otherwise Hilt would create two compositors).
- **Performance:** decoding the remote 1080p feed, the two-texture shader, a 1280-px
  readback every 3rd frame, and YOLO inference all run on the main phone. Expect a
  flagship (Snapdragon 8 Gen 2+ class) to be needed. `glReadPixels` stalls the GL
  thread briefly; if frame pacing suffers, move to PBO double-buffering (needs ES 3).
- **Wi-Fi:** hall Wi-Fi is unreliable. Use the main phone's hotspot or a travel router
  next to the tripod; 8 Mbit/s over a 1 m link is easy.
- **Unverified API assumptions:** LiteRT 1.4.2 exposes the classic
  `org.tensorflow.lite.Interpreter`. Ultralytics TFLite output layout ([1, 4+nc, N] or
  transposed) is detected at runtime; coordinate normalisation is detected heuristically.
- **Ball detection reality:** a COCO "sports ball" class on a 2-3 px floorball will
  rarely fire. Real ball following needs Phase C (custom model, higher-resolution tiles).
- **Rollback:** turn the panorama switch off (AC7), or revert the commit.

## Testing Strategy

### Unit Tests (shared, JUnit 5, `androidUnitTest`)
| Function | Test Case | Given | When | Then |
|----------|-----------|-------|------|------|
| `PanoramaGeometry.cameraUv` | centre of left camera | yawSep 50°, hfov 70° | direction at left camera's yaw | uv ≈ (0.5, 0.5), weight > 0 |
| `PanoramaGeometry.cameraUv` | behind camera | any | direction 180° away | invalid (weight 0) |
| `PanoramaGeometry.sample` | overlap region | yawSep < hfov | panorama centre | both cameras valid, weights sum > 0 |
| `PanoramaGeometry.sample` | outside coverage | | pu = 0 vs. edges | only the edge camera covers it |
| `PanoramaGeometry.panoramaAspect` | sanity | hfov 70, yawSep 50, 16:9 | | > 16/9 |
| `PanoramaGeometry.fitRect` | clamps inside | centre near edge | fit | rect fully inside [0,1] |
| `PanoramaGeometry.fitRect` | aspect | wide panorama | fit | crop aspect = output aspect |
| `VirtualCameraController.update` | dead zone | target inside dead zone | update 1 s | centre unchanged |
| `VirtualCameraController.update` | moves toward target | target far right | update | moves right, never overshoots |
| `VirtualCameraController.update` | speed limit | huge jump | update 0.1 s | Δx ≤ maxPanSpeed·0.1 |
| `VirtualCameraController.update` | manual override | aimAt then auto targets | before/after 5 s | manual wins, then auto resumes |
| `VirtualCameraController.update` | null target | | update | holds position |
| `ActionFocusEstimator.estimate` | ball priority | ball + players | | source BALL at ball x |
| `ActionFocusEstimator.estimate` | ball hold/expiry | ball 0.5 s / 1.5 s ago | | BALL held / falls back |
| `ActionFocusEstimator.estimate` | spectator filter | persons above court band | | ignored |
| `ActionFocusEstimator.estimate` | players median | 5 players | | x = median |
| `ActionFocusEstimator.estimate` | motion fallback | no detections, motion right | | source MOTION, x > 0.5 |
| `ActionFocusEstimator.estimate` | nothing | no input | | null |
| `MotionActivityAnalyzer.analyze` | first frame | | | zero energy |
| `MotionActivityAnalyzer.analyze` | moving block | block moves on right | | centroid > 0.5 |
| `MotionActivityAnalyzer.analyze` | static scene | identical frames | | energy below noise floor |
| `VideoLinkProtocol` header | round trip | type/flags/pts/len | encode → decode | equal |
| `VideoLinkProtocol` header | bad magic / oversize | | decode | error |
| `VideoLinkProtocol.encodeInfo` | round trip, malformed | | | equal / null |
| `VideoLinkProtocol.encodeConfig` | round trip | sps/pps | | equal |

### Integration / device tests (manual, Phase A)
| Scenario | Steps | Expected |
|----------|-------|----------|
| Link up | Main live + panorama on → camera phone connects | Connected, remote visible in mini-map |
| Link drop | Turn camera phone Wi-Fi off 10 s, then on | Stream continues; auto-reconnect |
| Calibration | Move the yaw slider | Seam moves; align the centre line |
| Follow (no model) | Walk across the court in front of the cameras | Crop follows smoothly |
| Follow (model) | COCO yolo11n tflite in assets | PLAYERS source; BALL when a large ball is visible |
| Panorama off | Normal stream | Identical to StreamingApp |

### Coverage Target
- Domain panorama package: ≥ 85% line coverage. Geometry and controller: 100% of branches.

### Test Data
- Synthetic RGBA frames (generated in tests), hand-built detections. No fixtures on disk.

## Related Documentation
- **Tier 1:** `floorball-streamer-architecture.md` (pipeline), `AGENTS.md`
- **Tier 2:** overlay compositor: `OpenGlOverlayAdapter.kt` KDoc; camera: `Camera2Adapter.kt` KDoc
- **Tier 3:** `specs/features/goal-replay-start-delay.md` (replay pipeline that panorama must not disturb)
- **Patterns:** ports and adapters (`domain/port/outbound`), GL-thread confinement in `OpenGlOverlayAdapter`

## Camera setups: action camera (added 2026-12-31)

The operator picks the cameras in the PANO panel ("Cameras"):

| Setup | Link | Main slot (camera pipeline) | Remote slot (decoder) |
|---|---|---|---|
| 2 phones | – | this phone's camera | camera phone (TCP) |
| Action cam | HDMI | USB camera = HDMI→USB-C capture adapter (UVC) | – |
| Action cam | WiFi | – (phone camera only drives rendering) | action cam live view |
| Action cam + phone | HDMI | USB capture adapter | camera phone (TCP) |
| Action cam + phone | WiFi | this phone's camera | action cam live view |

- `CameraRig` (domain) maps the choice onto the slots and onto `PanoramaParams`
  (`mainLens/remoteLens`, `remoteHfovDeg`, `mainEnabled/remoteEnabled`). The saved
  calibration keeps the phone FOV in `hfovDeg`; the action camera FOV lives in the rig.
- Lenses: `RECTILINEAR` (phones; action camera with its distortion correction on) or
  `FISHEYE` (equidistant, r = angle / half-FOV). Default action camera FOV 150° across the
  width (a "170°" camera is usually 170° diagonal).
- Panorama span = union of the enabled cameras; height = the smallest camera's.
  `PanoramaGeometry.safeArea` keeps crops off uncovered corners (fisheye: numeric).
- Seam auto-alignment works for any lens pair (verified on synthetic fisheye + phone views).
- WiFi: `WifiActionCameraReceiver` binds sockets to the camera's WiFi network (no internet
  there; mobile data stays default for the stream). Blank URL = auto-detect at the WiFi
  gateway: Novatek wake-up (`cmd=3001&par=1`, `cmd=2015&par=1`), then RTSP candidates
  (xxx.mov, /, /livestream/12, …, RTP over TCP via Media3) and MJPEG (:8192, :8080).
- Known limits: WiFi live view is low resolution with ~0.5–1 s delay, which makes the seam
  jitter in "action cam + phone over WiFi"; some cameras only speak their app's private
  protocol (then use HDMI). HDMI needs a UVC capture adapter and a phone with USB OTG.

## Camera position + court calibration (added 2026-12-31)

- Default: camera at the side of the court (`CameraPlacement.SIDE_CENTRE`) — behaviour unchanged.
- Behind a separate switch in the PANO panel: side off-centre, corner, behind a goal.
  These use **court mode** once the court is marked:
  - The operator taps 4 points on the live mini-map: the two corners of one end, then the
    two corners of the other end — or, behind a goal where the near corners are out of the
    picture, the two ends of the centre line ("Far end + centre line"). A reversed second
    pair is fixed automatically; the court lines are drawn for checking; tap near a point to
    move it; Save.
  - `CourtCalibration`: projective map between court metres (40×20) and world directions
    (all rig cameras share one optical centre). Stored as directions, so it survives seam
    recalibration.
  - `CourtFraming`: detections → court frame (feet; off-court dropped) → the same
    `ActionFocusEstimator` / `PlayDirectionTracker` with exact court ends → the target strip
    (court length fraction, full width, + standing-player height) is projected back to a
    panorama crop: far play = tight crop, near play = wide crop.
  - Controller per position: corner/behind goal allow a much tighter crop (min 0.1), zoom
    2.5–3.5× faster and tilt with the play.
- Verified in simulation (fisheye 150°, camera 4 m up): calibration error 0.2–0.7 m median
  with ~4 px tap noise (1–2 m from far end + centre line); core players incl. heads inside
  the crop 99.9–100 % behind a goal and in a corner.
- Known limit: the virtual camera keeps the camera's own horizon. A strongly tilted
  camera panned far to the side shows slightly slanted verticals.

### Automatic rink detection (added 2026-12-31)

`CourtDetector` finds the rink from its boards — any colour (white, black, sponsor ads,
stickers); they only have to differ from the court floor — so a camera mounted out of reach
(e.g. 4 m up behind a goal) needs no tapping:
- candidate floor colours (top 4 in the lower picture, similar shades merged) → floor mask,
  strict and with 1-px gaps closed → connected regions (court separated from the hall floor
  by the boards, even if the same colour); neighbouring regions split by a thin painted
  line are also tried together
- outer edge → viewing directions → up to five straight board lines by RANSAC on great
  circles (exact for any lens; rounded corners ignored)
- a candidate containing a smaller good candidate (= hall floor around the rink) is dropped
- metric reconstruction: two parallel side boards + one end board give the floor plane and
  the court (width = 20 m; length from the second end board if seen, else 2 × width);
  every line assignment is scored by IoU with the floor region.
- Runs automatically (every 2 s, best of up to 8 tries, accepted at IoU ≥ 0.85 or ≥ 0.75
  after 8) when a non-side position is chosen and no court is saved; "Find the rink again"
  in the panel. Manual marking stays as a fallback and starts from the found corners.
- Synthetic halls (behind goal, corner, side; white/black/ad boards; same/different floor
  outside; hall walls; centre line; players): found every time; median court error ≈ 0.5 m
  behind a goal, 1–2 m from the side, 1.3–3 m from a corner.
