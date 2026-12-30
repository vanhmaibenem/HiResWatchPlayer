package com.hireswatch.companion.sync

import android.content.Context
import android.net.Uri
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.hireswatch.companion.data.CompanionPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import java.io.InputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { if (cont.isActive) cont.resume(it) }
    addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
    addOnCanceledListener { if (cont.isActive) cont.cancel() }
}

object PhoneWearSyncManager {

    const val PATH_REQUEST_AUTH_SYNC = "/hireswatch/request_auth_sync"
    const val PATH_AUTH_BUNDLE = "/hireswatch/auth_bundle"
    const val PATH_AUTH_PUSHED = "/hireswatch/auth_pushed"
    const val PATH_AUDIO_FILE_PREFIX = "/hireswatch/audio_file/"

    private val http = OkHttpClient()

    suspend fun findConnectedWatches(context: Context): List<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                Wearable.getNodeClient(context).connectedNodes.awaitResult()
                    .map { it.id to it.displayName }
            }.getOrDefault(emptyList())
        }

    /**
     * Pushes all connected accounts (Spotify, YouTube, SoundCloud) and imported tracks
     * to the Samsung Galaxy Watch via Wearable Data Layer (+ optional Wi-Fi fallback).
     */
    suspend fun pushAuthBundleToWatch(
        context: Context,
        prefs: CompanionPrefs
    ): String = withContext(Dispatchers.IO) {
        val payload = prefs.buildAuthSyncPayloadJson()
        val dataReq = PutDataMapRequest.create(PATH_AUTH_BUNDLE).apply {
            dataMap.putString("payload", payload)
            dataMap.putLong("updatedAt", System.currentTimeMillis())
        }.asPutDataRequest().setUrgent()

        runCatching {
            Wearable.getDataClient(context).putDataItem(dataReq).awaitResult()
        }

        val nodes = findConnectedWatches(context)
        val payloadBytes = payload.toByteArray(Charsets.UTF_8)
        var btCount = 0
        nodes.forEach { (nodeId, _) ->
            runCatching {
                Wearable.getMessageClient(context)
                    .sendMessage(nodeId, PATH_AUTH_PUSHED, payloadBytes)
                    .awaitResult()
                btCount++
            }
        }

        var wifiOk = false
        val ip = prefs.watchWifiIp.trim()
        if (ip.isNotBlank()) {
            val baseUrl = if (ip.startsWith("http")) ip.trimEnd('/') else "http://$ip:8080"
            wifiOk = runCatching {
                val body = RequestBody.create("application/json; charset=utf-8".toMediaType(), payload)
                val req = Request.Builder().url("$baseUrl/api/companion/sync-auth").post(body).build()
                http.newCall(req).execute().use { it.isSuccessful }
            }.getOrDefault(false)
        }

        when {
            btCount > 0 && wifiOk -> "Đã đồng bộ tài khoản qua Bluetooth & Wi-Fi (${nodes.first().second})"
            btCount > 0 -> "Đã đồng bộ tự động tới ${nodes.first().second}"
            wifiOk -> "Đã đẩy tài khoản tới đồng hồ qua Wi-Fi"
            else -> "Đã lưu sẵn; mở app trên đồng hồ để tự động nhận khi kết nối"
        }
    }

    /**
     * Transfers a lossless / high-quality audio file to Galaxy Watch.
     * Prefers fast Wi-Fi if Watch Wi-Fi IP is active, or falls back to Wearable ChannelClient over Bluetooth.
     */
    suspend fun sendAudioToWatch(
        context: Context,
        prefs: CompanionPrefs,
        fileName: String,
        contentLength: Long = -1L,
        openStream: () -> InputStream
    ): String = withContext(Dispatchers.IO) {
        val ip = prefs.watchWifiIp.trim()
        if (ip.isNotBlank()) {
            val baseUrl = if (ip.startsWith("http")) ip.trimEnd('/') else "http://$ip:8080"
            val wifiAttempt = runCatching {
                val reqBody = object : RequestBody() {
                    override fun contentType() = "application/octet-stream".toMediaType()
                    override fun contentLength(): Long = contentLength
                    override fun writeTo(sink: BufferedSink) {
                        openStream().use { inp -> sink.writeAll(inp.source()) }
                    }
                }
                val req = Request.Builder()
                    .url("$baseUrl/api/upload?name=${Uri.encode(fileName)}")
                    .put(reqBody)
                    .build()
                http.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) error("HTTP ${res.code}")
                }
            }
            if (wifiAttempt.isSuccess) {
                return@withContext "Đã gửi qua Wi-Fi: $fileName"
            }
        }

        val nodes = findConnectedWatches(context)
        require(nodes.isNotEmpty()) {
            "Không tìm thấy đồng hồ qua Bluetooth hoặc Wi-Fi. Hãy bật Wi-Fi Transfer trên đồng hồ hoặc kết nối Galaxy Wearable."
        }
        val targetNode = nodes.first()
        val channelClient = Wearable.getChannelClient(context)
        val channel = channelClient
            .openChannel(targetNode.first, PATH_AUDIO_FILE_PREFIX + Uri.encode(fileName))
            .awaitResult()

        try {
            val outStream = channelClient.getOutputStream(channel).awaitResult()
            outStream.use { out ->
                openStream().use { inp -> inp.copyTo(out, bufferSize = 32 * 1024) }
            }
        } finally {
            runCatching { channelClient.close(channel) }
        }
        "Đã gửi Bluetooth tới ${targetNode.second}: $fileName"
    }
}
