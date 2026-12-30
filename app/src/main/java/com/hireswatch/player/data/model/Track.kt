package com.hireswatch.player.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class TrackSource(val label: String) {
    LOCAL("Nội bộ"),
    SPOTIFY("Spotify"),
    YOUTUBE("YouTube"),
    SOUNDCLOUD("SoundCloud")
}

@Entity(tableName = "tracks")
data class Track(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    /** Playable URI (content://, file://, or legitimate https:// progressive stream URL). */
    val uri: String,
    val source: TrackSource = TrackSource.LOCAL,
    /** Original URL on Spotify/YouTube/SoundCloud for opening in official app or re-syncing. */
    val externalUrl: String? = null,
    val artworkUrl: String? = null,
    /** Audio technical specs (e.g., FLAC, WAV, ALAC, MP3, OGG, AAC). */
    val codecFormat: String = "",
    val sampleRateHz: Int = 0,
    val bitDepth: Int = 0,
    val bitrateKbps: Int = 0,
    val isLossless: Boolean = false,
    /** Measured integrated loudness in LUFS (null if not analyzed yet). */
    val loudnessLufs: Float? = null,
    /** Optional embedded ReplayGain track gain in dB (takes precedence if present). */
    val replayGainDb: Float? = null,
    /** Optional peak linear amplitude (0..1+) for headroom/limiter protection. */
    val truePeak: Float? = null,
    /** When a Spotify/YouTube/SoundCloud imported track matches a local lossless file. */
    val matchedLocalUri: String? = null,
    val addedAtMs: Long = System.currentTimeMillis()
) {
    val effectivePlayableUri: String
        get() = matchedLocalUri?.takeIf { it.isNotBlank() } ?: uri

    val canPlayDirectly: Boolean
        get() {
            val target = effectivePlayableUri
            return target.startsWith("content://") ||
                target.startsWith("file://") ||
                (source == TrackSource.SOUNDCLOUD && target.startsWith("https://api.soundcloud.com")) ||
                target.endsWith(".flac", ignoreCase = true) ||
                target.endsWith(".wav", ignoreCase = true) ||
                target.endsWith(".mp3", ignoreCase = true) ||
                target.endsWith(".m4a", ignoreCase = true) ||
                target.endsWith(".ogg", ignoreCase = true)
        }

    val qualityBadge: String
        get() = when {
            isLossless && sampleRateHz >= 88200 -> "HI-RES ${sampleRateHz / 1000}kHz"
            isLossless && bitDepth >= 24 -> "24-BIT ${codecFormat.ifBlank { "FLAC" }}"
            isLossless -> "LOSSLESS ${codecFormat.ifBlank { "FLAC" }}"
            matchedLocalUri != null -> "MATCHED LOCAL"
            codecFormat.isNotBlank() -> codecFormat.uppercase()
            source != TrackSource.LOCAL -> source.label.uppercase()
            else -> "AUDIO"
        }
}
