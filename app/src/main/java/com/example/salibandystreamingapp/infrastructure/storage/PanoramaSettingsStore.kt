package com.example.salibandystreamingapp.infrastructure.storage

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.salibandystreamingapp.domain.panorama.ActionCamLink
import com.example.salibandystreamingapp.domain.panorama.CameraPlacement
import com.example.salibandystreamingapp.domain.panorama.CameraRig
import com.example.salibandystreamingapp.domain.panorama.CourtCalibration
import com.example.salibandystreamingapp.domain.panorama.CameraSetup
import com.example.salibandystreamingapp.domain.panorama.FollowTuning
import com.example.salibandystreamingapp.domain.panorama.PanoramaParams
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Panorama settings, kept in the app's existing DataStore but deliberately NOT on
 * ConfigurationPort, so adding them doesn't ripple into every ConfigurationPort
 * fake in the tests. Move them onto the port if the domain layer ever needs them.
 */
@Singleton
class PanoramaSettingsStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    private object Keys {
        val ENABLED        = booleanPreferencesKey("pano_enabled")
        val AUTO_FOLLOW    = booleanPreferencesKey("pano_auto_follow")
        val MAIN_IS_LEFT   = booleanPreferencesKey("pano_main_is_left")
        val HFOV           = floatPreferencesKey("pano_hfov_deg")
        val YAW_SEPARATION = floatPreferencesKey("pano_yaw_separation_deg")
        val REMOTE_PITCH   = floatPreferencesKey("pano_remote_pitch_deg")
        val REMOTE_ROLL    = floatPreferencesKey("pano_remote_roll_deg")
        val REMOTE_ROTATION = intPreferencesKey("pano_remote_rotation_deg")
        val REMOTE_GAIN    = floatPreferencesKey("pano_remote_gain")
        val LAST_HOST      = stringPreferencesKey("pano_last_main_phone_host")
        val FOLLOW_SPEED   = floatPreferencesKey("pano_follow_speed")
        val FOLLOW_MIN_W   = floatPreferencesKey("pano_follow_min_width")
        val FOLLOW_LEAD    = floatPreferencesKey("pano_follow_lead")
        val RIG_SETUP      = stringPreferencesKey("pano_rig_setup")
        val RIG_LINK       = stringPreferencesKey("pano_rig_link")
        val RIG_URL        = stringPreferencesKey("pano_rig_action_url")
        val RIG_ACTION_FOV = floatPreferencesKey("pano_rig_action_hfov")
        val RIG_FISHEYE    = booleanPreferencesKey("pano_rig_action_fisheye")
        val PLACEMENT      = stringPreferencesKey("pano_camera_placement")
        val COURT_CAL      = stringPreferencesKey("pano_court_calibration")
    }

    suspend fun isEnabled(): Boolean = dataStore.data.first()[Keys.ENABLED] ?: false
    suspend fun setEnabled(v: Boolean) { dataStore.edit { it[Keys.ENABLED] = v } }

    suspend fun isAutoFollow(): Boolean = dataStore.data.first()[Keys.AUTO_FOLLOW] ?: true
    suspend fun setAutoFollow(v: Boolean) { dataStore.edit { it[Keys.AUTO_FOLLOW] = v } }

    /** Saved calibration; [defaultHfov] (from the camera's metadata) is used until the operator sets one. */
    suspend fun getParams(defaultHfov: Float?): PanoramaParams {
        val p = dataStore.data.first()
        val d = PanoramaParams()
        return d.copy(
            hfovDeg = p[Keys.HFOV] ?: defaultHfov ?: d.hfovDeg,
            yawSeparationDeg = p[Keys.YAW_SEPARATION] ?: d.yawSeparationDeg,
            mainIsLeft = p[Keys.MAIN_IS_LEFT] ?: d.mainIsLeft,
            remotePitchDeg = p[Keys.REMOTE_PITCH] ?: d.remotePitchDeg,
            remoteRollDeg = p[Keys.REMOTE_ROLL] ?: d.remoteRollDeg,
            remoteRotationDeg = p[Keys.REMOTE_ROTATION] ?: d.remoteRotationDeg,
            remoteGain = p[Keys.REMOTE_GAIN] ?: d.remoteGain,
        )
    }

    suspend fun saveParams(params: PanoramaParams) {
        dataStore.edit {
            it[Keys.HFOV] = params.hfovDeg
            it[Keys.YAW_SEPARATION] = params.yawSeparationDeg
            it[Keys.MAIN_IS_LEFT] = params.mainIsLeft
            it[Keys.REMOTE_PITCH] = params.remotePitchDeg
            it[Keys.REMOTE_ROLL] = params.remoteRollDeg
            it[Keys.REMOTE_ROTATION] = params.remoteRotationDeg
            it[Keys.REMOTE_GAIN] = params.remoteGain
        }
    }

    suspend fun getTuning(): FollowTuning {
        val p = dataStore.data.first()
        val d = FollowTuning()
        return FollowTuning(
            speed = p[Keys.FOLLOW_SPEED] ?: d.speed,
            minWidth = p[Keys.FOLLOW_MIN_W] ?: d.minWidth,
            lead = p[Keys.FOLLOW_LEAD] ?: d.lead,
        )
    }

    suspend fun saveTuning(t: FollowTuning) {
        dataStore.edit {
            it[Keys.FOLLOW_SPEED] = t.speed
            it[Keys.FOLLOW_MIN_W] = t.minWidth
            it[Keys.FOLLOW_LEAD] = t.lead
        }
    }

    /** Which cameras build the panorama (two phones / action camera / both). */
    suspend fun getRig(): CameraRig {
        val p = dataStore.data.first()
        val d = CameraRig()
        return CameraRig(
            setup = p[Keys.RIG_SETUP]?.let { runCatching { CameraSetup.valueOf(it) }.getOrNull() } ?: d.setup,
            link = p[Keys.RIG_LINK]?.let { runCatching { ActionCamLink.valueOf(it) }.getOrNull() } ?: d.link,
            actionCamUrl = p[Keys.RIG_URL] ?: d.actionCamUrl,
            actionCamHfovDeg = p[Keys.RIG_ACTION_FOV] ?: d.actionCamHfovDeg,
            actionCamFisheye = p[Keys.RIG_FISHEYE] ?: d.actionCamFisheye,
        )
    }

    suspend fun saveRig(rig: CameraRig) {
        dataStore.edit {
            it[Keys.RIG_SETUP] = rig.setup.name
            it[Keys.RIG_LINK] = rig.link.name
            it[Keys.RIG_URL] = rig.actionCamUrl
            it[Keys.RIG_ACTION_FOV] = rig.actionCamHfovDeg
            it[Keys.RIG_FISHEYE] = rig.actionCamFisheye
        }
    }

    /** Where the camera stands (side of the court by default). */
    suspend fun getPlacement(): CameraPlacement =
        dataStore.data.first()[Keys.PLACEMENT]?.let { runCatching { CameraPlacement.valueOf(it) }.getOrNull() }
            ?: CameraPlacement.SIDE_CENTRE

    suspend fun setPlacement(p: CameraPlacement) { dataStore.edit { it[Keys.PLACEMENT] = p.name } }

    /** Court corners tapped by the operator, or null. */
    suspend fun getCourtCalibration(): CourtCalibration? = CourtCalibration.parse(dataStore.data.first()[Keys.COURT_CAL])

    suspend fun saveCourtCalibration(cal: CourtCalibration?) {
        dataStore.edit { if (cal == null) it.remove(Keys.COURT_CAL) else it[Keys.COURT_CAL] = cal.serialize() }
    }

    suspend fun getLastMainPhoneHost(): String = dataStore.data.first()[Keys.LAST_HOST] ?: ""
    suspend fun setLastMainPhoneHost(host: String) { dataStore.edit { it[Keys.LAST_HOST] = host } }
}
