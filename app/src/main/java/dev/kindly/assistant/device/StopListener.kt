package dev.kindly.assistant.device

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * While Kindly is working, listens for one thing only: the owner saying "stop".
 *
 * It uses the same small on-phone model that hears the name ([KeywordSpotter]), so nothing is
 * recorded, transcribed or sent anywhere. It runs only while [mayListen] says so: a task is under
 * way, hands-free is switched on, and Kindly is neither speaking nor listening for an answer.
 */
class StopListener(
    private val context: Context,
    private val scope: CoroutineScope,
    private val mayListen: () -> Boolean,
    /** "Stop" was heard. Main thread. */
    private val onStop: () -> Unit,
) {
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            val spotter = runCatching { load(context) }.getOrNull() ?: return@launch
            try {
                while (isActive) {
                    if (!mayListen()) {
                        delay(300)
                        continue
                    }
                    // If the microphone is busy for a moment, try again shortly rather than give up.
                    if (runCatching { hears(spotter) }.getOrDefault(false)) withContext(Dispatchers.Main) { onStop() }
                    delay(300)
                }
            } finally {
                spotter.close()
            }
        }
    }

    /** Keeps the microphone open until "stop" is heard, or listening is no longer wanted. */
    @SuppressLint("MissingPermission")
    private fun hears(spotter: KeywordSpotter): Boolean {
        val minimum = AudioRecord.getMinBufferSize(WakeCapture.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minimum <= 0) return false
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, WakeCapture.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, WakeCapture.SAMPLE_RATE),
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return false
        }
        val slice = ShortArray(WakeCapture.SLICE)
        try {
            recorder.startRecording()
            spotter.reset()
            while (job?.isActive == true && mayListen()) {
                val read = recorder.read(slice, 0, slice.size)
                if (read <= 0) return false
                if (spotter.accept(slice, read) != null) return true
            }
            return false
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    companion object {
        val PHRASES = listOf("stop", "Kindly stop")

        /** How sure the model must be. Higher than for the name: one short word is easier to mishear. */
        const val THRESHOLD = 0.2f

        fun load(context: Context): KeywordSpotter {
            fun asset(name: String) = context.assets.open("wake/$name").use { it.readBytes() }
            return KeywordSpotter(
                asset("encoder.onnx"), asset("decoder.onnx"), asset("joiner.onnx"),
                String(asset("tokens.txt")), PHRASES, THRESHOLD,
            )
        }
    }
}
