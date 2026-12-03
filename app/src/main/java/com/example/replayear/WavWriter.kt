package com.example.replayear

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

object WavWriter {
    /** Writes raw 16-bit PCM bytes to a playable .wav file. */
    fun write(file: File, pcm: ByteArray, sampleRate: Int, channels: Int = 1, bitsPerSample: Int = 16) {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + pcm.size)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)                                   // PCM header size
            putShort(1)                                  // PCM format
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort((channels * bitsPerSample / 8).toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray())
            putInt(pcm.size)
        }
        file.outputStream().use {
            it.write(header.array())
            it.write(pcm)
        }
    }
}
