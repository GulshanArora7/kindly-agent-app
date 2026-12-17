package dev.kindly.assistant.device

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import dev.kindly.assistant.core.Fbank
import java.nio.FloatBuffer

/**
 * The speaker-recognition model: audio in, a voiceprint out. It runs entirely on the phone.
 * No Android classes are used here, so the same code is checked against real recordings in tests.
 */
class SpeakerModel(modelPath: String) : AutoCloseable {
    private val environment = OrtEnvironment.getEnvironment()
    private val session: OrtSession = environment.createSession(modelPath, OrtSession.SessionOptions())
    private val input: String = session.inputNames.first()

    /** Returns the voiceprint of the clip, or null when there is too little speech to judge (under about 0.8 seconds). */
    fun voiceprint(pcm: ShortArray, length: Int = pcm.size): FloatArray? {
        val features = Fbank.compute(pcm, length)
        if (features.size < MIN_FRAMES) return null
        val flat = FloatBuffer.allocate(features.size * Fbank.BINS)
        features.forEach { flat.put(it) }
        flat.rewind()
        OnnxTensor.createTensor(environment, flat, longArrayOf(1, features.size.toLong(), Fbank.BINS.toLong())).use { tensor ->
            session.run(mapOf(input to tensor)).use { result ->
                @Suppress("UNCHECKED_CAST")
                return (result[0].value as Array<FloatArray>)[0]
            }
        }
    }

    override fun close() {
        session.close()
    }

    companion object {
        // Under about 0.8 s of speech the comparison is too unreliable to act on.
        const val MIN_FRAMES = 80

        /** Where the model is published, and the fingerprint the downloaded file must match. */
        const val URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/speaker-recongition-models/wespeaker_en_voxceleb_resnet34_LM.onnx"
        const val SHA256 = "ce2c5db3fb2c438f1d58de35577c951bc27ea0d41ef74968de4a480a1a59e39b"
        const val SIZE_MB = 27
    }
}
