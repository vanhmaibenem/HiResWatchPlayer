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
import org.json.JSONObject

data class TokenBundle(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long
)

data class ImportedLibrary(
    val displayName: String,
    val tracks: List<Track>,
    val playlists: List<Playlist>,
    val crossRefs: List<PlaylistTrackCrossRef>
)

/**
 * Official Spotify Web API + OAuth 2.0 PKCE connector.
 * Imports user's Saved Tracks (Liked Songs) and Playlists metadata,
 * which are automatically matched to local FLAC/WAV files when available.
 */
class SpotifyConnector(private val http: OkHttpClient = OkHttpClient()) {

    fun buildAuthorizeUrl(clientId: String, codeChallenge: String): String {
        return Uri.parse("https://accounts.spotify.com/authorize").buildUpon()
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("client_id", clientId.trim())
            .appendQueryParameter("scope", "user-library-read playlist-read-private playlist-read-collaborative")
            .appendQueryParameter("redirect_uri", PlatformType.SPOTIFY.redirectUri)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", codeChallenge)
            .build().toString()
    }

    suspend fun exchangeCode(clientId: String, code: String, codeVerifier: String): TokenBundle =
        withContext(Dispatchers.IO) {
            val form = FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("redirect_uri", PlatformType.SPOTIFY.redirectUri)
                .add("client_id", clientId.trim())
                .add("code_verifier", codeVerifier)
                .build()
            val req = Request.Builder()
                .url("https://accounts.spotify.com/api/token")
                .post(form)
                .build()
            http.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error("Spotify token error (${res.code}): $body")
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
                .url("https://accounts.spotify.com/api/token")
                .post(form)
                .build()
            http.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error("Spotify refresh error (${res.code}): $body")
                val j = JSONObject(body)
                TokenBundle(
                    accessToken = j.getString("access_token"),
                    refreshToken = j.optString("refresh_token", refreshToken),
                    expiresAtMs = System.currentTimeMillis() + j.optLong("expires_in", 3600L) * 1000L
                )
            }
        }

    suspend fun importLibrary(accessToken: String): ImportedLibrary = withContext(Dispatchers.IO) {
        val profile = getJson("https://api.spotify.com/v1/me", accessToken)
        val displayName = profile.optString("display_name", "Spotify User")

        val tracksMap = linkedMapOf<String, Track>()
        val playlists = mutableListOf<Playlist>()
        val crossRefs = mutableListOf<PlaylistTrackCrossRef>()

        // 1. Saved / Liked tracks
        val saved = getJson("https://api.spotify.com/v1/me/tracks?limit=50", accessToken)
        val savedItems = saved.optJSONArray("items")
        if (savedItems != null) {
            val likedPlaylistId = "spotify_liked_tracks"
            var pos = 0
            for (i in 0 until savedItems.length()) {
                val trackObj = savedItems.optJSONObject(i)?.optJSONObject("track") ?: continue
                val t = parseSpotifyTrack(trackObj) ?: continue
                tracksMap[t.id] = t
                crossRefs.add(PlaylistTrackCrossRef(likedPlaylistId, t.id, pos++))
            }
            if (pos > 0) {
                playlists.add(
                    Playlist(
                        id = likedPlaylistId,
                        name = "Spotify Liked Songs",
                        source = TrackSource.SPOTIFY,
                        trackCount = pos
                    )
                )
            }
        }

        // 2. User playlists (first 15 playlists, first 50 tracks each)
        val pls = getJson("https://api.spotify.com/v1/me/playlists?limit=15", accessToken)
        val plItems = pls.optJSONArray("items")
        if (plItems != null) {
            for (i in 0 until plItems.length()) {
                val plObj = plItems.optJSONObject(i) ?: continue
                val extId = plObj.optString("id")
                val name = plObj.optString("name", "Spotify Playlist")
                val extUrl = plObj.optJSONObject("external_urls")?.optString("spotify")
                val plId = "spotify_pl_$extId"

                val ptJson = runCatching {
                    getJson("https://api.spotify.com/v1/playlists/$extId/tracks?limit=50", accessToken)
                }.getOrNull()
                val ptItems = ptJson?.optJSONArray("items")
                var pos = 0
                if (ptItems != null) {
                    for (k in 0 until ptItems.length()) {
                        val trObj = ptItems.optJSONObject(k)?.optJSONObject("track") ?: continue
                        val t = parseSpotifyTrack(trObj) ?: continue
                        tracksMap[t.id] = t
                        crossRefs.add(PlaylistTrackCrossRef(plId, t.id, pos++))
                    }
                }
                playlists.add(
                    Playlist(
                        id = plId,
                        name = name,
                        source = TrackSource.SPOTIFY,
                        externalId = extId,
                        externalUrl = extUrl,
                        trackCount = pos
                    )
                )
            }
        }

        ImportedLibrary(displayName, tracksMap.values.toList(), playlists, crossRefs)
    }

    private fun parseSpotifyTrack(obj: JSONObject): Track? {
        val rawId = obj.optString("id").takeIf { it.isNotBlank() } ?: return null
        val title = obj.optString("name").takeIf { it.isNotBlank() } ?: return null
        val artistsArr = obj.optJSONArray("artists")
        val artist = buildString {
            if (artistsArr != null) {
                for (i in 0 until artistsArr.length()) {
                    if (i > 0) append(", ")
                    append(artistsArr.optJSONObject(i)?.optString("name").orEmpty())
                }
            }
        }.ifBlank { "Unknown Artist" }
        val albumObj = obj.optJSONObject("album")
        val album = albumObj?.optString("name").orEmpty()
        val images = albumObj?.optJSONArray("images")
        val art = images?.optJSONObject(0)?.optString("url")
        val extUrl = obj.optJSONObject("external_urls")?.optString("spotify")

        return Track(
            id = "spotify_$rawId",
            title = title,
            artist = artist,
            album = album,
            durationMs = obj.optLong("duration_ms", 0L),
            uri = extUrl ?: "spotify:track:$rawId",
            source = TrackSource.SPOTIFY,
            externalUrl = extUrl,
            artworkUrl = art,
            codecFormat = "SPOTIFY"
        )
    }

    private fun getJson(url: String, token: String): JSONObject {
        val req = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $token")
            .build()
        http.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) error("Spotify API (${res.code}): $body")
            return JSONObject(body)
        }
    }
}
