package com.hireswatch.player.transfer

import android.content.Context
import android.net.wifi.WifiManager
import com.hireswatch.player.data.db.AppDatabase
import com.hireswatch.player.data.model.PlatformType
import com.hireswatch.player.data.model.Track
import com.hireswatch.player.data.model.TrackSource
import com.hireswatch.player.data.prefs.AudioSettingsStore
import com.hireswatch.player.data.repository.MusicRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest

/**
 * Lightweight embedded Wi-Fi HTTP Transfer Server running directly on the Galaxy Watch.
 * Open http://<watch-ip>:8080 from any phone or PC browser on the same Wi-Fi to:
 *  - Upload FLAC / WAV / ALAC / M4A / MP3 / OGG lossless files directly to the watch
 *  - Configure Spotify / YouTube / SoundCloud OAuth Client IDs without typing on a tiny watch screen
 *  - Import playlist JSON/M3U track lists (e.g., Exportify CSV/JSON) or paste platform URLs
 */
class WifiTransferServer(
    private val context: Context,
    private val musicRepository: MusicRepository,
    private val db: AppDatabase,
    private val settingsStore: AudioSettingsStore,
    private val port: Int = 8080,
    private val onEvent: (String) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    private var scope: CoroutineScope? = null
    @Volatile var isRunning: Boolean = false
        private set

    fun getServerUrl(): String {
        val ip = findLocalIpv4() ?: "0.0.0.0"
        return "http://$ip:$port"
    }

    fun start() {
        if (isRunning) return
        isRunning = true
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope?.launch {
            try {
                val ss = ServerSocket(port)
                serverSocket = ss
                onEvent("Đang mở tại ${getServerUrl()}")
                while (isRunning && !ss.isClosed) {
                    val client = ss.accept()
                    launch { handleClient(client) }
                }
            } catch (e: Throwable) {
                if (isRunning) {
                    onEvent("Lỗi máy chủ Wi-Fi: ${e.message}")
                }
            } finally {
                isRunning = false
            }
        }
    }

    fun stop() {
        isRunning = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        scope?.cancel()
        scope = null
        onEvent("Đã tắt Wi-Fi Transfer")
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 60_000
            val input = BufferedInputStream(s.getInputStream())
            val output = BufferedOutputStream(s.getOutputStream())

            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val fullPath = parts[1]
            val path = fullPath.substringBefore('?')
            val query = if ('?' in fullPath) parseQuery(fullPath.substringAfter('?')) else emptyMap()

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] =
                        line.substring(colon + 1).trim()
                }
            }
            val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L

            when {
                method == "GET" && (path == "/" || path == "/index.html") -> {
                    sendResponse(output, 200, "text/html; charset=utf-8", buildWebConsoleHtml())
                }
                method == "GET" && path == "/api/status" -> {
                    val tracks = db.trackDao().getAll()
                    val obj = JSONObject()
                        .put("ok", true)
                        .put("totalTracks", tracks.size)
                        .put("losslessTracks", tracks.count { it.isLossless })
                        .put("spotifyClientId", settingsStore.getAccount(PlatformType.SPOTIFY).clientId)
                        .put("youtubeClientId", settingsStore.getAccount(PlatformType.YOUTUBE).clientId)
                        .put("soundcloudClientId", settingsStore.getAccount(PlatformType.SOUNDCLOUD).clientId)
                        .put("spotifyLinked", settingsStore.getAccount(PlatformType.SPOTIFY).isLinked)
                        .put("youtubeLinked", settingsStore.getAccount(PlatformType.YOUTUBE).isLinked)
                        .put("soundcloudLinked", settingsStore.getAccount(PlatformType.SOUNDCLOUD).isLinked)
                    sendJson(output, 200, obj)
                }
                method == "PUT" && path == "/api/upload" -> {
                    val rawName = query["name"] ?: "track_${System.currentTimeMillis()}.flac"
                    val safeName = sanitizeFilename(rawName)
                    val destFile = File(musicRepository.musicUploadDir, safeName)
                    FileOutputStream(destFile).use { fos ->
                        val buf = ByteArray(16 * 1024)
                        var remaining = contentLength
                        while (remaining > 0) {
                            val toRead = minOf(buf.size.toLong(), remaining).toInt()
                            val read = input.read(buf, 0, toRead)
                            if (read <= 0) break
                            fos.write(buf, 0, read)
                            remaining -= read
                        }
                    }
                    val imported = musicRepository.importUploadedFile(destFile)
                    onEvent("Đã nhận: ${imported.title} (${imported.qualityBadge})")
                    sendJson(
                        output, 200,
                        JSONObject()
                            .put("ok", true)
                            .put("title", imported.title)
                            .put("badge", imported.qualityBadge)
                    )
                }
                method == "POST" && path == "/api/oauth/config" -> {
                    val body = readBody(input, contentLength)
                    val json = JSONObject(body)
                    updateClientId(PlatformType.SPOTIFY, json.optString("spotifyClientId", ""))
                    updateClientId(PlatformType.YOUTUBE, json.optString("youtubeClientId", ""))
                    updateClientId(PlatformType.SOUNDCLOUD, json.optString("soundcloudClientId", ""))
                    onEvent("Đã cập nhật OAuth Client ID từ trình duyệt")
                    sendJson(output, 200, JSONObject().put("ok", true))
                }
                method == "POST" && path == "/api/import/tracks" -> {
                    val body = readBody(input, contentLength)
                    val json = JSONObject(body)
                    val sourceName = json.optString("source", "SPOTIFY").uppercase()
                    val source = runCatching { TrackSource.valueOf(sourceName) }.getOrDefault(TrackSource.SPOTIFY)
                    val arr = json.optJSONArray("tracks") ?: JSONArray()
                    val tracks = mutableListOf<Track>()
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val title = item.optString("title").trim()
                        if (title.isBlank()) continue
                        val artist = item.optString("artist", "Unknown").trim()
                        val url = item.optString("url", "").takeIf { it.isNotBlank() }
                        val id = "${source.name.lowercase()}_${md5("$title|$artist").take(12)}"
                        tracks.add(
                            Track(
                                id = id,
                                title = title,
                                artist = artist,
                                album = item.optString("album", ""),
                                uri = url ?: "external://$id",
                                source = source,
                                externalUrl = url,
                                codecFormat = source.label.uppercase()
                            )
                        )
                    }
                    if (tracks.isNotEmpty()) {
                        db.trackDao().upsertAll(tracks)
                        musicRepository.matchImportedTracksToLocal()
                        onEvent("Đã nhập ${tracks.size} bài từ ${source.label}")
                    }
                    sendJson(output, 200, JSONObject().put("ok", true).put("imported", tracks.size))
                }
                method == "POST" && path == "/api/companion/sync-auth" -> {
                    val body = readBody(input, contentLength)
                    val res = com.hireswatch.player.companion.WatchCompanionSyncManager.applyBundleJson(
                        payloadJson = body,
                        settingsStore = settingsStore,
                        db = db,
                        musicRepository = musicRepository,
                        phoneConnected = true
                    )
                    onEvent(res.message)
                    sendJson(
                        output, 200,
                        JSONObject()
                            .put("ok", true)
                            .put("linked", res.linkedPlatformsCount)
                            .put("imported", res.importedTracksCount)
                            .put("matched", res.matchedLosslessCount)
                    )
                }
                else -> {
                    sendResponse(output, 404, "text/plain; charset=utf-8", "Not found")
                }
            }
        }
    }

    private fun updateClientId(platform: PlatformType, newId: String) {
        val trimmed = newId.trim()
        if (trimmed.isNotEmpty()) {
            val acc = settingsStore.getAccount(platform)
            settingsStore.saveAccount(acc.copy(clientId = trimmed))
        }
    }

    private fun sanitizeFilename(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
        return cleaned.ifBlank { "audio_${System.currentTimeMillis()}.flac" }
    }

    private fun parseQuery(query: String): Map<String, String> {
        return query.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null else {
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                k to v
            }
        }.toMap()
    }

    private fun readLine(input: BufferedInputStream): String? {
        val sb = StringBuilder()
        var prev = -1
        while (true) {
            val c = input.read()
            if (c == -1) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) {
                if (prev == '\r'.code && sb.isNotEmpty()) sb.deleteCharAt(sb.length - 1)
                return sb.toString()
            }
            sb.append(c.toChar())
            prev = c
        }
    }

    private fun readBody(input: BufferedInputStream, contentLength: Long): String {
        if (contentLength <= 0 || contentLength > 2_000_000L) return "{}"
        val bytes = ByteArray(contentLength.toInt())
        var offset = 0
        while (offset < bytes.size) {
            val read = input.read(bytes, offset, bytes.size - offset)
            if (read <= 0) break
            offset += read
        }
        return String(bytes, 0, offset, Charsets.UTF_8)
    }

    private fun sendJson(out: BufferedOutputStream, code: Int, json: JSONObject) {
        sendResponse(out, code, "application/json; charset=utf-8", json.toString())
    }

    private fun sendResponse(out: BufferedOutputStream, code: Int, contentType: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val statusText = when (code) {
            200 -> "OK"
            404 -> "Not Found"
            else -> "Error"
        }
        val headers = "HTTP/1.1 $code $statusText\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        out.write(headers.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    @Suppress("DEPRECATION")
    private fun findLocalIpv4(): String? {
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return addr.hostAddress
                    }
                }
            }
        }
        return runCatching {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val ip = wm.connectionInfo.ipAddress
            if (ip == 0) null else "${ip and 0xff}.${ip shr 8 and 0xff}.${ip shr 16 and 0xff}.${ip shr 24 and 0xff}"
        }.getOrNull()
    }

    private fun md5(input: String): String {
        return MessageDigest.getInstance("MD5").digest(input.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    private fun buildWebConsoleHtml(): String = """
        <!doctype html>
        <html lang="vi">
        <head>
          <meta charset="utf-8" />
          <meta name="viewport" content="width=device-width,initial-scale=1" />
          <title>HiRes Watch — Truyền nhạc & Liên kết</title>
          <style>
            body{font-family:system-ui,-apple-system,sans-serif;background:#090e1a;color:#e5e7eb;margin:0;padding:18px;max-width:680px;margin-inline:auto}
            h1{font-size:1.35rem;color:#22d3ee;margin:0 0 6px}
            .sub{color:#94a3b8;font-size:.9rem;margin-bottom:16px}
            .card{background:#111827;border:1px solid #1f2937;border-radius:14px;padding:16px;margin-bottom:14px}
            h2{font-size:1.02rem;color:#f59e0b;margin:0 0 10px}
            input,textarea,select,button{width:100%;box-sizing:border-box;border-radius:10px;border:1px solid #334155;background:#0f172a;color:#f8fafc;padding:10px;font-size:.92rem;margin-top:6px}
            button{background:#0891b2;border:none;font-weight:600;cursor:pointer;margin-top:10px}
            button:hover{background:#06b6d4}
            .drop{border:2px dashed #334155;border-radius:12px;padding:18px;text-align:center;color:#cbd5e1}
            .log{font-family:monospace;font-size:.82rem;color:#67e8f9;white-space:pre-wrap;margin-top:8px}
            .pill{display:inline-block;background:#1e293b;color:#22d3ee;padding:3px 9px;border-radius:99px;font-size:.78rem;margin-right:6px}
            label{font-size:.82rem;color:#94a3b8;display:block;margin-top:8px}
          </style>
        </head>
        <body>
          <h1>HiRes Watch Transfer Console</h1>
          <div class="sub">Gửi file Lossless (FLAC/WAV/ALAC) & cấu hình OAuth Spotify / YouTube / SoundCloud thẳng lên đồng hồ Samsung</div>
          <div class="card">
            <div id="stats">Đang tải trạng thái...</div>
          </div>
          <div class="card">
            <h2>1. Gửi nhạc Lossless / Hi-Res lên đồng hồ</h2>
            <div class="drop">
              <input id="files" type="file" multiple accept=".flac,.wav,.alac,.aiff,.m4a,.mp3,.ogg,.opus,.aac" />
              <button onclick="uploadFiles()">Tải lên & Tự đo LUFS</button>
            </div>
            <div id="uploadLog" class="log"></div>
          </div>
          <div class="card">
            <h2>2. Cấu hình OAuth Client ID (Spotify / YouTube / SoundCloud)</h2>
            <label>Spotify Client ID (Redirect: hireswatch://callback/spotify)</label>
            <input id="spId" placeholder="Dán Spotify Client ID..." />
            <label>YouTube / Google OAuth Client ID (Redirect: hireswatch://callback/youtube)</label>
            <input id="ytId" placeholder="Dán Google OAuth Client ID..." />
            <label>SoundCloud Client ID (Redirect: hireswatch://callback/soundcloud)</label>
            <input id="scId" placeholder="Dán SoundCloud Client ID..." />
            <button onclick="saveOAuth()">Lưu cấu hình vào đồng hồ</button>
            <div id="oauthLog" class="log"></div>
          </div>
          <div class="card">
            <h2>3. Nhập nhanh danh sách bài (Artist - Title)</h2>
            <select id="src">
              <option value="SPOTIFY">Spotify</option>
              <option value="YOUTUBE">YouTube Music</option>
              <option value="SOUNDCLOUD">SoundCloud</option>
            </select>
            <textarea id="trackLines" rows="5" placeholder="Mỗi dòng 1 bài: Tên nghệ sĩ - Tên bài hát"></textarea>
            <button onclick="importText()">Nhập & Tự khớp file FLAC nội bộ</button>
            <div id="importLog" class="log"></div>
          </div>
          <script>
            async function loadStatus(){
              const r = await fetch('/api/status'); const d = await r.json();
              document.getElementById('stats').innerHTML =
                '<span class="pill">Tổng: '+d.totalTracks+' bài</span>' +
                '<span class="pill">Lossless: '+d.losslessTracks+'</span>' +
                '<span class="pill">Spotify: '+(d.spotifyLinked?'Đã liên kết':'Chưa')+'</span>' +
                '<span class="pill">YT: '+(d.youtubeLinked?'Đã liên kết':'Chưa')+'</span>' +
                '<span class="pill">SC: '+(d.soundcloudLinked?'Đã liên kết':'Chưa')+'</span>';
              document.getElementById('spId').value = d.spotifyClientId || '';
              document.getElementById('ytId').value = d.youtubeClientId || '';
              document.getElementById('scId').value = d.soundcloudClientId || '';
            }
            async function uploadFiles(){
              const input = document.getElementById('files');
              const log = document.getElementById('uploadLog');
              if(!input.files.length){log.textContent='Hãy chọn ít nhất 1 file nhạc.';return;}
              log.textContent='';
              for(const f of input.files){
                log.textContent += 'Đang gửi '+f.name+' ('+(f.size/1048576).toFixed(1)+' MB)...\n';
                const res = await fetch('/api/upload?name='+encodeURIComponent(f.name), {method:'PUT', body:f});
                const j = await res.json();
                log.textContent += '✓ Xong: '+j.title+' ['+j.badge+']\n';
              }
              loadStatus();
            }
            async function saveOAuth(){
              const res = await fetch('/api/oauth/config',{
                method:'POST',
                headers:{'Content-Type':'application/json'},
                body:JSON.stringify({
                  spotifyClientId:document.getElementById('spId').value,
                  youtubeClientId:document.getElementById('ytId').value,
                  soundcloudClientId:document.getElementById('scId').value
                })
              });
              const j = await res.json();
              document.getElementById('oauthLog').textContent = j.ok ? '✓ Đã lưu vào đồng hồ!' : 'Lỗi lưu';
              loadStatus();
            }
            async function importText(){
              const raw = document.getElementById('trackLines').value.trim();
              const lines = raw.split(/\n+/).map(x=>x.trim()).filter(Boolean);
              const tracks = lines.map(line=>{
                const idx = line.indexOf(' - ');
                return idx>0 ? {artist:line.slice(0,idx), title:line.slice(idx+3)} : {artist:'', title:line};
              });
              const res = await fetch('/api/import/tracks',{
                method:'POST',
                headers:{'Content-Type':'application/json'},
                body:JSON.stringify({source:document.getElementById('src').value, tracks})
              });
              const j = await res.json();
              document.getElementById('importLog').textContent = '✓ Đã nhập '+j.imported+' bài & tự khớp file nội bộ.';
              loadStatus();
            }
            loadStatus();
          </script>
        </body>
        </html>
    """.trimIndent()
}
