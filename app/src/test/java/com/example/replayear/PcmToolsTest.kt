package com.example.replayear

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PcmToolsTest {

    private val rate = 16000

    /** 16-bit little-endian PCM from sample values. */
    private fun pcmOf(vararg samples: Int): ByteArray {
        val buf = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { buf.putShort(it.toShort()) }
        return buf.array()
    }

    private fun seconds(n: Int, value: Int = 0): ByteArray =
        pcmOf(*IntArray(rate * n) { value })

    // ---- duration and offsets -------------------------------------------------------------

    @Test fun durationOfWholeSeconds() {
        assertEquals(1000L, PcmTools.durationMs(rate * 2, rate))
        assertEquals(180_000L, PcmTools.durationMs(rate * 2 * 180, rate))
        assertEquals(0L, PcmTools.durationMs(0, rate))
    }

    @Test fun durationIgnoresAHalfSample() {
        assertEquals(PcmTools.durationMs(100, rate), PcmTools.durationMs(101, rate))
    }

    @Test fun byteAtIsWholeSamplesAndClamped() {
        assertEquals(0, PcmTools.byteAt(0, rate, 64_000))
        assertEquals(32_000, PcmTools.byteAt(1000, rate, 64_000))
        assertEquals(64_000, PcmTools.byteAt(999_999, rate, 64_000))
        assertEquals(0, PcmTools.byteAt(-500, rate, 64_000))
        assertEquals(0, PcmTools.byteAt(1000, rate, 64_001) % 2)
    }

    // ---- slicing --------------------------------------------------------------------------

    @Test fun sliceReturnsExactlyTheRequestedSamples() {
        val samples = IntArray(rate * 3) { it % 30000 }
        val pcm = pcmOf(*samples)
        val out = PcmTools.slice(pcm, 1000, 2000, rate)
        assertEquals(rate * 2, out.size)
        assertArrayEquals(pcm.copyOfRange(rate * 2, rate * 4), out)
    }

    @Test fun sliceClampsToTheAudio() {
        val pcm = seconds(2, 5)
        assertEquals(pcm.size, PcmTools.slice(pcm, -1000, 99_000, rate).size)
        assertEquals(rate * 2, PcmTools.slice(pcm, 1000, 99_000, rate).size)
    }

    @Test fun emptySliceIsRejected() {
        val pcm = seconds(2)
        try {
            PcmTools.slice(pcm, 1500, 1500, rate)
            fail("expected an empty range to be rejected")
        } catch (_: IllegalArgumentException) {
        }
        try {
            PcmTools.slice(pcm, 1800, 1200, rate)
            fail("expected a reversed range to be rejected")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test fun sliceOfOddLengthAudioStaysSampleAligned() {
        val pcm = ByteArray(rate * 2 + 1) { 1 }
        val out = PcmTools.slice(pcm, 0, 5000, rate)
        assertEquals(0, out.size % 2)
    }

    // ---- waveform peaks -------------------------------------------------------------------

    @Test fun silenceHasZeroPeaks() {
        val peaks = PcmTools.peaks(seconds(2), 10)
        assertEquals(10, peaks.size)
        assertTrue(peaks.all { it == 0f })
    }

    @Test fun loudSecondHalfShowsUpInTheRightBuckets() {
        val pcm = seconds(1, 0) + seconds(1, 16384)       // quiet, then half-scale
        val peaks = PcmTools.peaks(pcm, 10)
        assertTrue(peaks.take(5).all { it == 0f })
        assertTrue(peaks.drop(5).all { it == 0.5f })
    }

    @Test fun peakUsesTheMagnitudeOfNegativeSamples() {
        val peaks = PcmTools.peaks(pcmOf(0, -32768, 0, 0), 1)
        assertEquals(1f, peaks[0], 0.0001f)
    }

    @Test fun oneLoudSampleIsNotMissed() {
        val samples = IntArray(rate * 2)
        samples[rate + 7] = 20000
        val peaks = PcmTools.peaks(pcmOf(*samples), 4)
        assertEquals(0f, peaks[0], 0f)
        assertEquals(0f, peaks[1], 0f)
        assertEquals(20000 / 32768f, peaks[2], 0.0001f)
        assertEquals(0f, peaks[3], 0f)
    }

    @Test fun theLastSampleOfEachBucketCounts() {
        val samples = IntArray(rate * 2)
        samples[7999] = 20000          // last sample of bucket 0 when 4 buckets cover 32000 samples
        val peaks = PcmTools.peaks(pcmOf(*samples), 4)
        assertEquals(20000 / 32768f, peaks[0], 0.0001f)
        assertEquals(0f, peaks[1], 0f)
    }

    @Test fun moreBucketsThanSamplesStillWorks() {
        val peaks = PcmTools.peaks(pcmOf(100, 200), 10)
        assertEquals(10, peaks.size)
        assertTrue(peaks.all { it in 0f..1f })
    }

    @Test fun emptyOrZeroBucketsGiveEmptyResults() {
        assertEquals(5, PcmTools.peaks(ByteArray(0), 5).size)
        assertTrue(PcmTools.peaks(ByteArray(0), 5).all { it == 0f })
        assertEquals(0, PcmTools.peaks(seconds(1), 0).size)
    }

    // ---- ranges and labels ----------------------------------------------------------------

    @Test fun lastRangeCoversTheEnd() {
        assertEquals(150_000L to 180_000L, PcmTools.lastRange(180_000, 30_000))
    }

    @Test fun lastRangeIsEverythingWhenAudioIsShorter() {
        assertEquals(0L to 12_000L, PcmTools.lastRange(12_000, 30_000))
    }

    @Test fun clockFormatsMinutesAndSeconds() {
        assertEquals("0:00", PcmTools.clock(0))
        assertEquals("0:09", PcmTools.clock(9_999))
        assertEquals("1:15", PcmTools.clock(75_000))
        assertEquals("10:00", PcmTools.clock(600_000))
        assertEquals("0:00", PcmTools.clock(-5000))
    }

    // ---- file names -----------------------------------------------------------------------

    @Test fun uniqueClipFileAvoidsOverwriting() {
        val dir = java.nio.file.Files.createTempDirectory("clips").toFile()
        try {
            val first = PcmTools.uniqueClipFile(dir, "20261212_101500")
            assertEquals("clip_20261212_101500.wav", first.name)
            first.writeText("x")
            val second = PcmTools.uniqueClipFile(dir, "20261212_101500")
            assertEquals("clip_20261212_101500_2.wav", second.name)
            second.writeText("x")
            assertEquals("clip_20261212_101500_3.wav", PcmTools.uniqueClipFile(dir, "20261212_101500").name)
        } finally {
            dir.deleteRecursively()
        }
    }
}
