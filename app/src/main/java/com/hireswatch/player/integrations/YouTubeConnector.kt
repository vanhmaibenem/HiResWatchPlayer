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

/**
 * Official YouTube Data API v3 + Google OAuth 2.0 PKCE connector.
 * Imports user's YouTube / YouTube Music playlists and liked videos metadata.
 */
class YouTubeConnector(private val http: OkHttpClient = OkHttpClient()) {

    fun buildAuthorizeUrl(clientId: String, codeChallenge: String): String {
        return Uri.parse("https://accounts.google.com/o/oauth2/v2/auth").buildUpon()
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("client_id", clientId.trim())
            .appendQueryParameter("scope", "https://www.googleapis.com/auth/youtube.readonly")
            .appendQueryParameter("redirect_uri", PlatformType.YOUTUBE.redirectUri)
            .appendQueryParameter("access_type", "offline")
            .appendQueryParameter("prompt", "consent")
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", codeChallenge)
            .build().toString()
    }

    suspend fun exchangeCode(clientId: String, code: String, codeVerifier: String): TokenBundle =
        withContext(Dispatchers.IO) {
            val form = FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("redirect_uri", PlatformType.YOUTUBE.redirectUri)
                .add("client_id", clientId.trim())
                .add("code_verifier", codeVerifier)
                .build()
            val req = Request.Builder()
                .url("https://oauth2.googleapis.com/token")
                .post(form)
                .build()
            http.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error("YouTube token error (${res.code}): $body")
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
                .url("https://oauth2.googleapis.com/token")
                .post(form)
                .build()
            http.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error("YouTube refresh error (${res.code}): $body")
                val j = JSONObject(body)
                TokenBundle(
                    accessToken = j.getString("access_token"),
                    refreshToken = j.optString("refresh_token", refreshToken),
                    expiresAtMs = System.currentTimeMillis() + j.optLong("expires_in", 3600L) * 1000L
                )
            }
        }

    suspend fun importLibrary(accessToken: String): ImportedLibrary = withContext(Dispatchers.IO) {
        val tracksMap = linkedMapOf<String, Track>()
        val playlists = mutableListOf<Playlist>()
        val crossRefs = mutableListOf<PlaylistTrackCrossRef>()

        // Channel display name
        val channelJson = runCatching {
            getJson("https://www.googleapis.com/youtube/v3/channels?part=snippet&mine=true", accessToken)
        }.getOrNull()
        val displayName = channelJson?.optJSONArray("items")
            ?.optJSONObject(0)?.optJSONObject("snippet")?.optString("title")
            ?.takeIf { it.isNotBlank() } ?: "YouTube User"

        // 1. Liked videos
        val liked = runCatching {
            getJson("https://www.googleapis.com/youtube/v3/videos?part=snippet&myRating=like&maxResults=40", accessToken)
        }.getOrNull()
        val likedItems = liked?.optJSONArray("items")
        if (likedItems != null && likedItems.length() > 0) {
            val likedPlId = "youtube_liked"
            var pos = 0
            for (i in 0 until likedItems.length()) {
                val item = likedItems.optJSONObject(i) ?: continue
                val vidId = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                val sn = item.optJSONObject("snippet") ?: continue
                val t = buildTrack(vidId, sn.optString("title"), sn.optString("videoOwnerChannelTitle", sn.optString("channelTitle")), sn.optJSONObject("thumbnails"))
                tracksMap[t.id] = t
                crossRefs.add(PlaylistTrackCrossRef(likedPlId, t.id, pos++))
            }
            playlists.add(Playlist(likedPlId, "YouTube Likes", TrackSource.YOUTUBE, trackCount = pos))
        }

        // 2. User playlists
        val pls = getJson("https://www.googleapis.com/youtube/v3/playlists?part=snippet&mine=true&maxResults=15", accessToken)
        val plItems = pls.optJSONArray("items")
        if (plItems != null) {
            for (i in 0 until plItems.length()) {
                val plObj = plItems.optJSONObject(i) ?: continue
                val extId = plObj.optString("id")
                val plName = plObj.optJSONObject("snippet")?.optString("title", "YouTube Playlist") ?: "YouTube Playlist"
                val plId = "youtube_pl_$extId"

                val itemsJson = runCatching {
                    getJson("https://www.googleapis.com/youtube/v3/playlistItems?part=snippet&playlistId=$extId&maxResults=50", accessToken)
                }.getOrNull()
                val arr = itemsJson?.optJSONArray("items")
                var pos = 0
                if (arr != null) {
                    for (k in 0 until arr.length()) {
                        val sn = arr.optJSONObject(k)?.optJSONObject("snippet") ?: continue
                        val vidId = sn.optJSONObject("resourceId")?.optString("videoId")?.takeIf { it.isNotBlank() } ?: continue
                        val title = sn.optString("title")
                        if (title == "Deleted video" || title == "Private video") continue
                        val channel = sn.optString("videoOwnerChannelTitle", sn.optString("channelTitle"))
                        val t = buildTrack(vidId, title, channel, sn.optJSONObject("thumbnails"))
                        tracksMap[t.id] = t
                        crossRefs.add(PlaylistTrackCrossRef(plId, t.id, pos++))
                    }
                }
                playlists.add(
                    Playlist(
                        id = plId,
                        name = plName,
                        source = TrackSource.YOUTUBE,
                        externalId = extId,
                        externalUrl = "https://music.youtube.com/playlist?list=$extId",
                        trackCount = pos
                    )
                )
            }
        }

        ImportedLibrary(displayName, tracksMap.values.toList(), playlists, crossRefs)
    }

    private fun buildTrack(videoId: String, rawTitle: String, rawChannel: String, thumbs: JSONObject?): Track {
        val url = "https://music.youtube.com/watch?v=$videoId"
        val art = thumbs?.optJSONObject("medium")?.optString("url")
            ?: thumbs?.optJSONObject("default")?.optString("url")
        val cleanedChannel = rawChannel.removeSuffix(" - Topic").ifBlank { "YouTube" }
        return Track(
            id = "youtube_$videoId",
            title = rawTitle.ifBlank { "Video $videoId" },
            artist = cleanedChannel,
            uri = url,
            source = TrackSource.YOUTUBE,
            externalUrl = url,
            artworkUrl = art,
            codecFormat = "YOUTUBE"
        )
    }

    private fun getJson(url: String, token: String): JSONObject {
        val req = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $token")
            .build()
        http.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) error("YouTube API (${res.code}): $body")
            return JSONObject(body)
        }
    }
}
