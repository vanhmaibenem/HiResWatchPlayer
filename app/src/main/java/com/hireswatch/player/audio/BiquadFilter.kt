package com.hireswatch.player.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Double-precision Robert Bristow-Johnson (RBJ) Audio EQ Cookbook biquad filter.
 * Per-channel state arrays support mono, stereo, or multichannel lossless streams.
 */
class BiquadFilter(private val maxChannels: Int = 8) {
    @Volatile private var b0 = 1.0
    @Volatile private var b1 = 0.0
    @Volatile private var b2 = 0.0
    @Volatile private var a1 = 0.0
    @Volatile private var a2 = 0.0

    private val x1 = DoubleArray(maxChannels)
    private val x2 = DoubleArray(maxChannels)
    private val y1 = DoubleArray(maxChannels)
    private val y2 = DoubleArray(maxChannels)

    fun setIdentity() {
        b0 = 1.0; b1 = 0.0; b2 = 0.0; a1 = 0.0; a2 = 0.0
    }

    /** Configure a peaking EQ band (31Hz..16kHz). */
    fun setPeaking(sampleRate: Double, centerHz: Double, gainDb: Double, q: Double = 1.41) {
        if (kotlin.math.abs(gainDb) < 0.01 || centerHz >= sampleRate * 0.48) {
            setIdentity()
            return
        }
        val a = 10.0.pow(gainDb / 40.0)
        val omega = 2.0 * PI * centerHz / sampleRate
        val sn = sin(omega)
        val cs = cos(omega)
        val alpha = sn / (2.0 * q)

        val a0 = 1.0 + alpha / a
        b0 = (1.0 + alpha * a) / a0
        b1 = (-2.0 * cs) / a0
        b2 = (1.0 - alpha * a) / a0
        a1 = (-2.0 * cs) / a0
        a2 = (1.0 - alpha / a) / a0
    }

    /** Configure a low-shelf filter for smooth sub-bass boost. */
    fun setLowShelf(sampleRate: Double, shelfHz: Double, gainDb: Double, slope: Double = 0.9) {
        if (kotlin.math.abs(gainDb) < 0.01 || shelfHz >= sampleRate * 0.45) {
            setIdentity()
            return
        }
        val a = 10.0.pow(gainDb / 40.0)
        val omega = 2.0 * PI * shelfHz / sampleRate
        val sn = sin(omega)
        val cs = cos(omega)
        val alpha = sn / 2.0 * sqrt((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

        val a0 = (a + 1.0) + (a - 1.0) * cs + twoSqrtAAlpha
        b0 = (a * ((a + 1.0) - (a - 1.0) * cs + twoSqrtAAlpha)) / a0
        b1 = (2.0 * a * ((a - 1.0) - (a + 1.0) * cs)) / a0
        b2 = (a * ((a + 1.0) - (a - 1.0) * cs - twoSqrtAAlpha)) / a0
        a1 = (-2.0 * ((a - 1.0) + (a + 1.0) * cs)) / a0
        a2 = ((a + 1.0) + (a - 1.0) * cs - twoSqrtAAlpha) / a0
    }

    /** Configure a high-shelf filter (used for K-weighting in ITU-R BS.1770 LUFS). */
    fun setHighShelf(sampleRate: Double, shelfHz: Double, gainDb: Double, q: Double = 0.7071) {
        val a = 10.0.pow(gainDb / 40.0)
        val omega = 2.0 * PI * shelfHz / sampleRate
        val sn = sin(omega)
        val cs = cos(omega)
        val alpha = sn / (2.0 * q)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

        val a0 = (a + 1.0) - (a - 1.0) * cs + twoSqrtAAlpha
        b0 = (a * ((a + 1.0) + (a - 1.0) * cs + twoSqrtAAlpha)) / a0
        b1 = (-2.0 * a * ((a - 1.0) + (a + 1.0) * cs)) / a0
        b2 = (a * ((a + 1.0) + (a - 1.0) * cs - twoSqrtAAlpha)) / a0
        a1 = (2.0 * ((a - 1.0) - (a + 1.0) * cs)) / a0
        a2 = ((a + 1.0) - (a - 1.0) * cs - twoSqrtAAlpha) / a0
    }

    /** Configure a high-pass filter (used for RLB stage of K-weighting). */
    fun setHighPass(sampleRate: Double, cutoffHz: Double, q: Double = 0.5) {
        val omega = 2.0 * PI * cutoffHz / sampleRate
        val sn = sin(omega)
        val cs = cos(omega)
        val alpha = sn / (2.0 * q)

        val a0 = 1.0 + alpha
        b0 = ((1.0 + cs) / 2.0) / a0
        b1 = (-(1.0 + cs)) / a0
        b2 = ((1.0 + cs) / 2.0) / a0
        a1 = (-2.0 * cs) / a0
        a2 = (1.0 - alpha) / a0
    }

    fun process(sample: Double, channel: Int): Double {
        if (channel >= maxChannels) return sample
        val out = b0 * sample + b1 * x1[channel] + b2 * x2[channel] -
            a1 * y1[channel] - a2 * y2[channel]
        x2[channel] = x1[channel]
        x1[channel] = sample
        y2[channel] = y1[channel]
        y1[channel] = out
        return out
    }

    fun reset() {
        x1.fill(0.0); x2.fill(0.0); y1.fill(0.0); y2.fill(0.0)
    }
}
