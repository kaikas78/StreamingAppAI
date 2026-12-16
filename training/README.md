# Training material (StreamingAppAI)

`videos/` (not in git) holds manually filmed O2U18 games used to teach the
automatic panorama camera how a human operator frames floorball.

- `tools/analyze_camerawork.py <videos> <out>` measures the operator's camerawork
  (pan/tilt/zoom speed, reaction, lead/lag, framing width, vertical placement) on
  6 × 3-min segments per game and saves 1 frame / 10 s to `<out>/frames/` for labeling.
  Re-run is incremental (cached per game). Results: `camerawork_report.json`.
- `out/frames/` (not in git): ~1 200 full-res frames for labeling players/ball (Phase C).

## Findings from 11 games (≈3.3 h of play, 2026-12-16)

| Operator behaviour | Measured | Used in the auto-camera |
|---|---|---|
| Camera still | 61 % of play time | dead zone 10 % of frame (default speed) |
| Off-centre play tolerated before panning | median 13 %, p75 21 % of frame | dead zone 6–18 % via Follow speed slider |
| Pan speed | p90 0.37, p99 ≈ 1 frame width/s | max pan ≈ 0.9 panorama widths/s ≈ 1.8 frames/s (faster by request) |
| Reaction | pan ≈ 0.48/s × offset (loose, ~2 s) | spring 0.5 s (snappier by request) |
| Zoom | changes only 11 % of time, p95 0.12/s | zoom dead zone 25 %, max 0.15/s |
| Moving players' spread (IQR) | median 23 % of frame | players' 10–90 % spread fills 44 % of frame |
| Players' vertical position | centred (median 0.49) | slow vertical follow, ≤ 0.06 panorama heights/s |
| Lead vs lag | operator **lags** 9–15 % of frame behind play | **not copied**: auto-camera leads (room ahead of play) |

Frames and videos show minors: keep them private and follow the club's video rules.
