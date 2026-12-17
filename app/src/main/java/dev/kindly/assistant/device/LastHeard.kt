package dev.kindly.assistant.device

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

/**
 * The last thing the microphone recorded for the on-phone speech model, and what the model made
 * of it. Kept in memory only, replaced by the next recording, gone when the app stops.
 *
 * It exists so that "it misheard me" can be looked into: the owner can listen to exactly what
 * the phone captured, or send it to whoever is helping them. Nothing leaves the phone unless the
 * owner taps Share and picks where it goes.
 */
object LastHeard {
    class Recording(val pcm: ShortArray, val words: String, val from: String) {
        val seconds: Float get() = pcm.size / 16000f
    }

    val latest = MutableStateFlow<Recording?>(null)

    fun keep(pcm: ShortArray, words: String, from: String) {
        latest.value = Recording(pcm, words, from)
    }

    /** Writes the recording to a sound file and opens the phone's share sheet for it. */
    fun share(context: Context) {
        val recording = latest.value ?: return
        val folder = File(context.cacheDir, "shared").apply { mkdirs() }
        val file = File(folder, "kindly-last-recording.wav")
        file.writeBytes(SpeechCapture.Clip(recording.pcm).wav())
        val uri = FileProvider.getUriForFile(context, context.packageName + ".share", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "audio/wav"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "Kindly heard (${recording.from}): \"${recording.words}\"")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Share the recording").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
