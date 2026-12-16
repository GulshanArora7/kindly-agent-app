package dev.kindly.assistant.device

import dev.kindly.assistant.core.Voiceprint
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Checks the whole voice pipeline (Kindly's audio features plus the model) on recordings of real
 * people. It needs the model and sample files, which are not kept in the repository, so it only
 * runs when pointed at them: ./gradlew testDebugUnitTest -PspeakerSamples=/path/to/folder
 */
class SpeakerModelTest {
    private val folder = File(System.getProperty("kindly.speakerSamples").orEmpty())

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

    @Test
    fun `the same person scores high and other people score low`() {
        val modelFile = File(folder, "wespeaker_en_voxceleb_resnet34_LM.onnx")
        assumeTrue("speaker samples not supplied", modelFile.exists())
        SpeakerModel(modelFile.path).use { model ->
            val people = listOf("fangjun", "leijun", "liudehua")
            val enrolled = people.associateWith { p ->
                Voiceprint.average(listOf(1, 2).map { model.voiceprint(pcm("$p-sr-$it.wav"))!! })
            }
            val same = mutableListOf<Float>()
            val other = mutableListOf<Float>()
            for (speaker in people) for (n in listOf(1, 2)) {
                val clip = model.voiceprint(pcm("$speaker-test-sr-$n.wav"))!!
                for (owner in people) {
                    val score = Voiceprint.similarity(enrolled.getValue(owner), clip)
                    (if (owner == speaker) same else other) += score
                }
            }
            assertTrue("a stranger scored as high as the owner", same.min() > other.max())
        }
    }

    @Test
    fun `short clips, the length of a spoken command, still separate the owner from others`() {
        val modelFile = File(folder, "wespeaker_en_voxceleb_resnet34_LM.onnx")
        assumeTrue("speaker samples not supplied", modelFile.exists())
        SpeakerModel(modelFile.path).use { model ->
            val people = listOf("fangjun", "leijun", "liudehua")
            val enrolled = people.associateWith { p ->
                Voiceprint.average(listOf(1, 2).map { model.voiceprint(pcm("$p-sr-$it.wav"))!! })
            }
            for (seconds in listOf(1.0, 1.5, 2.5)) {
                val same = mutableListOf<Float>()
                val other = mutableListOf<Float>()
                for (speaker in people) for (n in listOf(1, 2)) {
                    val whole = pcm("$speaker-test-sr-$n.wav")
                    val length = (seconds * 16000).toInt()
                    var start = 8000
                    while (start + length <= whole.size) {
                        val clip = model.voiceprint(whole.copyOfRange(start, start + length)) ?: break
                        for (owner in people) (if (owner == speaker) same else other) += Voiceprint.similarity(enrolled.getValue(owner), clip)
                        start += length
                    }
                }
                val accepted = same.count { it >= 0.48f } * 100 / same.size
                val intruders = other.count { it >= 0.48f } * 100 / other.size
                assertTrue(same.average() > other.average() + 0.2)
            }
        }
    }
}
