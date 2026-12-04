package com.example.replayear

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import java.util.concurrent.atomic.AtomicReference

class RingBufferTest {

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    private fun RingBuffer.write(data: ByteArray) = write(data, 0, data.size)

    @Test
    fun emptyBuffer_snapshotIsEmpty() {
        val rb = RingBuffer(8)
        assertEquals(0, rb.snapshot().size)
    }

    @Test
    fun partialFill_returnsExactlyWhatWasWritten() {
        val rb = RingBuffer(8)
        rb.write(bytes(1, 2, 3))
        assertArrayEquals(bytes(1, 2, 3), rb.snapshot())
    }

    @Test
    fun exactFill_returnsAllBytesInOrder() {
        val rb = RingBuffer(4)
        rb.write(bytes(1, 2, 3, 4))
        assertArrayEquals(bytes(1, 2, 3, 4), rb.snapshot())
    }

    @Test
    fun overflow_dropsOldestBytes() {
        val rb = RingBuffer(4)
        rb.write(bytes(1, 2, 3))
        rb.write(bytes(4, 5))
        assertArrayEquals(bytes(2, 3, 4, 5), rb.snapshot())
    }

    @Test
    fun wrapAround_keepsChronologicalOrder() {
        val rb = RingBuffer(5)
        rb.write(bytes(1, 2, 3))
        rb.write(bytes(4, 5, 6, 7))
        assertArrayEquals(bytes(3, 4, 5, 6, 7), rb.snapshot())
    }

    @Test
    fun manySmallWrites_keepLastCapacityBytes() {
        val rb = RingBuffer(3)
        for (i in 1..10) rb.write(bytes(i))
        assertArrayEquals(bytes(8, 9, 10), rb.snapshot())
    }

    @Test
    fun singleWriteLargerThanCapacity_keepsOnlyTheTail() {
        val rb = RingBuffer(4)
        rb.write(bytes(1, 2, 3, 4, 5, 6, 7))
        assertArrayEquals(bytes(4, 5, 6, 7), rb.snapshot())
    }

    @Test
    fun largeWriteAfterWrapAround_replacesEverything() {
        val rb = RingBuffer(4)
        rb.write(bytes(1, 2, 3))
        rb.write(bytes(4, 5))
        rb.write(bytes(10, 11, 12, 13, 14))
        assertArrayEquals(bytes(11, 12, 13, 14), rb.snapshot())
    }

    @Test
    fun write_respectsOffsetAndLength() {
        val rb = RingBuffer(8)
        val src = bytes(9, 9, 1, 2, 3, 9, 9)
        rb.write(src, 2, 3)
        assertArrayEquals(bytes(1, 2, 3), rb.snapshot())
    }

    @Test
    fun zeroOrNegativeLength_isIgnored() {
        val rb = RingBuffer(4)
        rb.write(bytes(1, 2))
        rb.write(bytes(7, 7), 0, 0)
        rb.write(bytes(7, 7), 0, -3)
        assertArrayEquals(bytes(1, 2), rb.snapshot())
    }

    @Test
    fun snapshot_isACopy() {
        val rb = RingBuffer(4)
        rb.write(bytes(1, 2, 3))
        val snap = rb.snapshot()
        snap[0] = 99
        assertArrayEquals(bytes(1, 2, 3), rb.snapshot())
    }

    @Test
    fun snapshot_doesNotConsumeTheBuffer() {
        val rb = RingBuffer(4)
        rb.write(bytes(1, 2, 3))
        rb.snapshot()
        assertArrayEquals(bytes(1, 2, 3), rb.snapshot())
    }

    @Test
    fun capacityOfOneByte_alwaysHoldsTheLatest() {
        val rb = RingBuffer(1)
        rb.write(bytes(1, 2, 3))
        assertArrayEquals(bytes(3), rb.snapshot())
        rb.write(bytes(4))
        assertArrayEquals(bytes(4), rb.snapshot())
    }

    @Test(expected = IllegalArgumentException::class)
    fun zeroCapacity_isRejected() {
        RingBuffer(0)
    }

    /** Compares the buffer against a simple "append, then keep the last N" model. */
    @Test
    fun randomWrites_matchReferenceModel() {
        val rng = Random(42)
        val capacity = 1000
        val rb = RingBuffer(capacity)
        var expected = ByteArray(0)

        repeat(300) {
            val len = 1 + rng.nextInt(2500)          // sometimes bigger than capacity
            val chunk = ByteArray(len).also { rng.nextBytes(it) }

            // Write from the middle of a padded array to also exercise the offset.
            val padded = ByteArray(len + 6)
            System.arraycopy(chunk, 0, padded, 3, len)
            rb.write(padded, 3, len)

            val all = expected + chunk
            expected = all.copyOfRange(maxOf(0, all.size - capacity), all.size)

            assertArrayEquals("mismatch after write #$it", expected, rb.snapshot())
        }
    }

    /**
     * One thread keeps writing a counter (0, 1, 2, ... wrapping at 256) while this thread
     * takes snapshots. Because writes and snapshots are synchronized, every snapshot must be
     * one unbroken run of the counter, never a half-written mix.
     */
    @Test
    fun concurrentWritesAndSnapshots_neverProduceATornSnapshot() {
        val capacity = 1024
        val rb = RingBuffer(capacity)
        val failure = AtomicReference<Throwable?>(null)

        val writer = Thread {
            try {
                var counter = 0
                val chunk = ByteArray(100)
                repeat(20_000) {
                    for (i in chunk.indices) chunk[i] = (counter++ and 0xFF).toByte()
                    rb.write(chunk, 0, chunk.size)
                }
            } catch (t: Throwable) {
                failure.set(t)
            }
        }
        writer.start()

        var checked = 0
        while (writer.isAlive) {
            val snap = rb.snapshot()
            assertTrue("snapshot larger than capacity", snap.size <= capacity)
            for (i in 1 until snap.size) {
                val step = (snap[i].toInt() and 0xFF) - (snap[i - 1].toInt() and 0xFF)
                assertTrue("torn snapshot at index $i", step == 1 || step == -255)
            }
            checked++
        }
        writer.join()

        assertNull("writer thread failed: ${failure.get()}", failure.get())
        assertTrue("no snapshots were taken", checked > 0)
    }
}
