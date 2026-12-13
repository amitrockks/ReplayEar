package com.example.replayear

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Plays raw 16-bit mono PCM straight from memory, so previewing the live buffer never writes
 * anything to storage.
 *
 * Create one per snapshot. [play], [stop] and [positionMs] are called from the main thread.
 */
class MemoryPlayer(
    private val pcm: ByteArray,
    private val sampleRate: Int = RecorderService.SAMPLE_RATE
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var track: AudioTrack? = null
    @Volatile private var startByte = 0

    /** One flag per playback, so an old playback can never be revived by starting a new one. */
    @Volatile private var stopFlag = AtomicBoolean(false)

    @Volatile
    var isPlaying = false
        private set

    /** Plays the audio from [fromByte] up to [toByte]. [onFinished] runs on the main thread when it ends by itself. */
    fun play(fromByte: Int, toByte: Int, onFinished: () -> Unit) {
        stop()

        val from = fromByte.coerceIn(0, pcm.size) and 1.inv()      // whole samples only
        val to = toByte.coerceIn(from, pcm.size) and 1.inv()
        if (to - from < 2) {
            onFinished()
            return
        }

        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val t = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(minBuffer, sampleRate))   // about half a second
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Exception) {
            onFinished()
            return
        }

        val stopped = AtomicBoolean(false)
        stopFlag = stopped
        startByte = from
        track = t
        isPlaying = true

        Thread {
            var finishedNaturally = false
            try {
                t.play()
                var pos = from
                while (pos < to && !stopped.get()) {
                    val written = t.write(pcm, pos, minOf(4096, to - pos))
                    if (written < 0) break
                    pos += written
                }
                if (pos >= to && !stopped.get()) {
                    // Everything is queued. Wait for it to be heard, but never forever.
                    val totalFrames = (to - from) / 2
                    val deadline = System.nanoTime() + 3_000_000_000L
                    while (!stopped.get() && t.playbackHeadPosition < totalFrames &&
                        System.nanoTime() < deadline
                    ) {
                        Thread.sleep(20)
                    }
                    finishedNaturally = !stopped.get()
                }
            } catch (_: Exception) {
                // Fall through to cleanup.
            } finally {
                try { t.stop() } catch (_: Exception) {}
                try { t.release() } catch (_: Exception) {}
                if (track === t) track = null
                isPlaying = false
                if (finishedNaturally) mainHandler.post(onFinished)
            }
        }.start()
    }

    fun stop() {
        stopFlag.set(true)
        // Silence it now. The playback thread notices the flag, then stops and releases the track.
        try { track?.pause() } catch (_: Exception) {}
        try { track?.flush() } catch (_: Exception) {}
        isPlaying = false
    }

    /** Where playback is, as milliseconds from the start of the audio (not from where it began). */
    fun positionMs(): Long {
        val t = track ?: return PcmTools.durationMs(startByte, sampleRate)
        val frames = try { t.playbackHeadPosition } catch (_: Exception) { 0 }
        return PcmTools.durationMs(startByte, sampleRate) + frames * 1000L / sampleRate
    }
}
