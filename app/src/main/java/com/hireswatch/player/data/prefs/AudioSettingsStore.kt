package com.hireswatch.player.data.prefs

import android.content.Context
import com.hireswatch.player.data.model.LoudnessTarget
import com.hireswatch.player.data.model.NormalizationMode
import com.hireswatch.player.data.model.PlatformAccount
import com.hireswatch.player.data.model.PlatformType

/**
 * Persistent settings store for DSP/EQ preset, custom 10-band EQ curve,
 * LUFS loudness normalization, OAuth 2.0 PKCE tokens, and standby playback snapshot.
 */
class AudioSettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("hires_watch_prefs", Context.MODE_PRIVATE)

    var selectedPresetId: String
        get() = prefs.getString("eq_preset_id", "pure_lossless") ?: "pure_lossless"
        set(value) { prefs.edit().putString("eq_preset_id", value).apply() }

    var customBandGainsDb: FloatArray
        get() {
            val raw = prefs.getString("custom_eq_bands", null) ?: return FloatArray(10)
            val parsed = raw.split(",").mapNotNull { it.toFloatOrNull() }
            return FloatArray(10) { idx -> parsed.getOrElse(idx) { 0f } }
        }
        set(value) {
            prefs.edit().putString("custom_eq_bands", value.joinToString(",")).apply()
        }

    var extraBassDb: Float
        get() = prefs.getFloat("extra_bass_db", 0f)
        set(value) { prefs.edit().putFloat("extra_bass_db", value.coerceIn(0f, 10f)).apply() }

    var limiterEnabled: Boolean
        get() = prefs.getBoolean("limiter_enabled", true)
        set(value) { prefs.edit().putBoolean("limiter_enabled", value).apply() }

    var normalizationMode: NormalizationMode
        get() {
            val raw = prefs.getString("norm_mode", NormalizationMode.SMART_LIMIT.name)
            return runCatching { NormalizationMode.valueOf(raw!!) }.getOrDefault(NormalizationMode.SMART_LIMIT)
        }
        set(value) { prefs.edit().putString("norm_mode", value.name).apply() }

    var loudnessTarget: LoudnessTarget
        get() {
            val raw = prefs.getString("norm_target", LoudnessTarget.STREAMING.name)
            return runCatching { LoudnessTarget.valueOf(raw!!) }.getOrDefault(LoudnessTarget.STREAMING)
        }
        set(value) { prefs.edit().putString("norm_target", value.name).apply() }

    var pendingOAuthVerifier: String
        get() = prefs.getString("oauth_verifier", "") ?: ""
        set(value) { prefs.edit().putString("oauth_verifier", value).apply() }

    var pendingOAuthPlatform: String
        get() = prefs.getString("oauth_platform", "") ?: ""
        set(value) { prefs.edit().putString("oauth_platform", value).apply() }

    // Standby Tile / Complication / Ongoing Activity snapshot
    var lastPlayingTitle: String
        get() = prefs.getString("last_playing_title", "HiRes Watch") ?: "HiRes Watch"
        set(value) { prefs.edit().putString("last_playing_title", value).apply() }

    var lastPlayingArtist: String
        get() = prefs.getString("last_playing_artist", "Chạm để mở nhạc") ?: "Chạm để mở nhạc"
        set(value) { prefs.edit().putString("last_playing_artist", value).apply() }

    var lastPlayingBadge: String
        get() = prefs.getString("last_playing_badge", "LOSSLESS") ?: "LOSSLESS"
        set(value) { prefs.edit().putString("last_playing_badge", value).apply() }

    var lastIsPlaying: Boolean
        get() = prefs.getBoolean("last_is_playing", false)
        set(value) { prefs.edit().putBoolean("last_is_playing", value).apply() }

    fun saveNowPlayingSnapshot(title: String, artist: String, badge: String, isPlaying: Boolean) {
        prefs.edit()
            .putString("last_playing_title", title)
            .putString("last_playing_artist", artist)
            .putString("last_playing_badge", badge)
            .putBoolean("last_is_playing", isPlaying)
            .apply()
    }

    fun getAccount(platform: PlatformType): PlatformAccount {
        val p = platform.name.lowercase()
        return PlatformAccount(
            platform = platform,
            clientId = prefs.getString("${p}_client_id", "") ?: "",
            accessToken = prefs.getString("${p}_access_token", "") ?: "",
            refreshToken = prefs.getString("${p}_refresh_token", "") ?: "",
            expiresAtMs = prefs.getLong("${p}_expires_at", 0L),
            displayName = prefs.getString("${p}_display_name", "") ?: "",
            lastSyncMs = prefs.getLong("${p}_last_sync", 0L),
            importedCount = prefs.getInt("${p}_imported_count", 0)
        )
    }

    fun saveAccount(account: PlatformAccount) {
        val p = account.platform.name.lowercase()
        prefs.edit()
            .putString("${p}_client_id", account.clientId.trim())
            .putString("${p}_access_token", account.accessToken)
            .putString("${p}_refresh_token", account.refreshToken)
            .putLong("${p}_expires_at", account.expiresAtMs)
            .putString("${p}_display_name", account.displayName)
            .putLong("${p}_last_sync", account.lastSyncMs)
            .putInt("${p}_imported_count", account.importedCount)
            .apply()
    }

    fun clearTokens(platform: PlatformType) {
        val existing = getAccount(platform)
        saveAccount(
            existing.copy(
                accessToken = "",
                refreshToken = "",
                expiresAtMs = 0L,
                displayName = ""
            )
        )
    }
}
