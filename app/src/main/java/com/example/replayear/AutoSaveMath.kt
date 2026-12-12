package com.example.replayear

/**
 * Pure logic for interval auto-save, with no Android classes so it can be unit-tested on a computer.
 *
 * Audio is 16-bit, so every sample is 2 bytes and a cut must never land in the middle of one.
 */
object AutoSaveMath {
    /** Auto-saved clips end with this, e.g. clip_20261211_101500_auto.wav */
    const val SUFFIX = "_auto"

    /** Auto-saved clips older than this are deleted so storage cannot fill up unnoticed. */
    const val RETENTION_DAYS = 7

    /**
     * How many bytes of NEW audio to save: everything recorded since the last auto-save, but never
     * more than the buffer still holds. Rounded down to whole 16-bit samples.
     */
    fun bytesToSave(totalWritten: Long, lastSavedTotal: Long, bufferedBytes: Int): Int {
        val fresh = (totalWritten - lastSavedTotal).coerceAtLeast(0L)
        val n = minOf(fresh, bufferedBytes.toLong()).toInt()
        return n - (n % 2)
    }

    /** The last [count] bytes of [snapshot] (all of it if [count] is at least its size). */
    fun tail(snapshot: ByteArray, count: Int): ByteArray {
        if (count <= 0) return ByteArray(0)
        if (count >= snapshot.size) return snapshot
        return snapshot.copyOfRange(snapshot.size - count, snapshot.size)
    }

    /** True for a file name written by auto-save (a trimmed copy ends in _trim, so it is kept). */
    fun isAutoSaved(nameWithoutExtension: String): Boolean =
        nameWithoutExtension.endsWith(SUFFIX)

    fun isExpired(
        nameWithoutExtension: String,
        lastModifiedMillis: Long,
        nowMillis: Long,
        retentionDays: Int = RETENTION_DAYS
    ): Boolean =
        isAutoSaved(nameWithoutExtension) &&
            nowMillis - lastModifiedMillis > retentionDays * 24L * 60L * 60L * 1000L

    /** True when saving this often would leave gaps, because the buffer holds less than one interval. */
    fun leavesGaps(intervalMinutes: Int, bufferSeconds: Int): Boolean =
        intervalMinutes > 0 && intervalMinutes * 60 > bufferSeconds
}
