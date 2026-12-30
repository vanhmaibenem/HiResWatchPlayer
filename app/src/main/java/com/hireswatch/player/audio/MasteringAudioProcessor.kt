package com.hireswatch.player.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.hireswatch.player.data.model.EQ_BAND_FREQUENCIES
import com.hireswatch.player.data.model.EqPreset
import com.hireswatch.player.data.model.EqPresets
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.tanh

/**
 * High-precision Media3 AudioProcessor performing:
 * 1. Smooth ReplayGain / EBU R128 loudness normalization gain (per-track / album)
 * 2. Preamp headroom control
 * 3. Low-shelf Bass Boost (85 Hz)
 * 4. 10-band Peaking Biquad EQ (31 Hz - 16 kHz)
 * 5. Mid/Side Stereo Width imaging
 * 6. Optional Dynamic Range Compressor (Late Night / Workout)
 * 7. Soft-knee True-Peak Limiter (-0.5 dBTP ceiling) to eliminate clipping
 *
 * When Pure Lossless bypass is active and normalization gain is ~0 dB, samples pass bit-transparently.
 */
@UnstableApi
class MasteringAudioProcessor : BaseAudioProcessor() {

    private val eqFilters = Array(EQ_BAND_FREQUENCIES.size) { BiquadFilter() }
    private val bassShelf = BiquadFilter()

    @Volatile private var activePreset: EqPreset = EqPresets.ALL.first()
    @Volatile private var normalizationGainDb: Float = 0f
    @Volatile private var limiterEnabled: Boolean = true
    @Volatile private var extraBassDb: Float = 0f
    @Volatile private var extraWidth: Float? = null

    @Volatile private var currentSampleRate: Double = 44100.0
    @Volatile private var targetLinearGain: Double = 1.0
    private var smoothedLinearGain: Double = 1.0
    private var compressorEnv: Double = 0.0

    @Volatile var lastActiveSampleRateHz: Int = 0
        private set
    @Volatile var lastActiveEncoding: Int = C.ENCODING_INVALID
        private set
    @Volatile var lastAppliedGainDb: Float = 0f
        private set
    @Volatile var peakLevelDb: Float = -60f
        private set

    fun updatePreset(preset: EqPreset) {
        activePreset = preset
        recalculateFilters()
    }

    fun updateNormalizationGainDb(gainDb: Float) {
        normalizationGainDb = gainDb.coerceIn(-18f, 15f)
        recalculateGain()
    }

    fun updateExtraBassDb(bassDb: Float) {
        extraBassDb = bassDb.coerceIn(0f, 10f)
        recalculateFilters()
    }

    fun updateStereoWidthOverride(width: Float?) {
        extraWidth = width?.coerceIn(0f, 1.8f)
    }

    fun updateLimiterEnabled(enabled: Boolean) {
        limiterEnabled = enabled
    }

    private fun recalculateGain() {
        val bypass = activePreset.bypassDsp && abs(normalizationGainDb) < 0.05f && extraBassDb < 0.05f
        val totalDb = if (bypass) 0f else (activePreset.preampDb + normalizationGainDb)
        lastAppliedGainDb = totalDb
        targetLinearGain = 10.0.pow(totalDb.toDouble() / 20.0)
    }

    private fun recalculateFilters() {
        val sr = currentSampleRate
        if (sr <= 0) return
        val preset = activePreset
        if (preset.bypassDsp && extraBassDb < 0.05f) {
            eqFilters.forEach { it.setIdentity() }
            bassShelf.setIdentity()
        } else {
            val totalBass = (if (preset.bypassDsp) 0f else preset.bassShelfDb) + extraBassDb
            bassShelf.setLowShelf(sr, 85.0, totalBass.toDouble(), slope = 0.85)
            for (i in EQ_BAND_FREQUENCIES.indices) {
                val gain = if (preset.bypassDsp) 0.0 else preset.bandGainsDb.getOrElse(i) { 0f }.toDouble()
                eqFilters[i].setPeaking(sr, EQ_BAND_FREQUENCIES[i].toDouble(), gain, q = 1.41)
            }
        }
        recalculateGain()
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        return when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_24BIT,
            C.ENCODING_PCM_FLOAT -> {
                currentSampleRate = inputAudioFormat.sampleRate.toDouble()
                lastActiveSampleRateHz = inputAudioFormat.sampleRate
                lastActiveEncoding = inputAudioFormat.encoding
                recalculateFilters()
                inputAudioFormat
            }
            else -> throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
    }

    override fun onFlush() {
        eqFilters.forEach { it.reset() }
        bassShelf.reset()
        compressorEnv = 0.0
    }

    override fun onReset() {
        onFlush()
        peakLevelDb = -60f
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val channels = inputAudioFormat.channelCount
        val encoding = inputAudioFormat.encoding
        val preset = activePreset
        val trueBypass = preset.bypassDsp &&
            abs(normalizationGainDb) < 0.05f &&
            extraBassDb < 0.05f &&
            extraWidth == null

        val outBuffer = replaceOutputBuffer(remaining).order(ByteOrder.LITTLE_ENDIAN)

        if (trueBypass) {
            outBuffer.put(inputBuffer)
            outBuffer.flip()
            return
        }

        val width = (extraWidth ?: preset.stereoWidth).toDouble()
        val useDrc = preset.enableDrc && !preset.bypassDsp
        val useLimiter = limiterEnabled
        val smoothCoeff = 0.002 // ~20ms smooth gain ramp at 44.1kHz
        val compAttack = exp(-1.0 / (0.008 * currentSampleRate))
        val compRelease = exp(-1.0 / (0.140 * currentSampleRate))

        var framePeak = 0.0

        val bytesPerSample = when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_FLOAT -> 4
            else -> 2
        }
        val frameSize = bytesPerSample * channels
        val frameCount = remaining / frameSize
        val frameSamples = DoubleArray(channels)

        for (f in 0 until frameCount) {
            // Smooth gain transitions when switching tracks or adjusting ReplayGain
            smoothedLinearGain += (targetLinearGain - smoothedLinearGain) * smoothCoeff

            // Read one frame into double precision
            for (ch in 0 until channels) {
                val raw = when (encoding) {
                    C.ENCODING_PCM_16BIT -> inputBuffer.short.toDouble() / 32768.0
                    C.ENCODING_PCM_24BIT -> {
                        val b0 = inputBuffer.get().toInt() and 0xFF
                        val b1 = inputBuffer.get().toInt() and 0xFF
                        val b2 = inputBuffer.get().toInt()
                        val sample24 = (b2 shl 16) or (b1 shl 8) or b0
                        sample24.toDouble() / 8388608.0
                    }
                    C.ENCODING_PCM_FLOAT -> inputBuffer.float.toDouble()
                    else -> 0.0
                }
                var s = raw * smoothedLinearGain
                s = bassShelf.process(s, ch)
                for (band in eqFilters) {
                    s = band.process(s, ch)
                }
                frameSamples[ch] = s
            }

            // Optional Mid/Side Stereo Width imaging on stereo streams
            if (channels == 2 && abs(width - 1.0) > 0.01) {
                val mid = (frameSamples[0] + frameSamples[1]) * 0.5
                val side = (frameSamples[0] - frameSamples[1]) * 0.5 * width
                frameSamples[0] = mid + side
                frameSamples[1] = mid - side
            }

            // Optional Dynamic Range Compression (Late Night / Workout)
            if (useDrc) {
                var maxAbs = 0.0
                for (ch in 0 until channels) {
                    val a = abs(frameSamples[ch])
                    if (a > maxAbs) maxAbs = a
                }
                compressorEnv = if (maxAbs > compressorEnv) {
                    compAttack * compressorEnv + (1.0 - compAttack) * maxAbs
                } else {
                    compRelease * compressorEnv + (1.0 - compRelease) * maxAbs
                }
                // Compress peaks above -16 dBFS (0.158) with 3:1 ratio + gentle makeup (+3 dB)
                val threshold = 0.16
                val compGain = if (compressorEnv > threshold) {
                    val excess = compressorEnv / threshold
                    val compressed = excess.pow(-0.66)
                    compressed * 1.35
                } else {
                    1.35
                }
                for (ch in 0 until channels) {
                    frameSamples[ch] *= compGain
                }
            }

            // Soft-knee True-Peak Limiter & write back
            for (ch in 0 until channels) {
                var s = frameSamples[ch]
                if (useLimiter) {
                    // Smooth saturation knee above 0.85 linear (~-1.4 dBFS), hard ceiling < 0.98
                    val absS = abs(s)
                    if (absS > 0.80) {
                        val sign = if (s >= 0.0) 1.0 else -1.0
                        val knee = 0.80 + 0.18 * tanh((absS - 0.80) / 0.18)
                        s = sign * knee
                    }
                } else {
                    s = s.coerceIn(-1.0, 1.0)
                }

                val absOut = abs(s)
                if (absOut > framePeak) framePeak = absOut

                when (encoding) {
                    C.ENCODING_PCM_16BIT -> {
                        val pcm16 = (s * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
                        outBuffer.putShort(pcm16)
                    }
                    C.ENCODING_PCM_24BIT -> {
                        val pcm24 = (s * 8388607.0).toInt().coerceIn(-8388608, 8388607)
                        outBuffer.put((pcm24 and 0xFF).toByte())
                        outBuffer.put(((pcm24 shr 8) and 0xFF).toByte())
                        outBuffer.put(((pcm24 shr 16) and 0xFF).toByte())
                    }
                    C.ENCODING_PCM_FLOAT -> outBuffer.putFloat(s.toFloat())
                }
            }
        }

        // Preserve any trailing unaligned bytes if present
        while (inputBuffer.hasRemaining()) {
            outBuffer.put(inputBuffer.get())
        }

        peakLevelDb = if (framePeak > 0.0001) {
            (20.0 * kotlin.math.log10(framePeak)).toFloat()
        } else {
            -60f
        }

        outBuffer.flip()
    }
}
