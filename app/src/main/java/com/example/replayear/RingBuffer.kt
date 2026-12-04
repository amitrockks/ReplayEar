package com.example.replayear
/**
 * Fixed-size circular byte buffer. Once full, new audio overwrites the oldest audio,
 * so it always holds the most recent [capacity] bytes. Lives only in RAM.
 */
class RingBuffer(private val capacity: Int) {
    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    private val data = ByteArray(capacity)
    private var writePos = 0
    private var size = 0

    @Synchronized
    fun write(src: ByteArray, offset: Int, length: Int) {
        if (length <= 0) return
        if (length >= capacity) {
            // Incoming chunk alone fills the whole buffer: keep only its last `capacity` bytes.
            System.arraycopy(src, offset + length - capacity, data, 0, capacity)
            writePos = 0
            size = capacity
            return
        }
        val first = minOf(length, capacity - writePos)
        System.arraycopy(src, offset, data, writePos, first)
        val second = length - first
        if (second > 0) System.arraycopy(src, offset + first, data, 0, second)
        writePos = (writePos + length) % capacity
        size = minOf(capacity, size + length)
    }

    /** Returns a copy of the buffered audio in chronological order (oldest first). */
    @Synchronized
    fun snapshot(): ByteArray {
        val out = ByteArray(size)
        val start = (writePos - size + capacity) % capacity
        val first = minOf(size, capacity - start)
        System.arraycopy(data, start, out, 0, first)
        if (size > first) System.arraycopy(data, 0, out, first, size - first)
        return out
    }
}