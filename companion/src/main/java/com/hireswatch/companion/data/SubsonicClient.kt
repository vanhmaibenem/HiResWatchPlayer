package com.hireswatch.companion.data

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID

data class SubsonicSong(
    val id: String,
    val title: String,
    val artist: String,
    val suffix: String,
    val bitRate: Int
)

/**
 * Official OpenSubsonic / Navidrome / Subsonic client for pulling lossless FLAC/WAV masters
 * from the user's personal music server and matching them to imported playlists.
 */
class SubsonicClient(private val http: OkHttpClient = OkHttpClient()) {

    suspend fun searchSong(config: SubsonicConfig, query: String): List<SubsonicSong> =
        withContext(Dispatchers.IO) {
            if (!config.isConfigured) return@withContext emptyList()
            val url = buildAuthUrl(config, "search3.view")
                .appendQueryParameter("query", query)
                .appendQueryParameter("songCount", "5")
                .appendQueryParameter("artistCount", "0")
                .appendQueryParameter("albumCount", "0")
                .build().toString()

            val req = Request.Builder().url(url).build()
            http.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error("Subsonic error (${res.code})")
                val root = JSONObject(body).optJSONObject("subsonic-response")
                val arr = root?.optJSONObject("searchResult3")?.optJSONArray("song") ?: return@withContext emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val s = arr.optJSONObject(i) ?: continue
                        add(
                            SubsonicSong(
                                id = s.optString("id"),
                                title = s.optString("title"),
                                artist = s.optString("artist"),
                                suffix = s.optString("suffix", "flac"),
                                bitRate = s.optInt("bitRate", 0)
                            )
                        )
                    }
                }
            }
        }

    suspend fun downloadOriginalMaster(
        config: SubsonicConfig,
        song: SubsonicSong,
        destDir: File
    ): File = withContext(Dispatchers.IO) {
        val url = buildAuthUrl(config, "download.view")
            .appendQueryParameter("id", song.id)
            .build().toString()
        val req = Request.Builder().url(url).build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) error("Subsonic download error (${res.code})")
            val ext = song.suffix.ifBlank { "flac" }
            val safeName = "${song.artist} - ${song.title}"
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .take(80) + ".$ext"
            val file = File(destDir, safeName)
            res.body?.byteStream()?.use { inp ->
                FileOutputStream(file).use { out -> inp.copyTo(out) }
            } ?: error("Không có dữ liệu từ server")
            file
        }
    }

    suspend fun downloadDirectAudioUrl(url: String, destDir: File): File = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) error("Lỗi tải (${res.code})")
            val pathName = Uri.parse(url).lastPathSegment?.substringBefore('?')
                ?.takeIf { '.' in it } ?: "hires_${System.currentTimeMillis()}.flac"
            val safeName = pathName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            val file = File(destDir, safeName)
            res.body?.byteStream()?.use { inp ->
                FileOutputStream(file).use { out -> inp.copyTo(out) }
            } ?: error("File trống")
            file
        }
    }

    private fun buildAuthUrl(config: SubsonicConfig, endpoint: String): Uri.Builder {
        val salt = UUID.randomUUID().toString().take(8)
        val token = md5("${config.password}$salt")
        return Uri.parse("${config.serverUrl}/rest/$endpoint").buildUpon()
            .appendQueryParameter("u", config.username)
            .appendQueryParameter("t", token)
            .appendQueryParameter("s", salt)
            .appendQueryParameter("v", "1.16.1")
            .appendQueryParameter("c", "HiResWatchCompanion")
            .appendQueryParameter("f", "json")
    }

    private fun md5(input: String): String {
        return MessageDigest.getInstance("MD5").digest(input.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}
