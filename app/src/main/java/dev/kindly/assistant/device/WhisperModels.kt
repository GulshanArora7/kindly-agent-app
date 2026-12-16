package dev.kindly.assistant.device

import android.content.Context
import dev.kindly.assistant.core.UserFacingException
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Which on-phone Whisper model to use. Bigger is more accurate and slower. */
enum class WhisperSize(val label: String, val megabytes: Int, private val prefix: String, private val hashes: List<String>) {
    TINY(
        "Small (quick, often mishears)", 104, "tiny",
        listOf(
            "d24fb083ae3b1041fc24e97971d60e280c9342201fbb67b0ab428a8b4a51a434",
            "d2fece8dd42771f1df975c6c0445770d0c292bf7547c2cae04a6c0cc57540925",
            "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126",
        ),
    ),
    BASE(
        "Medium (recommended)", 161, "base",
        listOf(
            "0b8fb1304b6109976038efff5ace81720e00386f3ff6b54ee8c75291ca0a1e11",
            "9759d217388a01b3a4c7c15533201067b48ae819c4daafc8624e64b9409dc02d",
            "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126",
        ),
    );

    /** File name, where it is published, and the fingerprint the download must match. */
    val files: List<Triple<String, String, String>>
        get() = listOf("$prefix-encoder.int8.onnx", "$prefix-decoder.int8.onnx", "$prefix-tokens.txt").mapIndexed { i, name ->
            Triple(name, "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-$prefix/resolve/main/$name", hashes[i])
        }
}

/** Keeps the on-phone Whisper models: downloading them once, checking them, and running them. */
object WhisperModels {
    private var loaded: Pair<WhisperSize, LocalWhisper>? = null

    private fun folder(context: Context, size: WhisperSize) = File(context.applicationContext.filesDir, "whisper-${size.name.lowercase()}")

    fun isReady(context: Context, size: WhisperSize): Boolean =
        size.files.all { File(folder(context, size), it.first).length() > 1000 }

    /** Downloads whatever is missing and verifies each file is exactly the published one. Blocking. */
    fun download(context: Context, size: WhisperSize, onProgress: (Int) -> Unit) {
        val dir = folder(context, size).apply { mkdirs() }
        val total = size.megabytes * 1_000_000L
        var done = 0L
        for ((name, url, sha) in size.files) {
            val target = File(dir, name)
            if (target.length() > 1000) {
                done += target.length()
                continue
            }
            val partial = File(dir, "$name.part")
            val digest = MessageDigest.getInstance("SHA-256")
            try {
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = 20_000
                connection.readTimeout = 60_000
                if (connection.responseCode !in 200..299) throw UserFacingException("The speech model could not be downloaded (${connection.responseCode}).")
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
                throw UserFacingException("The speech model could not be downloaded. Check your connection and try again.")
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != sha) {
                partial.delete()
                throw UserFacingException("A downloaded speech model file did not match the published one, so it was discarded.")
            }
            if (!partial.renameTo(target)) throw UserFacingException("The speech model could not be saved.")
        }
    }

    /** Turns a clip into text on the phone. Blocking. */
    @Synchronized
    fun transcribe(context: Context, size: WhisperSize, pcm: ShortArray, language: String, hints: List<String> = emptyList()): String {
        if (!isReady(context, size)) throw UserFacingException("The on-phone speech model isn't downloaded yet. Open Kindly's settings.")
        val engine = loaded?.takeIf { it.first == size }?.second ?: run {
            loaded?.second?.close()
            val dir = folder(context, size)
            val names = size.files.map { File(dir, it.first).path }
            LocalWhisper(names[0], names[1], names[2]).also { loaded = size to it }
        }
        return engine.transcribe(pcm, language.takeIf { it.isNotBlank() }, hints)
    }

    /** Loads the model ahead of the first request, so that request is not the slow one. Blocking. */
    @Synchronized
    fun warm(context: Context, size: WhisperSize) {
        if (!isReady(context, size) || loaded?.first == size) return
        runCatching {
            loaded?.second?.close()
            val dir = folder(context, size)
            val names = size.files.map { File(dir, it.first).path }
            loaded = size to LocalWhisper(names[0], names[1], names[2])
        }
    }
}
