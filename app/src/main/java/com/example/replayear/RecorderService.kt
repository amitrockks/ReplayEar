package com.example.replayear

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import android.os.Build

class RecorderService : Service() {

    companion object {
        const val ACTION_START = "com.example.replayear.START"
        const val ACTION_STOP = "com.example.replayear.STOP"
        const val ACTION_SAVE = "com.example.replayear.SAVE"
        const val EXTRA_SECONDS = "seconds"

        const val SAMPLE_RATE = 16000            // 16 kHz mono is plenty for speech
        private const val CHANNEL_ID = "replayear_recording"
        private const val NOTIFICATION_ID = 1

        /** Observed by the UI. */
        val running = MutableStateFlow(false)
        val startedAt = MutableStateFlow(0L)
        val activeSeconds = MutableStateFlow(0)
        val clipsVersion = MutableStateFlow(0)

        fun clipsDir(context: Context): File =
            File(context.filesDir, "clips").apply { mkdirs() }
    }

    private var ring: RingBuffer? = null
    private var recorder: AudioRecord? = null
    private var readThread: Thread? = null
    @Volatile private var recording = false
    private val mainHandler = Handler(Looper.getMainLooper())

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

            ring = RingBuffer(seconds * SAMPLE_RATE * 2)   // 2 bytes per 16-bit sample
            recorder = rec
            recording = true
            running.value = true
            activeSeconds.value = seconds
            startedAt.value = System.currentTimeMillis()
            rec.startRecording()

            readThread = Thread {
                val chunk = ByteArray(4096)
                while (recording) {
                    val n = rec.read(chunk, 0, chunk.size)
                    if (n > 0) ring?.write(chunk, 0, n) else if (n < 0) break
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
        val pcm = r.snapshot()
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

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("ReplayEar is listening")
            .setContentText("Audio stays in memory until you tap Save")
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

    override fun onDestroy() {
        stopRecording()
        super.onDestroy()
    }
}
