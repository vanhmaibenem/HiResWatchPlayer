package com.hireswatch.player.companion

import android.content.Intent
import android.net.Uri
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import com.hireswatch.player.HiResWatchApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

/**
 * Background WearableListenerService on Samsung Galaxy Watch:
 * - Receives OAuth tokens & playlists pushed automatically from Phone Companion
 * - Receives Lossless / High-Quality audio files streamed directly from Phone over Bluetooth ChannelClient
 */
class WatchWearListenerService : WearableListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        val app = application as HiResWatchApp
        val payloads = mutableListOf<String>()
        for (event in dataEvents) {
            if (event.type == DataEvent.TYPE_CHANGED &&
                event.dataItem.uri.path == WatchCompanionSyncManager.PATH_AUTH_BUNDLE
            ) {
                val map = DataMapItem.fromDataItem(event.dataItem).dataMap
                map.getString("payload")?.takeIf { it.isNotBlank() }?.let { payloads.add(it) }
            }
        }
        if (payloads.isNotEmpty()) {
            scope.launch {
                payloads.forEach { json ->
                    WatchCompanionSyncManager.applyBundleJson(
                        json,
                        app.settingsStore,
                        app.database,
                        app.musicRepository,
                        phoneConnected = true
                    )
                }
                sendBroadcast(Intent(ACTION_COMPANION_UPDATED).setPackage(packageName))
            }
        }
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (messageEvent.path == WatchCompanionSyncManager.PATH_AUTH_PUSHED) {
            val payload = String(messageEvent.data, Charsets.UTF_8)
            val app = application as HiResWatchApp
            scope.launch {
                if (payload.isNotBlank()) {
                    WatchCompanionSyncManager.applyBundleJson(
                        payload,
                        app.settingsStore,
                        app.database,
                        app.musicRepository,
                        phoneConnected = true
                    )
                    sendBroadcast(Intent(ACTION_COMPANION_UPDATED).setPackage(packageName))
                }
            }
        }
    }

    override fun onChannelOpened(channel: ChannelClient.Channel) {
        val path = channel.path
        if (!path.startsWith(WatchCompanionSyncManager.PATH_AUDIO_FILE_PREFIX)) return

        val rawName = Uri.decode(path.removePrefix(WatchCompanionSyncManager.PATH_AUDIO_FILE_PREFIX))
        val safeName = rawName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank {
            "companion_${System.currentTimeMillis()}.flac"
        }
        val app = application as HiResWatchApp
        val destFile = File(app.musicRepository.musicUploadDir, safeName)

        scope.launch {
            runCatching {
                val client = Wearable.getChannelClient(this@WatchWearListenerService)
                val inputStream = client.getInputStream(channel).awaitResult()
                inputStream.use { inp ->
                    FileOutputStream(destFile).use { out ->
                        inp.copyTo(out, bufferSize = 32 * 1024)
                    }
                }
                client.close(channel)
                val track = app.musicRepository.importUploadedFile(destFile)
                sendBroadcast(
                    Intent(ACTION_COMPANION_AUDIO_RECEIVED)
                        .setPackage(packageName)
                        .putExtra("title", track.title)
                        .putExtra("badge", track.qualityBadge)
                )
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_COMPANION_UPDATED = "com.hireswatch.player.COMPANION_UPDATED"
        const val ACTION_COMPANION_AUDIO_RECEIVED = "com.hireswatch.player.COMPANION_AUDIO_RECEIVED"
    }
}
