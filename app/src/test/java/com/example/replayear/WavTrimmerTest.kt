package com.example.replayear

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WavTrimmerTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = java.nio.file.Files.createTempDirectory("wavtrim").toFile()
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun toBytes(samples: ShortArray): ByteArray {
        val buf = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { buf.putShort(it) }
        return buf.array()
    }

    private fun makeWav(samples: ShortArray, rate: Int = 16_000, name: String = "clip_20261208_161230.wav"): File {
        val f = File(dir, name)
        WavWriter.write(f, toBytes(samples), rate)
        return f
    }

    private fun readSamples(f: File): ShortArray {
        val bytes = f.readBytes()
        val n = (bytes.size - 44) / 2
        val sb = ByteBuffer.wrap(bytes, 44, n * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return ShortArray(n) { sb.get(it) }
    }

    /** One second at 16 kHz where every sample is its own index, so any slice is identifiable. */
    private fun ramp(count: Int = 16_000) = ShortArray(count) { (it % 30_000).toShort() }

    @Test
    fun trim_returnsExactlyTheRequestedSamples() {
        val src = makeWav(ramp())
        val dst = File(dir, "out.wav")
        WavTrimmer.trim(src, dst, 250, 500)           // samples 4000 until 8000
        assertArrayEquals(ramp().copyOfRange(4000, 8000), readSamples(dst))
    }

    @Test
    fun trim_writesAValidWavHeader() {
        val src = makeWav(ramp())
        val dst = File(dir, "out.wav")
        WavTrimmer.trim(src, dst, 0, 500)             // 8000 samples = 16000 bytes
        val b = ByteBuffer.wrap(dst.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(dst.readBytes(), 0, 4))
        assertEquals("WAVE", String(dst.readBytes(), 8, 4))
        assertEquals(36 + 16_000, b.getInt(4))
        assertEquals(16_000, b.getInt(24))
        assertEquals("data", String(dst.readBytes(), 36, 4))
        assertEquals(16_000, b.getInt(40))
        assertEquals(44L + 16_000, dst.length())
    }

    @Test
    fun trim_keepsTheSourceSampleRate() {
        val src = makeWav(ShortArray(8_000) { it.toShort() }, rate = 8_000)
        val dst = File(dir, "out.wav")
        WavTrimmer.trim(src, dst, 0, 500)             // half a second at 8 kHz = 4000 samples
        assertEquals(4_000, readSamples(dst).size)
        assertEquals(8_000, WavTrimmer.sampleRate(dst.readBytes()))
    }

    @Test
    fun trim_clampsAnEndPastTheClip() {
        val src = makeWav(ramp())
        val dst = File(dir, "out.wav")
        WavTrimmer.trim(src, dst, 500, 99_999)
        assertArrayEquals(ramp().copyOfRange(8_000, 16_000), readSamples(dst))
    }

    @Test
    fun trim_clampsANegativeStart() {
        val src = makeWav(ramp())
        val dst = File(dir, "out.wav")
        WavTrimmer.trim(src, dst, -300, 250)
        assertArrayEquals(ramp().copyOfRange(0, 4_000), readSamples(dst))
    }

    @Test
    fun trim_fullRangeKeepsEverything() {
        val src = makeWav(ramp())
        val dst = File(dir, "out.wav")
        WavTrimmer.trim(src, dst, 0, 1_000)
        assertArrayEquals(ramp(), readSamples(dst))
    }

    @Test(expected = IllegalArgumentException::class)
    fun trim_emptyRangeIsRejected() {
        WavTrimmer.trim(makeWav(ramp()), File(dir, "out.wav"), 400, 400)
    }

    @Test(expected = IllegalArgumentException::class)
    fun trim_reversedRangeIsRejected() {
        WavTrimmer.trim(makeWav(ramp()), File(dir, "out.wav"), 600, 200)
    }

    @Test(expected = IllegalArgumentException::class)
    fun trim_rangeEntirelyPastTheClipIsRejected() {
        WavTrimmer.trim(makeWav(ramp()), File(dir, "out.wav"), 5_000, 6_000)
    }

    @Test
    fun trim_startsOnAWholeSampleBoundary() {
        // 1 ms at 16 kHz is 16 samples = 32 bytes. Output length must always be even.
        val src = makeWav(ramp())
        val dst = File(dir, "out.wav")
        WavTrimmer.trim(src, dst, 1, 3)
        assertEquals(0L, (dst.length() - 44) % 2)
        assertArrayEquals(ramp().copyOfRange(16, 48), readSamples(dst))
    }

    @Test
    fun durationMs_matchesTheAudioLength() {
        assertEquals(1_000L, WavTrimmer.durationMs(makeWav(ramp())))
        assertEquals(2_500L, WavTrimmer.durationMs(makeWav(ShortArray(40_000))))
        assertEquals(1_000L, WavTrimmer.durationMs(makeWav(ShortArray(8_000), rate = 8_000)))
    }

    @Test
    fun trimToNewFile_keepsTheOriginalAndPicksFreshNames() {
        val src = makeWav(ramp())
        val first = WavTrimmer.trimToNewFile(src, 0, 500)
        val second = WavTrimmer.trimToNewFile(src, 500, 1_000)
        assertEquals("clip_20261208_161230_trim.wav", first.name)
        assertEquals("clip_20261208_161230_trim2.wav", second.name)
        assertEquals(1_000L, WavTrimmer.durationMs(src))
        assertEquals(500L, WavTrimmer.durationMs(first))
    }

    @Test
    fun trimToNewFile_ofATrimmedClipDoesNotStackSuffixes() {
        val src = makeWav(ramp())
        val first = WavTrimmer.trimToNewFile(src, 0, 800)
        val again = WavTrimmer.trimToNewFile(first, 0, 400)
        assertEquals("clip_20261208_161230_trim2.wav", again.name)
    }

    @Test
    fun trimInPlace_replacesTheFileAndLeavesNoTempBehind() {
        val src = makeWav(ramp())
        WavTrimmer.trimInPlace(src, 250, 750)
        assertArrayEquals(ramp().copyOfRange(4_000, 12_000), readSamples(src))
        assertFalse(File(dir, "clip_20261208_161230.tmp").exists())
        assertEquals(1, dir.listFiles()!!.size)
    }

    @Test
    fun trimInPlace_withABadRangeLeavesTheOriginalUntouched() {
        val src = makeWav(ramp())
        val before = src.readBytes()
        try {
            WavTrimmer.trimInPlace(src, 700, 700)
        } catch (_: IllegalArgumentException) {
        }
        assertArrayEquals(before, src.readBytes())
        assertEquals(1, dir.listFiles()!!.size)
    }

    @Test
    fun peaks_ofSilenceAreZero() {
        val p = WavTrimmer.peaks(makeWav(ShortArray(16_000)), 50)
        assertEquals(50, p.size)
        assertTrue(p.all { it == 0f })
    }

    @Test
    fun peaks_ofFullScaleAudioAreNearOne() {
        val p = WavTrimmer.peaks(makeWav(ShortArray(16_000) { 32_767 }), 40)
        assertTrue(p.all { it > 0.99f })
    }

    @Test
    fun peaks_showWhereTheLoudPartIs() {
        val samples = ShortArray(16_000) { if (it < 8_000) 0 else 20_000 }
        val p = WavTrimmer.peaks(makeWav(samples), 10)
        assertTrue(p.take(5).all { it == 0f })
        assertTrue(p.takeLast(5).all { it > 0.5f })
    }

    @Test
    fun peaks_handleAClipShorterThanTheBucketCount() {
        val p = WavTrimmer.peaks(makeWav(ShortArray(5) { 1_000 }), 20)
        assertEquals(20, p.size)
    }

    @Test
    fun peaks_ofAnEmptyClipAreAllZero() {
        val f = makeWav(ShortArray(0))
        val p = WavTrimmer.peaks(f, 12)
        assertEquals(12, p.size)
        assertTrue(p.all { it == 0f })
    }
}
