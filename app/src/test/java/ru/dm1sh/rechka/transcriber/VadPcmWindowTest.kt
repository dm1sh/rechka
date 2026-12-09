package ru.dm1sh.rechka.transcriber

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VadPcmWindowTest {
    @Test fun microphoneBufferCoversColdStartAndRespectsDeviceMinimum() {
        assertEquals(64_000, microphonePcmBufferBytes(minimumBytes = 8_192, sampleRate = 16_000))
        assertEquals(64_000, microphonePcmBufferBytes(minimumBytes = -2, sampleRate = 16_000))
        assertEquals(96_000, microphonePcmBufferBytes(minimumBytes = 96_000, sampleRate = 16_000))
    }

    @Test fun partialWindowPreservesPcmAndDoesNotReadStaleBytes() {
        // -32768, 32767, then stale nonzero bytes from a previous read.
        val bytes = byteArrayOf(0, 0x80.toByte(), 0xff.toByte(), 0x7f, 0xff.toByte(), 0x7f)
        val actual = pcm16LeToVadWindow(bytes, validBytes = 4, windowSamples = 5)
        assertArrayEquals(floatArrayOf(-1f, 32767f / 32768f, 0f, 0f, 0f), actual, 0f)
    }

    @Test fun fullWindowUsesSignedLittleEndianSamples() {
        val bytes = byteArrayOf(0x34, 0x12, 0xcc.toByte(), 0xed.toByte())
        val actual = pcm16LeToVadWindow(bytes, validBytes = 4, windowSamples = 2)
        assertArrayEquals(floatArrayOf(4660f / 32768f, -4660f / 32768f), actual, 0f)
    }

    @Test fun emptyWindowIsSilence() {
        assertArrayEquals(floatArrayOf(0f, 0f, 0f), pcm16LeToVadWindow(byteArrayOf(), 0, 3), 0f)
    }

    @Test fun malformedPcmIsRejected() {
        assertTrue(runCatching { pcm16LeToVadWindow(byteArrayOf(1), 1, 1) }.isFailure)
        assertTrue(runCatching { pcm16LeToVadWindow(byteArrayOf(1, 2), 4, 2) }.isFailure)
        assertTrue(runCatching { pcm16LeToVadWindow(byteArrayOf(1, 2), 2, 0) }.isFailure)
    }
}
