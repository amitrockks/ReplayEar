package com.example.replayear

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoSaveMathTest {

    private val day = 24L * 60 * 60 * 1000

    @Test fun savesOnlyNewAudioWhenBufferHoldsEverything() {
        // 100 bytes recorded, 40 already saved, buffer holds 100
        assertEquals(60, AutoSaveMath.bytesToSave(100, 40, 100))
    }

    @Test fun capsAtWhatTheBufferStillHolds() {
        // 1000 new bytes but the buffer only keeps 300
        assertEquals(300, AutoSaveMath.bytesToSave(1000, 0, 300))
    }

    @Test fun nothingNewMeansNothingToSave() {
        assertEquals(0, AutoSaveMath.bytesToSave(500, 500, 500))
    }

    @Test fun neverNegativeIfCountersAreOutOfOrder() {
        assertEquals(0, AutoSaveMath.bytesToSave(10, 50, 100))
    }

    @Test fun roundsDownToWholeSamples() {
        assertEquals(6, AutoSaveMath.bytesToSave(7, 0, 100))
        assertEquals(0, AutoSaveMath.bytesToSave(1, 0, 100))
    }

    @Test fun handlesLargeCountersWithoutOverflow() {
        val huge = 5_000_000_000L   // more than Int.MAX_VALUE bytes recorded in total
        assertEquals(1000, AutoSaveMath.bytesToSave(huge, huge - 1000, 4_000_000))
        assertEquals(4_000_000, AutoSaveMath.bytesToSave(huge, 0, 4_000_000))
    }

    @Test fun counterPastTwoGigabytesStillWorks() {
        // About 18 hours of continuous 16 kHz audio is more than Int.MAX_VALUE bytes in total.
        val total = Int.MAX_VALUE.toLong() + 100
        assertEquals(1000, AutoSaveMath.bytesToSave(total, 0, 1000))
    }

    @Test fun tailTakesTheEnd() {
        val data = byteArrayOf(1, 2, 3, 4, 5, 6)
        assertArrayEquals(byteArrayOf(5, 6), AutoSaveMath.tail(data, 2))
        assertArrayEquals(data, AutoSaveMath.tail(data, 6))
        assertArrayEquals(data, AutoSaveMath.tail(data, 99))
        assertArrayEquals(ByteArray(0), AutoSaveMath.tail(data, 0))
        assertArrayEquals(ByteArray(0), AutoSaveMath.tail(data, -3))
    }

    @Test fun successiveSavesCoverEveryByteExactlyOnce() {
        // Real RingBuffer, audio recorded in even-sized chunks, auto-save roughly every 200 bytes.
        val all = ByteArray(2000) { (it * 7 % 251).toByte() }
        val ring = RingBuffer(600)           // holds more than one interval, so no gaps
        val saved = java.io.ByteArrayOutputStream()
        var written = 0L
        var lastSaved = 0L
        var nextSaveAt = 200L
        var pos = 0
        while (pos < all.size) {
            val n = minOf(46, all.size - pos)
            ring.write(all, pos, n)
            pos += n
            written += n
            if (written >= nextSaveAt) {
                nextSaveAt += 200
                val snap = ring.snapshot()
                val count = AutoSaveMath.bytesToSave(written, lastSaved, snap.size)
                saved.write(AutoSaveMath.tail(snap, count))
                lastSaved += count
            }
        }
        // Everything saved so far is exactly the start of the recording: no gaps, no repeats.
        assertArrayEquals(all.copyOfRange(0, saved.size()), saved.toByteArray())
        assertTrue(saved.size() > 1500)
    }

    @Test fun smallBufferLosesTheOldestAudioButNeverRepeats() {
        val all = ByteArray(2000) { (it * 7 % 251).toByte() }
        val ring = RingBuffer(100)           // smaller than one interval: gaps expected
        val saved = java.io.ByteArrayOutputStream()
        var written = 0L
        var lastSaved = 0L
        var pos = 0
        while (pos < all.size) {
            ring.write(all, pos, 50)
            pos += 50
            written += 50
            if (written % 400 == 0L) {
                val snap = ring.snapshot()
                val count = AutoSaveMath.bytesToSave(written, lastSaved, snap.size)
                saved.write(AutoSaveMath.tail(snap, count))
                lastSaved = written
            }
        }
        assertEquals(500, saved.size())      // 5 saves of 100 bytes
    }

    @Test fun autoSavedNamesAreRecognised() {
        assertTrue(AutoSaveMath.isAutoSaved("clip_20261211_101500_auto"))
        assertFalse(AutoSaveMath.isAutoSaved("clip_20261211_101500"))
    }

    @Test fun trimmedCopyOfAnAutoClipIsKept() {
        assertFalse(AutoSaveMath.isAutoSaved("clip_20261211_101500_auto_trim"))
        assertFalse(AutoSaveMath.isExpired("clip_20261211_101500_auto_trim", 0L, 100 * day))
    }

    @Test fun expiresOnlyAfterRetention() {
        val now = 100 * day
        assertFalse(AutoSaveMath.isExpired("clip_x_auto", now - 6 * day, now))
        assertFalse(AutoSaveMath.isExpired("clip_x_auto", now - 7 * day, now))   // exactly 7 days: kept
        assertTrue(AutoSaveMath.isExpired("clip_x_auto", now - 7 * day - 1, now))
    }

    @Test fun manualClipsNeverExpire() {
        assertFalse(AutoSaveMath.isExpired("clip_20261201_090000", 0L, 1000 * day))
    }

    @Test fun gapWarning() {
        assertTrue(AutoSaveMath.leavesGaps(10, 180))     // 10 min interval, 3 min buffer
        assertFalse(AutoSaveMath.leavesGaps(5, 300))     // equal: no gap
        assertFalse(AutoSaveMath.leavesGaps(0, 180))     // off
        assertFalse(AutoSaveMath.leavesGaps(5, 600))
    }
}
