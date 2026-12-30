package com.hireswatch.player.data.repository

import com.hireswatch.player.data.db.AppDatabase
import com.hireswatch.player.data.model.PlatformAccount
import com.hireswatch.player.data.model.PlatformType
import com.hireswatch.player.data.prefs.AudioSettingsStore
import com.hireswatch.player.integrations.PkceHelper
import com.hireswatch.player.integrations.SoundCloudConnector
import com.hireswatch.player.integrations.SpotifyConnector
import com.hireswatch.player.integrations.YouTubeConnector

/**
 * Coordinates official OAuth 2.0 PKCE login, token refresh, and library import
 * across Spotify, YouTube Music, and SoundCloud.
 */
class PlatformImportRepository(
    private val settingsStore: AudioSettingsStore,
    private val db: AppDatabase,
    private val musicRepository: MusicRepository
) {
    private val spotify = SpotifyConnector()
    private val youtube = YouTubeConnector()
    private val soundcloud = SoundCloudConnector()

    fun getAccount(platform: PlatformType): PlatformAccount = settingsStore.getAccount(platform)

    fun saveClientId(platform: PlatformType, clientId: String) {
        val acc = settingsStore.getAccount(platform)
        settingsStore.saveAccount(acc.copy(clientId = clientId.trim()))
    }

    fun disconnect(platform: PlatformType) {
        settingsStore.clearTokens(platform)
    }

    fun beginOAuth(platform: PlatformType): String {
        val account = settingsStore.getAccount(platform)
        require(account.isConfigured) {
            "Chưa có Client ID cho ${platform.label}. Hãy mở Wi-Fi Transfer để dán từ điện thoại."
        }
        val verifier = PkceHelper.generateCodeVerifier()
        val challenge = PkceHelper.generateCodeChallenge(verifier)
        settingsStore.pendingOAuthVerifier = verifier
        settingsStore.pendingOAuthPlatform = platform.name

        return when (platform) {
            PlatformType.SPOTIFY -> spotify.buildAuthorizeUrl(account.clientId, challenge)
            PlatformType.YOUTUBE -> youtube.buildAuthorizeUrl(account.clientId, challenge)
            PlatformType.SOUNDCLOUD -> soundcloud.buildAuthorizeUrl(account.clientId, challenge)
        }
    }

    suspend fun finishOAuthAndImport(platform: PlatformType, authCode: String): String {
        val account = settingsStore.getAccount(platform)
        val verifier = settingsStore.pendingOAuthVerifier
        require(account.isConfigured && verifier.isNotBlank()) {
            "Phiên OAuth không hợp lệ hoặc đã hết hạn."
        }

        val bundle = when (platform) {
            PlatformType.SPOTIFY -> spotify.exchangeCode(account.clientId, authCode, verifier)
            PlatformType.YOUTUBE -> youtube.exchangeCode(account.clientId, authCode, verifier)
            PlatformType.SOUNDCLOUD -> soundcloud.exchangeCode(account.clientId, authCode, verifier)
        }
        settingsStore.pendingOAuthVerifier = ""
        settingsStore.saveAccount(
            account.copy(
                accessToken = bundle.accessToken,
                refreshToken = bundle.refreshToken,
                expiresAtMs = bundle.expiresAtMs
            )
        )
        return syncPlatform(platform)
    }

    suspend fun syncPlatform(platform: PlatformType): String {
        var account = settingsStore.getAccount(platform)
        require(account.isLinked) { "Chưa liên kết tài khoản ${platform.label}." }

        if (account.isExpired && account.refreshToken.isNotBlank()) {
            val refreshed = when (platform) {
                PlatformType.SPOTIFY -> spotify.refreshToken(account.clientId, account.refreshToken)
                PlatformType.YOUTUBE -> youtube.refreshToken(account.clientId, account.refreshToken)
                PlatformType.SOUNDCLOUD -> soundcloud.refreshToken(account.clientId, account.refreshToken)
            }
            account = account.copy(
                accessToken = refreshed.accessToken,
                refreshToken = refreshed.refreshToken,
                expiresAtMs = refreshed.expiresAtMs
            )
            settingsStore.saveAccount(account)
        }

        val lib = when (platform) {
            PlatformType.SPOTIFY -> spotify.importLibrary(account.accessToken)
            PlatformType.YOUTUBE -> youtube.importLibrary(account.accessToken)
            PlatformType.SOUNDCLOUD -> soundcloud.importLibrary(account.accessToken)
        }

        if (lib.tracks.isNotEmpty()) db.trackDao().upsertAll(lib.tracks)
        lib.playlists.forEach { db.playlistDao().upsert(it) }
        if (lib.crossRefs.isNotEmpty()) db.playlistDao().upsertCrossRefs(lib.crossRefs)

        val matchedCount = musicRepository.matchImportedTracksToLocal()

        settingsStore.saveAccount(
            account.copy(
                displayName = lib.displayName,
                lastSyncMs = System.currentTimeMillis(),
                importedCount = lib.tracks.size
            )
        )

        return "Đã nhập ${lib.tracks.size} bài (${lib.playlists.size} playlist) từ ${platform.label}, tự khớp $matchedCount file FLAC nội bộ."
    }
}
