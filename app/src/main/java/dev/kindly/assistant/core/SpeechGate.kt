package dev.kindly.assistant.core

import kotlin.math.sqrt

/**
 * Decides when someone has started and finished speaking, from the loudness of short slices of
 * microphone audio. It measures the room's background level first, so it works in a quiet room
 * and a noisy one, and it gives up if nobody speaks.
 */
class SpeechGate(
    private val frameMillis: Int = 20,
    private val quietToFinishMillis: Int = 900,
    private val giveUpMillis: Int = 7000,
    private val longestMillis: Int = 25000,
    /** How far above the room's background a sound must be to count as speech. */
    private val aboveFloor: Double = 3.0,
    /** The quietest sound that can count as speech at all. */
    private val minLevel: Double = MIN_LEVEL,
) {
    enum class State { WAITING, SPEAKING, FINISHED, NOTHING_HEARD }

    var state = State.WAITING
        private set

    /** When speech began and when it was last heard, in milliseconds from the start of the clip. */
    var speechStartMillis = 0
        private set
    var lastSpeechMillis = 0
        private set

    /** True when the speaker was still going at the time limit: more than was asked for. */
    var ranLong = false
        private set

    private var elapsed = 0
    private var quietRun = 0
    private var floor = 0.0
    private var floorFrames = 0

    fun feed(frame: ShortArray, length: Int = frame.size): State {
        if (state == State.FINISHED || state == State.NOTHING_HEARD) return state
        elapsed += frameMillis
        val level = loudness(frame, length)

        // The first 300 ms set the background level.
        if (floorFrames * frameMillis < 300) {
            floor = (floor * floorFrames + level) / (floorFrames + 1)
            floorFrames++
            return state
        }
        // The background level can only have been overestimated (the start tone, or someone answering
        // at once, lands in those first 300 ms), so it follows any quieter moment straight down.
        if (state == State.WAITING && level < floor) floor = level
        val speaking = level > maxOf(floor * aboveFloor, minLevel)

        when (state) {
            State.WAITING -> when {
                speaking -> {
                    state = State.SPEAKING
                    quietRun = 0
                    speechStartMillis = elapsed
                    lastSpeechMillis = elapsed
                }
                elapsed >= giveUpMillis -> state = State.NOTHING_HEARD
            }

            State.SPEAKING -> {
                quietRun = if (speaking) 0 else quietRun + frameMillis
                if (speaking) lastSpeechMillis = elapsed
                if (quietRun >= quietToFinishMillis) state = State.FINISHED
                else if (elapsed >= longestMillis) {
                    ranLong = true
                    state = State.FINISHED
                }
            }

            else -> Unit
        }
        return state
    }

    private fun loudness(frame: ShortArray, length: Int): Double {
        if (length <= 0) return 0.0
        var sum = 0.0
        for (i in 0 until length) sum += frame[i].toDouble() * frame[i]
        return sqrt(sum / length)
    }

    companion object {
        const val MIN_LEVEL = 450.0

        /**
         * For a yes or no: only a voice close to the phone and clearly above the room counts, and
         * it has a few seconds to answer. Talk in the background is quieter and goes on longer.
         */
        fun forAnswer() = SpeechGate(quietToFinishMillis = 700, longestMillis = 4500, aboveFloor = 4.0, minLevel = 900.0)
    }
}

/** Wraps raw 16-bit mono audio in a WAV file, the format transcription services accept. */
object Wav {
    fun wrap(pcm: ByteArray, sampleRate: Int): ByteArray {
        val header = ByteArray(44)
        fun text(at: Int, value: String) = value.forEachIndexed { i, c -> header[at + i] = c.code.toByte() }
        fun int(at: Int, value: Int) {
            for (i in 0..3) header[at + i] = (value shr (8 * i)).toByte()
        }
        fun short(at: Int, value: Int) {
            for (i in 0..1) header[at + i] = (value shr (8 * i)).toByte()
        }
        text(0, "RIFF"); int(4, 36 + pcm.size); text(8, "WAVE")
        text(12, "fmt "); int(16, 16); short(20, 1); short(22, 1)
        int(24, sampleRate); int(28, sampleRate * 2); short(32, 2); short(34, 16)
        text(36, "data"); int(40, pcm.size)
        return header + pcm
    }
}
