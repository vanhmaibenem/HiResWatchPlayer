package com.hireswatch.player.data.model

/**
 * 10-band graphic/parametric EQ frequency centers (Hz).
 */
val EQ_BAND_FREQUENCIES = intArrayOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

val EQ_BAND_LABELS = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

data class EqPreset(
    val id: String,
    val name: String,
    val subtitle: String,
    /** Gains in dB for the 10 bands (-12f..+12f). */
    val bandGainsDb: FloatArray,
    val preampDb: Float = 0f,
    val bassShelfDb: Float = 0f,
    val stereoWidth: Float = 1.0f, // 0.0 = mono, 1.0 = natural, 1.6 = wide
    val enableDrc: Boolean = false, // Late-night dynamic range compression
    val bypassDsp: Boolean = false  // True bit-transparent Pure Lossless mode
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EqPreset) return false
        return id == other.id && bandGainsDb.contentEquals(other.bandGainsDb) &&
            preampDb == other.preampDb && bassShelfDb == other.bassShelfDb &&
            stereoWidth == other.stereoWidth && enableDrc == other.enableDrc &&
            bypassDsp == other.bypassDsp
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + bandGainsDb.contentHashCode()
        result = 31 * result + preampDb.hashCode()
        return result
    }
}

object EqPresets {
    val ALL: List<EqPreset> = listOf(
        EqPreset(
            id = "pure_lossless",
            name = "Pure Lossless",
            subtitle = "Nguyên bản (Bypass DSP)",
            bandGainsDb = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
            bypassDsp = true
        ),
        EqPreset(
            id = "studio_ref",
            name = "Studio Reference",
            subtitle = "Cân bằng phòng thu phẳng",
            bandGainsDb = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
            preampDb = -0.5f,
            stereoWidth = 1.0f
        ),
        EqPreset(
            id = "bass_boost",
            name = "Bass Boost",
            subtitle = "Siêu trầm dày & chắc",
            bandGainsDb = floatArrayOf(5.5f, 4.5f, 3.0f, 1.0f, 0f, 0f, 0.5f, 1.0f, 1.0f, 0.5f),
            preampDb = -3.0f,
            bassShelfDb = 3.0f
        ),
        EqPreset(
            id = "vocal_clarity",
            name = "Vocal Clarity",
            subtitle = "Giọng hát sáng & rõ nét",
            bandGainsDb = floatArrayOf(-1.5f, -1.0f, 0f, 1.5f, 3.0f, 3.5f, 2.5f, 1.0f, 0f, -0.5f),
            preampDb = -2.0f,
            stereoWidth = 1.05f
        ),
        EqPreset(
            id = "treble_air",
            name = "Treble Air",
            subtitle = "Chi tiết dải cao thoáng",
            bandGainsDb = floatArrayOf(-0.5f, 0f, 0f, 0f, 0f, 1.0f, 2.0f, 3.5f, 4.5f, 5.0f),
            preampDb = -2.5f,
            stereoWidth = 1.15f
        ),
        EqPreset(
            id = "edm",
            name = "EDM / Electronic",
            subtitle = "V-Shape bùng nổ, bass sâu",
            bandGainsDb = floatArrayOf(5.0f, 4.0f, 2.0f, 0f, -1.5f, -0.5f, 1.5f, 3.0f, 4.0f, 3.5f),
            preampDb = -3.5f,
            bassShelfDb = 2.0f,
            stereoWidth = 1.25f
        ),
        EqPreset(
            id = "rock",
            name = "Rock",
            subtitle = "Guitar lực, trống nảy",
            bandGainsDb = floatArrayOf(4.0f, 3.0f, 1.5f, -0.5f, -1.0f, 0.5f, 2.5f, 3.5f, 3.0f, 2.0f),
            preampDb = -2.5f,
            stereoWidth = 1.1f
        ),
        EqPreset(
            id = "pop",
            name = "Pop",
            subtitle = "Sôi động, cân bằng tai nghe",
            bandGainsDb = floatArrayOf(1.5f, 2.5f, 1.5f, 0f, 1.0f, 2.0f, 2.5f, 1.5f, 1.0f, 1.5f),
            preampDb = -1.5f,
            stereoWidth = 1.1f
        ),
        EqPreset(
            id = "jazz",
            name = "Jazz",
            subtitle = "Ấm áp, nhạc cụ tách lớp",
            bandGainsDb = floatArrayOf(2.0f, 1.5f, 0.5f, 1.5f, 1.5f, 0.5f, 1.0f, 2.0f, 2.5f, 2.0f),
            preampDb = -1.5f,
            stereoWidth = 1.2f
        ),
        EqPreset(
            id = "classical",
            name = "Classical",
            subtitle = "Không gian rộng tự nhiên",
            bandGainsDb = floatArrayOf(1.5f, 1.0f, 0f, 0f, 0f, 0f, 0.5f, 1.5f, 2.5f, 3.0f),
            preampDb = -1.5f,
            stereoWidth = 1.35f
        ),
        EqPreset(
            id = "acoustic",
            name = "Acoustic",
            subtitle = "Mộc mạc, guitar & vocal",
            bandGainsDb = floatArrayOf(2.0f, 1.5f, 0.5f, 1.0f, 1.5f, 2.0f, 2.5f, 2.0f, 2.0f, 1.5f),
            preampDb = -1.5f,
            stereoWidth = 1.15f
        ),
        EqPreset(
            id = "late_night",
            name = "Late Night",
            subtitle = "Nén động lực, êm tai ban đêm",
            bandGainsDb = floatArrayOf(-2.0f, -1.0f, 0f, 1.5f, 2.0f, 1.5f, 0.5f, -0.5f, -1.5f, -2.0f),
            preampDb = 0f,
            enableDrc = true,
            stereoWidth = 0.9f
        ),
        EqPreset(
            id = "workout",
            name = "Workout / Gym",
            subtitle = "Giàu năng lượng, nhịp rõ",
            bandGainsDb = floatArrayOf(5.0f, 4.0f, 2.5f, 0.5f, 0f, 1.5f, 2.5f, 3.0f, 2.5f, 2.0f),
            preampDb = -3.0f,
            bassShelfDb = 2.0f,
            enableDrc = true,
            stereoWidth = 1.15f
        ),
        EqPreset(
            id = "custom",
            name = "Tùy chỉnh (Custom)",
            subtitle = "Chỉnh tay 10 dải tần EQ",
            bandGainsDb = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
            preampDb = 0f
        )
    )

    fun findById(id: String): EqPreset = ALL.firstOrNull { it.id == id } ?: ALL.first()
}
