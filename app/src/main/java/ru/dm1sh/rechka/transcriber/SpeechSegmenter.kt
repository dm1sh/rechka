package ru.dm1sh.rechka.transcriber

import android.content.Context
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.TenVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File

/**
 * Silero-VAD segmenter shared by offline-file processing. Input is 16 kHz,
 * mono, 16-bit PCM represented as samples. It deliberately uses the same
 * 512-sample windows and speech limits as the microphone recorder.
 */
class SpeechSegmenter(context: Context) : AutoCloseable {
    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val WINDOW_SIZE = 512
        private const val MODEL_ASSET = "silero_vad.onnx"
    }

    private val vad = Vad(null, VadModelConfig(
        sileroVadModelConfig = SileroVadModelConfig(
            model = ensureModel(context),
            threshold = 0.5f,
            minSilenceDuration = ru.dm1sh.rechka.util.Prefs.getPauseLengthSeconds(context),
            minSpeechDuration = 0.25f,
            windowSize = WINDOW_SIZE,
            maxSpeechDuration = 30.0f,
        ),
        tenVadModelConfig = TenVadModelConfig(),
        sampleRate = SAMPLE_RATE,
        numThreads = 1,
        provider = "cpu",
        debug = false,
    ))
    private val segmenter = VadPcmSegmenter(object : VadSegmentSource {
        override fun acceptWaveform(samples: FloatArray) = vad.acceptWaveform(samples)
        override fun flush() = vad.flush()

        override fun popSegment(): VadPcmSegment? {
            if (vad.empty()) return null
            val segment = vad.front()
            vad.pop()
            return VadPcmSegment(segment.start, segment.samples)
        }
    })

    fun acceptPcm(input: ShortArray): List<ShortArray> = segmenter.acceptPcm(input)

    fun flush(): List<ShortArray> = segmenter.flush()

    override fun close() {
        vad.release()
    }

    private fun ensureModel(context: Context): String {
        val dir = File(context.filesDir, "models/vad").also { it.mkdirs() }
        val file = File(dir, MODEL_ASSET)
        if (!file.exists() || file.length() <= 100_000) {
            context.assets.open(MODEL_ASSET).use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
        }
        return file.absolutePath
    }
}
