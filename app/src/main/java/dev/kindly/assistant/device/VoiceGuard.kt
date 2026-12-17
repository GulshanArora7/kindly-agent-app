package dev.kindly.assistant.device

import android.content.Context
import dev.kindly.assistant.core.UserFacingException
import dev.kindly.assistant.core.Voiceprint
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** What Kindly needs to check a voice: the owner's voiceprint and how alike a voice must be. */
class VoiceLock(val owner: FloatArray, val threshold: Float) {
    /** False when the check is on but there is no voiceprint to compare with; then nobody passes. */
    val usable: Boolean get() = owner.isNotEmpty()
}

/**
 * "Only respond to my voice". Holds the on-phone speaker model and compares a spoken clip with
 * the owner's voiceprint. Everything here stays on the phone.
 *
 * This is a filter against other people, a television or a child setting Kindly off. It is not a
 * lock: a recording or a cloned voice can pass it, which is why the prompts and the settings
 * lock stay in force regardless.
 */
object VoiceGuard {
    enum class Verdict { OWNER, STRANGER, TOO_SHORT, NOT_READY }

    private var model: SpeakerModel? = null

    private fun file(context: Context) = File(context.applicationContext.filesDir, "speaker-model.onnx")

    fun isModelReady(context: Context): Boolean = file(context).length() > 1_000_000

    fun sizeOnDisk(context: Context): Long = file(context).length()

    /** Removes the downloaded voice model. Setting up "only my voice" again downloads it again. */
    @Synchronized
    fun deleteModel(context: Context) {
        runCatching { model?.close() }
        model = null
        file(context).delete()
    }

    /** Downloads the model once and checks it is exactly the published file. Blocking. */
    fun download(context: Context, onProgress: (Int) -> Unit) {
        val target = file(context)
        val partial = File(target.path + ".part")
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            val connection = URL(SpeakerModel.URL).openConnection() as HttpURLConnection
            connection.connectTimeout = 20_000
            connection.readTimeout = 60_000
            if (connection.responseCode !in 200..299) throw UserFacingException("The voice model could not be downloaded (${connection.responseCode}).")
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: (SpeakerModel.SIZE_MB * 1_000_000L)
            var done = 0L
            connection.inputStream.use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        done += read
                        onProgress((done * 100 / total).toInt().coerceIn(0, 100))
                    }
                }
            }
        } catch (e: java.io.IOException) {
            partial.delete()
            throw UserFacingException("The voice model could not be downloaded. Check your connection and try again.")
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        if (hash != SpeakerModel.SHA256) {
            partial.delete()
            throw UserFacingException("The downloaded voice model did not match the published one, so it was discarded.")
        }
        if (!partial.renameTo(target)) throw UserFacingException("The voice model could not be saved.")
    }

    @Synchronized
    private fun loaded(context: Context): SpeakerModel? {
        model?.let { return it }
        if (!isModelReady(context)) return null
        return runCatching { SpeakerModel(file(context).path) }.getOrNull()?.also { model = it }
    }

    /** The voiceprint of a clip, or null when the model is missing or the clip has too little speech. Blocking. */
    fun voiceprint(context: Context, pcm: ShortArray): FloatArray? = loaded(context)?.voiceprint(pcm)

    /** Compares a clip with the owner's voiceprint. Blocking. */
    fun judge(context: Context, pcm: ShortArray, lock: VoiceLock): Pair<Verdict, Float> {
        if (!lock.usable) return Verdict.NOT_READY to 0f
        val engine = loaded(context) ?: return Verdict.NOT_READY to 0f
        val heard = engine.voiceprint(pcm) ?: return Verdict.TOO_SHORT to 0f
        val score = Voiceprint.similarity(lock.owner, heard)
        return (if (score >= lock.threshold) Verdict.OWNER else Verdict.STRANGER) to score
    }
}
