# Feature: Goal replay start delay

## Overview
- **Status:** In Progress (Android + iOS implemented, both awaiting build + on-device test)
- **Created:** 2026-11-02
- **Affected Subsystems:** Streaming (StreamingViewModel / replay), Overlay Settings, Configuration storage
- **Platforms:** Android and iOS (`ios/FloorballStreamer`).

## Problem Statement
Pressing the ⚽ goal button starts the instant replay immediately, cutting away
from the live goal celebration. The operator wants to keep the celebration on
air for a few seconds and only then show the replay.

## Current Behavior
`toggleGoalTracker()` (manual scorer panel) and `toggleGoalDetailPoll()`
(Torneopal mode) call `triggerReplay()` right away when
`ConfigurationPort.isAutoReplayOnGoalEnabled()` is true. `triggerReplay()`
snapshots the last `replayDurationSeconds` (5–20 s) from the 20 s
`ReplayBuffer` and plays it into the live stream at once.

## Proposed Change
New setting **Goal replay start delay** (0–20 s, default 0 = instant) in
Overlay Settings → Instant Replay, under the auto-replay switch.

On a goal press:
1. The clip is captured **immediately** (the `replayDurationSeconds` before the press)
   and saved to file as before. Capturing up front is required: the ring buffer
   only holds 20 s, so snapshotting after a 20 s wait would lose the goal.
2. Live keeps streaming for the delay; the replay button shows a countdown.
3. After the delay the captured clip plays through the normal replay path.

The manual replay button is unchanged (always instant).

## Acceptance Criteria

### AC1: Delayed start
**Given** auto replay on goal is on and the delay is N > 0 s, stream is live
**When** the goal button is pressed
**Then** live continues for N s, then the replay of the replay-duration seconds *before the press* plays.

### AC2: Instant when 0
**Given** the delay is 0 **When** the goal button is pressed **Then** behaviour is exactly as before.

### AC3: Cancel during wait
**Given** a delayed replay is counting down **When** the operator taps the replay button
**Then** the pending replay is cancelled and nothing is played (the clip is still saved to Saved Replays).

### AC4: Stream ends during wait
**Given** a delayed replay is counting down **When** the stream stops / is no longer live
**Then** the pending replay is dropped.

### AC5: Mid-game change
**Given** the stream is live **When** the delay is changed in Overlay Settings
**Then** the next goal press uses the new value (re-read on every press).

## Implementation
- `ConfigurationPort.get/setGoalReplayDelaySeconds()` (shared) — DataStore key `goal_replay_delay_seconds`, clamped 0–20.
- `OverlaySettingsUiState.goalReplayDelaySeconds`, `OverlaySettingsViewModel.setGoalReplayDelaySeconds()`, slider in `OverlaySettingsScreen`.
- `StreamingViewModel.triggerGoalReplay()` replaces both inline auto-replay blocks;
  `triggerReplay(startDelayMs)` → `playPacketsLive(..., startDelayMs)` → `awaitReplayStartDelay()`.
- `StreamingUiState.replayStartsInSeconds` drives the countdown in `ReplayButton`.
- `replayJobGeneration` guard so a superseded (cancelled) replay job doesn't clear
  `replayJobActive` for the job that replaced it.

## iOS implementation
- `ConfigurationStore.goalReplayDelaySeconds()/setGoalReplayDelaySeconds` (UserDefaults key `goal_replay_delay_seconds`, 0–20).
- `OverlaySettingsViewModel.setGoalReplayDelaySeconds`, Stepper in `OverlaySettingsView` (disabled when auto replay is off).
- `StreamingViewModel.triggerGoalReplay()` / `triggerReplay(startDelaySeconds:)` / `awaitReplayStartDelay`,
  `replayStartsInSeconds` countdown in `StreamingView.replayButton`, `replayJobGeneration` guard.
- iOS-specific: the ring buffer holds RAW frames (~3 MB each). While a delayed replay waits,
  `ReplayBuffer.setHoldingForPendingReplay(true)` stops storing frames (the snapshot already holds the clip)
  but keeps tracking the newest timestamp, which is the anchor the replay is retimed onto. Without this the
  wait would hold up to two clips' worth of raw frames (~2 GB at 1080p).
- Note: iOS replay length is still hard-capped at `ReplayBuffer.maxDurationSeconds` (12 s); the delay itself is 0–20 s.
- Tests: `StreamingViewModelReplayTests` — delayed start plays after the wait; replay button cancels during the wait.

## Addition: save goal clip without playing (2026-11-02)
When **Auto-start replay** is off, a new switch **Save goal clip without playing** appears
(default off). When on, the goal button captures the replay-length seconds before the press
into Saved Replays without playing it; the operator starts it from the Saved Replays panel.
- Android: `ConfigurationPort.is/setSaveGoalReplayWithoutPlayingEnabled` (key `save_goal_replay_without_playing`),
  `StreamingViewModel.saveGoalReplayWithoutPlaying()`.
- iOS: `ConfigurationStore.is/setSaveGoalReplayWithoutPlayingEnabled`, `StreamingViewModel.saveGoalReplayWithoutPlaying()`;
  skipped (with a message) while a replay plays or waits, because the iOS buffer stops storing frames then.
- AC: auto off + save on → clip saved, nothing played. Auto off + save off → nothing captured (unchanged).

## Open items
- Android unit test for the delayed path (needs a live session with a fed ReplayBuffer).
- Build + on-device verification on both platforms.
