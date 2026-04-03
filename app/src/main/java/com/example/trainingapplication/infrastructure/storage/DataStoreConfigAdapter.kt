package com.example.trainingapplication.infrastructure.storage

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.trainingapplication.domain.model.OverlayConfig
import com.example.trainingapplication.domain.model.OverlayPosition
import com.example.trainingapplication.domain.port.outbound.ConfigurationPort
import kotlinx.coroutines.flow.first
import javax.inject.Inject

class DataStoreConfigAdapter @Inject constructor(
    private val dataStore: DataStore<Preferences>
) : ConfigurationPort {

    private object Keys {
        val YOUTUBE_STREAM_KEY = stringPreferencesKey("youtube_stream_key")
        val TORNEOPAL_API_KEY = stringPreferencesKey("torneopal_api_key")
        val SCOREBOARD_ENABLED = booleanPreferencesKey("scoreboard_enabled")
        val SCOREBOARD_POSITION = stringPreferencesKey("scoreboard_position")
        val ADS_ENABLED = booleanPreferencesKey("ads_enabled")
        val AD_ROTATION_INTERVAL = intPreferencesKey("ad_rotation_interval")
    }

    override suspend fun getDefaultOverlayConfig(): OverlayConfig {
        val prefs = dataStore.data.first()
        return OverlayConfig(
            scoreboardEnabled = prefs[Keys.SCOREBOARD_ENABLED] ?: true,
            scoreboardPosition = prefs[Keys.SCOREBOARD_POSITION]
                ?.let { runCatching { OverlayPosition.valueOf(it) }.getOrNull() }
                ?: OverlayPosition.BOTTOM_LEFT,
            advertisementsEnabled = prefs[Keys.ADS_ENABLED] ?: true,
            adRotationIntervalSeconds = prefs[Keys.AD_ROTATION_INTERVAL] ?: 30
        )
    }

    override suspend fun saveDefaultOverlayConfig(config: OverlayConfig) {
        dataStore.edit { prefs ->
            prefs[Keys.SCOREBOARD_ENABLED] = config.scoreboardEnabled
            prefs[Keys.SCOREBOARD_POSITION] = config.scoreboardPosition.name
            prefs[Keys.ADS_ENABLED] = config.advertisementsEnabled
            prefs[Keys.AD_ROTATION_INTERVAL] = config.adRotationIntervalSeconds
        }
    }

    override suspend fun getYouTubeStreamKey(): String? =
        dataStore.data.first()[Keys.YOUTUBE_STREAM_KEY]

    override suspend fun saveYouTubeStreamKey(key: String) {
        dataStore.edit { prefs -> prefs[Keys.YOUTUBE_STREAM_KEY] = key }
    }

    override suspend fun getTorneopalApiKey(): String? =
        dataStore.data.first()[Keys.TORNEOPAL_API_KEY]

    override suspend fun saveTorneopalApiKey(key: String) {
        dataStore.edit { prefs -> prefs[Keys.TORNEOPAL_API_KEY] = key }
    }
}
