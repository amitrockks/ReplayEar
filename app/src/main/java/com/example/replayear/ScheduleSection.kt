package com.example.replayear

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val AUTO_STOP_OPTIONS =
    listOf(0 to "Off", 30 to "30m", 60 to "1h", 120 to "2h", 240 to "4h", 480 to "8h")

private val AUTO_SAVE_OPTIONS =
    listOf(0 to "Off", 5 to "5m", 10 to "10m", 15 to "15m", 30 to "30m", 60 to "1h")

private val DAY_LABELS = listOf("M", "T", "W", "T", "F", "S", "S")

/** The "Scheduled reminder" card and the "Auto-stop" picker on the main screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleSection() {
    val context = LocalContext.current
    var schedule by remember { mutableStateOf(ScheduleStore.load(context)) }
    var showTimePicker by remember { mutableStateOf(false) }
    var exactOk by remember { mutableStateOf(ReminderScheduler.canScheduleExact(context)) }

    fun update(new: Schedule) {
        schedule = new
        ScheduleStore.save(context, new)
        ReminderScheduler.schedule(context)
    }

    // Re-arm the alarm whenever the screen opens (covers time zone changes), and notice when the
    // user grants exact alarms in system settings and comes back.
    LaunchedEffect(Unit) {
        ReminderScheduler.schedule(context)
        while (true) {
            val nowOk = ReminderScheduler.canScheduleExact(context)
            if (nowOk != exactOk) {
                exactOk = nowOk
                ReminderScheduler.schedule(context)
            }
            delay(2000)
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(
                context,
                "Reminders need notification permission to show up",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val nextText = if (schedule.enabled) {
        val next = ScheduleMath.nextTriggerMillis(
            System.currentTimeMillis(), schedule.hour, schedule.minute, schedule.daysMask
        )
        if (next == null) "SELECT AT LEAST ONE DAY"
        else "NEXT: " + SimpleDateFormat("EEE d MMM, h:mm a", Locale.getDefault()).format(Date(next))
    } else {
        "OFF"
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("Scheduled reminder")
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = ReplayColors.Surface,
            border = BorderStroke(1.dp, ReplayColors.Outline)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Remind me to start listening",
                            style = MaterialTheme.typography.titleMedium,
                            color = ReplayColors.TextPrimary
                        )
                        Text(
                            nextText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (schedule.enabled) ReplayColors.Accent else ReplayColors.TextMuted
                        )
                    }
                    Switch(
                        checked = schedule.enabled,
                        onCheckedChange = { on ->
                            if (on && Build.VERSION.SDK_INT >= 33 &&
                                ContextCompat.checkSelfPermission(
                                    context, Manifest.permission.POST_NOTIFICATIONS
                                ) != PackageManager.PERMISSION_GRANTED
                            ) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            update(schedule.copy(enabled = on))
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = ReplayColors.OnAccent,
                            checkedTrackColor = ReplayColors.Accent,
                            uncheckedThumbColor = ReplayColors.TextMuted,
                            uncheckedTrackColor = ReplayColors.SurfaceHigh,
                            uncheckedBorderColor = ReplayColors.Outline
                        )
                    )
                }

                if (schedule.enabled) {
                    // Time of day
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ReplayColors.SurfaceHigh)
                            .clickable { showTimePicker = true }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            ScheduleMath.formatClock(schedule.hour, schedule.minute),
                            style = MaterialTheme.typography.titleMedium,
                            color = ReplayColors.TextPrimary
                        )
                        Text(
                            ScheduleMath.daysSummary(schedule.daysMask).uppercase() + "  ✎",
                            style = MaterialTheme.typography.labelSmall,
                            color = ReplayColors.TextMuted
                        )
                    }

                    // Days of the week
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        DAY_LABELS.forEachIndexed { index, label ->
                            val on = ((schedule.daysMask shr index) and 1) == 1
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(if (on) ReplayColors.Accent else ReplayColors.SurfaceHigh)
                                    .border(1.dp, if (on) ReplayColors.Accent else ReplayColors.Outline, CircleShape)
                                    .clickable {
                                        val toggled = schedule.daysMask xor (1 shl index)
                                        // Keep at least one day selected.
                                        if (toggled and ScheduleMath.ALL_DAYS != 0) {
                                            update(schedule.copy(daysMask = toggled))
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (on) ReplayColors.OnAccent else ReplayColors.TextMuted
                                )
                            }
                        }
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !exactOk) {
                        Text(
                            "Android may delay the reminder by a few minutes unless you allow exact alarms.",
                            style = MaterialTheme.typography.labelSmall,
                            color = ReplayColors.TextMuted
                        )
                        TextButton(onClick = {
                            try {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                )
                            } catch (_: ActivityNotFoundException) {
                                Toast.makeText(context, "Could not open the setting", Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Text(
                                "ALLOW EXACT TIMING",
                                style = MaterialTheme.typography.labelLarge,
                                color = ReplayColors.Accent
                            )
                        }
                    }

                    Text(
                        "At this time a notification appears. Tap Start listening to begin. " +
                            "Android doesn't let an app turn the microphone on by itself.",
                        style = MaterialTheme.typography.labelSmall,
                        color = ReplayColors.TextMuted
                    )
                }
            }
        }

        SectionLabel("Auto-stop")
        SegmentedRow(
            options = AUTO_STOP_OPTIONS,
            selected = schedule.autoStopMinutes,
            onSelect = { update(schedule.copy(autoStopMinutes = it)) }
        )
        Text(
            if (schedule.autoStopMinutes == 0) "Keeps listening until you stop it."
            else "Stops listening by itself after this long. Applies the next time you start.",
            style = MaterialTheme.typography.labelSmall,
            color = ReplayColors.TextMuted
        )

        SectionLabel("Auto-save")
        SegmentedRow(
            options = AUTO_SAVE_OPTIONS,
            selected = schedule.autoSaveMinutes,
            onSelect = { update(schedule.copy(autoSaveMinutes = it)) }
        )
        val bufferSeconds = ScheduleStore.bufferSeconds(context)
        Text(
            when {
                schedule.autoSaveMinutes == 0 ->
                    "Off. Audio is only saved when you tap Save."
                AutoSaveMath.leavesGaps(schedule.autoSaveMinutes, bufferSeconds) ->
                    "Your buffer is only ${bufferSeconds / 60} min, so saving every " +
                        "${schedule.autoSaveMinutes} min leaves gaps. Pick a longer buffer or a shorter interval."
                else ->
                    "Saves the new audio every ${schedule.autoSaveMinutes} min while listening. " +
                        "Uses about ${"%.0f".format(schedule.autoSaveMinutes * 1.9)} MB per save. " +
                        "Auto-saved clips are deleted after ${AutoSaveMath.RETENTION_DAYS} days."
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (AutoSaveMath.leavesGaps(schedule.autoSaveMinutes, bufferSeconds))
                ReplayColors.Danger else ReplayColors.TextMuted
        )
    }

    if (showTimePicker) {
        val state = rememberTimePickerState(
            initialHour = schedule.hour,
            initialMinute = schedule.minute,
            is24Hour = false
        )
        Dialog(onDismissRequest = { showTimePicker = false }) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = ReplayColors.Surface,
                border = BorderStroke(1.dp, ReplayColors.Outline)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TimePicker(state = state)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { showTimePicker = false }) {
                            Text("CANCEL", style = MaterialTheme.typography.labelLarge, color = ReplayColors.TextMuted)
                        }
                        TextButton(onClick = {
                            update(schedule.copy(hour = state.hour, minute = state.minute))
                            showTimePicker = false
                        }) {
                            Text("SET", style = MaterialTheme.typography.labelLarge, color = ReplayColors.Accent)
                        }
                    }
                }
            }
        }
    }
}
