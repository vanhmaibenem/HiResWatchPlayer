package com.hireswatch.player.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10

data class LoudnessResult(
    val loudnessLufs: Float,
    val truePeak: Float,
    val replayGainDb: Float? = null,
    val sampleRateHz: Int = 0,
    val bitDepth: Int = 0
)

/**
 * Measures perceived loudness (approximate ITU-R BS.1770 K-weighted LUFS)
 * and extracts embedded ReplayGain tags from FLAC Vorbis Comments when available.
 *
 * Samples up to 5 evenly-spaced 3-second segments so analyzing a 24-bit FLAC on a
 * Galaxy Watch takes ~1 second instead of decoding the entire file.
 */
object LoudnessAnalyzer {

    suspend fun analyze(context: Context, uriString: String): LoudnessResult? =
        withContext(Dispatchers.IO) {
            val uri = Uri.parse(uriString)
            val embeddedRg = tryReadFlacReplayGain(context, uri)

            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                if (uri.scheme == "file" && uri.path != null) {
                    extractor.setDataSource(uri.path!!)
                } else {
                    extractor.setDataSource(context, uri, null)
                }

                var audioTrackIndex = -1
                var format: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val f = extractor.getTrackFormat(i)
                    val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        format = f
                        break
                    }
                }
                if (audioTrackIndex < 0 || format == null) return@withContext null

                extractor.selectTrack(audioTrackIndex)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: return@withContext null
                val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    format.getLong(MediaFormat.KEY_DURATION)
                } else {
                    30_000_000L
                }
                val bitDepth = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    when (format.getInteger(MediaFormat.KEY_PCM_ENCODING)) {
                        android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                        android.media.AudioFormat.ENCODING_PCM_32BIT -> 32
                        android.media.AudioFormat.ENCODING_PCM_FLOAT -> 32
                        else -> 16
                    }
                } else {
                    16
                }

                // K-weighting filters per ITU-R BS.1770-4
                val preFilter = BiquadFilter(channels.coerceAtLeast(2))
                val rlbFilter = BiquadFilter(channels.coerceAtLeast(2))
                preFilter.setHighShelf(sampleRate.toDouble(), 1681.97, 4.0, q = 0.7071)
                rlbFilter.setHighPass(sampleRate.toDouble(), 38.13, q = 0.5)

                codec = MediaCodec.createDecoderByType(mime)
                codec.configure(format, null, null, 0)
                codec.start()

                val bufferInfo = MediaCodec.BufferInfo()
                var sumSquares = 0.0
                var sampleFrames = 0L
                var maxPeak = 0.0

                // Sample windows at 15%, 35%, 55%, 75% of track duration (2.5s each)
                val windowUs = 2_500_000L
                val targets = if (durationUs > 15_000_000L) {
                    listOf(0.15, 0.35, 0.55, 0.75).map { (durationUs * it).toLong() }
                } else {
                    listOf(0L)
                }

                for (startUs in targets) {
                    extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    codec.flush()
                    val endUs = startUs + windowUs
                    var inputDone = false
                    var windowDone = false
                    var iterations = 0

                    while (!windowDone && iterations < 400) {
                        iterations++
                        if (!inputDone) {
                            val inIndex = codec.dequeueInputBuffer(5_000)
                            if (inIndex >= 0) {
                                val inBuf = codec.getInputBuffer(inIndex) ?: continue
                                val readSize = extractor.readSampleData(inBuf, 0)
                                val sampleTimeUs = extractor.sampleTime
                                if (readSize < 0 || sampleTimeUs > endUs) {
                                    codec.queueInputBuffer(
                                        inIndex, 0, 0, 0L,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                    )
                                    inputDone = true
                                } else {
                                    codec.queueInputBuffer(inIndex, 0, readSize, sampleTimeUs, 0)
                                    extractor.advance()
                                }
                            }
                        }

                        val outIndex = codec.dequeueOutputBuffer(bufferInfo, 5_000)
                        if (outIndex >= 0) {
                            val outBuf = codec.getOutputBuffer(outIndex)
                            if (outBuf != null && bufferInfo.size > 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                outBuf.order(ByteOrder.LITTLE_ENDIAN)

                                val totalShorts = bufferInfo.size / 2
                                val frames = totalShorts / channels
                                for (f in 0 until frames) {
                                    var frameEnergy = 0.0
                                    for (ch in 0 until channels) {
                                        if (outBuf.remaining() < 2) break
                                        val s = outBuf.short.toDouble() / 32768.0
                                        val a = abs(s)
                                        if (a > maxPeak) maxPeak = a
                                        val kw = rlbFilter.process(preFilter.process(s, ch), ch)
                                        frameEnergy += kw * kw
                                    }
                                    // Gated silence ignore (below -65 dBFS)
                                    val meanEnergy = frameEnergy / channels
                                    if (meanEnergy > 3.16e-7) {
                                        sumSquares += meanEnergy
                                        sampleFrames++
                                    }
                                }
                            }
                            codec.releaseOutputBuffer(outIndex, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                windowDone = true
                            }
                        } else if (outIndex == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone) {
                            windowDone = true
                        }
                    }
                }

                val lufs = if (sampleFrames > 0L) {
                    val meanSquare = sumSquares / sampleFrames.toDouble()
                    (-0.691 + 10.0 * log10(meanSquare.coerceAtLeast(1e-9))).toFloat()
                        .coerceIn(-48f, 0f)
                } else {
                    -18.0f
                }

                LoudnessResult(
                    loudnessLufs = lufs,
                    truePeak = maxPeak.toFloat(),
                    replayGainDb = embeddedRg,
                    sampleRateHz = sampleRate,
                    bitDepth = bitDepth
                )
            } catch (_: Throwable) {
                null
            } finally {
                try { codec?.stop() } catch (_: Throwable) {}
                try { codec?.release() } catch (_: Throwable) {}
                try { extractor.release() } catch (_: Throwable) {}
            }
        }

    /**
     * Parses Vorbis Comments inside a FLAC file for REPLAYGAIN_TRACK_GAIN or R128_TRACK_GAIN tags.
     */
    private fun tryReadFlacReplayGain(context: Context, uri: Uri): Float? {
        return try {
            val file = if (uri.scheme == "file" && uri.path != null) {
                File(uri.path!!)
            } else {
                return null
            }
            if (!file.exists() || !file.name.endsWith(".flac", ignoreCase = true)) return null

            RandomAccessFile(file, "r").use { raf ->
                val magic = ByteArray(4)
                raf.readFully(magic)
                if (String(magic) != "fLaC") return null

                var isLast = false
                while (!isLast && raf.filePointer < 1_048_576L) {
                    val header = raf.readUnsignedByte()
                    isLast = (header and 0x80) != 0
                    val blockType = header and 0x7F
                    val length = (raf.readUnsignedByte() shl 16) or
                        (raf.readUnsignedByte() shl 8) or
                        raf.readUnsignedByte()

                    if (blockType == 4 && length in 8..262_144) { // VORBIS_COMMENT
                        val data = ByteArray(length)
                        raf.readFully(data)
                        val text = String(data, Charsets.UTF_8)
                        val rgRegex = Regex("REPLAYGAIN_TRACK_GAIN=([+-]?\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE)
                        rgRegex.find(text)?.groupValues?.get(1)?.toFloatOrNull()?.let { return it }

                        val r128Regex = Regex("R128_TRACK_GAIN=([+-]?\\d+)", RegexOption.IGNORE_CASE)
                        r128Regex.find(text)?.groupValues?.get(1)?.toFloatOrNull()?.let {
                            return it / 256f // R128 uses Q8 fixed point
                        }
                    } else {
                        raf.skipBytes(length)
                    }
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Computes gain adjustment in dB to bring a track to the target LUFS.
     */
    fun computeGainDb(
        targetLufs: Float,
        measuredLufs: Float?,
        embeddedReplayGainDb: Float?,
        preferReplayGainTag: Boolean,
        truePeak: Float?,
        smartLimit: Boolean
    ): Float {
        val rawGain = when {
            preferReplayGainTag && embeddedReplayGainDb != null -> {
                // Standard ReplayGain reference is -18 LUFS
                embeddedReplayGainDb + (targetLufs - (-18f))
            }
            measuredLufs != null -> targetLufs - measuredLufs
            embeddedReplayGainDb != null -> embeddedReplayGainDb + (targetLufs - (-18f))
            else -> 0f
        }

        val clamped = rawGain.coerceIn(-12f, 12f)
        if (!smartLimit || truePeak == null || truePeak <= 0.001f) return clamped

        // Leave -1.0 dBTP headroom to avoid clipping before the soft limiter even engages
        val maxSafeGainDb = -1.0f - (20f * log10(truePeak))
        return clamped.coerceAtMost(maxSafeGainDb.coerceAtLeast(-12f))
    }
}
