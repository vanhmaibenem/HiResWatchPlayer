package com.hireswatch.player.data.repository

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.hireswatch.player.audio.LoudnessAnalyzer
import com.hireswatch.player.data.db.AppDatabase
import com.hireswatch.player.data.model.Track
import com.hireswatch.player.data.model.TrackSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

class MusicRepository(
    private val context: Context,
    private val db: AppDatabase
) {
    val tracksFlow: Flow<List<Track>> = db.trackDao().observeAll()
    val playlistsFlow = db.playlistDao().observeAll()

    val musicUploadDir: File
        get() {
            val base = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
                ?: File(context.filesDir, "music")
            return File(base, "HiResWatch").apply { if (!exists()) mkdirs() }
        }

    /**
     * Scans both Android MediaStore and the app's dedicated HiResWatch upload folder
     * for lossless (FLAC, WAV, ALAC, AIFF) and standard (M4A, MP3, OGG, OPUS) audio files.
     */
    suspend fun scanLocalLibrary(): Int = withContext(Dispatchers.IO) {
        val discovered = mutableListOf<Track>()
        val existingById = db.trackDao().getAll().associateBy { it.id }

        // 1. Scan app Wi-Fi upload directory (supports FLAC/WAV/ALAC even before MediaStore indexes them)
        val audioExts = setOf("flac", "wav", "alac", "aiff", "aif", "m4a", "mp3", "ogg", "opus", "aac", "ape", "wv")
        musicUploadDir.listFiles()?.forEach { file ->
            if (file.isFile && audioExts.contains(file.extension.lowercase())) {
                val track = buildTrackFromFile(file, existingById)
                discovered.add(track)
            }
        }

        // 2. Scan device MediaStore
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DISPLAY_NAME
        )
        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DISPLAY_NAME} LIKE '%.flac' OR ${MediaStore.Audio.Media.DISPLAY_NAME} LIKE '%.wav'",
                null,
                "${MediaStore.Audio.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)

                while (cursor.moveToNext()) {
                    val mediaId = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaId)
                    val id = "local_ms_$mediaId"
                    val prev = existingById[id]
                    val name = cursor.getString(nameCol) ?: ""
                    val ext = name.substringAfterLast('.', "").uppercase()
                    val mime = cursor.getString(mimeCol) ?: ""
                    val codec = ext.ifBlank { mime.substringAfter('/').uppercase() }
                    val isLossless = isLosslessFormat(codec, mime)
                    val title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() }
                        ?: name.substringBeforeLast('.')
                    val artist = cursor.getString(artistCol)?.takeIf { it != "<unknown>" && it.isNotBlank() }
                        ?: "Không rõ nghệ sĩ"

                    discovered.add(
                        Track(
                            id = id,
                            title = title,
                            artist = artist,
                            album = cursor.getString(albumCol) ?: "",
                            durationMs = cursor.getLong(durCol),
                            uri = uri.toString(),
                            source = TrackSource.LOCAL,
                            codecFormat = codec,
                            sampleRateHz = prev?.sampleRateHz ?: 0,
                            bitDepth = prev?.bitDepth ?: if (isLossless) 16 else 0,
                            isLossless = isLossless,
                            loudnessLufs = prev?.loudnessLufs,
                            replayGainDb = prev?.replayGainDb,
                            truePeak = prev?.truePeak,
                            addedAtMs = prev?.addedAtMs ?: System.currentTimeMillis()
                        )
                    )
                }
            }
        }

        if (discovered.isNotEmpty()) {
            db.trackDao().upsertAll(discovered)
        }

        // 3. Smart-match any imported Spotify/YouTube/SoundCloud tracks against local lossless files
        matchImportedTracksToLocal()

        discovered.size
    }

    suspend fun importUploadedFile(file: File): Track = withContext(Dispatchers.IO) {
        val existing = db.trackDao().getAll().associateBy { it.id }
        val track = buildTrackFromFile(file, existing)
        db.trackDao().upsert(track)
        matchImportedTracksToLocal()
        // Immediately analyze LUFS so auto-normalization works right away
        LoudnessAnalyzer.analyze(context, track.uri)?.let { res ->
            db.trackDao().updateLoudness(
                id = track.id,
                lufs = res.loudnessLufs,
                peak = res.truePeak,
                rgDb = res.replayGainDb,
                sr = res.sampleRateHz,
                bitDepth = res.bitDepth
            )
        }
        db.trackDao().getById(track.id) ?: track
    }

    private fun buildTrackFromFile(file: File, existingById: Map<String, Track>): Track {
        val id = "local_file_${md5(file.absolutePath).take(12)}"
        val prev = existingById[id]
        val ext = file.extension.uppercase()
        val isLossless = isLosslessFormat(ext, "")

        var title = file.nameWithoutExtension
        var artist = "Không rõ nghệ sĩ"
        var album = ""
        var durationMs = prev?.durationMs ?: 0L
        var bitrateKbps = prev?.bitrateKbps ?: 0
        var sampleRateHz = prev?.sampleRateHz ?: 0

        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(file.absolutePath)
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() }?.let { title = it }
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() }?.let { artist = it }
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() }?.let { album = it }
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.let { durationMs = it }
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toIntOrNull()?.let { bitrateKbps = it / 1000 }
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)
                ?.toIntOrNull()?.let { sampleRateHz = it }
        } catch (_: Throwable) {
            // Keep filename fallback
        } finally {
            try { mmr.release() } catch (_: Throwable) {}
        }

        return Track(
            id = id,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            uri = Uri.fromFile(file).toString(),
            source = TrackSource.LOCAL,
            codecFormat = ext,
            sampleRateHz = sampleRateHz,
            bitDepth = prev?.bitDepth ?: if (isLossless) 16 else 0,
            bitrateKbps = bitrateKbps,
            isLossless = isLossless,
            loudnessLufs = prev?.loudnessLufs,
            replayGainDb = prev?.replayGainDb,
            truePeak = prev?.truePeak,
            addedAtMs = prev?.addedAtMs ?: System.currentTimeMillis()
        )
    }

    /**
     * Analyzes loudness (LUFS / ReplayGain) for all unanalyzed local tracks.
     */
    suspend fun analyzeAllLoudness(
        onProgress: (done: Int, total: Int, trackTitle: String) -> Unit
    ): Int = withContext(Dispatchers.IO) {
        val pending = db.trackDao().getUnanalyzedLocalTracks()
        var analyzed = 0
        pending.forEachIndexed { idx, track ->
            onProgress(idx + 1, pending.size, track.title)
            val res = LoudnessAnalyzer.analyze(context, track.effectivePlayableUri)
            if (res != null) {
                db.trackDao().updateLoudness(
                    id = track.id,
                    lufs = res.loudnessLufs,
                    peak = res.truePeak,
                    rgDb = res.replayGainDb,
                    sr = res.sampleRateHz,
                    bitDepth = res.bitDepth
                )
                analyzed++
            }
        }
        analyzed
    }

    /**
     * Automatically matches Spotify/YouTube/SoundCloud imported tracks to local lossless files
     * by normalized title + artist comparison so users can play their imported playlists offline in FLAC.
     */
    suspend fun matchImportedTracksToLocal(): Int = withContext(Dispatchers.IO) {
        val all = db.trackDao().getAll()
        val locals = all.filter { it.source == TrackSource.LOCAL }
        val remote = all.filter { it.source != TrackSource.LOCAL && it.matchedLocalUri == null }
        var matched = 0

        for (r in remote) {
            val rt = normalizeText(r.title)
            val ra = normalizeText(r.artist)
            val candidate = locals.firstOrNull { l ->
                val lt = normalizeText(l.title)
                val la = normalizeText(l.artist)
                (rt.isNotBlank() && (lt == rt || lt.contains(rt) || rt.contains(lt))) &&
                    (ra.isBlank() || la.isBlank() || la.contains(ra) || ra.contains(la))
            }
            if (candidate != null) {
                db.trackDao().updateLocalMatch(
                    id = r.id,
                    localUri = candidate.uri,
                    isLossless = candidate.isLossless,
                    codec = candidate.codecFormat
                )
                matched++
            }
        }
        matched
    }

    private fun normalizeText(s: String): String {
        return s.lowercase()
            .replace(Regex("\\([^)]*\\)|\\[[^]]*]"), " ")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
    }

    private fun isLosslessFormat(ext: String, mime: String): Boolean {
        val e = ext.uppercase()
        return e in setOf("FLAC", "WAV", "ALAC", "AIFF", "AIF", "APE", "WV", "DSF") ||
            mime.contains("flac", ignoreCase = true) ||
            mime.contains("wav", ignoreCase = true) ||
            mime.contains("x-wav", ignoreCase = true) ||
            mime.contains("alac", ignoreCase = true)
    }

    private fun md5(input: String): String {
        val bytes = MessageDigest.getInstance("MD5").digest(input.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
