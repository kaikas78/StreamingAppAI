package com.example.salibandystreamingapp.domain.port.outbound

import com.example.salibandystreamingapp.domain.model.OverlayConfig

interface ConfigurationPort {
    suspend fun getDefaultOverlayConfig(): OverlayConfig
    suspend fun saveDefaultOverlayConfig(config: OverlayConfig)
    suspend fun getYouTubeStreamKey(): String?
    suspend fun saveYouTubeStreamKey(key: String)
    suspend fun getTorneopalApiKey(): String?
    suspend fun saveTorneopalApiKey(key: String)
    suspend fun isTorneopalEnabled(): Boolean
    suspend fun setTorneopalEnabled(enabled: Boolean)

    // ── Scoreboard appearance ─────────────────────────────────────────────
    suspend fun getHomeTeamLogoUrl(): String
    suspend fun saveHomeTeamLogoUrl(url: String)
    suspend fun getAwayTeamLogoUrl(): String
    suspend fun saveAwayTeamLogoUrl(url: String)
    /** Hex color string, e.g. "#CC000000". Default: semi-transparent black. */
    suspend fun getScoreboardBgColor(): String
    suspend fun saveScoreboardBgColor(color: String)
    /** Hex color string, e.g. "#FFFFFFFF". Default: white. */
    suspend fun getScoreboardTextColor(): String
    suspend fun saveScoreboardTextColor(color: String)

    // ── Goal notification banner ──────────────────────────────────────────
    /** Whether the goal scorer / assist banner should be shown after each goal. */
    suspend fun isGoalNotificationEnabled(): Boolean
    suspend fun setGoalNotificationEnabled(enabled: Boolean)
    /** Hex color string for the banner background. Default: semi-transparent black. */
    suspend fun getGoalBannerBgColor(): String
    suspend fun saveGoalBannerBgColor(color: String)
    /** Hex color string for the banner text. Default: white. */
    suspend fun getGoalBannerTextColor(): String
    suspend fun saveGoalBannerTextColor(color: String)
}
