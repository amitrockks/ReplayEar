package com.example.replayear

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/** What the user has set up: a daily reminder, and how long to listen before stopping on its own. */
data class Schedule(
    val enabled: Boolean = false,
    val hour: Int = 9,
    val minute: Int = 0,
    val daysMask: Int = ScheduleMath.ALL_DAYS,
    /** 0 means "never stop automatically". */
    val autoStopMinutes: Int = 0,
    /** 0 means "no automatic saving". Otherwise a clip of the new audio is saved this often. */
    val autoSaveMinutes: Int = 0
)

object ScheduleStore {
    private const val PREFS = "replayear"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): Schedule {
        val p = prefs(context)
        return Schedule(
            enabled = p.getBoolean("sched_enabled", false),
            hour = p.getInt("sched_hour", 9).coerceIn(0, 23),
            minute = p.getInt("sched_minute", 0).coerceIn(0, 59),
            daysMask = p.getInt("sched_days", ScheduleMath.ALL_DAYS) and ScheduleMath.ALL_DAYS,
            autoStopMinutes = p.getInt("autostop_min", 0).coerceAtLeast(0),
            autoSaveMinutes = p.getInt("autosave_min", 0).coerceAtLeast(0)
        )
    }

    fun save(context: Context, s: Schedule) {
        prefs(context).edit()
            .putBoolean("sched_enabled", s.enabled)
            .putInt("sched_hour", s.hour)
            .putInt("sched_minute", s.minute)
            .putInt("sched_days", s.daysMask)
            .putInt("autostop_min", s.autoStopMinutes)
            .putInt("autosave_min", s.autoSaveMinutes)
            .apply()
    }

    /** The buffer length chosen on the main screen, in seconds. */
    fun bufferSeconds(context: Context): Int = prefs(context).getInt("seconds", 180)
}

/**
 * Sets one alarm for the next reminder. When it fires, [ReminderReceiver] shows a notification
 * and sets the alarm for the following occurrence.
 *
 * The alarm can only show a notification, not start the microphone: Android does not let an app
 * start a microphone service from the background. Tapping "Start listening" in the notification
 * counts as the user starting it, which Android allows.
 */
object ReminderScheduler {
    const val ACTION_REMIND = "com.example.replayear.REMIND"
    private const val REQUEST_CODE = 100

    private fun alarmIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, ReminderReceiver::class.java).setAction(ACTION_REMIND),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    }

    /** Cancels any existing alarm and, if the reminder is on, sets the next one. */
    fun schedule(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val pending = alarmIntent(context)
        alarms.cancel(pending)

        val s = ScheduleStore.load(context)
        if (!s.enabled) return
        val at = ScheduleMath.nextTriggerMillis(System.currentTimeMillis(), s.hour, s.minute, s.daysMask)
            ?: return

        try {
            if (canScheduleExact(context)) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            } else {
                // Without the exact-alarm permission the reminder can arrive a few minutes late.
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            }
        } catch (_: SecurityException) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(alarmIntent(context))
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ReminderScheduler.ACTION_REMIND) return
        if (!ScheduleStore.load(context).enabled) return

        // Already listening? Then there is nothing to remind about.
        if (!RecorderService.running.value) showReminder(context)

        // Line up the next occurrence.
        ReminderScheduler.schedule(context)
    }

    private fun showReminder(context: Context) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return

        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "ReplayEar reminders", NotificationManager.IMPORTANCE_HIGH)
        )

        val minutes = ScheduleStore.bufferSeconds(context) / 60
        val canStart = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

        val openApp = PendingIntent.getActivity(
            context, 201,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Start listening?")
            .setContentText(
                if (canStart) "Tap Start to keep the last $minutes min ready"
                else "Open ReplayEar to start listening"
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openApp)

        if (canStart) {
            val start = PendingIntent.getForegroundService(
                context, 200,
                Intent(context, RecorderService::class.java)
                    .setAction(RecorderService.ACTION_START)
                    .putExtra(RecorderService.EXTRA_SECONDS, ScheduleStore.bufferSeconds(context)),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.addAction(0, "Start listening", start)
        }

        nm.notify(RecorderService.REMINDER_NOTIFICATION_ID, builder.build())
    }

    private companion object {
        const val CHANNEL_ID = "replayear_reminder"
    }
}

/** Alarms are cleared on reboot and app updates, so set the next reminder again. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            ReminderScheduler.schedule(context)
        }
    }
}
