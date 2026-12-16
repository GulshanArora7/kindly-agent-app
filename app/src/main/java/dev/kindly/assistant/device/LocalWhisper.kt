package dev.kindly.assistant.device

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import dev.kindly.assistant.core.WhisperMel
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.Base64

/**
 * Whisper running on the phone: speech in, text out, with nothing sent anywhere and no account.
 * No Android classes are used here, so the same code is checked against real recordings in tests.
 */
class LocalWhisper(encoderPath: String, decoderPath: String, tokensPath: String) : AutoCloseable {
    private val environment = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) }
    private val encoder: OrtSession = environment.createSession(encoderPath, options)
    private val decoder: OrtSession = environment.createSession(decoderPath, options)

    private val meta: Map<String, String> = encoder.metadata.customMetadata
    private val sot = meta.getValue("sot").toLong()
    private val eot = meta.getValue("eot").toLong()
    private val transcribe = meta.getValue("transcribe").toLong()
    private val noTimestamps = meta.getValue("no_timestamps").toLong()
    private val previous = meta.getValue("sot_prev").toLong()
    private val layers = meta.getValue("n_text_layer").toInt()
    private val width = meta.getValue("n_text_state").toInt()
    private val context = meta.getValue("n_text_ctx").toInt()
    private val languages: Map<String, Long> = meta.getValue("all_language_codes").split(",")
        .zip(meta.getValue("all_language_tokens").split(",").map { it.trim().toLong() }).toMap()

    /** Each line of the vocabulary file is one piece of text, base64-encoded, and its number. */
    private val pieces: Map<Long, ByteArray> = File(tokensPath).readLines().mapNotNull { line ->
        val parts = line.trim().split(" ")
        if (parts.size != 2) null else runCatching { parts[1].toLong() to Base64.getDecoder().decode(parts[0]) }.getOrNull()
    }.toMap()

    /**
     * Returns what was said. [language] is a code such as "hi" or "en"; leave it null or blank
     * and the language is detected from the audio.
     */
    fun transcribe(pcm: ShortArray, language: String? = null, hints: List<String> = emptyList()): String {
        // Whisper was trained on 30-second windows and only knows when to stop if it is given one;
        // a shorter window makes it repeat itself. The silent remainder costs almost nothing to prepare.
        val frames = MAX_FRAMES
        val mel = WhisperMel.compute(pcm, frames)
        val flat = FloatBuffer.allocate(WhisperMel.BANDS * frames)
        mel.forEach { flat.put(it) }
        flat.rewind()

        OnnxTensor.createTensor(environment, flat, longArrayOf(1, WhisperMel.BANDS.toLong(), frames.toLong())).use { input ->
            encoder.run(mapOf("mel" to input)).use { heard ->
                val crossK = heard[0] as OnnxTensor
                val crossV = heard[1] as OnnxTensor
                val tongue = language?.trim()?.lowercase()?.substringBefore('-')?.let { languages[it] }
                    ?: detectLanguage(crossK, crossV)
                // Whisper leans towards words it has "just seen". Giving it the owner's app and contact
                // names as earlier text is how unusual names get spelled right.
                val primer = if (hints.isEmpty()) longArrayOf() else longArrayOf(previous) + encode(" " + hints.joinToString(", ") + ".").take(MAX_HINT_TOKENS)
                return decode(crossK, crossV, primer + longArrayOf(sot, tongue, transcribe, noTimestamps))
            }
        }
    }

    /** Text to token numbers, by taking the longest known piece each time. Only used for hints. */
    private val lookup: Map<String, Long> by lazy {
        pieces.filterKeys { it < eot }.entries.associate { String(it.value, Charsets.ISO_8859_1) to it.key }
    }

    private fun encode(text: String): List<Long> {
        val raw = String(text.toByteArray(Charsets.UTF_8), Charsets.ISO_8859_1)
        val out = ArrayList<Long>()
        var at = 0
        while (at < raw.length) {
            var length = minOf(24, raw.length - at)
            while (length > 0 && raw.substring(at, at + length) !in lookup) length--
            if (length == 0) {
                at++
                continue
            }
            out += lookup.getValue(raw.substring(at, at + length))
            at += length
        }
        return out
    }

    private fun emptyCache(): OnnxTensor =
        OnnxTensor.createTensor(environment, FloatBuffer.allocate(layers * context * width), longArrayOf(layers.toLong(), 1, context.toLong(), width.toLong()))

    private fun step(tokens: LongArray, offset: Long, selfK: OnnxTensor, selfV: OnnxTensor, crossK: OnnxTensor, crossV: OnnxTensor): OrtSession.Result {
        OnnxTensor.createTensor(environment, LongBuffer.wrap(tokens), longArrayOf(1, tokens.size.toLong())).use { ids ->
            OnnxTensor.createTensor(environment, LongBuffer.wrap(longArrayOf(offset)), longArrayOf(1)).use { at ->
                return decoder.run(
                    mapOf(
                        "tokens" to ids,
                        "in_n_layer_self_k_cache" to selfK,
                        "in_n_layer_self_v_cache" to selfV,
                        "n_layer_cross_k" to crossK,
                        "n_layer_cross_v" to crossV,
                        "offset" to at,
                    )
                )
            }
        }
    }

    /** The scores for the next piece of text, after the last token given. */
    private fun lastScores(result: OrtSession.Result, tokenCount: Int): FloatArray {
        @Suppress("UNCHECKED_CAST")
        val logits = result[0].value as Array<Array<FloatArray>>
        return logits[0][tokenCount - 1]
    }

    private fun detectLanguage(crossK: OnnxTensor, crossV: OnnxTensor): Long {
        emptyCache().use { k ->
            emptyCache().use { v ->
                step(longArrayOf(sot), 0, k, v, crossK, crossV).use { result ->
                    val scores = lastScores(result, 1)
                    return languages.values.maxByOrNull { scores[it.toInt()] } ?: languages.getValue("en")
                }
            }
        }
    }

    private fun decode(crossK: OnnxTensor, crossV: OnnxTensor, start: LongArray): String {
        val text = ArrayList<Byte>()
        val history = ArrayList<Long>()
        var previous: OrtSession.Result? = null
        var selfK = emptyCache()
        var selfV = emptyCache()
        var ownCaches = true
        try {
            var tokens = start
            var offset = 0L
            for (i in 0 until MAX_TOKENS) {
                val result = step(tokens, offset, selfK, selfV, crossK, crossV)
                val scores = lastScores(result, tokens.size)
                var best = 0
                for (t in 1 until scores.size) if (scores[t] > scores[best]) best = t
                offset += tokens.size

                // The caches returned by this step feed the next one; release the ones just used.
                if (ownCaches) {
                    selfK.close()
                    selfV.close()
                    ownCaches = false
                }
                previous?.close()
                previous = result
                selfK = result[1] as OnnxTensor
                selfV = result[2] as OnnxTensor

                if (best.toLong() == eot) break
                if (repeats(history, best.toLong())) break
                history += best.toLong()
                // Numbers at or above the end marker are control tokens, not text.
                if (best.toLong() < eot) pieces[best.toLong()]?.forEach { text.add(it) }
                tokens = longArrayOf(best.toLong())
            }
        } finally {
            previous?.close()
            if (ownCaches) {
                selfK.close()
                selfV.close()
            }
        }
        return String(text.toByteArray(), Charsets.UTF_8).trim()
    }

    /** A safety net: true when the last stretch of output is about to be said a second time. */
    private fun repeats(history: List<Long>, next: Long): Boolean {
        val all = history + next
        for (length in 6..all.size / 2) {
            if (all.subList(all.size - length, all.size) == all.subList(all.size - 2 * length, all.size - length)) return true
        }
        return false
    }

    override fun close() {
        encoder.close()
        decoder.close()
    }

    private companion object {
        const val MAX_FRAMES = 3000 // 30 seconds
        const val MAX_TOKENS = 200
        const val MAX_HINT_TOKENS = 80
    }
}
