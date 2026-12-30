package com.hireswatch.companion.data

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object PhoneMusicScanner {

    private val losslessExts = setOf("FLAC", "WAV", "ALAC", "AIFF", "AIF", "APE", "WV", "DSF")

    suspend fun scanPhoneAudio(context: Context): List<PhoneAudioFile> = withContext(Dispatchers.IO) {
        val results = mutableListOf<PhoneAudioFile>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.MIME_TYPE
        )
        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DISPLAY_NAME} LIKE '%.flac' OR ${MediaStore.Audio.Media.DISPLAY_NAME} LIKE '%.wav'",
                null,
                "${MediaStore.Audio.Media.DATE_ADDED} DESC"
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val nameCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val sizeCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)

                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val displayName = c.getString(nameCol) ?: "audio_$id"
                    val ext = displayName.substringAfterLast('.', "").uppercase()
                    val title = c.getString(titleCol)?.takeIf { it.isNotBlank() }
                        ?: displayName.substringBeforeLast('.')
                    val artist = c.getString(artistCol)?.takeIf { it != "<unknown>" && it.isNotBlank() }
                        ?: "Unknown"
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

                    results.add(
                        PhoneAudioFile(
                            id = id.toString(),
                            title = title,
                            artist = artist,
                            displayName = displayName,
                            uri = uri.toString(),
                            sizeBytes = c.getLong(sizeCol),
                            format = ext.ifBlank { "AUDIO" },
                            isLossless = ext in losslessExts
                        )
                    )
                }
            }
        }
        // Sort lossless FLAC/WAV files first
        results.sortedByDescending { it.isLossless }
    }

    fun matchPlaylistToPhoneFiles(
        imported: List<ImportedTrack>,
        phoneFiles: List<PhoneAudioFile>
    ): List<PhoneAudioFile> {
        if (imported.isEmpty() || phoneFiles.isEmpty()) return emptyList()
        val matched = linkedMapOf<String, PhoneAudioFile>()
        for (imp in imported) {
            val it = norm(imp.title)
            val ia = norm(imp.artist)
            val hit = phoneFiles.firstOrNull { pf ->
                val pt = norm(pf.title)
                val pa = norm(pf.artist)
                (it.isNotBlank() && (pt == it || pt.contains(it) || it.contains(pt))) &&
                    (ia.isBlank() || pa.isBlank() || pa.contains(ia) || ia.contains(pa))
            }
            if (hit != null) matched[hit.id] = hit
        }
        return matched.values.toList()
    }

    private fun norm(s: String): String {
        return s.lowercase()
            .replace(Regex("\\([^)]*\\)|\\[[^]]*]"), " ")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
    }
}
