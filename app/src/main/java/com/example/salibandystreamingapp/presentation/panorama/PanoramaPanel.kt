package com.example.salibandystreamingapp.presentation.panorama

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.salibandystreamingapp.domain.panorama.ActionCamLink
import com.example.salibandystreamingapp.domain.panorama.CameraPlacement
import com.example.salibandystreamingapp.domain.panorama.CameraRig
import com.example.salibandystreamingapp.domain.panorama.CameraSetup
import com.example.salibandystreamingapp.domain.panorama.DetectionKind
import com.example.salibandystreamingapp.domain.panorama.PanoramaParams
import com.example.salibandystreamingapp.domain.panorama.RemoteCameraState

/**
 * Operator panel for panorama / AI-camera mode, shown on the streaming screen
 * (phone screen only — never in the stream). Collapsed it's a small "PANO" chip;
 * expanded it shows the on/off switch, the camera setup (two phones, action camera,
 * or action camera + phone; HDMI or WiFi), connection info, a live mini-map of the
 * whole picture with the virtual-camera frame (tap to aim), auto-follow, and the
 * seam calibration sliders.
 */
@Composable
fun PanoramaPanel(
    modifier: Modifier = Modifier,
    viewModel: PanoramaViewModel = hiltViewModel(),
) {
    val st by viewModel.state.collectAsState()
    var expanded by remember { mutableStateOf(false) }
    val text = Color.White
    val bg = Color(0xDD000000)

    Column(modifier = modifier, horizontalAlignment = Alignment.End) {
        // ── chip ──────────────────────────────────────────────────────────
        Row(
            modifier = Modifier
                .background(bg, RoundedCornerShape(16.dp))
                .clickable { expanded = !expanded }
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val dot = when {
                !st.enabledSetting -> Color.Gray
                !st.active -> Color(0xFFFFC107)
                st.remoteState == RemoteCameraState.CONNECTED -> Color(0xFF4CAF50)
                st.remoteState == RemoteCameraState.ERROR -> Color(0xFFF44336)
                else -> Color(0xFFFFC107)
            }
            Box(Modifier.size(8.dp).background(dot, CircleShape))
            Text("PANO", color = text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            if (st.active) {
                Text(st.focusSource?.name ?: "—", color = text.copy(alpha = 0.7f), fontSize = 11.sp)
            }
            if (st.enabledSetting && st.params.remoteEnabled) {
                // One-tap fix for a sideways / upside-down second picture.
                IconButton(onClick = viewModel::rotateRemote90, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Filled.RotateRight, contentDescription = "Rotate other phone's picture 90°", tint = text)
                }
                Text("${st.params.remoteRotationDeg}°", color = text.copy(alpha = 0.7f), fontSize = 11.sp)
            }
        }

        if (!expanded) return@Column

        // ── expanded panel ────────────────────────────────────────────────
        Column(
            modifier = Modifier
                .padding(top = 6.dp)
                .width(360.dp)
                .heightIn(max = 520.dp)
                .background(bg, RoundedCornerShape(10.dp))
                .verticalScroll(rememberScrollState())
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Panorama / AI camera", color = text, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f))
                Switch(checked = st.enabledSetting, onCheckedChange = viewModel::setEnabled)
            }
            if (st.enabledSetting != st.active) {
                Text(
                    if (st.enabledSetting) "Turns on when the stream starts (stop and restart the stream if it's live)."
                    else "Turns off when the stream is stopped.",
                    color = text.copy(alpha = 0.7f), fontSize = 11.sp,
                )
            }

            CameraSetupSection(st, viewModel)
            CameraPositionSection(st, viewModel)

            if (st.enabledSetting && st.params.remoteEnabled) {
                Button(onClick = viewModel::rotateRemote90) {
                    Icon(Icons.Filled.RotateRight, contentDescription = null)
                    Text("  Rotate ${remoteName(st.rig)}'s picture 90°  (now ${st.params.remoteRotationDeg}°)", fontSize = 12.sp)
                }
            }

            if (st.active && st.activeRig?.isSingleCamera == false) {
                Button(
                    onClick = viewModel::autoAlign,
                    enabled = !st.aligning && st.remoteState == RemoteCameraState.CONNECTED,
                ) {
                    Text(if (st.aligning) "Aligning…" else "Auto-align seam", fontSize = 12.sp)
                }
                st.alignMessage?.let { Text(it, color = text.copy(alpha = 0.85f), fontSize = 11.sp) }
            }

            if (st.active) {
                when (st.activeRig?.remoteSlot) {
                    CameraRig.RemoteSlot.CAMERA_PHONE -> {
                        val addr = st.localAddresses.joinToString(", ").ifBlank { "no network" }
                        Text("Camera phone connects to: $addr  (port ${st.port})", color = text, fontSize = 11.sp)
                        Text(
                            "Camera phone: " + when (st.remoteState) {
                                RemoteCameraState.CONNECTED -> "connected"
                                RemoteCameraState.WAITING -> "waiting…"
                                RemoteCameraState.ERROR -> "error (port busy?)"
                                RemoteCameraState.IDLE -> "off"
                            },
                            color = text, fontSize = 11.sp,
                        )
                    }
                    CameraRig.RemoteSlot.ACTION_CAM_WIFI -> {
                        Text(
                            "Action camera (WiFi): " + when (st.remoteState) {
                                RemoteCameraState.CONNECTED -> "receiving"
                                RemoteCameraState.WAITING -> "connecting…"
                                RemoteCameraState.ERROR -> "no picture"
                                RemoteCameraState.IDLE -> "off"
                            },
                            color = text, fontSize = 11.sp,
                        )
                        st.actionCamStatus?.let { Text(it, color = text.copy(alpha = 0.8f), fontSize = 11.sp) }
                    }
                    else -> Text("Action camera: USB / HDMI capture adapter (the stream's camera)", color = text, fontSize = 11.sp)
                }
                if (st.rig != st.activeRig) {
                    Text("Camera setup changed — stop and restart the stream to switch cameras.",
                        color = Color(0xFFFFC107), fontSize = 11.sp)
                }

                MiniMap(st, onTap = viewModel::miniMapTap)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Auto-follow", color = text, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = st.autoFollow, onCheckedChange = viewModel::setAutoFollow)
                }
                val t = st.tuning
                LabeledSlider("Follow speed", t.speed * 100f, 0f..100f, "%",
                    { viewModel.previewTuning(t.copy(speed = it / 100f)) }, viewModel::commitTuning)
                LabeledSlider("Zoom out (min frame width)", t.minWidth * 100f, 30f..100f, "%",
                    { viewModel.previewTuning(t.copy(minWidth = it / 100f)) }, viewModel::commitTuning)
                LabeledSlider("Room ahead of play", t.lead * 100f, 0f..100f, "%",
                    { viewModel.previewTuning(t.copy(lead = it / 100f)) }, viewModel::commitTuning)
                Text(
                    if (st.courtFound) "Court found — goal kept in view near the ends."
                    else "Looking for the court floor… (goal-in-view starts once found)",
                    color = text.copy(alpha = 0.7f), fontSize = 11.sp,
                )
                TeamStatus(st)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Save AI data + sharp frames for ball training (≈5 MB/min)", color = text, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = st.recordingAi, onCheckedChange = viewModel::setRecordingAi)
                }
                st.recordingPath?.let { Text("Saving to: $it", color = text.copy(alpha = 0.7f), fontSize = 10.sp) }
                Text(
                    "Following: ${st.focusSource?.name ?: "—"} · AI model: " +
                        if (st.detectorAvailable) "on" else "off (motion only — add models/detector.tflite)",
                    color = text.copy(alpha = 0.7f), fontSize = 11.sp,
                )
            } else if (st.enabledSetting) {
                Text("The mini-map appears once the stream is live.", color = text.copy(alpha = 0.7f), fontSize = 11.sp)
            }

            if (st.enabledSetting && !(st.activeRig ?: st.rig).isSingleCamera) Calibration(st.params, st.activeRig ?: st.rig, viewModel)
        }
    }
}

/** Team colours, direction of play and estimated possession, e.g. "■ → ■ ←  · ball: ■ (estimate)". */
@Composable
private fun TeamStatus(st: PanoramaUiState) {
    val text = Color.White
    val colours = st.teamColours
    if (colours == null) {
        Text("Teams: telling jersey colours apart…", color = text.copy(alpha = 0.7f), fontSize = 11.sp)
        return
    }
    val c0 = Color(0xFF000000.toInt() or colours.first)
    val c1 = Color(0xFF000000.toInt() or colours.second)
    val play = st.play
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Teams:", color = text, fontSize = 11.sp)
        Box(Modifier.size(12.dp).background(c0, RoundedCornerShape(2.dp)))
        Text(play?.attackDir?.get(0)?.let { if (it > 0) "→" else "←" } ?: "?", color = text, fontSize = 12.sp)
        Box(Modifier.size(12.dp).background(c1, RoundedCornerShape(2.dp)))
        Text(play?.attackDir?.get(1)?.let { if (it > 0) "→" else "←" } ?: "?", color = text, fontSize = 12.sp)
        Text(
            when {
                play == null -> "· direction from the next face-off"
                play.possession in 0..1 -> "· ball (estimate):"
                else -> "· ball: unsure"
            },
            color = text.copy(alpha = 0.7f), fontSize = 11.sp,
        )
        if (play != null && play.possession in 0..1) {
            Box(Modifier.size(12.dp).background(if (play.possession == 0) c0 else c1, RoundedCornerShape(2.dp)))
        }
    }
}

/**
 * Camera position: side of the court by default; corner / behind a goal behind a
 * separate switch. Those need the court corners marked on the mini-map.
 */
@Composable
private fun CameraPositionSection(st: PanoramaUiState, vm: PanoramaViewModel) {
    val text = Color.White
    var showOther by remember { mutableStateOf(st.placement != CameraPlacement.SIDE_CENTRE) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Camera not at the side of the court (corner / behind a goal)", color = text, fontSize = 11.sp,
            modifier = Modifier.weight(1f))
        Switch(checked = showOther, onCheckedChange = {
            showOther = it
            vm.setPlacement(if (it) CameraPlacement.CORNER else CameraPlacement.SIDE_CENTRE)
        })
    }
    if (!showOther) return

    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        FilterChip(selected = st.placement == CameraPlacement.SIDE_OFFSET, onClick = { vm.setPlacement(CameraPlacement.SIDE_OFFSET) },
            label = { Text("Side, off-centre", fontSize = 11.sp) })
        FilterChip(selected = st.placement == CameraPlacement.CORNER, onClick = { vm.setPlacement(CameraPlacement.CORNER) },
            label = { Text("Corner", fontSize = 11.sp) })
        FilterChip(selected = st.placement == CameraPlacement.BEHIND_GOAL, onClick = { vm.setPlacement(CameraPlacement.BEHIND_GOAL) },
            label = { Text("Behind goal", fontSize = 11.sp) })
    }
    Text(
        when (st.placement) {
            CameraPlacement.SIDE_OFFSET -> "Side of the court but away from the centre line: aim at the court centre."
            CameraPlacement.CORNER -> "Mount high (2–3 m or more) and aim at the court centre. The far corner is ~45 m away — 4K helps a lot."
            CameraPlacement.BEHIND_GOAL -> "Mount as high as you can (3 m+) behind the end board, tilted down so the near goal and the far end both show. The far end is blurrier — 4K helps."
            CameraPlacement.SIDE_CENTRE -> ""
        },
        color = text.copy(alpha = 0.75f), fontSize = 11.sp,
    )

    if (st.marking) {
        Text(
            "Tap on the mini-map: 1–2 = the two corners of one end, 3–4 = " +
                (if (st.markSecondAtCentre) "the two ends of the centre line." else "the two corners of the other end.") +
                "  (${st.markPoints.size}/4)",
            color = Color(0xFF80DEEA), fontSize = 11.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(onClick = vm::saveMarking, enabled = st.markPoints.size == 4 && st.courtOutline != null) {
                Text("Save court", fontSize = 11.sp)
            }
            Button(onClick = vm::cancelMarking) { Text("Cancel", fontSize = 11.sp) }
        }
    } else {
        Text(
            when {
                st.courtDetecting -> "Looking for the rink from its boards…"
                st.courtCalibrated && st.courtAuto -> "Rink found automatically — check that the yellow lines follow the boards."
                st.courtCalibrated -> "Court marked by hand — the AI follows play in court coordinates."
                else -> "Court not found yet: until then the AI assumes a side view."
            },
            color = if (st.courtCalibrated) text else Color(0xFFFFC107), fontSize = 11.sp,
        )
        Button(onClick = vm::findCourt, enabled = !st.courtDetecting) {
            Text(if (st.courtCalibrated) "Find the rink again" else "Find the rink automatically", fontSize = 11.sp)
        }
        Text("Or mark / correct by hand on the mini-map:", color = text.copy(alpha = 0.75f), fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(onClick = { vm.startMarking(false) }) { Text("4 corners", fontSize = 11.sp) }
            Button(onClick = { vm.startMarking(true) }) { Text("Far end + centre line", fontSize = 11.sp) }
        }
        if (st.courtCalibrated) Button(onClick = vm::clearCourt) { Text("Clear court", fontSize = 11.sp) }
    }
    st.courtMessage?.let { Text(it, color = text.copy(alpha = 0.85f), fontSize = 11.sp) }
}

@Composable
private fun MiniMap(st: PanoramaUiState, onTap: (Float, Float) -> Unit) {
    val bmp = st.miniMap
    val aspect = if (bmp != null && bmp.height > 0) bmp.width.toFloat() / bmp.height else 3.5f
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspect)
            .background(Color.DarkGray)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    onTap((offset.x / size.width).coerceIn(0f, 1f), (offset.y / size.height).coerceIn(0f, 1f))
                }
            },
    ) {
        if (bmp != null) {
            Image(bmp.asImageBitmap(), contentDescription = "Panorama", contentScale = ContentScale.FillBounds,
                modifier = Modifier.matchParentSize())
        }
        Canvas(Modifier.matchParentSize()) {
            val r = st.rect
            drawRect(
                color = Color(0xFFFF5252),
                topLeft = Offset(r.left * size.width, r.top * size.height),
                size = Size(r.widthFraction * size.width, r.heightFraction * size.height),
                style = Stroke(width = 2.dp.toPx()),
            )
            // Court lines from the marked corners (yellow) and the points being marked (cyan).
            st.courtOutline?.forEach { line ->
                val path = Path()
                line.forEachIndexed { i, q ->
                    val o = Offset(q[0] * size.width, q[1] * size.height)
                    if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                }
                drawPath(path, Color(0xFFFFEB3B), style = Stroke(width = 1.5.dp.toPx()))
            }
            st.markPoints.forEach { (u, v) ->
                drawCircle(Color(0xFF00E5FF), radius = 5.dp.toPx(), center = Offset(u * size.width, v * size.height),
                    style = Stroke(width = 2.dp.toPx()))
            }
            for (d in st.detections) {
                drawCircle(
                    color = if (d.kind == DetectionKind.BALL) Color(0xFFFF9800) else Color.White,
                    radius = if (d.kind == DetectionKind.BALL) 4.dp.toPx() else 2.dp.toPx(),
                    center = Offset(d.centerX * size.width, d.centerY * size.height),
                )
            }
        }
    }
}

private fun mainName(rig: CameraRig) = when (rig.mainSlot) {
    CameraRig.MainSlot.USB_CAMERA -> "action camera"
    else -> "this phone"
}

private fun remoteName(rig: CameraRig) = when (rig.remoteSlot) {
    CameraRig.RemoteSlot.ACTION_CAM_WIFI -> "action camera"
    else -> "other phone"
}

/** Which cameras: two phones / action camera / action camera + phone, and HDMI or WiFi. */
@Composable
private fun CameraSetupSection(st: PanoramaUiState, vm: PanoramaViewModel) {
    val text = Color.White
    val rig = st.rig
    Text("Cameras", color = text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        FilterChip(selected = rig.setup == CameraSetup.TWO_PHONES, onClick = { vm.setRig(rig.copy(setup = CameraSetup.TWO_PHONES)) },
            label = { Text("2 phones", fontSize = 11.sp) })
        FilterChip(selected = rig.setup == CameraSetup.ACTION_CAM, onClick = { vm.setRig(rig.copy(setup = CameraSetup.ACTION_CAM)) },
            label = { Text("Action cam", fontSize = 11.sp) })
        FilterChip(selected = rig.setup == CameraSetup.ACTION_CAM_PLUS_PHONE,
            onClick = { vm.setRig(rig.copy(setup = CameraSetup.ACTION_CAM_PLUS_PHONE)) },
            label = { Text("Action cam + phone", fontSize = 11.sp) })
    }
    if (rig.setup == CameraSetup.TWO_PHONES) return

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Action cam via", color = text, fontSize = 11.sp)
        FilterChip(selected = rig.link == ActionCamLink.HDMI, onClick = { vm.setRig(rig.copy(link = ActionCamLink.HDMI)) },
            label = { Text("HDMI (USB adapter)", fontSize = 11.sp) })
        FilterChip(selected = rig.link == ActionCamLink.WIFI, onClick = { vm.setRig(rig.copy(link = ActionCamLink.WIFI)) },
            label = { Text("WiFi", fontSize = 11.sp) })
    }
    val hint = when {
        rig.link == ActionCamLink.HDMI && rig.setup == CameraSetup.ACTION_CAM ->
            "Camera HDMI out → HDMI-to-USB-C capture adapter → this phone. The app uses it as the USB camera."
        rig.link == ActionCamLink.HDMI ->
            "Camera HDMI out → capture adapter → this phone; a second phone (Camera phone screen) is the helper camera."
        rig.setup == CameraSetup.ACTION_CAM ->
            "Join the action camera's WiFi on this phone (mobile data keeps the stream going). This phone's camera is not shown."
        else ->
            "Join the action camera's WiFi on this phone; this phone's own camera is the helper camera. WiFi video lags ~0.5–1 s, so the seam can jitter."
    }
    Text(hint, color = text.copy(alpha = 0.75f), fontSize = 11.sp)
    if (rig.link == ActionCamLink.WIFI) {
        var url by remember(rig.actionCamUrl) { mutableStateOf(rig.actionCamUrl) }
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text("Stream URL (empty = find automatically)", fontSize = 10.sp) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        if (url != rig.actionCamUrl) {
            Button(onClick = { vm.setRig(rig.copy(actionCamUrl = url.trim())) }) { Text("Save URL", fontSize = 11.sp) }
        }
        st.actionCamUrl?.let { Text("In use: $it", color = text.copy(alpha = 0.75f), fontSize = 10.sp) }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Fisheye picture (camera's distortion correction off)", color = text, fontSize = 11.sp, modifier = Modifier.weight(1f))
        Switch(checked = rig.actionCamFisheye, onCheckedChange = { vm.setRig(rig.copy(actionCamFisheye = it)) })
    }
    LabeledSlider("Action cam field of view (across the width)", rig.actionCamHfovDeg, 90f..180f, "°",
        { vm.previewRig(rig.copy(actionCamHfovDeg = it)) }, vm::commitRig)
}

@Composable
private fun Calibration(p: PanoramaParams, rig: CameraRig, vm: PanoramaViewModel) {
    val text = Color.White
    Spacer(Modifier.size(4.dp))
    Text("Calibration — line up the seam on the mini-map", color = text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("The ${mainName(rig)} films", color = text, fontSize = 11.sp)
        FilterChip(selected = p.mainIsLeft, onClick = { vm.previewParams(p.copy(mainIsLeft = true)); vm.commitParams() },
            label = { Text("left half", fontSize = 11.sp) })
        FilterChip(selected = !p.mainIsLeft, onClick = { vm.previewParams(p.copy(mainIsLeft = false)); vm.commitParams() },
            label = { Text("right half", fontSize = 11.sp) })
    }
    LabeledSlider("Angle between cameras", p.yawSeparationDeg, 0f..120f, "°",
        { vm.previewParams(p.copy(yawSeparationDeg = it)) }, vm::commitParams)
    if (rig.setup == CameraSetup.TWO_PHONES) {
        LabeledSlider("Field of view", p.hfovDeg, 40f..125f, "°",
            { vm.previewParams(p.copy(hfovDeg = it, remoteHfovDeg = it)) }, vm::commitParams)
    } else {
        // The action camera's FOV is set in the Cameras section; here only the phone's.
        val phoneIsMain = rig.mainSlot == CameraRig.MainSlot.PHONE_CAMERA
        val phoneFov = if (phoneIsMain) p.hfovDeg else p.remoteHfovDeg
        LabeledSlider("Phone field of view", phoneFov, 40f..125f, "°",
            { vm.previewParams(if (phoneIsMain) p.copy(hfovDeg = it) else p.copy(remoteHfovDeg = it)) }, vm::commitParams)
    }
    LabeledSlider("${remoteName(rig).replaceFirstChar { it.uppercase() }} tilt", p.remotePitchDeg, -10f..10f, "°",
        { vm.previewParams(p.copy(remotePitchDeg = it)) }, vm::commitParams)
    LabeledSlider("${remoteName(rig).replaceFirstChar { it.uppercase() }} roll", p.remoteRollDeg, -10f..10f, "°",
        { vm.previewParams(p.copy(remoteRollDeg = it)) }, vm::commitParams)
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    unit: String,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
) {
    Column {
        Text("$label: ${"%.1f".format(value)}$unit", color = Color.White, fontSize = 11.sp)
        Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange,
            valueRange = range, onValueChangeFinished = onDone)
    }
}
