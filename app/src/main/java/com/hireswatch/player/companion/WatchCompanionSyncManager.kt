package com.hireswatch.player.companion

import android.content.Context
import android.net.Uri
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.hireswatch.player.data.db.AppDatabase
import com.hireswatch.player.data.model.PlatformAccount
import com.hireswatch.player.data.model.PlatformType
import com.hireswatch.player.data.model.Track
import com.hireswatch.player.data.model.TrackSource
import com.hireswatch.player.data.prefs.AudioSettingsStore
import com.hireswatch.player.data.repository.MusicRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class CompanionSyncResult(
    val phoneConnected: Boolean,
    val linkedPlatformsCount: Int,
    val importedTracksCount: Int,
    val matchedLosslessCount: Int,
    val message: String
)

/**
 * Automatically pulls linked Spotify / YouTube / SoundCloud accounts and playlists
 * from the paired Phone Companion app via Wearable Data Layer API.
 */
object WatchCompanionSyncManager {

    const val PATH_REQUEST_AUTH_SYNC = "/hireswatch/request_auth_sync"
    const val PATH_AUTH_BUNDLE = "/hireswatch/auth_bundle"
    const val PATH_AUTH_PUSHED = "/hireswatch/auth_pushed"
    const val PATH_AUDIO_FILE_PREFIX = "/hireswatch/audio_file/"

    suspend fun requestSyncAndPull(
        context: Context,
        settingsStore: AudioSettingsStore,
        db: AppDatabase,
        musicRepository: MusicRepository
    ): CompanionSyncResult = withContext(Dispatchers.IO) {
        val connectedNodes = runCatching {
            Wearable.getNodeClient(context).connectedNodes.awaitResult()
        }.getOrDefault(emptyList())

        val phoneConnected = connectedNodes.isNotEmpty()

        // Ask Phone Companion to refresh & push latest connected accounts immediately
        connectedNodes.forEach { node ->
            runCatching {
                Wearable.getMessageClient(context)
                    .sendMessage(node.id, PATH_REQUEST_AUTH_SYNC, ByteArray(0))
                    .awaitResult()
            }
        }

        // Pull latest synced bundle already stored in DataClient
        pullLatestDataItem(context, settingsStore, db, musicRepository, phoneConnected)
    }

    suspend fun pullLatestDataItem(
        context: Context,
        settingsStore: AudioSettingsStore,
        db: AppDatabase,
        musicRepository: MusicRepository,
        phoneConnectedHint: Boolean? = null
    ): CompanionSyncResult = withContext(Dispatchers.IO) {
        val phoneConnected = phoneConnectedHint ?: runCatching {
            Wearable.getNodeClient(context).connectedNodes.awaitResult().isNotEmpty()
        }.getOrDefault(false)

        val uri = Uri.Builder()
            .scheme("wear")
            .path(PATH_AUTH_BUNDLE)
            .build()

        val items = runCatching {
            Wearable.getDataClient(context).getDataItems(uri).awaitResult()
        }.getOrNull()

        var payloadJson: String? = null
        if (items != null) {
            try {
                for (item in items) {
                    val map = DataMapItem.fromDataItem(item).dataMap
                    val candidate = map.getString("payload")
                    if (!candidate.isNullOrBlank()) {
                        payloadJson = candidate
                    }
                }
            } finally {
                items.release()
            }
        }

        if (payloadJson.isNullOrBlank()) {
            return@withContext CompanionSyncResult(
                phoneConnected = phoneConnected,
                linkedPlatformsCount = 0,
                importedTracksCount = 0,
                matchedLosslessCount = 0,
                message = if (phoneConnected) {
                    "Đã kết nối điện thoại • Hãy đăng nhập nền tảng trên app Phone Companion"
                } else {
                    "Chưa thấy app Phone Companion qua Bluetooth"
                }
            )
        }

        applyBundleJson(payloadJson, settingsStore, db, musicRepository, phoneConnected)
    }

    suspend fun applyBundleJson(
        payloadJson: String,
        settingsStore: AudioSettingsStore,
        db: AppDatabase,
        musicRepository: MusicRepository,
        phoneConnected: Boolean = true
    ): CompanionSyncResult = withContext(Dispatchers.IO) {
        val root = JSONObject(payloadJson)
        val accountsArr = root.optJSONArray("accounts")
        var linkedCount = 0
        if (accountsArr != null) {
            for (i in 0 until accountsArr.length()) {
                val obj = accountsArr.optJSONObject(i) ?: continue
                val platform = runCatching {
                    PlatformType.valueOf(obj.optString("platform").uppercase())
                }.getOrNull() ?: continue

                val existing = settingsStore.getAccount(platform)
                val accessToken = obj.optString("accessToken", "")
                val clientId = obj.optString("clientId", existing.clientId)
                val refreshToken = obj.optString("refreshToken", existing.refreshToken)
                val displayName = obj.optString("displayName", existing.displayName)
                val expiresAtMs = obj.optLong("expiresAtMs", existing.expiresAtMs)
                val importedCount = obj.optInt("importedCount", existing.importedCount)

                if (accessToken.isNotBlank()) linkedCount++
                settingsStore.saveAccount(
                    PlatformAccount(
                        platform = platform,
                        clientId = clientId,
                        accessToken = accessToken,
                        refreshToken = refreshToken,
                        expiresAtMs = expiresAtMs,
                        displayName = displayName,
                        lastSyncMs = System.currentTimeMillis(),
                        importedCount = importedCount
                    )
                )
            }
        }

        val tracksArr = root.optJSONArray("tracks")
        val importedTracks = mutableListOf<Track>()
        if (tracksArr != null) {
            for (i in 0 until tracksArr.length()) {
                val obj = tracksArr.optJSONObject(i) ?: continue
                val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                val title = obj.optString("title").takeIf { it.isNotBlank() } ?: continue
                val source = runCatching {
                    TrackSource.valueOf(obj.optString("source", "SPOTIFY").uppercase())
                }.getOrDefault(TrackSource.SPOTIFY)

                importedTracks.add(
                    Track(
                        id = id,
                        title = title,
                        artist = obj.optString("artist", "Unknown"),
                        album = obj.optString("album", ""),
                        durationMs = obj.optLong("durationMs", 0L),
                        uri = obj.optString("uri", id),
                        source = source,
                        externalUrl = obj.optString("externalUrl", "").takeIf { it.isNotBlank() },
                        artworkUrl = obj.optString("artworkUrl", "").takeIf { it.isNotBlank() },
                        codecFormat = obj.optString("codecFormat", source.label.uppercase())
                    )
                )
            }
        }

        if (importedTracks.isNotEmpty()) {
            db.trackDao().upsertAll(importedTracks)
        }
        val matched = musicRepository.matchImportedTracksToLocal()

        CompanionSyncResult(
            phoneConnected = phoneConnected,
            linkedPlatformsCount = linkedCount,
            importedTracksCount = importedTracks.size,
            matchedLosslessCount = matched,
            message = "Đã đồng bộ $linkedCount tài khoản, ${importedTracks.size} bài (khớp $matched file FLAC)"
        )
    }
}
