package com.hireswatch.player.integrations

import android.net.Uri
import com.hireswatch.player.data.model.PlatformType
import com.hireswatch.player.data.model.Playlist
import com.hireswatch.player.data.model.PlaylistTrackCrossRef
import com.hireswatch.player.data.model.Track
import com.hireswatch.player.data.model.TrackSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * Official SoundCloud API + OAuth 2.0 PKCE connector.
 * Imports liked tracks and playlists; uses official stream/download endpoints when available.
 */
class SoundCloudConnector(private val http: OkHttpClient = OkHttpClient()) {

    fun buildAuthorizeUrl(clientId: String, codeChallenge: String): String {
        return Uri.parse("https://secure.soundcloud.com/authorize").buildUpon()
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("client_id", clientId.trim())
            .appendQueryParameter("redirect_uri", PlatformType.SOUNDCLOUD.redirectUri)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", codeChallenge)
            .build().toString()
    }

    suspend fun exchangeCode(clientId: String, code: String, codeVerifier: String): TokenBundle =
        withContext(Dispatchers.IO) {
            val form = FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("redirect_uri", PlatformType.SOUNDCLOUD.redirectUri)
                .add("client_id", clientId.trim())
                .add("code_verifier", codeVerifier)
                .build()
            val req = Request.Builder()
                .url("https://secure.soundcloud.com/oauth/token")
                .post(form)
                .build()
            http.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error("SoundCloud token error (${res.code}): $body")
                val j = JSONObject(body)
                TokenBundle(
                    accessToken = j.getString("access_token"),
                    refreshToken = j.optString("refresh_token", ""),
                    expiresAtMs = System.currentTimeMillis() + j.optLong("expires_in", 3600L) * 1000L
                )
            }
        }

    suspend fun refreshToken(clientId: String, refreshToken: String): TokenBundle =
        withContext(Dispatchers.IO) {
            val form = FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("refresh_token", refreshToken)
                .add("client_id", clientId.trim())
                .build()
            val req = Request.Builder()
                .url("https://secure.soundcloud.com/oauth/token")
                .post(form)
                .build()
            http.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error("SoundCloud refresh error (${res.code}): $body")
                val j = JSONObject(body)
                TokenBundle(
                    accessToken = j.getString("access_token"),
                    refreshToken = j.optString("refresh_token", refreshToken),
                    expiresAtMs = System.currentTimeMillis() + j.optLong("expires_in", 3600L) * 1000L
                )
            }
        }

    suspend fun importLibrary(accessToken: String): ImportedLibrary = withContext(Dispatchers.IO) {
        val me = JSONObject(getRaw("https://api.soundcloud.com/me", accessToken))
        val displayName = me.optString("username", "SoundCloud User")

        val tracksMap = linkedMapOf<String, Track>()
        val playlists = mutableListOf<Playlist>()
        val crossRefs = mutableListOf<PlaylistTrackCrossRef>()

        // 1. Liked tracks
        val likesRaw = runCatching {
            getRaw("https://api.soundcloud.com/me/likes/tracks?limit=50", accessToken)
        }.getOrNull()
        val likesArr = parseArrayFlexible(likesRaw)
        if (likesArr.length() > 0) {
            val likesPlId = "soundcloud_likes"
            var pos = 0
            for (i in 0 until likesArr.length()) {
                val obj = likesArr.optJSONObject(i) ?: continue
                val t = parseTrack(obj) ?: continue
                tracksMap[t.id] = t
                crossRefs.add(PlaylistTrackCrossRef(likesPlId, t.id, pos++))
            }
            playlists.add(Playlist(likesPlId, "SoundCloud Likes", TrackSource.SOUNDCLOUD, trackCount = pos))
        }

        // 2. Playlists
        val plsRaw = runCatching {
            getRaw("https://api.soundcloud.com/me/playlists?limit=20", accessToken)
        }.getOrNull()
        val plsArr = parseArrayFlexible(plsRaw)
        for (i in 0 until plsArr.length()) {
            val plObj = plsArr.optJSONObject(i) ?: continue
            val extId = plObj.optString("id")
            val plName = plObj.optString("title", "SoundCloud Playlist")
            val plId = "soundcloud_pl_$extId"
            val trArr = plObj.optJSONArray("tracks")
            var pos = 0
            if (trArr != null) {
                for (k in 0 until trArr.length()) {
                    val t = parseTrack(trArr.optJSONObject(k) ?: continue) ?: continue
                    tracksMap[t.id] = t
                    crossRefs.add(PlaylistTrackCrossRef(plId, t.id, pos++))
                }
            }
            playlists.add(
                Playlist(
                    id = plId,
                    name = plName,
                    source = TrackSource.SOUNDCLOUD,
                    externalId = extId,
                    externalUrl = plObj.optString("permalink_url").takeIf { it.isNotBlank() },
                    trackCount = pos
                )
            )
        }

        ImportedLibrary(displayName, tracksMap.values.toList(), playlists, crossRefs)
    }

    private fun parseTrack(obj: JSONObject): Track? {
        val id = obj.optString("id").takeIf { it.isNotBlank() } ?: return null
        val title = obj.optString("title").takeIf { it.isNotBlank() } ?: return null
        val artist = obj.optJSONObject("user")?.optString("username").orEmpty().ifBlank { "SoundCloud" }
        val permalink = obj.optString("permalink_url").takeIf { it.isNotBlank() }
        val streamUrl = obj.optString("stream_url").takeIf { it.isNotBlank() }
        val art = obj.optString("artwork_url").takeIf { it.isNotBlank() }

        return Track(
            id = "soundcloud_$id",
            title = title,
            artist = artist,
            durationMs = obj.optLong("duration", 0L),
            uri = streamUrl ?: permalink ?: "soundcloud:track:$id",
            source = TrackSource.SOUNDCLOUD,
            externalUrl = permalink,
            artworkUrl = art,
            codecFormat = if (streamUrl != null) "SC STREAM" else "SOUNDCLOUD"
        )
    }

    private fun parseArrayFlexible(raw: String?): JSONArray {
        if (raw.isNullOrBlank()) return JSONArray()
        val trimmed = raw.trim()
        return if (trimmed.startsWith("[")) {
            JSONArray(trimmed)
        } else {
            runCatching { JSONObject(trimmed).optJSONArray("collection") ?: JSONArray() }
                .getOrDefault(JSONArray())
        }
    }

    private fun getRaw(url: String, token: String): String {
        val req = Request.Builder()
            .url(url)
            .addHeader("Authorization", "OAuth $token")
            .build()
        http.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) error("SoundCloud API (${res.code}): $body")
            return body
        }
    }
}
