package com.example.replayear

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Cuts and analyses the WAV clips the app writes (16-bit mono PCM with a 44-byte header).
 * Pure JVM code, so it can be unit-tested without a phone.
 */
object WavTrimmer {
    private const val HEADER_SIZE = 44
    private const val BYTES_PER_SAMPLE = 2
    private const val FALLBACK_SAMPLE_RATE = 16_000

    /** Sample rate stored in the WAV header, or 16 kHz if the header looks wrong. */
    fun sampleRate(headerOrWav: ByteArray): Int {
        if (headerOrWav.size < HEADER_SIZE) return FALLBACK_SAMPLE_RATE
        val rate = ByteBuffer.wrap(headerOrWav, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int
        return if (rate in 8_000..96_000) rate else FALLBACK_SAMPLE_RATE
    }

    private fun readSampleRate(file: File): Int {
        val header = ByteArray(HEADER_SIZE)
        val read = file.inputStream().use { it.read(header) }
        return if (read == HEADER_SIZE) sampleRate(header) else FALLBACK_SAMPLE_RATE
    }

    fun durationMs(file: File): Long {
        val dataBytes = (file.length() - HEADER_SIZE).coerceAtLeast(0)
        val samples = dataBytes / BYTES_PER_SAMPLE
        return samples * 1000 / readSampleRate(file)
    }

    /**
     * Converts a time range into byte offsets inside the PCM data, snapped to whole samples
     * and clamped to the clip. Throws if the resulting range is empty.
     */
    internal fun byteRange(dataBytes: Int, startMs: Long, endMs: Long, sampleRate: Int): Pair<Int, Int> {
        val totalSamples = (dataBytes / BYTES_PER_SAMPLE).toLong()
        val startSample = (startMs.coerceAtLeast(0) * sampleRate / 1000).coerceIn(0, totalSamples)
        val endSample = (endMs.coerceAtLeast(0) * sampleRate / 1000).coerceIn(0, totalSamples)
        require(endSample > startSample) { "Empty trim range" }
        return (startSample * BYTES_PER_SAMPLE).toInt() to (endSample * BYTES_PER_SAMPLE).toInt()
    }

    /** Writes the part of [src] between [startMs] and [endMs] to [dst] as a new WAV file. */
    fun trim(src: File, dst: File, startMs: Long, endMs: Long) {
        val bytes = src.readBytes()
        require(bytes.size > HEADER_SIZE) { "Clip is empty" }
        val rate = sampleRate(bytes)
        val (from, to) = byteRange(bytes.size - HEADER_SIZE, startMs, endMs, rate)
        val pcm = bytes.copyOfRange(HEADER_SIZE + from, HEADER_SIZE + to)
        WavWriter.write(dst, pcm, rate)
    }

    /** Saves the selection as a new file next to the original and returns it. */
    fun trimToNewFile(src: File, startMs: Long, endMs: Long): File {
        val dst = uniqueTrimFile(src)
        trim(src, dst, startMs, endMs)
        return dst
    }

    /** Replaces [src] with its trimmed version. The original is only overwritten once the new file is complete. */
    fun trimInPlace(src: File, startMs: Long, endMs: Long) {
        val tmp = File(src.parentFile, src.nameWithoutExtension + ".tmp")
        try {
            trim(src, tmp, startMs, endMs)
            Files.move(tmp.toPath(), src.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    /** clip_X.wav -> clip_X_trim.wav, then clip_X_trim2.wav, ... */
    internal fun uniqueTrimFile(src: File): File {
        val base = src.nameWithoutExtension.substringBefore("_trim")
        var n = 1
        while (true) {
            val name = if (n == 1) "${base}_trim.wav" else "${base}_trim$n.wav"
            val candidate = File(src.parentFile, name)
            if (!candidate.exists()) return candidate
            n++
        }
    }

    /**
     * Loudness envelope for drawing a waveform: [buckets] values from 0 to 1, each the loudest
     * sample in its slice of the clip.
     */
    fun peaks(file: File, buckets: Int): FloatArray {
        val result = FloatArray(buckets)
        val bytes = file.readBytes()
        val sampleCount = (bytes.size - HEADER_SIZE) / BYTES_PER_SAMPLE
        if (sampleCount <= 0 || buckets <= 0) return result

        val samples = ByteBuffer.wrap(bytes, HEADER_SIZE, sampleCount * BYTES_PER_SAMPLE)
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
}
