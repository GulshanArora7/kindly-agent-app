package dev.kindly.assistant.device

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import dev.kindly.assistant.core.UserFacingException
import dev.kindly.assistant.core.YesNo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Voice in and out, using the phone's own speech services: no extra key, and the audio goes to
 * whichever speech service the phone is set up with, not to the AI model. Use from the main thread.
 */
class VoiceIO(
    private val context: Context,
    /** Read each time, so a change in Settings takes effect on the next request. */
    private val stt: () -> SttConfig = { SttConfig(SttEngine.PHONE, "", "", "", "") },
    /** Non-null when "only respond to my voice" is on. */
    private val lock: () -> VoiceLock? = { null },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var whisperJob: Job? = null

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var tones: ToneGenerator? = null

    var isListening = false
        private set

    init {
        tts = TextToSpeech(context.applicationContext) { status -> ttsReady = status == TextToSpeech.SUCCESS }
    }

    fun hasMicPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /**
     * Listens for one spoken request. [onPartial] gets the words so far, [onResult] the final
     * text, and [onFailure] a short reason when nothing usable was heard.
     */
    fun listen(onPartial: (String) -> Unit, onResult: (String) -> Unit, onFailure: (String) -> Unit) =
        listen(onPartial, onResult, onFailure, answer = null)

    /** A yes-or-no answer that was heard, and whether the voice could be confirmed as the owner's. */
    class Answer(val words: String, val ownerConfirmed: Boolean)

    private fun listen(onPartial: (String) -> Unit, onResult: (String) -> Unit, onFailure: (String) -> Unit, answer: ((Answer) -> Unit)?) {
        val config = stt()
        if (config.engine.recordsItself) {
            listenWithWhisper(config, onPartial, onResult, onFailure, answer)
            return
        }
        if (lock() != null && answer == null) {
            // Checking whose voice it is needs the audio itself, which only Kindly's own recording provides.
            onFailure("\"Only my voice\" needs one of the Whisper speech engines. Choose one in Settings.")
            return
        }
        val offline = config.engine == SttEngine.ON_DEVICE
        if (offline && !(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context))) {
            onFailure("This phone has no offline speech recognition. Choose another engine in Settings.")
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onFailure("This phone has no speech recognition service set up.")
            return
        }
        stopSpeaking()
        cancelListening()

        val speech = if (offline && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }
        recognizer = speech
        speech.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) = VoiceLevel.reportDecibels(rmsdB)
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onPartialResults(partialResults: Bundle?) {
                best(partialResults)?.let(onPartial)
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                cue(start = false)
                val text = best(results)
                if (text.isNullOrBlank()) onFailure("I didn't catch that.")
                else if (answer != null) answer(Answer(text, ownerConfirmed = lock() == null))
                else onResult(text)
            }

            override fun onError(error: Int) {
                isListening = false
                cue(start = false)
                onFailure(
                    when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Open Kindly and allow the microphone."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition needs a connection right now."
                        else -> "I didn't catch that."
                    }
                )
            }
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        if (config.language.isNotBlank()) intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, config.language.trim())
        isListening = true
        cue(start = true)
        speech.startListening(intent)
    }

    /**
     * Whisper: Kindly records the phrase itself, stops when the speaker goes quiet, then sends the
     * clip to the transcription service. There are no words to show until the whole phrase is in.
     */
    private fun listenWithWhisper(
        config: SttConfig, onPartial: (String) -> Unit, onResult: (String) -> Unit, onFailure: (String) -> Unit, answer: ((Answer) -> Unit)?,
    ) {
        var confirmed = true
        stopSpeaking()
        cancelListening()
        isListening = true
        cue(start = true)
        whisperJob = scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    val clip = SpeechCapture.record(answer = answer != null, keepGoing = { isActive })
                    val voiceLock = lock()
                    val whose = if (clip != null && voiceLock != null) VoiceGuard.judge(context, clip.pcm, voiceLock).first else VoiceGuard.Verdict.OWNER
                    confirmed = whose == VoiceGuard.Verdict.OWNER
                    if (clip == null) null to "I didn't catch that."
                    // A one-word answer is too short to tell voices apart. It is still heard, and the
                    // caller decides what an unconfirmed voice may do (it may say no, never yes).
                    // Clearly somebody else's voice: not an answer at all, whatever it said.
                    else if (answer != null && whose == VoiceGuard.Verdict.STRANGER) null to "I didn't catch that."
                    else if (answer != null) {
                        withContext(Dispatchers.Main) { cue(start = false) }
                        val words = if (config.engine == SttEngine.LOCAL) {
                            WhisperModels.transcribe(context, config.localSize, clip.pcm, config.language, YesNo.EXPECTED)
                        } else {
                            Transcriber.transcribe(clip.wav(), config, YesNo.EXPECTED)
                        }
                        if (words.isBlank()) null to "I didn't catch that." else words to null
                    }
                    else if (whose == VoiceGuard.Verdict.STRANGER) null to "That didn't sound like my owner, so I ignored it."
                    else if (whose == VoiceGuard.Verdict.TOO_SHORT) null to "That was too short to tell whose voice it was. Say a little more."
                    else if (whose == VoiceGuard.Verdict.NOT_READY) null to "The voice check is on but isn't set up. Open Kindly's settings and record your voice again."
                    else {
                        withContext(Dispatchers.Main) {
                            cue(start = false)
                            onPartial("Working out what you said…")
                        }
                        val words = if (config.engine == SttEngine.LOCAL) {
                            WhisperModels.transcribe(context, config.localSize, clip.pcm, config.language, config.hints)
                        } else {
                            Transcriber.transcribe(clip.wav(), config)
                        }
                        if (words.isBlank()) null to "I didn't catch that." else words to null
                    }
                } catch (e: UserFacingException) {
                    null to (e.message ?: "Speech recognition failed.")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null to "Speech recognition failed."
                }
            }
            isListening = false
            val (words, problem) = outcome
            if (words != null && answer != null) answer(Answer(words, confirmed)) else if (words != null) onResult(words) else {
                cue(start = false)
                onFailure(problem ?: "I didn't catch that.")
            }
        }
    }

    /** Listens for one phrase and returns it, or null if nothing usable was heard. Cancelling stops the microphone. */
    suspend fun listenOnce(): String? = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancelListening() }
        listen(
            onPartial = {},
            onResult = { if (cont.isActive) cont.resume(it) },
            onFailure = { if (cont.isActive) cont.resume(null) },
        )
    }

    /** Listens for a yes or no. The speech engine is told which words to expect. Null if nothing was heard. */
    suspend fun listenForAnswer(): Answer? = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancelListening() }
        listen(
            onPartial = {},
            onResult = {},
            onFailure = { if (cont.isActive) cont.resume(null) },
            answer = { if (cont.isActive) cont.resume(it) },
        )
    }

    fun cancelListening() {
        isListening = false
        whisperJob?.cancel()
        whisperJob = null
        recognizer?.let {
            it.cancel()
            it.destroy()
        }
        recognizer = null
    }

    fun speak(text: String) {
        if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "kindly")
    }

    /** Waits until Kindly has finished talking, so the microphone never hears Kindly's own voice. */
    suspend fun awaitQuiet() {
        delay(250) // speech takes a moment to begin
        var waited = 0L
        while (tts?.isSpeaking == true && waited < 15_000L) {
            delay(150)
            waited += 150
        }
        delay(200)
    }

    /** A short tone when listening starts and a lower one when it stops, so it is never a guess. */
    private fun cue(start: Boolean) {
        runCatching {
            val tone = tones ?: ToneGenerator(AudioManager.STREAM_MUSIC, 45).also { tones = it }
            tone.startTone(if (start) ToneGenerator.TONE_PROP_BEEP else ToneGenerator.TONE_PROP_ACK, 90)
        }
    }

    val isSpeaking: Boolean get() = tts?.isSpeaking == true

    /** A short tone meaning "I heard my name". */
    fun acknowledge() = cue(start = true)

    fun stopSpeaking() {
        tts?.stop()
    }

    fun release() {
        cancelListening()
        scope.cancel()
        tts?.shutdown()
        runCatching { tones?.release() }
        tones = null
        tts = null
    }

    private fun best(bundle: Bundle?): String? =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
}
