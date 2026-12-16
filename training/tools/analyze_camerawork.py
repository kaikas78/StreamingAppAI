#!/usr/bin/env python3
"""
Measure how the human camera operator filmed the O2U18 games, so the
automatic virtual camera can imitate it.

For sampled segments of each video (decoded at 10 fps, 320x180 grey):
  * global camera motion between frames (LK optical flow + RANSAC similarity
    transform) -> pan / tilt speed (frame widths or heights per second) and
    zoom rate (log scale per second). The scoreboard band at the top is
    masked out because it never moves.
  * player motion: the previous frame is warped by the camera motion, and
    whatever still differs is moving players. From that mask: the motion
    centroid's offset from the frame centre, its spread (IQR, frame widths)
    and its vertical position.

Also saves one full-resolution frame every FRAME_EVERY seconds into
training/frames for later labeling.

Usage: analyze_camerawork.py <videos dir> <out dir>
Writes <out>/samples_<video>.npz and <out>/camerawork_report.json (+ .md).
"""
import glob
import json
import math
import os
import subprocess
import sys

import cv2
import numpy as np

W, H, FPS = 320, 180, 10
TOP = int(0.12 * H)          # scoreboard overlay band
SEGMENTS = 6
SEG_LEN = 180                # seconds
FRAME_EVERY = 10             # seconds between saved training frames
SKIP_EDGES = 600             # skip warm-up / end screens (s)


def duration(path):
    out = subprocess.run(["ffprobe", "-v", "error", "-show_entries", "format=duration",
                          "-of", "csv=p=0", path], capture_output=True, text=True).stdout
    return float(out.strip())


def segment_starts(dur):
    start, end = SKIP_EDGES, dur - SKIP_EDGES - SEG_LEN
    if end <= start:
        start, end = 0, max(0, dur - SEG_LEN)
    if SEGMENTS == 1:
        return [start]
    return [start + i * (end - start) / (SEGMENTS - 1) for i in range(SEGMENTS)]


def gray_frames(path, t):
    cmd = ["ffmpeg", "-v", "error", "-ss", f"{t:.2f}", "-t", str(SEG_LEN), "-i", path,
           "-vf", f"fps={FPS},scale={W}:{H},format=gray", "-f", "rawvideo", "-"]
    p = subprocess.Popen(cmd, stdout=subprocess.PIPE, bufsize=W * H * 50)
    n = W * H
    while True:
        buf = p.stdout.read(n)
        if len(buf) < n:
            break
        yield np.frombuffer(buf, np.uint8).reshape(H, W)
    p.wait()


def save_frames(path, t, out_dir, tag):
    os.makedirs(out_dir, exist_ok=True)
    pattern = os.path.join(out_dir, f"{tag}_{int(t):05d}_%03d.jpg")
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-ss", f"{t:.2f}", "-t", str(SEG_LEN), "-i", path,
                    "-vf", f"fps=1/{FRAME_EVERY}", "-q:v", "3", pattern])


def weighted_quantile(values, weights, q):
    order = np.argsort(values)
    v, w = values[order], weights[order]
    c = np.cumsum(w)
    return float(np.interp(q * c[-1], c, v))


def analyse_segment(path, t):
    mask = np.zeros((H, W), np.uint8)
    mask[TOP:, :] = 255
    kernel = np.ones((3, 3), np.uint8)
    xs = (np.arange(W) + 0.5) / W - 0.5
    ys = (np.arange(H) + 0.5) / H
    rows = []
    prev = None
    for i, cur in enumerate(gray_frames(path, t)):
        if prev is None:
            prev = cur
            continue
        rec = [t + i / FPS, np.nan, np.nan, np.nan, np.nan, np.nan, np.nan, 0.0]
        pts = cv2.goodFeaturesToTrack(prev, 300, 0.01, 6, mask=mask)
        if pts is not None and len(pts) >= 30:
            nxt, st, _ = cv2.calcOpticalFlowPyrLK(prev, cur, pts, None, winSize=(21, 21), maxLevel=3)
            good = st.ravel() == 1
            if good.sum() >= 30:
                M, inl = cv2.estimateAffinePartial2D(pts[good], nxt[good], method=cv2.RANSAC,
                                                     ransacReprojThreshold=1.5)
                if M is not None and inl is not None and inl.sum() >= 25:
                    s = math.hypot(M[0, 0], M[1, 0])
                    cx, cy = W / 2, H / 2
                    nx = M[0, 0] * cx + M[0, 1] * cy + M[0, 2]
                    ny = M[1, 0] * cx + M[1, 1] * cy + M[1, 2]
                    rec[1] = -(nx - cx) / W * FPS          # pan, frame widths/s (+ = right)
                    rec[2] = -(ny - cy) / H * FPS          # tilt, frame heights/s (+ = down)
                    rec[3] = math.log(max(s, 1e-6)) * FPS  # zoom rate (+ = zooming in)
                    warped = cv2.warpAffine(prev, M, (W, H))
                    diff = cv2.absdiff(cur, warped)
                    diff[:TOP + 4] = 0
                    diff[:, :6] = 0; diff[:, -6:] = 0; diff[-6:] = 0
                    _, mot = cv2.threshold(diff, 25, 1, cv2.THRESH_BINARY)
                    mot = cv2.morphologyEx(mot, cv2.MORPH_OPEN, kernel)
                    mass = float(mot.sum())
                    rec[7] = mass
                    if mass >= 40:
                        colw = mot.sum(axis=0).astype(np.float64)
                        roww = mot.sum(axis=1).astype(np.float64)
                        rec[4] = float((colw * xs).sum() / colw.sum())                   # x offset (-0.5..0.5)
                        rec[5] = weighted_quantile(xs, colw + 1e-9, 0.75) - weighted_quantile(xs, colw + 1e-9, 0.25)
                        rec[6] = float((roww * ys).sum() / roww.sum())                   # y (0 top .. 1 bottom)
        rows.append(rec)
        prev = cur
    return np.array(rows, dtype=np.float64)


def pct(a, qs=(50, 75, 90, 95, 99)):
    a = a[np.isfinite(a)]
    return {f"p{q}": round(float(np.percentile(a, q)), 4) for q in qs} if len(a) else {}


def summarise(all_rows):
    r = all_rows
    t, pan, tilt, zoom, offx, spread, offy, mass = [r[:, i] for i in range(8)]
    valid = np.isfinite(pan)
    active = valid & (mass >= 40)
    rep = {"samples": int(len(r)), "valid_camera": int(valid.sum()), "with_player_motion": int(active.sum())}

    # Camera stats only while players are moving (excludes break screens / pauses).
    rep["pan_speed_abs_fw_per_s"] = pct(np.abs(pan[active]))
    rep["share_time_panning_gt_0.03"] = round(float((np.abs(pan[active]) > 0.03).mean()), 3)
    rep["tilt_speed_abs_fh_per_s"] = pct(np.abs(tilt[active]))
    rep["zoom_rate_abs_per_s"] = pct(np.abs(zoom[active]))
    rep["share_time_zooming_gt_0.05"] = round(float((np.abs(zoom[active]) > 0.05).mean()), 3)

    # Acceleration of the pan (fw/s^2), from consecutive valid samples.
    dp = np.diff(pan) * FPS
    dt_ok = np.diff(t) < 0.15
    rep["pan_accel_abs_fw_per_s2"] = pct(np.abs(dp[dt_ok & np.isfinite(dp)]))

    rep["player_motion_spread_iqr_fw"] = pct(spread[active])
    rep["player_motion_vertical_pos"] = pct(offy[active], (10, 25, 50, 75, 90))
    rep["player_motion_x_offset"] = pct(offx[active], (10, 25, 50, 75, 90))

    # Lead / lag: where is the action relative to centre while the camera pans?
    for th in (0.05, 0.1, 0.2):
        right = active & (pan > th)
        left = active & (pan < -th)
        if right.sum() > 50 and left.sum() > 50:
            rep[f"offset_when_panning_right_gt_{th}"] = round(float(np.nanmean(offx[right])), 4)
            rep[f"offset_when_panning_left_gt_{th}"] = round(float(np.nanmean(offx[left])), 4)
            # >0: action sits BEHIND the centre (operator leads); <0: action ahead (operator lags)
            rep[f"lead_fraction_of_frame_th_{th}"] = round(float((np.nanmean(offx[left]) - np.nanmean(offx[right])) / 2), 4)

    # Reaction: how does pan velocity respond to an off-centre action? pan(t+lag) ~ k * offx(t)
    best = None
    for lag in range(0, 21):  # 0..2 s
        a = offx[:len(offx) - lag] if lag else offx
        b = pan[lag:]
        ok = np.isfinite(a) & np.isfinite(b) & (mass[:len(mass) - lag] >= 40 if lag else mass >= 40)
        if ok.sum() < 500:
            continue
        c = float(np.corrcoef(a[ok], b[ok])[0, 1])
        k = float(np.dot(a[ok], b[ok]) / np.dot(a[ok], a[ok]))
        if best is None or c > best["corr"]:
            best = {"lag_s": lag / FPS, "corr": round(c, 3), "gain_per_s": round(k, 3)}
    rep["reaction"] = best

    # Dead zone: typical |offset| while the camera is still.
    still = active & (np.abs(pan) < 0.02)
    rep["abs_offset_while_still"] = pct(np.abs(offx[still]), (50, 75, 90))
    return rep


def main():
    vdir, out = sys.argv[1], sys.argv[2]
    os.makedirs(out, exist_ok=True)
    frames_dir = os.path.join(out, "frames")
    videos = sorted(glob.glob(os.path.join(vdir, "*.mp4")))
    seen_sizes, per_video, all_rows = set(), {}, []
    for v in videos:
        size = os.path.getsize(v)
        dur = duration(v)
        if size in seen_sizes or dur < 1200:      # duplicate copy or short clip
            print("skip", os.path.basename(v), flush=True)
            continue
        seen_sizes.add(size)
        tag = f"g{len(seen_sizes):02d}"
        npz = os.path.join(out, f"samples_{tag}.npz")
        if os.path.exists(npz):
            rows = np.load(npz)["rows"]
        else:
            chunks = []
            for t0 in segment_starts(dur):
                print(tag, os.path.basename(v), f"segment {t0:.0f}s", flush=True)
                chunks.append(analyse_segment(v, t0))
                save_frames(v, t0, frames_dir, tag)
            rows = np.concatenate([c for c in chunks if len(c)])
            np.savez_compressed(npz, rows=rows)
        per_video[tag] = {"file": os.path.basename(v), "summary": summarise(rows)}
        all_rows.append(rows)
    report = {"overall": summarise(np.concatenate(all_rows)), "per_video": per_video}
    with open(os.path.join(out, "camerawork_report.json"), "w") as f:
        json.dump(report, f, indent=1, ensure_ascii=False)
    print("DONE", flush=True)


if __name__ == "__main__":
    main()
