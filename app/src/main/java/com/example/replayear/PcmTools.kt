package com.example.replayear

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Helpers for raw 16-bit mono PCM held in memory, with no Android classes so they can be
 * unit-tested on a computer. Used by "Peek and pick", which works on a copy of the live buffer.
 */
object PcmTools {
    private const val BYTES_PER_SAMPLE = 2

    fun durationMs(pcmBytes: Int, sampleRate: Int): Long =
        (pcmBytes / BYTES_PER_SAMPLE).toLong() * 1000 / sampleRate

    /** Byte offset (a whole sample boundary, clamped to the data) for a time in milliseconds. */
    fun byteAt(ms: Long, sampleRate: Int, totalBytes: Int): Int {
        val totalSamples = (totalBytes / BYTES_PER_SAMPLE).toLong()
        val sample = (ms.coerceAtLeast(0) * sampleRate / 1000).coerceIn(0, totalSamples)
        return (sample * BYTES_PER_SAMPLE).toInt()
    }

    /** The audio between [startMs] and [endMs]. Throws if that range is empty. */
    fun slice(pcm: ByteArray, startMs: Long, endMs: Long, sampleRate: Int): ByteArray {
        val (from, to) = WavTrimmer.byteRange(pcm.size, startMs, endMs, sampleRate)
        return pcm.copyOfRange(from, to)
    }

    /**
     * Loudness envelope for drawing a waveform: [buckets] values from 0 to 1, each the loudest
     * sample in its slice of the audio.
     */
    fun peaks(pcm: ByteArray, buckets: Int): FloatArray {
        val result = FloatArray(maxOf(buckets, 0))
        val sampleCount = pcm.size / BYTES_PER_SAMPLE
        if (sampleCount <= 0 || buckets <= 0) return result

        val samples = ByteBuffer.wrap(pcm, 0, sampleCount * BYTES_PER_SAMPLE)
            .order(ByteOrder.LITTLE_ENDIAN)
            .asShortBuffer()
        for (i in 0 until buckets) {
            val from = (i.toLong() * sampleCount / buckets).toInt()
            val to = maxOf(from + 1, ((i + 1).toLong() * sampleCount / buckets).toInt())
            var peak = 0
            for (j in from until minOf(to, sampleCount)) {
                val v = kotlin.math.abs(samples.get(j).toInt())
                if (v > peak) peak = v
            }
            result[i] = peak / 32768f
        }
        return result
    }

    /** The range covering the last [lastMs] of [totalMs] (or all of it, if shorter), as start to end. */
    fun lastRange(totalMs: Long, lastMs: Long): Pair<Long, Long> =
        maxOf(0L, totalMs - lastMs) to totalMs

    /** 75000 -> "1:15". Whole seconds, rounded down, never negative. */
    fun clock(ms: Long): String {
        val s = (ms.coerceAtLeast(0) / 1000)
        return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
    }

    /** A new clip file name that does not clash: clip_X.wav, then clip_X_2.wav, clip_X_3.wav ... */
    fun uniqueClipFile(dir: File, stamp: String): File {
        var n = 1
        while (true) {
            val name = if (n == 1) "clip_$stamp.wav" else "clip_${stamp}_$n.wav"
            val candidate = File(dir, name)
            if (!candidate.exists()) return candidate
            n++
        }
    }
}
