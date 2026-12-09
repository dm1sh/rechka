package ru.dm1sh.rechka.transcriber

import java.util.ArrayDeque
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VadPcmSegmenterTest {
    private class FakeVad : VadSegmentSource {
        val windows = mutableListOf<FloatArray>()
        private val segments = ArrayDeque<VadPcmSegment>()
        var onAccept: (Int) -> Unit = {}
        var onFlush: () -> Unit = {}
        var flushCount = 0

        fun enqueue(start: Int, samples: FloatArray) {
            segments.add(VadPcmSegment(start, samples))
        }

        override fun acceptWaveform(samples: FloatArray) {
            windows += samples.copyOf()
            onAccept(windows.size)
        }

        override fun flush() {
            flushCount++
            onFlush()
        }

        override fun popSegment(): VadPcmSegment? = segments.pollFirst()
    }

    @Test fun silenceOrBackgroundWithoutDetectedSpeechIsNotTranscribed() {
        val vad = FakeVad()
        val segmenter = VadPcmSegmenter(vad)
        val noise = ShortArray(32_111) { if (it % 2 == 0) 300 else -300 }

        assertTrue(segmenter.acceptPcm(noise).isEmpty())
        assertTrue(segmenter.flush().isEmpty())
        assertEquals(1, vad.flushCount)
        assertEquals((noise.size + 511) / 512, vad.windows.size)
        assertTrue(vad.windows.last().drop(noise.size % 512).all { it == 0f })
    }

    @Test fun completedSpeechDoesNotCauseAnUndetectedTrailingSegment() {
        val vad = FakeVad()
        vad.onAccept = { count ->
            if (count == 10) vad.enqueue(1_024, FloatArray(4_096) { 0.5f })
        }
        val segmenter = VadPcmSegmenter(vad)
        // More than a second follows the speech; the old raw-tail fallback
        // passed it to the recognizer despite VAD detecting no further speech.
        val input = ShortArray(32_111) { 700 }
        val completed = segmenter.acceptPcm(input)

        assertEquals(1, completed.size)
        assertEquals(1_024 + 4_096, completed.single().size)
        assertTrue(segmenter.flush().isEmpty())
    }

    @Test fun detectedSpeechStillInProgressIsReturnedByFlush() {
        val vad = FakeVad()
        vad.onFlush = { vad.enqueue(1_024, FloatArray(4_096) { 0.5f }) }
        val segmenter = VadPcmSegmenter(vad)
        val input = ShortArray(6_161) { 2_000 }

        assertTrue(segmenter.acceptPcm(input).isEmpty())
        val flushed = segmenter.flush()
        assertEquals(1, flushed.size)
        val expected = ShortArray(1_024 + 4_096) { if (it < 1_024) 2_000 else 16_383 }
        assertArrayEquals(expected, flushed.single())
        assertEquals(1, vad.flushCount)
    }

    @Test fun lastPartialWindowIsPaddedAndCanFinishSpeech() {
        val vad = FakeVad()
        vad.onAccept = { count ->
            if (count == 12) vad.enqueue(4_096, FloatArray(1_600) { 0.25f })
        }
        val segmenter = VadPcmSegmenter(vad)
        val input = ShortArray(11 * 512 + 137) { 8_192 }

        assertTrue(segmenter.acceptPcm(input).isEmpty())
        val flushed = segmenter.flush()
        assertEquals(1, flushed.size)
        assertEquals(12, vad.windows.size)
        val finalWindow = vad.windows.last()
        assertTrue(finalWindow.take(137).all { it == 0.25f })
        assertTrue(finalWindow.drop(137).all { it == 0f })
        assertEquals(2_560 + 1_600, flushed.single().size)
    }

    @Test fun prerollDoesNotRepeatPreviouslyEmittedSpeech() {
        val vad = FakeVad()
        vad.onAccept = { count ->
            when (count) {
                18 -> vad.enqueue(4_096, FloatArray(5_000) { 0.5f })
                25 -> vad.enqueue(9_500, FloatArray(3_000) { 0.5f })
            }
        }
        val segmenter = VadPcmSegmenter(vad)
        val input = ShortArray(20_000) { (it - 10_000).toShort() }
        val segments = segmenter.acceptPcm(input)

        assertEquals(2, segments.size)
        assertArrayEquals(input.copyOfRange(1_536, 4_096), segments[0].copyOfRange(0, 2_560))
        assertEquals(2_560 + 5_000, segments[0].size)
        // The first segment ends at 9,096; the second segment's pre-roll
        // must start there rather than overlapping the first segment.
        assertEquals(404 + 3_000, segments[1].size)
        assertArrayEquals(input.copyOfRange(9_096, 9_500), segments[1].copyOfRange(0, 404))
        assertTrue(segmenter.flush().isEmpty())
    }

    @Test fun chunkBoundariesDoNotChangeDetectedSegments() {
        val input = ShortArray(17_234) { ((it % 1_000) - 500).toShort() }
        fun run(chunkSize: Int): List<ShortArray> {
            val vad = FakeVad()
            vad.onAccept = { count ->
                if (count == 16) vad.enqueue(2_000, FloatArray(6_000) { 0.25f })
            }
            val segmenter = VadPcmSegmenter(vad)
            val result = mutableListOf<ShortArray>()
            for (offset in input.indices step chunkSize) {
                result += segmenter.acceptPcm(input.copyOfRange(offset, minOf(input.size, offset + chunkSize)))
            }
            result += segmenter.flush()
            return result
        }
        val whole = run(input.size)
        val smallChunks = run(173)
        assertEquals(whole.size, smallChunks.size)
        whole.zip(smallChunks).forEach { (expected, actual) -> assertArrayEquals(expected, actual) }
    }
}
