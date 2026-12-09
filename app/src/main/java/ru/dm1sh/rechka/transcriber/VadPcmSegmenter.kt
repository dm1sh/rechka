package ru.dm1sh.rechka.transcriber

/** A VAD segment's absolute start and samples at 16 kHz. */
internal data class VadPcmSegment(val start: Int, val samples: FloatArray)

/** Minimal queue interface so the PCM/flush logic can be tested without JNI. */
internal interface VadSegmentSource {
    fun acceptWaveform(samples: FloatArray)
    fun flush()
    fun popSegment(): VadPcmSegment?
}

/** Streams 16 kHz mono PCM through a VAD and adds bounded pre-roll. */
internal class VadPcmSegmenter(private val vad: VadSegmentSource) {
    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val WINDOW_SIZE = 512
        private const val MAX_TAIL_SAMPLES = SAMPLE_RATE * 60
        // Include 160 ms before the detected start, without repeating audio
        // already sent to the recognizer in a previous segment.
        private const val PRE_ROLL_SAMPLES = WINDOW_SIZE * 5
    }

    private val pending = ShortArray(WINDOW_SIZE)
    private var pendingCount = 0
    private val tail = ShortArray(MAX_TAIL_SAMPLES)
    private var tailCount = 0
    // Absolute sample index just past the last emitted segment, and the
    // total number of samples ever appended to the tail — together with
    // tailCount they locate any recent position inside the tail buffer.
    private var lastProcessedEnd = 0
    private var appendedSamples = 0

    fun acceptPcm(input: ShortArray): List<ShortArray> {
        val result = ArrayList<ShortArray>()
        var offset = 0
        while (offset < input.size) {
            val count = minOf(WINDOW_SIZE - pendingCount, input.size - offset)
            input.copyInto(pending, pendingCount, offset, offset + count)
            pendingCount += count
            offset += count
            if (pendingCount == WINDOW_SIZE) {
                val window = pending.copyOf()
                appendTail(window)
                vad.acceptWaveform(FloatArray(WINDOW_SIZE) { window[it] / 32768f })
                drain(result)
                pendingCount = 0
            }
        }
        return result
    }

    fun flush(): List<ShortArray> {
        val result = ArrayList<ShortArray>()
        if (pendingCount > 0) {
            val window = ShortArray(WINDOW_SIZE)
            pending.copyInto(window, 0, 0, pendingCount)
            appendTail(pending.copyOfRange(0, pendingCount))
            vad.acceptWaveform(FloatArray(WINDOW_SIZE) { window[it] / 32768f })
            pendingCount = 0
        }
        // Flush preserves a detected phrase still in progress at EOF. Do not
        // send undetected raw audio as a fallback: a quiet tail or background
        // noise can make the recognizer invent words after the real speech.
        vad.flush()
        drain(result)
        tailCount = 0
        return result
    }

    private fun drain(result: MutableList<ShortArray>) {
        while (true) {
            val segment = vad.popSegment() ?: break
            val pcm = ShortArray(segment.samples.size) {
                (segment.samples[it] * 32767f).toInt().coerceIn(-32768, 32767).toShort()
            }
            if (pcm.isNotEmpty()) {
                val expandedStart = maxOf(segment.start - PRE_ROLL_SAMPLES, lastProcessedEnd)
                val pre = tailSlice(expandedStart, segment.start)
                result += if (pre.isNotEmpty()) pre + pcm else pcm
                lastProcessedEnd = maxOf(lastProcessedEnd, segment.start + segment.samples.size)
            }
        }
    }

    /** Raw PCM from the tail buffer between absolute sample positions. */
    private fun tailSlice(fromSample: Int, toSample: Int): ShortArray {
        val tailStart = appendedSamples - tailCount
        val from = maxOf(fromSample, tailStart)
        val to = minOf(toSample, appendedSamples)
        if (to <= from) return ShortArray(0)
        return tail.copyOfRange(from - tailStart, to - tailStart)
    }

    private fun appendTail(samples: ShortArray) {
        appendedSamples += samples.size
        if (samples.size >= MAX_TAIL_SAMPLES) {
            samples.copyInto(tail, 0, samples.size - MAX_TAIL_SAMPLES, samples.size)
            tailCount = MAX_TAIL_SAMPLES
            return
        }
        val overflow = tailCount + samples.size - MAX_TAIL_SAMPLES
        if (overflow > 0) {
            tail.copyInto(tail, 0, overflow, tailCount)
            tailCount -= overflow
        }
        samples.copyInto(tail, tailCount)
        tailCount += samples.size
    }
}
