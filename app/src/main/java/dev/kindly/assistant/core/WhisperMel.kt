package dev.kindly.assistant.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Turns audio into the picture of sound that Whisper reads: 80 mel bands for every 10 ms,
 * computed exactly the way Whisper was trained (25 ms Hann windows, Slaney mel scale, log scale
 * clamped to 8 below the loudest point).
 */
object WhisperMel {
    const val SAMPLE_RATE = 16000
    const val BANDS = 80
    private const val FFT = 400
    private const val HOP = 160
    private const val BINS = FFT / 2 + 1
    private const val SILENCE = -10f // log10 of the smallest energy counted

    private val window = DoubleArray(FFT) { 0.5 - 0.5 * cos(2 * PI * it / FFT) }
    private val cosTable = Array(BINS) { k -> DoubleArray(FFT) { n -> cos(2 * PI * k * n / FFT) } }
    private val sinTable = Array(BINS) { k -> DoubleArray(FFT) { n -> sin(2 * PI * k * n / FFT) } }
    private val filters: Array<DoubleArray> = slaneyFilters()

    /**
     * Returns [BANDS] rows, each with one value per 10 ms. [frames] fixes the length: audio is
     * cut or padded with silence to fit, as Whisper expects.
     */
    fun compute(pcm: ShortArray, frames: Int): Array<FloatArray> {
        // Past the end of the recording there is only silence, whose value is known without any arithmetic.
        val real = min(frames, pcm.size / HOP + 3)
        val samples = frames * HOP
        // Whisper pads by reflecting half a window at each end.
        val padded = DoubleArray(samples + FFT)
        fun at(i: Int): Double = if (i in pcm.indices && i < samples) pcm[i] / 32768.0 else 0.0
        for (i in padded.indices) {
            var src = i - FFT / 2
            if (src < 0) src = -src
            if (src >= samples) src = 2 * samples - 2 - src
            padded[i] = at(src)
        }
        val out = Array(BANDS) { FloatArray(frames) }
        val frame = DoubleArray(FFT)
        val power = DoubleArray(BINS)
        var loudest = -Float.MAX_VALUE
        for (t in real until frames) for (b in 0 until BANDS) out[b][t] = SILENCE
        for (t in 0 until real) {
            val start = t * HOP
            for (n in 0 until FFT) frame[n] = padded[start + n] * window[n]
            for (k in 0 until BINS) {
                var re = 0.0
                var im = 0.0
                val c = cosTable[k]
                val s = sinTable[k]
                for (n in 0 until FFT) {
                    re += frame[n] * c[n]
                    im -= frame[n] * s[n]
                }
                power[k] = re * re + im * im
            }
            for (b in 0 until BANDS) {
                var energy = 0.0
                val w = filters[b]
                for (k in 0 until BINS) if (w[k] != 0.0) energy += w[k] * power[k]
                val value = log10(max(energy, 1e-10)).toFloat()
                out[b][t] = value
                if (value > loudest) loudest = value
            }
        }
        val floor = loudest - 8f
        for (b in 0 until BANDS) for (t in 0 until frames) out[b][t] = (max(out[b][t], floor) + 4f) / 4f
        return out
    }

    private fun hzToMel(hz: Double): Double = if (hz < 1000.0) hz / (200.0 / 3) else 15.0 + ln(hz / 1000.0) / (ln(6.4) / 27.0)
    private fun melToHz(mel: Double): Double = if (mel < 15.0) mel * (200.0 / 3) else 1000.0 * Math.exp((mel - 15.0) * (ln(6.4) / 27.0))

    private fun slaneyFilters(): Array<DoubleArray> {
        val top = hzToMel(SAMPLE_RATE / 2.0)
        val edges = DoubleArray(BANDS + 2) { melToHz(top * it / (BANDS + 1)) }
        return Array(BANDS) { b ->
            val lower = edges[b]
            val centre = edges[b + 1]
            val upper = edges[b + 2]
            val scale = 2.0 / (upper - lower)
            DoubleArray(BINS) { k ->
                val hz = k.toDouble() * SAMPLE_RATE / FFT
                max(0.0, min((hz - lower) / (centre - lower), (upper - hz) / (upper - centre))) * scale
            }
        }
    }
}
