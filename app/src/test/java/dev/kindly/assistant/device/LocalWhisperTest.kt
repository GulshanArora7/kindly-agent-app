package dev.kindly.assistant.device

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Checks on-phone Whisper (Kindly's audio code plus the model) against recordings with known
 * words. The model files are not kept in the repository, so it only runs when pointed at them:
 * ./gradlew testDebugUnitTest -PwhisperFiles=/path/to/folder
 */
class LocalWhisperTest {
    private val folder = File(System.getProperty("kindly.whisperFiles").orEmpty())

    private fun pcm(name: String): ShortArray {
        val bytes = File(folder, name).readBytes()
        var at = 12
        while (at + 8 < bytes.size) {
            val id = String(bytes, at, 4)
            val size = ByteBuffer.wrap(bytes, at + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (id == "data") {
                val samples = ByteBuffer.wrap(bytes, at + 8, minOf(size, bytes.size - at - 8)).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                return ShortArray(samples.remaining()).also { samples.get(it) }
            }
            at += 8 + size
        }
        error("no audio in $name")
    }

    private fun words(text: String) = text.lowercase().replace(Regex("[^a-z ]"), " ").split(" ").filter { it.isNotBlank() }

    @Test
    fun `it writes down what was said`() {
        assumeTrue("whisper files not supplied", File(folder, "tiny-encoder.int8.onnx").exists())
        val expected = File(folder, "trans.txt").readLines().associate { it.substringBefore(' ') to it.substringAfter(' ') }
        val size = if (File(folder, "base-encoder.int8.onnx").exists() && System.getProperty("kindly.whisperSize") == "base") "base" else "tiny"
        LocalWhisper("$folder/$size-encoder.int8.onnx", "$folder/$size-decoder.int8.onnx", "$folder/$size-tokens.txt").use { whisper ->
            for (name in listOf("0.wav", "1.wav") + folder.list().orEmpty().filter { it.startsWith("say-") }.sorted()) {
                val audio = pcm(name)
                val began = System.currentTimeMillis()
                val heard = whisper.transcribe(audio, if (name.contains("-hi")) null else null)
                val took = System.currentTimeMillis() - began
                val want = expected[name] ?: continue
                val right = words(want).count { it in words(heard) } * 100 / words(want).size
                assertTrue("only $right% of the words matched", right >= 80)
            }
        }
    }

    @Test
    fun `with the owner's app and contact names as hints, short commands come out right`() {
        assumeTrue("whisper files not supplied", File(folder, "base-encoder.int8.onnx").exists() && File(folder, "cmd-5.wav").exists())
        LocalWhisper("$folder/base-encoder.int8.onnx", "$folder/base-decoder.int8.onnx", "$folder/base-tokens.txt").use { whisper ->
            val hints = listOf("Kindly", "call", "open", "send", "WhatsApp", "Blinkit", "Priya")
            val heard = mapOf(
                "cmd-5.wav" to "call priya on whatsapp",
                "cmd-2.wav" to "open blinkit and search for milk",
                "cmd-8.wav" to "kindly call priya",
            ).mapValues { (name, _) -> words(whisper.transcribe(pcm(name), "en", hints)).joinToString(" ") }
            assertTrue(heard.getValue("cmd-5.wav").contains("priya on whatsapp"))
            assertTrue(heard.getValue("cmd-2.wav").contains("blinkit"))
        }
    }
}
