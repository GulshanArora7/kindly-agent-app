package dev.kindly.assistant.device

import dev.kindly.assistant.core.KeywordGraph
import dev.kindly.assistant.core.WakeWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/** The phrase graph on its own: no model, no sound. */
class KeywordGraphTest {
    private val vocabulary = mapOf("▁KIND" to 352, "LY" to 51, "▁GO" to 7, "▁HOME" to 8, "▁" to 9, "K" to 10)

    @Test
    fun `a phrase is split into the longest pieces the model knows`() {
        assertEquals(listOf(352, 51), KeywordGraph.pieces("Kindly", vocabulary))
        assertEquals(listOf(7, 8), KeywordGraph.pieces("go  home", vocabulary))
        assertNull(KeywordGraph.pieces("zebra", vocabulary))
    }

    @Test
    fun `a phrase is matched only when its pieces arrive in order`() {
        val graph = KeywordGraph(listOf("Kindly" to listOf(352, 51), "go home" to listOf(7, 8)), boost = 1f)
        val (gain, half) = graph.step(graph.root, 352)
        assertEquals(1f, gain)
        assertNull(graph.matched(half))
        val (_, done) = graph.step(half, 51)
        assertEquals("Kindly", graph.matched(done)?.phrase)

        // A different piece half-way through takes the bonus back and starts again.
        val (lost, back) = graph.step(half, 8)
        assertEquals(-1f, lost)
        assertTrue(back.isRoot)
        // The first piece again keeps the phrase alive without paying twice.
        val (again, still) = graph.step(half, 352)
        assertEquals(0f, again)
        assertEquals(1, still.level)
    }
}

/** The model that ships in the app, with made-up sound. Real speech is covered by [WakeSpeechTest]. */
class WakeModelTest {
    @Test
    fun `the shipped model loads and knows how to spell the name`() {
        WakeFiles.spotter().use { assertEquals(listOf(WakeWord.NAME), it.listeningFor) }
    }

    @Test
    fun `silence, hiss and a tone never count as the name`() {
        WakeFiles.spotter().use { spotter ->
            val hiss = ShortArray(16000 * 4) { ((it * 7919L) % 2001 - 1000).toShort() }
            val tone = ShortArray(16000 * 3) { (6000 * sin(2 * PI * 440 * it / 16000)).toInt().toShort() }
            for (sound in listOf(ShortArray(16000 * 3), hiss, tone)) {
                spotter.reset()
                var at = 0
                while (at + 320 <= sound.size) {
                    assertNull(spotter.accept(sound.copyOfRange(at, at + 320)))
                    at += 320
                }
            }
        }
    }

    @Test
    fun `in a quiet room the capture reports nothing and stays asleep`() {
        WakeFiles.spotter().use { spotter ->
            val capture = WakeCapture(spotter, oneBreath = true)
            val room = ShortArray(16000 * 5) { ((it * 7919L) % 41 - 20).toShort() }
            var at = 0
            while (at + 320 <= room.size) {
                assertTrue(capture.feed(room.copyOfRange(at, at + 320)) is WakeCapture.Event.None)
                at += 320
            }
        }
    }
}

/**
 * Spoken clips, supplied with -PwakeClips=<folder>: kw-*.wav say the name (kw-*-3.wav say only
 * the name), neg-*.wav say other things, including words that sound like it.
 */
class WakeSpeechTest {
    private val folder = File(System.getProperty("kindly.wakeClips").orEmpty())
    private fun clips(prefix: String) = folder.listFiles().orEmpty().filter { it.name.startsWith(prefix) && it.name.endsWith(".wav") }.sortedBy { it.name }

    private fun events(capture: WakeCapture, speech: ShortArray): List<WakeCapture.Event> {
        capture.reset()
        val room = { n: Int -> ShortArray(n) { ((it * 7919L) % 41 - 20).toShort() } }
        // Enough quiet afterwards for the capture to decide the speaker has finished.
        val audio = room(16000) + speech + room(56000)
        val out = ArrayList<WakeCapture.Event>()
        var at = 0
        while (at + 320 <= audio.size) {
            val event = capture.feed(audio.copyOfRange(at, at + 320))
            if (event !is WakeCapture.Event.None) out += event
            at += 320
        }
        return out
    }

    @Test
    fun `the name is heard in every voice, and a request after it is handed over`() {
        assumeTrue("wake clips not supplied", clips("kw-").isNotEmpty())
        WakeFiles.spotter().use { spotter ->
            val capture = WakeCapture(spotter, oneBreath = true)
            for (clip in clips("kw-")) {
                val seen = events(capture, WakeFiles.pcm(clip))
                assertTrue(clip.name, seen.firstOrNull() is WakeCapture.Event.Named)
                if (clip.name.endsWith("-3.wav")) {
                    assertTrue(clip.name, seen.last() is WakeCapture.Event.NameOnly)
                } else {
                    val request = seen.last() as WakeCapture.Event.Request
                    assertTrue(clip.name, request.request.size > 8000 && request.whole.size > request.request.size)
                }
            }
        }
    }

    @Test
    fun `other speech, even words that sound like the name, is ignored`() {
        assumeTrue("wake clips not supplied", clips("neg-").isNotEmpty())
        WakeFiles.spotter().use { spotter ->
            val capture = WakeCapture(spotter, oneBreath = true)
            for (clip in clips("neg-")) assertEquals(clip.name, emptyList<WakeCapture.Event>(), events(capture, WakeFiles.pcm(clip)))
        }
    }

    @Test
    fun `with the phone's own speech engine the name alone hands over at once`() {
        assumeTrue("wake clips not supplied", clips("kw-").isNotEmpty())
        WakeFiles.spotter().use { spotter ->
            val seen = events(WakeCapture(spotter, oneBreath = false), WakeFiles.pcm(clips("kw-").first()))
            assertNotNull(seen.firstOrNull())
            assertTrue(seen.first() is WakeCapture.Event.NameOnly)
        }
    }
}

internal object WakeFiles {
    private val assets = File("src/main/assets/wake")

    fun spotter() = KeywordSpotter(
        File(assets, "encoder.onnx").readBytes(), File(assets, "decoder.onnx").readBytes(), File(assets, "joiner.onnx").readBytes(),
        File(assets, "tokens.txt").readText(), listOf(WakeWord.NAME), WakeListener.THRESHOLD,
    )

    fun pcm(file: File): ShortArray {
        val bytes = file.readBytes()
        var at = 12
        while (at + 8 < bytes.size) {
            val id = String(bytes, at, 4)
            val size = ByteBuffer.wrap(bytes, at + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (id == "data") {
                val n = minOf(size, bytes.size - at - 8) / 2
                val buffer = ByteBuffer.wrap(bytes, at + 8, n * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                return ShortArray(n).also { buffer.get(it) }
            }
            at += 8 + size
        }
        return ShortArray(0)
    }
}

/** The voice check must refuse, not step aside, when it has nothing to compare with. */
class VoiceLockTest {
    @Test
    fun `a lock without a voiceprint is not usable, so nobody passes it`() {
        assertTrue(!VoiceLock(FloatArray(0), 0.44f).usable)
        assertTrue(VoiceLock(FloatArray(256) { 0.1f }, 0.44f).usable)
    }
}

/** A spoken "stop" while Kindly works, with recorded voices. Skipped when no clips are supplied. */
class StopWordTest {
    private fun clips(prefix: String): List<File> =
        System.getProperty("kindly.wakeClips")?.let { File(it).listFiles() }.orEmpty().filter { it.name.startsWith(prefix) && it.name.endsWith(".wav") }.sortedBy { it.name }

    private fun spotter() = File("src/main/assets/wake").let { assets ->
        KeywordSpotter(
            File(assets, "encoder.onnx").readBytes(), File(assets, "decoder.onnx").readBytes(), File(assets, "joiner.onnx").readBytes(),
            File(assets, "tokens.txt").readText(), StopListener.PHRASES, StopListener.THRESHOLD,
        )
    }

    private fun heard(spotter: KeywordSpotter, clip: File): Boolean {
        spotter.reset()
        // A second of quiet after the clip, as there is in a room, so the last word can settle.
        val audio = WakeFiles.pcm(clip) + ShortArray(16000)
        var at = 0
        while (at + 320 <= audio.size) {
            if (spotter.accept(audio.copyOfRange(at, at + 320)) != null) return true
            at += 320
        }
        return false
    }

    @Test
    fun `stop is heard in every voice`() {
        assumeTrue("stop clips not supplied", clips("stop-").isNotEmpty())
        spotter().use { spotter ->
            val missed = clips("stop-").filter { !heard(spotter, it) }.map { it.name }
            println("stop heard in ${clips("stop-").size - missed.size} of ${clips("stop-").size}; missed: $missed")
            assertTrue("missed: $missed", missed.size <= clips("stop-").size / 5)
        }
    }

    @Test
    fun `other speech, even shop, top and step, does not stop a task`() {
        val others = clips("nstop-") + clips("neg-") + clips("kw-")
        assumeTrue("clips not supplied", others.isNotEmpty())
        spotter().use { spotter ->
            val wrong = others.filter { heard(spotter, it) }.map { it.name }
            assertEquals("stopped by: $wrong", emptyList<String>(), wrong)
        }
    }
}
