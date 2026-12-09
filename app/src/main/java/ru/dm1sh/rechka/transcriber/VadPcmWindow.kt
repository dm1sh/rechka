package ru.dm1sh.rechka.transcriber

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Allow time for cold VAD/model startup without overwriting captured speech. */
internal fun microphonePcmBufferBytes(minimumBytes: Int, sampleRate: Int): Int {
    require(sampleRate > 0)
    val twoSecondsOfMonoPcm16 = sampleRate * 2 * 2
    return maxOf(minimumBytes, twoSecondsOfMonoPcm16)
}

/** Convert the valid PCM16 bytes to a zero-padded VAD window. */
internal fun pcm16LeToVadWindow(bytes: ByteArray, validBytes: Int, windowSamples: Int): FloatArray {
    require(validBytes in 0..bytes.size && validBytes % 2 == 0 && validBytes / 2 <= windowSamples)
    val samples = ByteBuffer.wrap(bytes, 0, validBytes)
        .order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
    return FloatArray(windowSamples) {
        if (samples.hasRemaining()) samples.get().toFloat() / 32768f else 0f
    }
}
