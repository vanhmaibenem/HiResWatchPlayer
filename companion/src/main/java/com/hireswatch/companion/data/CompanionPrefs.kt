package com.hireswatch.companion.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class CompanionPrefs(context: Context) {

    private val prefs = context.getSharedPreferences("hires_companion_prefs", Context.MODE_PRIVATE)

    var pendingVerifier: String
        get() = prefs.getString("oauth_verifier", "") ?: ""
        set(value) { prefs.edit().putString("oauth_verifier", value).apply() }

    var pendingPlatform: String
        get() = prefs.getString("oauth_platform", "") ?: ""
        set(value) { prefs.edit().putString("oauth_platform", value).apply() }

    var watchWifiIp: String
        get() = prefs.getString("watch_wifi_ip", "") ?: ""
        set(value) { prefs.edit().putString("watch_wifi_ip", value.trim()).apply() }

    var subsonicConfig: SubsonicConfig
        get() = SubsonicConfig(
            serverUrl = prefs.getString("sub_url", "") ?: "",
            username = prefs.getString("sub_user", "") ?: "",
            password = prefs.getString("sub_pass", "") ?: ""
        )
        set(value) {
            prefs.edit()
                .putString("sub_url", value.serverUrl.trim().trimEnd('/'))
                .putString("sub_user", value.username.trim())
                .putString("sub_pass", value.password)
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
            .putInt("${p}_imported_count", account.importedCount)
            .apply()
    }

    fun disconnect(platform: PlatformType) {
        val cur = getAccount(platform)
        saveAccount(cur.copy(accessToken = "", refreshToken = "", expiresAtMs = 0L, displayName = "", importedCount = 0))
    }

    fun saveImportedTracks(tracks: List<ImportedTrack>) {
        // Merge by track ID so connecting Spotify + YouTube + SoundCloud preserves all
        val map = linkedMapOf<String, ImportedTrack>()
        getImportedTracks().forEach { map[it.id] = it }
        tracks.forEach { map[it.id] = it }

        val arr = JSONArray()
        map.values.take(300).forEach { t ->
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("title", t.title)
                    .put("artist", t.artist)
                    .put("album", t.album)
                    .put("durationMs", t.durationMs)
                    .put("uri", t.uri)
                    .put("source", t.source)
                    .put("externalUrl", t.externalUrl ?: "")
                    .put("artworkUrl", t.artworkUrl ?: "")
                    .put("codecFormat", t.codecFormat)
                    .put("scDownloadable", t.soundCloudDownloadable)
                    .put("scDownloadUrl", t.soundCloudDownloadUrl ?: "")
            )
        }
        prefs.edit().putString("imported_tracks_json", arr.toString()).apply()
    }

    fun getImportedTracks(): List<ImportedTrack> {
        val raw = prefs.getString("imported_tracks_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        ImportedTrack(
                            id = o.optString("id"),
                            title = o.optString("title"),
                            artist = o.optString("artist"),
                            album = o.optString("album"),
                            durationMs = o.optLong("durationMs"),
                            uri = o.optString("uri"),
                            source = o.optString("source"),
                            externalUrl = o.optString("externalUrl").takeIf { it.isNotBlank() },
                            artworkUrl = o.optString("artworkUrl").takeIf { it.isNotBlank() },
                            codecFormat = o.optString("codecFormat"),
                            soundCloudDownloadable = o.optBoolean("scDownloadable", false),
                            soundCloudDownloadUrl = o.optString("scDownloadUrl").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun buildAuthSyncPayloadJson(): String {
        val accountsArr = JSONArray()
        PlatformType.entries.forEach { p ->
            val a = getAccount(p)
            accountsArr.put(
                JSONObject()
                    .put("platform", a.platform.name)
                    .put("clientId", a.clientId)
                    .put("accessToken", a.accessToken)
                    .put("refreshToken", a.refreshToken)
                    .put("expiresAtMs", a.expiresAtMs)
                    .put("displayName", a.displayName)
                    .put("importedCount", a.importedCount)
            )
        }
        val tracksArr = JSONArray()
        getImportedTracks().forEach { t ->
            tracksArr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("title", t.title)
                    .put("artist", t.artist)
                    .put("album", t.album)
                    .put("durationMs", t.durationMs)
                    .put("uri", t.uri)
                    .put("source", t.source)
                    .put("externalUrl", t.externalUrl ?: "")
                    .put("artworkUrl", t.artworkUrl ?: "")
                    .put("codecFormat", t.codecFormat)
            )
        }
        return JSONObject()
            .put("accounts", accountsArr)
            .put("tracks", tracksArr)
            .toString()
    }
}
