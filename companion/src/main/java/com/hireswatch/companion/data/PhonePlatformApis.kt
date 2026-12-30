package com.hireswatch.companion.data

import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.security.SecureRandom

object PkceHelper {
    private val rng = SecureRandom()

    fun generateVerifier(): String {
        val bytes = ByteArray(48)
        rng.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun generateChallenge(verifier: String): String {
        val hash = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(hash, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }
}

data class TokenBundle(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long
)

data class PlatformSyncOutput(
    val displayName: String,
    val tracks: List<ImportedTrack>
)

/**
 * Official OAuth 2.0 PKCE + REST API clients for Spotify, YouTube Music, and SoundCloud
 * running on the Phone Companion app, plus official SoundCloud downloadable master fetcher.
 */
class PhonePlatformApis(private val http: OkHttpClient = OkHttpClient()) {

    fun buildAuthorizeUrl(platform: PlatformType, clientId: String, challenge: String): String {
        return when (platform) {
            PlatformType.SPOTIFY -> Uri.parse("https://accounts.spotify.com/authorize").buildUpon()
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("client_id", clientId.trim())
                .appendQueryParameter("scope", "user-library-read playlist-read-private playlist-read-collaborative")
                .appendQueryParameter("redirect_uri", platform.redirectUri)
                .appendQueryParameter("code_challenge_method", "S256")
                .appendQueryParameter("code_challenge", challenge)
                .build().toString()

            PlatformType.YOUTUBE -> Uri.parse("https://accounts.google.com/o/oauth2/v2/auth").buildUpon()
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("client_id", clientId.trim())
                .appendQueryParameter("scope", "https://www.googleapis.com/auth/youtube.readonly")
                .appendQueryParameter("redirect_uri", platform.redirectUri)
                .appendQueryParameter("access_type", "offline")
                .appendQueryParameter("prompt", "consent")
                .appendQueryParameter("code_challenge_method", "S256")
                .appendQueryParameter("code_challenge", challenge)
                .build().toString()

            PlatformType.SOUNDCLOUD -> Uri.parse("https://secure.soundcloud.com/authorize").buildUpon()
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("client_id", clientId.trim())
                .appendQueryParameter("redirect_uri", platform.redirectUri)
                .appendQueryParameter("code_challenge_method", "S256")
                .appendQueryParameter("code_challenge", challenge)
                .build().toString()
        }
    }

    suspend fun exchangeCode(
        platform: PlatformType,
        clientId: String,
        code: String,
        verifier: String
    ): TokenBundle = withContext(Dispatchers.IO) {
        val tokenUrl = when (platform) {
            PlatformType.SPOTIFY -> "https://accounts.spotify.com/api/token"
            PlatformType.YOUTUBE -> "https://oauth2.googleapis.com/token"
            PlatformType.SOUNDCLOUD -> "https://secure.soundcloud.com/oauth/token"
        }
        val form = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("redirect_uri", platform.redirectUri)
            .add("client_id", clientId.trim())
            .add("code_verifier", verifier)
            .build()
        val req = Request.Builder().url(tokenUrl).post(form).build()
        http.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) error("${platform.label} token (${res.code}): $body")
            val j = JSONObject(body)
            TokenBundle(
                accessToken = j.getString("access_token"),
                refreshToken = j.optString("refresh_token", ""),
                expiresAtMs = System.currentTimeMillis() + j.optLong("expires_in", 3600L) * 1000L
            )
        }
    }

    suspend fun refreshToken(
        platform: PlatformType,
        clientId: String,
        refreshToken: String
    ): TokenBundle = withContext(Dispatchers.IO) {
        val tokenUrl = when (platform) {
            PlatformType.SPOTIFY -> "https://accounts.spotify.com/api/token"
            PlatformType.YOUTUBE -> "https://oauth2.googleapis.com/token"
            PlatformType.SOUNDCLOUD -> "https://secure.soundcloud.com/oauth/token"
        }
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("client_id", clientId.trim())
            .build()
        val req = Request.Builder().url(tokenUrl).post(form).build()
        http.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) error("${platform.label} refresh (${res.code}): $body")
            val j = JSONObject(body)
            TokenBundle(
                accessToken = j.getString("access_token"),
                refreshToken = j.optString("refresh_token", refreshToken),
                expiresAtMs = System.currentTimeMillis() + j.optLong("expires_in", 3600L) * 1000L
            )
        }
    }

    suspend fun importTracks(platform: PlatformType, accessToken: String): PlatformSyncOutput =
        withContext(Dispatchers.IO) {
            when (platform) {
                PlatformType.SPOTIFY -> importSpotify(accessToken)
                PlatformType.YOUTUBE -> importYouTube(accessToken)
                PlatformType.SOUNDCLOUD -> importSoundCloud(accessToken)
            }
        }

    private fun importSpotify(token: String): PlatformSyncOutput {
        val me = JSONObject(httpGet("https://api.spotify.com/v1/me", "Bearer $token"))
        val name = me.optString("display_name", "Spotify")
        val tracks = linkedMapOf<String, ImportedTrack>()

        val saved = JSONObject(httpGet("https://api.spotify.com/v1/me/tracks?limit=50", "Bearer $token"))
        val items = saved.optJSONArray("items") ?: JSONArray()
        for (i in 0 until items.length()) {
            val t = items.optJSONObject(i)?.optJSONObject("track") ?: continue
            parseSpotifyTrack(t)?.let { tracks[it.id] = it }
        }

        val pls = runCatching {
            JSONObject(httpGet("https://api.spotify.com/v1/me/playlists?limit=10", "Bearer $token"))
        }.getOrNull()?.optJSONArray("items")
        if (pls != null) {
            for (i in 0 until pls.length()) {
                val plId = pls.optJSONObject(i)?.optString("id")?.takeIf { it.isNotBlank() } ?: continue
                val pt = runCatching {
                    JSONObject(httpGet("https://api.spotify.com/v1/playlists/$plId/tracks?limit=40", "Bearer $token"))
                }.getOrNull()?.optJSONArray("items") ?: continue
                for (k in 0 until pt.length()) {
                    val t = pt.optJSONObject(k)?.optJSONObject("track") ?: continue
                    parseSpotifyTrack(t)?.let { tracks[it.id] = it }
                }
            }
        }
        return PlatformSyncOutput(name, tracks.values.toList())
    }

    private fun parseSpotifyTrack(obj: JSONObject): ImportedTrack? {
        val id = obj.optString("id").takeIf { it.isNotBlank() } ?: return null
        val title = obj.optString("name").takeIf { it.isNotBlank() } ?: return null
        val artistsArr = obj.optJSONArray("artists")
        val artist = buildString {
            if (artistsArr != null) {
                for (i in 0 until artistsArr.length()) {
                    if (i > 0) append(", ")
                    append(artistsArr.optJSONObject(i)?.optString("name").orEmpty())
                }
            }
        }.ifBlank { "Unknown" }
        val albumObj = obj.optJSONObject("album")
        val extUrl = obj.optJSONObject("external_urls")?.optString("spotify")
        return ImportedTrack(
            id = "spotify_$id",
            title = title,
            artist = artist,
            album = albumObj?.optString("name").orEmpty(),
            durationMs = obj.optLong("duration_ms"),
            uri = extUrl ?: "spotify:track:$id",
            source = "SPOTIFY",
            externalUrl = extUrl,
            artworkUrl = albumObj?.optJSONArray("images")?.optJSONObject(0)?.optString("url"),
            codecFormat = "SPOTIFY"
        )
    }

    private fun importYouTube(token: String): PlatformSyncOutput {
        val ch = runCatching {
            JSONObject(httpGet("https://www.googleapis.com/youtube/v3/channels?part=snippet&mine=true", "Bearer $token"))
        }.getOrNull()
        val name = ch?.optJSONArray("items")?.optJSONObject(0)?.optJSONObject("snippet")
            ?.optString("title")?.takeIf { it.isNotBlank() } ?: "YouTube"
        val tracks = linkedMapOf<String, ImportedTrack>()

        val liked = runCatching {
            JSONObject(httpGet("https://www.googleapis.com/youtube/v3/videos?part=snippet&myRating=like&maxResults=40", "Bearer $token"))
        }.getOrNull()?.optJSONArray("items")
        if (liked != null) {
            for (i in 0 until liked.length()) {
                val item = liked.optJSONObject(i) ?: continue
                val vidId = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                val sn = item.optJSONObject("snippet") ?: continue
                val url = "https://music.youtube.com/watch?v=$vidId"
                tracks["youtube_$vidId"] = ImportedTrack(
                    id = "youtube_$vidId",
                    title = sn.optString("title", vidId),
                    artist = sn.optString("channelTitle", "YouTube").removeSuffix(" - Topic"),
                    uri = url,
                    source = "YOUTUBE",
                    externalUrl = url,
                    codecFormat = "YOUTUBE"
                )
            }
        }

        val pls = runCatching {
            JSONObject(httpGet("https://www.googleapis.com/youtube/v3/playlists?part=snippet&mine=true&maxResults=10", "Bearer $token"))
        }.getOrNull()?.optJSONArray("items")
        if (pls != null) {
            for (i in 0 until pls.length()) {
                val plId = pls.optJSONObject(i)?.optString("id")?.takeIf { it.isNotBlank() } ?: continue
                val pt = runCatching {
                    JSONObject(httpGet("https://www.googleapis.com/youtube/v3/playlistItems?part=snippet&playlistId=$plId&maxResults=40", "Bearer $token"))
                }.getOrNull()?.optJSONArray("items") ?: continue
                for (k in 0 until pt.length()) {
                    val sn = pt.optJSONObject(k)?.optJSONObject("snippet") ?: continue
                    val vidId = sn.optJSONObject("resourceId")?.optString("videoId")?.takeIf { it.isNotBlank() } ?: continue
                    val title = sn.optString("title")
                    if (title == "Deleted video" || title == "Private video") continue
                    val url = "https://music.youtube.com/watch?v=$vidId"
                    tracks["youtube_$vidId"] = ImportedTrack(
                        id = "youtube_$vidId",
                        title = title,
                        artist = sn.optString("videoOwnerChannelTitle", sn.optString("channelTitle", "YouTube"))
                            .removeSuffix(" - Topic"),
                        uri = url,
                        source = "YOUTUBE",
                        externalUrl = url,
                        codecFormat = "YOUTUBE"
                    )
                }
            }
        }
        return PlatformSyncOutput(name, tracks.values.toList())
    }

    private fun importSoundCloud(token: String): PlatformSyncOutput {
        val me = JSONObject(httpGet("https://api.soundcloud.com/me", "OAuth $token"))
        val name = me.optString("username", "SoundCloud")
        val tracks = linkedMapOf<String, ImportedTrack>()

        val likesRaw = runCatching {
            httpGet("https://api.soundcloud.com/me/likes/tracks?limit=50", "OAuth $token")
        }.getOrNull()
        val arr = parseScArray(likesRaw)
        for (i in 0 until arr.length()) {
            parseSoundCloudTrack(arr.optJSONObject(i) ?: continue)?.let { tracks[it.id] = it }
        }

        val plsRaw = runCatching {
            httpGet("https://api.soundcloud.com/me/playlists?limit=15", "OAuth $token")
        }.getOrNull()
        val pls = parseScArray(plsRaw)
        for (i in 0 until pls.length()) {
            val trArr = pls.optJSONObject(i)?.optJSONArray("tracks") ?: continue
            for (k in 0 until trArr.length()) {
                parseSoundCloudTrack(trArr.optJSONObject(k) ?: continue)?.let { tracks[it.id] = it }
            }
        }
        return PlatformSyncOutput(name, tracks.values.toList())
    }

    private fun parseSoundCloudTrack(obj: JSONObject): ImportedTrack? {
        val id = obj.optString("id").takeIf { it.isNotBlank() } ?: return null
        val title = obj.optString("title").takeIf { it.isNotBlank() } ?: return null
        val artist = obj.optJSONObject("user")?.optString("username").orEmpty().ifBlank { "SoundCloud" }
        val downloadable = obj.optBoolean("downloadable", false)
        val downloadUrl = obj.optString("download_url").takeIf { it.isNotBlank() }
        val streamUrl = obj.optString("stream_url").takeIf { it.isNotBlank() }
        val permalink = obj.optString("permalink_url").takeIf { it.isNotBlank() }

        return ImportedTrack(
            id = "soundcloud_$id",
            title = title,
            artist = artist,
            durationMs = obj.optLong("duration"),
            uri = streamUrl ?: permalink ?: "soundcloud:track:$id",
            source = "SOUNDCLOUD",
            externalUrl = permalink,
            artworkUrl = obj.optString("artwork_url").takeIf { it.isNotBlank() },
            codecFormat = if (downloadable && downloadUrl != null) "SC MASTER" else "SOUNDCLOUD",
            soundCloudDownloadable = downloadable && downloadUrl != null,
            soundCloudDownloadUrl = downloadUrl
        )
    }

    /**
     * Downloads an official artist-authorized SoundCloud master file (WAV/FLAC/MP3)
     * via the official `download_url` endpoint with OAuth token.
     */
    suspend fun downloadOfficialSoundCloudMaster(
        track: ImportedTrack,
        accessToken: String,
        destDir: File
    ): File = withContext(Dispatchers.IO) {
        val url = track.soundCloudDownloadUrl
            ?: error("Bài hát này chưa được nghệ sĩ bật tải chính thức trên SoundCloud.")
        val req = Request.Builder()
            .url(url)
            .addHeader("Authorization", "OAuth $accessToken")
            .build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) error("Lỗi tải SoundCloud (${res.code})")
            val ctype = res.header("Content-Type").orEmpty().lowercase()
            val disp = res.header("Content-Disposition").orEmpty()
            val ext = when {
                disp.contains(".flac", true) || ctype.contains("flac") -> "flac"
                disp.contains(".wav", true) || ctype.contains("wav") -> "wav"
                disp.contains(".m4a", true) || ctype.contains("mp4") -> "m4a"
                else -> "mp3"
            }
            val safeName = "${track.artist} - ${track.title}"
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .take(80) + ".$ext"
            val outFile = File(destDir, safeName)
            res.body?.byteStream()?.use { inp ->
                FileOutputStream(outFile).use { out -> inp.copyTo(out) }
            } ?: error("Không nhận được dữ liệu file")
            outFile
        }
    }

    private fun parseScArray(raw: String?): JSONArray {
        if (raw.isNullOrBlank()) return JSONArray()
        val t = raw.trim()
        return if (t.startsWith("[")) JSONArray(t)
        else runCatching { JSONObject(t).optJSONArray("collection") ?: JSONArray() }.getOrDefault(JSONArray())
    }

    private fun httpGet(url: String, authHeader: String): String {
        val req = Request.Builder().url(url).addHeader("Authorization", authHeader).build()
        http.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) error("HTTP ${res.code}: $body")
            return body
        }
    }
}
