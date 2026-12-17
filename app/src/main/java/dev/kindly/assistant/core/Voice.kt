package dev.kindly.assistant.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Turns microphone audio into the features a speaker-recognition model reads: 80 log mel
 * filterbank energies for every 10 ms of sound, with the average removed so the result does not
 * depend on how loud the recording is. Follows the Kaldi recipe the model was trained with.
 */
object Fbank {
    const val SAMPLE_RATE = 16000
    const val BINS = 80
    internal const val FRAME = 400 // 25 ms
    internal const val SHIFT = 160 // 10 ms
    private const val FFT = 512
    private const val PRE_EMPHASIS = 0.97
    private const val FLOOR = 1.1920929e-7

    private val window = DoubleArray(FRAME) { (0.5 - 0.5 * cos(2 * PI * it / (FRAME - 1))).pow(0.85) }
    private val filters: Array<DoubleArray> = melFilters(SAMPLE_RATE / 2.0)

    /** Returns one row of [BINS] values per 10 ms, or an empty array when the clip is too short. */
    fun compute(pcm: ShortArray, length: Int = pcm.size): Array<FloatArray> {
        if (length < FRAME) return emptyArray()
        val frames = 1 + (length - FRAME) / SHIFT
        val out = Array(frames) { FloatArray(BINS) }
        val analyser = Analyser(filters, 1.0)
        for (f in 0 until frames) analyser.frame(pcm, f * SHIFT, out[f])
        // Remove the average of each band over the clip.
        for (b in 0 until BINS) {
            var sum = 0.0
            for (f in 0 until frames) sum += out[f][b]
            val mean = (sum / frames).toFloat()
            for (f in 0 until frames) out[f][b] -= mean
        }
        return out
    }

    /**
     * Works out one 25 ms slice at a time. [scale] is applied to each sample first: speech models
     * differ on whether they were trained on whole numbers or on values between -1 and 1.
     */
    internal class Analyser(private val bands: Array<DoubleArray>, private val scale: Double) {
        private val re = DoubleArray(FFT)
        private val im = DoubleArray(FFT)
        private val power = DoubleArray(FFT / 2 + 1)

        fun frame(pcm: ShortArray, start: Int, out: FloatArray) {
            var mean = 0.0
            for (i in 0 until FRAME) mean += pcm[start + i] * scale
            mean /= FRAME
            for (i in 0 until FRAME) re[i] = pcm[start + i] * scale - mean
            for (i in FRAME - 1 downTo 1) re[i] -= PRE_EMPHASIS * re[i - 1]
            re[0] -= PRE_EMPHASIS * re[0]
            for (i in 0 until FRAME) re[i] *= window[i]
            for (i in FRAME until FFT) re[i] = 0.0
            im.fill(0.0)
            fft(re, im)
            for (i in power.indices) power[i] = re[i] * re[i] + im[i] * im[i]
            for (b in 0 until BINS) {
                var energy = 0.0
                val weights = bands[b]
                for (i in power.indices) if (weights[i] != 0.0) energy += weights[i] * power[i]
                out[b] = ln(max(energy, FLOOR)).toFloat()
            }
        }
    }

    internal fun bands(highHz: Double) = melFilters(highHz)

    private fun mel(hz: Double) = 1127.0 * ln(1.0 + hz / 700.0)

    private fun melFilters(highHz: Double): Array<DoubleArray> {
        val low = mel(20.0)
        val high = mel(highHz)
        val step = (high - low) / (BINS + 1)
        return Array(BINS) { b ->
            val left = low + b * step
            val centre = left + step
            val right = centre + step
            DoubleArray(FFT / 2 + 1) { i ->
                val m = mel(i.toDouble() * SAMPLE_RATE / FFT)
                when {
                    m <= left || m >= right -> 0.0
                    m <= centre -> (m - left) / (centre - left)
                    else -> (right - m) / (right - centre)
                }
            }
        }
    }

    /** In-place radix-2 FFT. */
    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val angle = -2 * PI / len
            val wr = cos(angle)
            val wi = kotlin.math.sin(angle)
            var i = 0
            while (i < n) {
                var cr = 1.0
                var ci = 0.0
                for (k in 0 until len / 2) {
                    val a = i + k
                    val b = a + len / 2
                    val tr = re[b] * cr - im[b] * ci
                    val ti = re[b] * ci + im[b] * cr
                    re[b] = re[a] - tr; im[b] = im[a] - ti
                    re[a] += tr; im[a] += ti
                    val next = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = next
                }
                i += len
            }
            len = len shl 1
        }
    }
}

/**
 * The same features as [Fbank], for sound that keeps arriving: feed it microphone audio as it
 * comes and it hands back one row per 10 ms. Set up the way the wake-word model was trained
 * (samples between -1 and 1, nothing above 7.6 kHz, no averaging).
 */
class FbankStream {
    private val analyser = Fbank.Analyser(BANDS, 1.0 / 32768)
    private var pending = ShortArray(Fbank.SAMPLE_RATE)
    private var filled = 0

    /** Adds audio and returns the rows that are now complete. */
    fun accept(pcm: ShortArray, length: Int = pcm.size): List<FloatArray> {
        if (filled + length > pending.size) pending = pending.copyOf(maxOf(pending.size * 2, filled + length))
        System.arraycopy(pcm, 0, pending, filled, length)
        filled += length
        val rows = ArrayList<FloatArray>()
        var start = 0
        while (start + Fbank.FRAME <= filled) {
            rows += FloatArray(Fbank.BINS).also { analyser.frame(pending, start, it) }
            start += Fbank.SHIFT
        }
        if (start > 0) {
            System.arraycopy(pending, start, pending, 0, filled - start)
            filled -= start
        }
        return rows
    }

    fun reset() {
        filled = 0
    }

    private companion object {
        val BANDS = Fbank.bands(7600.0)
    }
}

/** How sure Kindly must be that the voice is the owner's. Higher means fewer strangers get through, and more retries for you. */
enum class VoiceStrictness(val label: String, val threshold: Float) {
    RELAXED("Relaxed", 0.38f),
    BALANCED("Balanced", 0.44f),
    STRICT("Strict", 0.54f),
}

/** A voiceprint is a list of numbers describing a voice. These are the sums done with them. */
object Voiceprint {
    fun normalise(v: FloatArray): FloatArray {
        var sum = 0.0
        for (x in v) sum += x.toDouble() * x
        val length = sqrt(sum).toFloat()
        return if (length == 0f) v.copyOf() else FloatArray(v.size) { v[it] / length }
    }

    /** Blends several recordings of the same person into one voiceprint. */
    fun average(samples: List<FloatArray>): FloatArray {
        require(samples.isNotEmpty())
        val sum = FloatArray(samples.first().size)
        for (sample in samples) {
            val unit = normalise(sample)
            for (i in sum.indices) sum[i] += unit[i]
        }
        return normalise(sum)
    }

    /** From -1 to 1: how alike two voices are. The same person usually scores well above 0.5. */
    fun similarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return -1f
        val x = normalise(a)
        val y = normalise(b)
        var dot = 0f
        for (i in x.indices) dot += x[i] * y[i]
        return dot
    }

    fun encode(v: FloatArray): String {
        val bytes = ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        v.forEach { bytes.putFloat(it) }
        return Base64.getEncoder().encodeToString(bytes.array())
    }

    fun decode(text: String): FloatArray? = runCatching {
        val bytes = ByteBuffer.wrap(Base64.getDecoder().decode(text)).order(ByteOrder.LITTLE_ENDIAN)
        FloatArray(bytes.remaining() / 4) { bytes.float }
    }.getOrNull()
}
