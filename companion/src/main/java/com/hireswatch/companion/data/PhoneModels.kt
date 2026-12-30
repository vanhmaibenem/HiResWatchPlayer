package com.hireswatch.companion.data

enum class PlatformType(val label: String, val redirectUri: String, val colorHex: Long) {
    SPOTIFY("Spotify", "hireswatch://callback/spotify", 0xFF1DB954),
    YOUTUBE("YouTube Music", "hireswatch://callback/youtube", 0xFFFF0033),
    SOUNDCLOUD("SoundCloud", "hireswatch://callback/soundcloud", 0xFFFF5500)
}

data class PlatformAccount(
    val platform: PlatformType,
    val clientId: String = "",
    val accessToken: String = "",
    val refreshToken: String = "",
    val expiresAtMs: Long = 0L,
    val displayName: String = "",
    val importedCount: Int = 0
) {
    val isConfigured: Boolean get() = clientId.isNotBlank()
    val isLinked: Boolean get() = accessToken.isNotBlank()
    val isExpired: Boolean get() = expiresAtMs > 0L && System.currentTimeMillis() > expiresAtMs - 60_000L
}

data class ImportedTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val uri: String,
    val source: String, // SPOTIFY, YOUTUBE, SOUNDCLOUD
    val externalUrl: String? = null,
    val artworkUrl: String? = null,
    val codecFormat: String = "",
    val soundCloudDownloadable: Boolean = false,
    val soundCloudDownloadUrl: String? = null
)

data class PhoneAudioFile(
    val id: String,
    val title: String,
    val artist: String,
    val displayName: String,
    val uri: String,
    val sizeBytes: Long,
    val format: String,
    val isLossless: Boolean
)

data class SubsonicConfig(
    val serverUrl: String = "",
    val username: String = "",
    val password: String = ""
) {
    val isConfigured: Boolean
        get() = serverUrl.isNotBlank() && username.isNotBlank() && password.isNotBlank()
}
