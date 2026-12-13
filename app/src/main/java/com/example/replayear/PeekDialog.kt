package com.example.replayear

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val MIN_SELECTION_MS = 500

/**
 * "Peek and pick": a frozen copy of what the live buffer holds right now, drawn as a waveform.
 * The user drags a range, listens to it, and saves only that part. The audio is played straight
 * from memory, so nothing touches storage until Save is tapped.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeekDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rate = RecorderService.SAMPLE_RATE

    var pcm by remember { mutableStateOf<ByteArray?>(null) }
    var peaks by remember { mutableStateOf<FloatArray?>(null) }
    var totalMs by remember { mutableIntStateOf(1) }
    var range by remember { mutableStateOf(0f..1f) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var playheadMs by remember { mutableLongStateOf(0L) }
    var player by remember { mutableStateOf<MemoryPlayer?>(null) }

    // Take (or retake) the snapshot.
    LaunchedEffect(refreshKey) {
        player?.stop()
        playing = false
        val snap = withContext(Dispatchers.IO) { RecorderService.liveSnapshot() }
        if (snap == null) {
            Toast.makeText(context, "Start listening first", Toast.LENGTH_SHORT).show()
            onDismiss()
            return@LaunchedEffect
        }
        val total = PcmTools.durationMs(snap.size, rate).toInt()
        if (total < 1000) {
            Toast.makeText(context, "Not enough audio yet. Give it a few seconds.", Toast.LENGTH_SHORT).show()
            onDismiss()
            return@LaunchedEffect
        }
        peaks = withContext(Dispatchers.Default) { PcmTools.peaks(snap, 80) }
        pcm = snap
        totalMs = total
        player = MemoryPlayer(snap, rate)
        val (from, to) = PcmTools.lastRange(total.toLong(), 30_000)
        range = from.toFloat()..to.toFloat()
    }

    // Move the playhead and notice when playback ends.
    LaunchedEffect(player) {
        while (true) {
            val p = player
            if (p != null) {
                playing = p.isPlaying
                if (p.isPlaying) playheadMs = p.positionMs()
            }
            delay(100)
        }
    }

    DisposableEffect(Unit) {
        onDispose { player?.stop() }
    }

    val startMs = range.start.toInt()
    val endMs = range.endInclusive.toInt()
    val selectedMs = endMs - startMs
    val valid = pcm != null && selectedMs >= MIN_SELECTION_MS

    fun setRange(fromMs: Long, toMs: Long) {
        player?.stop()
        playing = false
        range = fromMs.toFloat()..toMs.toFloat()
    }

    fun saveSelection() {
        val data = pcm ?: return
        scope.launch {
            busy = true
            val ok = withContext(Dispatchers.IO) {
                try {
                    val slice = PcmTools.slice(data, startMs.toLong(), endMs.toLong(), rate)
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    val file = PcmTools.uniqueClipFile(RecorderService.clipsDir(context), stamp)
                    WavWriter.write(file, slice, rate)
                    true
                } catch (e: Exception) {
                    false
                }
            }
            busy = false
            if (ok) {
                RecorderService.clipsVersion.value += 1
                Toast.makeText(context, "Saved ${PcmTools.clock(selectedMs.toLong())}", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Could not save this selection", Toast.LENGTH_LONG).show()
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.padding(16.dp).fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = ReplayColors.Surface,
            border = BorderStroke(1.dp, ReplayColors.Outline)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column {
                    SectionLabel("Peek into the buffer")
                    Text(
                        if (pcm == null) "Taking a snapshot…"
                        else "${PcmTools.clock(totalMs.toLong())} OF AUDIO RIGHT NOW",
                        style = MaterialTheme.typography.titleMedium,
                        color = ReplayColors.TextPrimary
                    )
                }

                // Waveform: oldest on the left, newest on the right
                Box(
                    modifier = Modifier.fillMaxWidth().height(96.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val data = peaks
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        if (data != null && data.isNotEmpty()) {
                            val maxPeak = (data.maxOrNull() ?: 0f).coerceAtLeast(0.05f)
                            val slot = size.width / data.size
                            val barWidth = slot * 0.6f
                            data.forEachIndexed { i, p ->
                                val h = (p / maxPeak * size.height).coerceAtLeast(3f)
                                val centerMs = (i + 0.5f) / data.size * totalMs
                                val selected = centerMs >= range.start && centerMs <= range.endInclusive
                                drawRoundRect(
                                    color = if (selected) ReplayColors.Accent else ReplayColors.Outline,
                                    topLeft = Offset(i * slot + (slot - barWidth) / 2f, (size.height - h) / 2f),
                                    size = Size(barWidth, h),
                                    cornerRadius = CornerRadius(barWidth / 2f)
                                )
                            }
                            if (playing) {
                                val x = (playheadMs.toFloat() / totalMs).coerceIn(0f, 1f) * size.width
                                drawLine(
                                    color = Color.White,
                                    start = Offset(x, 0f),
                                    end = Offset(x, size.height),
                                    strokeWidth = 3f,
                                    cap = StrokeCap.Round
                                )
                            }
                        }
                    }
                    RangeSlider(
                        value = range,
                        onValueChange = {
                            if (playing) {
                                player?.stop()
                                playing = false
                            }
                            range = it
                        },
                        valueRange = 0f..totalMs.toFloat().coerceAtLeast(1f),
                        enabled = pcm != null,
                        colors = SliderDefaults.colors(
                            thumbColor = ReplayColors.Accent,
                            activeTrackColor = Color.Transparent,
                            inactiveTrackColor = Color.Transparent,
                            activeTickColor = Color.Transparent,
                            inactiveTickColor = Color.Transparent,
                            disabledThumbColor = ReplayColors.Outline,
                            disabledActiveTrackColor = Color.Transparent,
                            disabledInactiveTrackColor = Color.Transparent
                        )
                    )
                }

                // How far back the selection reaches, counted from now
                val agoStart = (totalMs - startMs).toLong()
                val agoEnd = (totalMs - endMs).toLong()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "${PcmTools.clock(agoStart)} AGO",
                        style = MaterialTheme.typography.labelSmall,
                        color = ReplayColors.TextMuted
                    )
                    Text(
                        "${PcmTools.clock(selectedMs.toLong())} SELECTED",
                        style = MaterialTheme.typography.labelSmall,
                        color = ReplayColors.Accent
                    )
                    Text(
                        if (agoEnd < 1000) "NOW" else "${PcmTools.clock(agoEnd)} AGO",
                        style = MaterialTheme.typography.labelSmall,
                        color = ReplayColors.TextMuted
                    )
                }

                // Quick selections
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TextButton(
                        onClick = {
                            val (a, b) = PcmTools.lastRange(totalMs.toLong(), 30_000)
                            setRange(a, b)
                        },
                        enabled = pcm != null
                    ) { Text("LAST 30 S", style = MaterialTheme.typography.labelLarge, color = ReplayColors.Accent) }
                    TextButton(
                        onClick = {
                            val (a, b) = PcmTools.lastRange(totalMs.toLong(), 60_000)
                            setRange(a, b)
                        },
                        enabled = pcm != null
                    ) { Text("LAST 1 MIN", style = MaterialTheme.typography.labelLarge, color = ReplayColors.Accent) }
                    TextButton(
                        onClick = { setRange(0L, totalMs.toLong()) },
                        enabled = pcm != null
                    ) { Text("ALL", style = MaterialTheme.typography.labelLarge, color = ReplayColors.Accent) }
                }

                OutlinedButton(
                    onClick = {
                        val p = player ?: return@OutlinedButton
                        if (playing) {
                            p.stop()
                            playing = false
                        } else {
                            val from = PcmTools.byteAt(startMs.toLong(), rate, pcm?.size ?: 0)
                            val to = PcmTools.byteAt(endMs.toLong(), rate, pcm?.size ?: 0)
                            playheadMs = startMs.toLong()
                            playing = true
                            p.play(from, to) { playing = false }
                        }
                    },
                    enabled = valid && !busy,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, ReplayColors.Outline)
                ) {
                    Text(
                        if (playing) "STOP" else "PLAY SELECTION",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (valid) ReplayColors.Accent else ReplayColors.TextMuted
                    )
                }

                Button(
                    onClick = { saveSelection() },
                    enabled = valid && !busy,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ReplayColors.Accent,
                        contentColor = ReplayColors.OnAccent,
                        disabledContainerColor = ReplayColors.SurfaceHigh,
                        disabledContentColor = ReplayColors.TextMuted
                    )
                ) {
                    Text("SAVE SELECTION", style = MaterialTheme.typography.labelLarge)
                }

                if (pcm != null && selectedMs < MIN_SELECTION_MS) {
                    Text(
                        "Select at least half a second.",
                        style = MaterialTheme.typography.labelSmall,
                        color = ReplayColors.TextMuted
                    )
                }

                Text(
                    "A frozen copy of the buffer. Nothing is saved until you tap Save, and the preview " +
                        "plays from memory, not from a file. Use headphones, or the microphone will pick " +
                        "up the playback.",
                    style = MaterialTheme.typography.labelSmall,
                    color = ReplayColors.TextMuted
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = { refreshKey++ }, enabled = !busy) {
                        Text("REFRESH", style = MaterialTheme.typography.labelLarge, color = ReplayColors.Accent)
                    }
                    TextButton(onClick = { if (!busy) onDismiss() }) {
                        Text("CLOSE", style = MaterialTheme.typography.labelLarge, color = ReplayColors.TextMuted)
                    }
                }
            }
        }
    }
}
