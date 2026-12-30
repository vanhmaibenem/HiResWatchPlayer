package com.hireswatch.player.data.model

enum class NormalizationMode(val label: String, val description: String) {
    OFF("Tắt", "Giữ nguyên âm lượng gốc của file"),
    TRACK("Theo bài (LUFS)", "Mọi bài hát phát cùng độ lớn chuẩn"),
    REPLAY_GAIN("Ưu tiên Tag RG", "Dùng tag ReplayGain nếu có, tự đo nếu thiếu"),
    SMART_LIMIT("Thông minh", "Tự cân bằng + chống vỡ tiếng (True-Peak)")
}

enum class LoudnessTarget(val lufs: Float, val label: String) {
    LOUD(-11.0f, "-11 LUFS (Gym/Ồn)"),
    STREAMING(-14.0f, "-14 LUFS (Spotify/YT)"),
    BALANCED(-16.0f, "-16 LUFS (Apple/Chuẩn)"),
    AUDIOPHILE(-18.0f, "-18 LUFS (ReplayGain)")
}
