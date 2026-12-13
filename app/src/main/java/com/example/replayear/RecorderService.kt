package com.example.replayear

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RecorderService : Service() {

    companion object {
        const val ACTION_START = "com.example.replayear.START"
        const val ACTION_STOP = "com.example.replayear.STOP"
        const val ACTION_SAVE = "com.example.replayear.SAVE"
        const val EXTRA_SECONDS = "seconds"

        const val SAMPLE_RATE = 16000            // 16 kHz mono is plenty for speech
        private const val CHANNEL_ID = "replayear_recording"
        private const val NOTIFICATION_ID = 1
        const val REMINDER_NOTIFICATION_ID = 2

        /** Observed by the UI. */
        val running = MutableStateFlow(false)
        val clipsVersion = MutableStateFlow(0)

        /** When listening began (epoch millis) and the buffer length in use. 0 when stopped. */
        val startedAt = MutableStateFlow(0L)
        val activeSeconds = MutableStateFlow(0)

        fun clipsDir(context: Context): File =
            File(context.filesDir, "clips").apply { mkdirs() }

        /** The live buffer, so the app can look into it. Null when not listening. */
        @Volatile
        private var liveRing: RingBuffer? = null

        /**
         * A copy of the audio the buffer holds right now, oldest first, or null when not listening
         * (or when there isn't enough memory to copy it). Nothing is written to disk.
         */
        fun liveSnapshot(): ByteArray? =
            try {
                liveRing?.snapshot()
            } catch (_: OutOfMemoryError) {
                null
            }
    }

    private var ring: RingBuffer? = null
    private var recorder: AudioRecord? = null
    private var readThread: Thread? = null
    @Volatile private var recording = false
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Epoch millis at which the notification shows the auto-stop time; 0 = no auto-stop. */
    private var autoStopAtWallClock = 0L

    /** Minutes between automatic saves for this session; 0 = off. Shown in the notification. */
    private var autoSaveEveryMinutes = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startRecording(intent.getIntExtra(EXTRA_SECONDS, 180))
            ACTION_SAVE -> saveClip()
            ACTION_STOP -> {
                stopRecording()
                stopSelf()
            }
        }
        // If the system kills us, don't auto-restart: Android 12+ blocks starting the
        // microphone from the background, so the user must reopen the app.
        return START_NOT_STICKY
    }

    private fun startRecording(seconds: Int) {
        if (recording) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            fail("Microphone permission is missing")
            return
        }
        try {
            // The reminder (if it was shown) has done its job.
            getSystemService(NotificationManager::class.java).cancel(REMINDER_NOTIFICATION_ID)

            // Auto-stop and auto-save settings, read once when listening starts.
            val settings = ScheduleStore.load(this)
            val autoStopMillis = settings.autoStopMinutes * 60_000L
            autoSaveEveryMinutes = settings.autoSaveMinutes
            val autoSaveMillis = autoSaveEveryMinutes * 60_000L
            autoStopAtWallClock = if (autoStopMillis > 0) System.currentTimeMillis() + autoStopMillis else 0L

            createChannel()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(
                    NOTIFICATION_ID,
                    buildNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, buildNotification())
            }

            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            @Suppress("MissingPermission") // checked at the top of this function
            val rec = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, SAMPLE_RATE)
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                rec.release()
                fail("Could not open the microphone")
                return
            }

            val newRing = try {
                RingBuffer(seconds * SAMPLE_RATE * 2)   // 2 bytes per 16-bit sample
            } catch (_: OutOfMemoryError) {
                rec.release()
                fail("Not enough memory for that length. Try a shorter one.")
                return
            }
            ring = newRing
            liveRing = newRing
            recorder = rec
            recording = true
            running.value = true
            activeSeconds.value = seconds
            startedAt.value = System.currentTimeMillis()
            rec.startRecording()

            // elapsedRealtime keeps counting while the phone sleeps, unlike uptime or Handler delays.
            val stopAtElapsed =
                if (autoStopMillis > 0) SystemClock.elapsedRealtime() + autoStopMillis else Long.MAX_VALUE

            val now0 = SystemClock.elapsedRealtime()
            var nextAutoSave = if (autoSaveMillis > 0) now0 + autoSaveMillis else Long.MAX_VALUE
            var totalWritten = 0L       // bytes recorded this session; only this thread touches it
            var lastSavedTotal = 0L

            readThread = Thread {
                val chunk = ByteArray(4096)
                while (recording) {
                    if (SystemClock.elapsedRealtime() >= stopAtElapsed) {
                        mainHandler.post {
                            if (recording) {
                                toast("Auto-stopped")
                                stopRecording()
                                stopSelf()
                            }
                        }
                        break
                    }
                    val n = rec.read(chunk, 0, chunk.size)
                    if (n > 0) {
                        newRing.write(chunk, 0, n)
                        totalWritten += n
                    } else if (n < 0) break

                    if (SystemClock.elapsedRealtime() >= nextAutoSave) {
                        nextAutoSave += autoSaveMillis
                        // Writing happens on this same thread, so the snapshot is exact: it ends at
                        // the newest byte, and nothing is added while it is being copied.
                        if (autoSaveNewAudio(newRing, totalWritten, lastSavedTotal)) {
                            lastSavedTotal = totalWritten
                        }
                    }
                }
            }.also { it.start() }
        } catch (e: Exception) {
            fail("Could not start recording: ${e.message}")
        }
    }

    private fun stopRecording() {
        recording = false
        try { readThread?.join(500) } catch (_: InterruptedException) {}
        try {
            recorder?.stop()
            recorder?.release()
        } catch (_: Exception) {}
        recorder = null
        readThread = null
        ring = null
        liveRing = null
        autoStopAtWallClock = 0L
        autoSaveEveryMinutes = 0
        running.value = false
        startedAt.value = 0L
        activeSeconds.value = 0
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun saveClip() {
        val r = ring
        if (r == null) {
            toast("Start recording first")
            return
        }
        val pcm = try {
            r.snapshot()
        } catch (_: OutOfMemoryError) {
            toast("Not enough memory to save this much audio")
            return
        }
        if (pcm.size < SAMPLE_RATE * 2) {      // under 1 second
            toast("Nothing to save yet")
            return
        }
        Thread {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val file = File(clipsDir(this), "clip_$stamp.wav")
            WavWriter.write(file, pcm, SAMPLE_RATE)
            clipsVersion.value += 1
            val secs = pcm.size / (SAMPLE_RATE * 2)
            toast("Saved last $secs seconds")
        }.start()
    }

    /**
     * Saves only the audio recorded since the last auto-save, capped at what the buffer still holds.
     * Returns true if a clip was written (or started writing), so the caller can move its marker.
     */
    private fun autoSaveNewAudio(ring: RingBuffer, totalWritten: Long, lastSavedTotal: Long): Boolean {
        val snapshot = try {
            ring.snapshot()
        } catch (_: OutOfMemoryError) {
            return false
        }
        val count = AutoSaveMath.bytesToSave(totalWritten, lastSavedTotal, snapshot.size)
        if (count < SAMPLE_RATE * 2) return false          // under 1 second of new audio
        val pcm = AutoSaveMath.tail(snapshot, count)

        Thread {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val dir = clipsDir(this)
            WavWriter.write(File(dir, "clip_$stamp${AutoSaveMath.SUFFIX}.wav"), pcm, SAMPLE_RATE)

            // Keep storage in check: auto-saved clips expire after a week.
            val now = System.currentTimeMillis()
            dir.listFiles { f -> f.extension == "wav" }?.forEach { f ->
                if (AutoSaveMath.isExpired(f.nameWithoutExtension, f.lastModified(), now)) f.delete()
            }
            clipsVersion.value += 1
        }.start()
        return true
    }

    private fun fail(message: String) {
        toast(message)
        stopRecording()
        stopSelf()
    }

    private fun toast(msg: String) {
        mainHandler.post { Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show() }
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "ReplayEar recording", NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun serviceIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this, requestCode,
            Intent(this, RecorderService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun buildNotification(): Notification {
        val parts = ArrayList<String>()
        if (autoStopAtWallClock > 0) {
            val at = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(autoStopAtWallClock))
            parts.add("Stops automatically at $at")
        }
        if (autoSaveEveryMinutes > 0) {
            parts.add("Auto-saves every $autoSaveEveryMinutes min")
        } else {
            parts.add("Audio stays in memory until you tap Save")
        }
        val text = parts.joinToString(". ")
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("ReplayEar is listening")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0, Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
            .addAction(0, "Save last clip", serviceIntent(ACTION_SAVE, 1))
            .addAction(0, "Stop", serviceIntent(ACTION_STOP, 2))
            .build()
    }

    override fun onDestroy() {
        stopRecording()
        super.onDestroy()
    }
}
