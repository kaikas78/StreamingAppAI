package com.example.salibandystreamingapp.infrastructure.storage

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.salibandystreamingapp.domain.model.CameraSource
import com.example.salibandystreamingapp.domain.model.OverlayConfig
import com.example.salibandystreamingapp.domain.model.OverlayPosition
import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import kotlinx.coroutines.flow.first
import javax.inject.Inject

class DataStoreConfigAdapter @Inject constructor(
    private val dataStore: DataStore<Preferences>
) : ConfigurationPort {

    private object Keys {
        val YOUTUBE_STREAM_KEY      = stringPreferencesKey("youtube_stream_key")
        val TORNEOPAL_API_KEY       = stringPreferencesKey("torneopal_api_key")
        val TORNEOPAL_ENABLED       = booleanPreferencesKey("torneopal_enabled")
        val TORNEOPAL_TEAM_ID       = stringPreferencesKey("torneopal_team_id")
        val EVENT_POLL_INTERVAL_SECS = intPreferencesKey("event_poll_interval_seconds")
        val CLOCK_SYNC_INTERVAL_SECS = intPreferencesKey("clock_sync_interval_seconds")
        val GOAL_EVENT_MATCH_MAX_ATTEMPTS   = intPreferencesKey("goal_event_match_max_attempts")
        val GOAL_EVENT_MATCH_RETRY_DELAY_SECS = intPreferencesKey("goal_event_match_retry_delay_seconds")
        val GOAL_POLL_MAX_ATTEMPTS    = intPreferencesKey("goal_poll_max_attempts")
        val GOAL_POLL_INTERVAL_SECS   = intPreferencesKey("goal_poll_interval_seconds")
        val SCOREBOARD_ENABLED      = booleanPreferencesKey("scoreboard_enabled")
        val SCOREBOARD_POSITION     = stringPreferencesKey("scoreboard_position")
        val ADS_ENABLED             = booleanPreferencesKey("ads_enabled")
        val AD_ROTATION_INTERVAL    = intPreferencesKey("ad_rotation_interval")
        // Scoreboard appearance
        val HOME_LOGO_URL           = stringPreferencesKey("home_logo_url")
        val AWAY_LOGO_URL           = stringPreferencesKey("away_logo_url")
        val HOME_TEAM_BG_COLOR       = stringPreferencesKey("home_team_bg_color")
        val AWAY_TEAM_BG_COLOR       = stringPreferencesKey("away_team_bg_color")
        val SCORE_CLOCK_BG_COLOR     = stringPreferencesKey("score_clock_bg_color")
        val SCOREBOARD_BG_COLOR     = stringPreferencesKey("scoreboard_bg_color")
        val SCOREBOARD_TEXT_COLOR   = stringPreferencesKey("scoreboard_text_color")
        // Goal notification banner
        val GOAL_NOTIFICATION_ENABLED  = booleanPreferencesKey("goal_notification_enabled")
        val PENALTY_NOTIFICATION_ENABLED = booleanPreferencesKey("penalty_notification_enabled")
        val GOAL_BANNER_BG_COLOR       = stringPreferencesKey("goal_banner_bg_color")
        val GOAL_BANNER_TEXT_COLOR     = stringPreferencesKey("goal_banner_text_color")
        val GOAL_BANNER_DURATION_SECS  = intPreferencesKey("goal_banner_duration_seconds")
        // Player rosters
        val HOME_TEAM_ROSTER_CSV      = stringPreferencesKey("home_team_roster_csv")
        val AWAY_TEAM_ROSTER_CSV      = stringPreferencesKey("away_team_roster_csv")
        // Game clock
        val MAX_ROUND_TIME_MINUTES    = intPreferencesKey("max_round_time_minutes")
        val ROUND_DISPLAY_VISIBLE     = booleanPreferencesKey("round_display_visible")
        val CLOCK_VISIBLE             = booleanPreferencesKey("clock_visible")
        val GAME_CLOCK_SHOW_TOTAL_TIME = booleanPreferencesKey("game_clock_show_total_time")
        // Replay
        val REPLAY_DURATION_SECONDS   = intPreferencesKey("replay_duration_seconds")
        val AUTO_REPLAY_ON_GOAL       = booleanPreferencesKey("auto_replay_on_goal")
        val GOAL_REPLAY_DELAY_SECONDS = intPreferencesKey("goal_replay_delay_seconds")
        val SAVE_GOAL_REPLAY_WITHOUT_PLAYING = booleanPreferencesKey("save_goal_replay_without_playing")
        // YouTube OAuth2
        val YOUTUBE_OAUTH_CLIENT_ID   = stringPreferencesKey("youtube_oauth_client_id")
        val YOUTUBE_ACCESS_TOKEN      = stringPreferencesKey("youtube_access_token")
        val YOUTUBE_REFRESH_TOKEN     = stringPreferencesKey("youtube_refresh_token")
        val YOUTUBE_BROADCAST_ID      = stringPreferencesKey("youtube_broadcast_id")
        // Camera
        val CAMERA_SOURCE             = stringPreferencesKey("camera_source")
    }

    override suspend fun getDefaultOverlayConfig(): OverlayConfig {
        val prefs = dataStore.data.first()
        return OverlayConfig(
            scoreboardEnabled = prefs[Keys.SCOREBOARD_ENABLED] ?: true,
            scoreboardPosition = prefs[Keys.SCOREBOARD_POSITION]
                ?.let { runCatching { OverlayPosition.valueOf(it) }.getOrNull() }
                ?: OverlayPosition.BOTTOM_LEFT,
            advertisementsEnabled = prefs[Keys.ADS_ENABLED] ?: true,
            adRotationIntervalSeconds = prefs[Keys.AD_ROTATION_INTERVAL] ?: 8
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

    // Default true so existing installs keep working unchanged
    override suspend fun isTorneopalEnabled(): Boolean =
        dataStore.data.first()[Keys.TORNEOPAL_ENABLED] ?: true

    override suspend fun setTorneopalEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.TORNEOPAL_ENABLED] = enabled }
    }

    override suspend fun getTorneopalTeamId(): String? =
        dataStore.data.first()[Keys.TORNEOPAL_TEAM_ID]

    override suspend fun saveTorneopalTeamId(teamId: String) {
        dataStore.edit { prefs -> prefs[Keys.TORNEOPAL_TEAM_ID] = teamId }
    }

    override suspend fun getEventPollIntervalSeconds(): Int =
        dataStore.data.first()[Keys.EVENT_POLL_INTERVAL_SECS] ?: 30

    override suspend fun setEventPollIntervalSeconds(seconds: Int) {
        dataStore.edit { prefs -> prefs[Keys.EVENT_POLL_INTERVAL_SECS] = seconds.coerceIn(10, 120) }
    }

    override suspend fun getClockSyncIntervalSeconds(): Int =
        (dataStore.data.first()[Keys.CLOCK_SYNC_INTERVAL_SECS] ?: 5).coerceIn(2, 30)

    override suspend fun setClockSyncIntervalSeconds(seconds: Int) {
        dataStore.edit { prefs -> prefs[Keys.CLOCK_SYNC_INTERVAL_SECS] = seconds.coerceIn(2, 30) }
    }

    // ── Goal scorer/assist lookup reliability ───────────────────────────

    override suspend fun getGoalEventMatchMaxAttempts(): Int =
        dataStore.data.first()[Keys.GOAL_EVENT_MATCH_MAX_ATTEMPTS] ?: 4

    override suspend fun setGoalEventMatchMaxAttempts(attempts: Int) {
        dataStore.edit { prefs -> prefs[Keys.GOAL_EVENT_MATCH_MAX_ATTEMPTS] = attempts.coerceIn(1, 10) }
    }

    override suspend fun getGoalEventMatchRetryDelaySeconds(): Int =
        dataStore.data.first()[Keys.GOAL_EVENT_MATCH_RETRY_DELAY_SECS] ?: 3

    override suspend fun setGoalEventMatchRetryDelaySeconds(seconds: Int) {
        dataStore.edit { prefs -> prefs[Keys.GOAL_EVENT_MATCH_RETRY_DELAY_SECS] = seconds.coerceIn(1, 15) }
    }

    override suspend fun getGoalPollMaxAttempts(): Int =
        dataStore.data.first()[Keys.GOAL_POLL_MAX_ATTEMPTS] ?: 24

    override suspend fun setGoalPollMaxAttempts(attempts: Int) {
        dataStore.edit { prefs -> prefs[Keys.GOAL_POLL_MAX_ATTEMPTS] = attempts.coerceIn(1, 120) }
    }

    override suspend fun getGoalPollIntervalSeconds(): Int =
        dataStore.data.first()[Keys.GOAL_POLL_INTERVAL_SECS] ?: 5

    override suspend fun setGoalPollIntervalSeconds(seconds: Int) {
        dataStore.edit { prefs -> prefs[Keys.GOAL_POLL_INTERVAL_SECS] = seconds.coerceIn(1, 30) }
    }

    // ── Scoreboard appearance ─────────────────────────────────────────────

    override suspend fun getHomeTeamLogoUrl(): String =
        dataStore.data.first()[Keys.HOME_LOGO_URL] ?: ""

    override suspend fun saveHomeTeamLogoUrl(url: String) {
        dataStore.edit { prefs -> prefs[Keys.HOME_LOGO_URL] = url }
    }

    override suspend fun getAwayTeamLogoUrl(): String =
        dataStore.data.first()[Keys.AWAY_LOGO_URL] ?: ""

    override suspend fun saveAwayTeamLogoUrl(url: String) {
        dataStore.edit { prefs -> prefs[Keys.AWAY_LOGO_URL] = url }
    }

    override suspend fun getHomeTeamBgColor(): String =
        dataStore.data.first()[Keys.HOME_TEAM_BG_COLOR] ?: ""

    override suspend fun saveHomeTeamBgColor(color: String) {
        dataStore.edit { prefs -> prefs[Keys.HOME_TEAM_BG_COLOR] = color }
    }

    override suspend fun getAwayTeamBgColor(): String =
        dataStore.data.first()[Keys.AWAY_TEAM_BG_COLOR] ?: ""

    override suspend fun saveAwayTeamBgColor(color: String) {
        dataStore.edit { prefs -> prefs[Keys.AWAY_TEAM_BG_COLOR] = color }
    }

    override suspend fun getScoreClockBgColor(): String =
        dataStore.data.first()[Keys.SCORE_CLOCK_BG_COLOR] ?: ""

    override suspend fun saveScoreClockBgColor(color: String) {
        dataStore.edit { prefs -> prefs[Keys.SCORE_CLOCK_BG_COLOR] = color }
    }

    override suspend fun getScoreboardBgColor(): String =
        dataStore.data.first()[Keys.SCOREBOARD_BG_COLOR] ?: "#CC000000"

    override suspend fun saveScoreboardBgColor(color: String) {
        dataStore.edit { prefs -> prefs[Keys.SCOREBOARD_BG_COLOR] = color }
    }

    override suspend fun getScoreboardTextColor(): String =
        dataStore.data.first()[Keys.SCOREBOARD_TEXT_COLOR] ?: "#FFFFFFFF"

    override suspend fun saveScoreboardTextColor(color: String) {
        dataStore.edit { prefs -> prefs[Keys.SCOREBOARD_TEXT_COLOR] = color }
    }

    // ── Goal notification banner ──────────────────────────────────────────

    override suspend fun isGoalNotificationEnabled(): Boolean =
        dataStore.data.first()[Keys.GOAL_NOTIFICATION_ENABLED] ?: true

    override suspend fun setGoalNotificationEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.GOAL_NOTIFICATION_ENABLED] = enabled }
    }

    override suspend fun isPenaltyNotificationEnabled(): Boolean =
        dataStore.data.first()[Keys.PENALTY_NOTIFICATION_ENABLED] ?: true

    override suspend fun setPenaltyNotificationEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.PENALTY_NOTIFICATION_ENABLED] = enabled }
    }

    override suspend fun getGoalBannerBgColor(): String =
        dataStore.data.first()[Keys.GOAL_BANNER_BG_COLOR] ?: "#CC000000"

    override suspend fun saveGoalBannerBgColor(color: String) {
        dataStore.edit { prefs -> prefs[Keys.GOAL_BANNER_BG_COLOR] = color }
    }

    override suspend fun getGoalBannerTextColor(): String =
        dataStore.data.first()[Keys.GOAL_BANNER_TEXT_COLOR] ?: "#FFFFFFFF"

    override suspend fun saveGoalBannerTextColor(color: String) {
        dataStore.edit { prefs -> prefs[Keys.GOAL_BANNER_TEXT_COLOR] = color }
    }

    override suspend fun getGoalBannerDurationSeconds(): Int =
        dataStore.data.first()[Keys.GOAL_BANNER_DURATION_SECS] ?: 15

    override suspend fun saveGoalBannerDurationSeconds(seconds: Int) {
        dataStore.edit { prefs -> prefs[Keys.GOAL_BANNER_DURATION_SECS] = seconds.coerceIn(5, 20) }
    }

    // ── Replay ────────────────────────────────────────────────────────────

    override suspend fun getMaxRoundTimeMinutes(): Int =
        dataStore.data.first()[Keys.MAX_ROUND_TIME_MINUTES] ?: 20

    override suspend fun saveMaxRoundTimeMinutes(minutes: Int) {
        dataStore.edit { prefs -> prefs[Keys.MAX_ROUND_TIME_MINUTES] = minutes.coerceIn(10, 30) }
    }

    override suspend fun isRoundDisplayVisible(): Boolean =
        dataStore.data.first()[Keys.ROUND_DISPLAY_VISIBLE] ?: true

    override suspend fun setRoundDisplayVisible(visible: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.ROUND_DISPLAY_VISIBLE] = visible }
    }

    override suspend fun isClockVisible(): Boolean =
        dataStore.data.first()[Keys.CLOCK_VISIBLE] ?: true

    override suspend fun setClockVisible(visible: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.CLOCK_VISIBLE] = visible }
    }

    override suspend fun isTotalGameClockDisplayEnabled(): Boolean =
        dataStore.data.first()[Keys.GAME_CLOCK_SHOW_TOTAL_TIME] ?: false

    override suspend fun setTotalGameClockDisplayEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.GAME_CLOCK_SHOW_TOTAL_TIME] = enabled }
    }

    override suspend fun getReplayDurationSeconds(): Int =
        dataStore.data.first()[Keys.REPLAY_DURATION_SECONDS] ?: 10

    override suspend fun saveReplayDurationSeconds(seconds: Int) {
        dataStore.edit { prefs -> prefs[Keys.REPLAY_DURATION_SECONDS] = seconds.coerceIn(5, 20) }
    }

    override suspend fun isAutoReplayOnGoalEnabled(): Boolean =
        dataStore.data.first()[Keys.AUTO_REPLAY_ON_GOAL] ?: true

    override suspend fun setAutoReplayOnGoalEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.AUTO_REPLAY_ON_GOAL] = enabled }
    }

    override suspend fun getGoalReplayDelaySeconds(): Int =
        (dataStore.data.first()[Keys.GOAL_REPLAY_DELAY_SECONDS] ?: 0).coerceIn(0, 20)

    override suspend fun setGoalReplayDelaySeconds(seconds: Int) {
        dataStore.edit { prefs -> prefs[Keys.GOAL_REPLAY_DELAY_SECONDS] = seconds.coerceIn(0, 20) }
    }

    override suspend fun isSaveGoalReplayWithoutPlayingEnabled(): Boolean =
        dataStore.data.first()[Keys.SAVE_GOAL_REPLAY_WITHOUT_PLAYING] ?: false

    override suspend fun setSaveGoalReplayWithoutPlayingEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.SAVE_GOAL_REPLAY_WITHOUT_PLAYING] = enabled }
    }

    // ── Player rosters ───────────────────────────────────────────────────

    override suspend fun getHomeTeamRosterCsv(): String =
        dataStore.data.first()[Keys.HOME_TEAM_ROSTER_CSV] ?: ""

    override suspend fun saveHomeTeamRosterCsv(csv: String) {
        dataStore.edit { prefs -> prefs[Keys.HOME_TEAM_ROSTER_CSV] = csv }
    }

    override suspend fun getAwayTeamRosterCsv(): String =
        dataStore.data.first()[Keys.AWAY_TEAM_ROSTER_CSV] ?: ""

    override suspend fun saveAwayTeamRosterCsv(csv: String) {
        dataStore.edit { prefs -> prefs[Keys.AWAY_TEAM_ROSTER_CSV] = csv }
    }

    // ── YouTube OAuth2 ───────────────────────────────────────────────────────

    override suspend fun getYouTubeOAuthClientId(): String =
        dataStore.data.first()[Keys.YOUTUBE_OAUTH_CLIENT_ID] ?: ""

    override suspend fun saveYouTubeOAuthClientId(clientId: String) {
        dataStore.edit { prefs -> prefs[Keys.YOUTUBE_OAUTH_CLIENT_ID] = clientId }
    }

    override suspend fun getYouTubeAccessToken(): String =
        dataStore.data.first()[Keys.YOUTUBE_ACCESS_TOKEN] ?: ""

    override suspend fun saveYouTubeAccessToken(token: String) {
        dataStore.edit { prefs -> prefs[Keys.YOUTUBE_ACCESS_TOKEN] = token }
    }

    override suspend fun getYouTubeRefreshToken(): String =
        dataStore.data.first()[Keys.YOUTUBE_REFRESH_TOKEN] ?: ""

    override suspend fun saveYouTubeRefreshToken(token: String) {
        dataStore.edit { prefs -> prefs[Keys.YOUTUBE_REFRESH_TOKEN] = token }
    }

    override suspend fun clearYouTubeTokens() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.YOUTUBE_ACCESS_TOKEN)
            prefs.remove(Keys.YOUTUBE_REFRESH_TOKEN)
        }
    }

    override suspend fun getYouTubeBroadcastId(): String? =
        dataStore.data.first()[Keys.YOUTUBE_BROADCAST_ID]

    override suspend fun saveYouTubeBroadcastId(id: String) {
        dataStore.edit { prefs -> prefs[Keys.YOUTUBE_BROADCAST_ID] = id }
    }

    // ── Camera ───────────────────────────────────────────────────────────

    override suspend fun getCameraSource(): CameraSource =
        dataStore.data.first()[Keys.CAMERA_SOURCE]
            ?.let { runCatching { CameraSource.valueOf(it) }.getOrNull() }
            ?: CameraSource.AUTO

    override suspend fun setCameraSource(source: CameraSource) {
        dataStore.edit { prefs -> prefs[Keys.CAMERA_SOURCE] = source.name }
    }
}
