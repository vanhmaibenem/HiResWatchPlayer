package com.hireswatch.player.data.model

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
    val lastSyncMs: Long = 0L,
    val importedCount: Int = 0
) {
    val isConfigured: Boolean get() = clientId.isNotBlank()
    val isLinked: Boolean get() = accessToken.isNotBlank()
    val isExpired: Boolean get() = expiresAtMs > 0L && System.currentTimeMillis() > expiresAtMs - 60_000L
}
