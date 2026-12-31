package com.example.salibandystreamingapp.presentation.panorama

import androidx.lifecycle.ViewModel
import com.example.salibandystreamingapp.domain.panorama.CameraRig
import com.example.salibandystreamingapp.domain.panorama.FollowTuning
import com.example.salibandystreamingapp.domain.panorama.PanoramaParams
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** Thin UI wrapper over the shared [PanoramaSession] for [PanoramaPanel]. */
@HiltViewModel
class PanoramaViewModel @Inject constructor(
    private val session: PanoramaSession,
) : ViewModel() {
    val state: StateFlow<PanoramaUiState> = session.state

    fun setEnabled(enabled: Boolean) = session.setEnabled(enabled)
    fun setAutoFollow(auto: Boolean) = session.setAutoFollow(auto)
    fun aimAt(panoramaX: Float) = session.aimAt(panoramaX)
    fun previewParams(params: PanoramaParams) = session.updateParams(params, persist = false)
    fun commitParams() = session.updateParams(session.state.value.params, persist = true)
    fun autoAlign() = session.autoAlign()
    fun setRecordingAi(on: Boolean) = session.setRecordingAi(on)
    fun previewRig(rig: CameraRig) = session.setRig(rig, persist = false)
    fun commitRig() = session.setRig(session.state.value.rig, persist = true)
    fun setRig(rig: CameraRig) = session.setRig(rig, persist = true)

    /** Turns the other phone's picture a further 90° clockwise (0 → 90 → 180 → 270 → 0). Applies live and is saved. */
    fun rotateRemote90() {
        val p = session.state.value.params
        session.updateParams(p.copy(remoteRotationDeg = (p.remoteRotationDeg + 90) % 360), persist = true)
    }
    fun previewTuning(tuning: FollowTuning) = session.updateTuning(tuning, persist = false)
    fun commitTuning() = session.updateTuning(session.state.value.tuning, persist = true)
}
