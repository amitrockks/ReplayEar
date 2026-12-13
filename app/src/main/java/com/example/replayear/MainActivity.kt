package com.example.replayear

import android.Manifest
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            ReplayEarTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    ReplayEarScreen()
                }
            }
        }
    }
}

/** Wraps MediaPlayer and exposes its state to Compose. Call everything from the main thread. */
private class ClipPlayer {
    private var mp: MediaPlayer? = null

    var path by mutableStateOf<String?>(null); private set
    var isPlaying by mutableStateOf(false); private set
    var positionMs by mutableIntStateOf(0); private set
    var durationMs by mutableIntStateOf(0); private set
    var speed by mutableFloatStateOf(1f); private set

    fun load(newPath: String) {
        release()
        val player = MediaPlayer()
        try {
            player.setDataSource(newPath)
            player.setOnCompletionListener {
                isPlaying = false
                positionMs = durationMs
            }
            player.prepare()
        } catch (e: Exception) {
            player.release()
            throw e
        }
        mp = player
        path = newPath
        durationMs = player.duration
        positionMs = 0
        play()
    }

    fun toggle() {
        val player = mp ?: return
        if (player.isPlaying) pause() else {
            if (positionMs >= durationMs - 200) player.seekTo(0)
            play()
        }
    }

    private fun play() {
        val player = mp ?: return
        player.start()
        applySpeed()
        isPlaying = true
    }

    private fun pause() {
        mp?.pause()
        isPlaying = false
    }

    fun seekTo(ms: Int) {
        val player = mp ?: return
        val target = ms.coerceIn(0, durationMs)
        player.seekTo(target)
        positionMs = target
    }

    fun skip(deltaMs: Int) = seekTo(positionMs + deltaMs)

    fun cycleSpeed() {
        speed = when (speed) {
            1f -> 1.5f
            1.5f -> 2f
            else -> 1f
        }
        if (isPlaying) applySpeed()
    }

    /** Only called while playing, because on some versions changing speed on a paused player starts it. */
    private fun applySpeed() {
        val player = mp ?: return
        try {
            player.playbackParams = player.playbackParams.setSpeed(speed)
        } catch (_: Exception) {
        }
    }

    fun tick() {
        val player = mp ?: return
        try {
            if (player.isPlaying) positionMs = player.currentPosition
        } catch (_: Exception) {
        }
    }

    fun release() {
        try { mp?.release() } catch (_: Exception) {}
        mp = null
        path = null
        isPlaying = false
        positionMs = 0
        durationMs = 0
    }
}

private fun formatTime(ms: Int): String {
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

/** clip_20261208_161230.wav -> "8 Dec, 4:12 pm" */
private fun clipTitle(file: File): String {
    val name = file.nameWithoutExtension
    val stamp = name.removePrefix("clip_")
    val base = try {
        val date = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).parse(stamp)
        SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(date!!)
    } catch (_: Exception) {
        name
    }
    var label = base
    if (name.contains(AutoSaveMath.SUFFIX)) label += " · auto"
    if (name.contains("_trim")) label += " · trimmed"
    return label
}

private val PRESET_SECONDS = listOf(60, 120, 180, 300, 600)

/**
 * The buffer lives in RAM, and saving makes a temporary copy, so memory use can briefly double.
 * 20 minutes is about 38 MB (up to about 77 MB while saving), which phones handle comfortably.
 */
private const val MIN_CUSTOM_MINUTES = 1
private const val MAX_CUSTOM_MINUTES = 20

@Composable
private fun CustomLengthDialog(
    initialMinutes: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var text by remember { mutableStateOf(initialMinutes.coerceIn(MIN_CUSTOM_MINUTES, MAX_CUSTOM_MINUTES).toString()) }
    val minutes = text.toIntOrNull()
    val valid = minutes != null && minutes in MIN_CUSTOM_MINUTES..MAX_CUSTOM_MINUTES

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = ReplayColors.Surface,
            border = BorderStroke(1.dp, ReplayColors.Outline)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                SectionLabel("Custom buffer length")
                OutlinedTextField(
                    value = text,
                    onValueChange = { new ->
                        if (new.length <= 2 && new.all { it.isDigit() }) text = new
                    },
                    label = { Text("Minutes ($MIN_CUSTOM_MINUTES to $MAX_CUSTOM_MINUTES)") },
                    singleLine = true,
                    isError = text.isNotEmpty() && !valid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = ReplayColors.TextPrimary,
                        unfocusedTextColor = ReplayColors.TextPrimary,
                        focusedBorderColor = ReplayColors.Accent,
                        unfocusedBorderColor = ReplayColors.Outline,
                        focusedLabelColor = ReplayColors.Accent,
                        unfocusedLabelColor = ReplayColors.TextMuted,
                        cursorColor = ReplayColors.Accent
                    )
                )
                Text(
                    if (valid) {
                        // 16 kHz, 16-bit mono audio is about 1.92 MB per minute
                        val mb = (minutes!! * 192 + 50) / 100
                        "USES ABOUT $mb MB OF MEMORY, UP TO DOUBLE WHILE SAVING"
                    } else {
                        "ENTER A WHOLE NUMBER FROM $MIN_CUSTOM_MINUTES TO $MAX_CUSTOM_MINUTES"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = ReplayColors.TextMuted
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("CANCEL", style = MaterialTheme.typography.labelLarge, color = ReplayColors.TextMuted)
                    }
                    TextButton(onClick = { onConfirm(minutes!!) }, enabled = valid) {
                        Text(
                            "SET",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (valid) ReplayColors.Accent else ReplayColors.TextMuted
                        )
                    }
                }
            }
        }
    }
}

/** 83400 ms -> "1:23.4" */
private fun formatPrecise(ms: Int): String {
    val tenths = ms / 100
    val minutes = tenths / 600
    val seconds = (tenths / 10) % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}.${tenths % 10}"
}

private fun clipDurationMs(file: File): Int {
    val seconds = (file.length() - 44) / (RecorderService.SAMPLE_RATE * 2)
    return (seconds.coerceAtLeast(0) * 1000).toInt()
}

private fun listClips(context: Context): List<File> =
    RecorderService.clipsDir(context).listFiles { f -> f.extension == "wav" }
        ?.sortedByDescending { it.lastModified() } ?: emptyList()

private fun startRecorder(context: Context, seconds: Int) {
    val intent = Intent(context, RecorderService::class.java)
        .setAction(RecorderService.ACTION_START)
        .putExtra(RecorderService.EXTRA_SECONDS, seconds)
    ContextCompat.startForegroundService(context, intent)
}

private fun sendToService(context: Context, action: String) {
    context.startService(Intent(context, RecorderService::class.java).setAction(action))
}

// ---------------------------------------------------------------------------------------------
// Building blocks
// ---------------------------------------------------------------------------------------------

@Composable
internal fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = ReplayColors.TextMuted
    )
}

@Composable
private fun PulseRing() {
    val transition = rememberInfiniteTransition(label = "pulse")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing)),
        label = "ring"
    )
    Box(
        Modifier
            .size((96 + 54 * t).dp)
            .clip(CircleShape)
            .background(ReplayColors.Accent.copy(alpha = 0.28f * (1f - t)))
    )
}

@Composable
private fun ListenButton(running: Boolean, onClick: () -> Unit) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(150.dp)) {
        if (running) PulseRing()
        Box(
            modifier = Modifier
                .size(96.dp)
                .clip(CircleShape)
                .background(if (running) ReplayColors.Accent else ReplayColors.SurfaceHigh)
                .border(
                    1.dp,
                    if (running) ReplayColors.Accent else ReplayColors.Outline,
                    CircleShape
                )
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Text(
                if (running) "STOP" else "START",
                style = MaterialTheme.typography.labelLarge,
                color = if (running) ReplayColors.OnAccent else ReplayColors.Accent
            )
        }
    }
}

@Composable
internal fun SegmentedRow(
    options: List<Pair<Int, String>>,
    selected: Int,
    onSelect: (Int) -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(ReplayColors.Surface)
            .border(1.dp, ReplayColors.Outline, shape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (isSelected) ReplayColors.SurfaceHigh else Color.Transparent)
                    .clickable { onSelect(value) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSelected) ReplayColors.Accent else ReplayColors.TextMuted
                )
            }
        }
    }
}

/**
 * Trim editor: a waveform of the clip with two draggable handles, a preview of the selection,
 * and a choice between saving a new clip or replacing the original.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrimDialog(
    file: File,
    onDismiss: () -> Unit,
    onSaved: (replaced: Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val totalMs = remember(file) { WavTrimmer.durationMs(file).toInt().coerceAtLeast(1) }
    var range by remember { mutableStateOf(0f..totalMs.toFloat()) }
    var peaks by remember { mutableStateOf<FloatArray?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmReplace by remember { mutableStateOf(false) }
    val preview = remember { ClipPlayer() }
    val previewFile = remember { File(context.cacheDir, "trim_preview.wav") }

    LaunchedEffect(file) {
        peaks = withContext(Dispatchers.IO) {
            try { WavTrimmer.peaks(file, 80) } catch (_: Exception) { null }
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            preview.tick()
            delay(200)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            preview.release()
            previewFile.delete()
        }
    }

    val startMs = range.start.toInt()
    val endMs = range.endInclusive.toInt()
    val selectedMs = endMs - startMs
    val valid = selectedMs >= 500
    val previewing = preview.path != null && preview.isPlaying

    fun save(replace: Boolean) {
        scope.launch {
            busy = true
            val ok = withContext(Dispatchers.IO) {
                try {
                    if (replace) WavTrimmer.trimInPlace(file, startMs.toLong(), endMs.toLong())
                    else WavTrimmer.trimToNewFile(file, startMs.toLong(), endMs.toLong())
                    true
                } catch (e: Exception) {
                    false
                }
            }
            busy = false
            if (ok) {
                Toast.makeText(
                    context,
                    if (replace) "Clip trimmed" else "Saved as a new clip",
                    Toast.LENGTH_SHORT
                ).show()
                onSaved(replace)
            } else {
                Toast.makeText(context, "Could not trim this clip", Toast.LENGTH_LONG).show()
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
                    SectionLabel("Trim clip")
                    Text(
                        clipTitle(file),
                        style = MaterialTheme.typography.titleMedium,
                        color = ReplayColors.TextPrimary
                    )
                }

                // Waveform with the selected part highlighted, and the two handles on top of it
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
                        }
                    }
                    RangeSlider(
                        value = range,
                        onValueChange = { range = it },
                        valueRange = 0f..totalMs.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = ReplayColors.Accent,
                            activeTrackColor = Color.Transparent,
                            inactiveTrackColor = Color.Transparent,
                            activeTickColor = Color.Transparent,
                            inactiveTickColor = Color.Transparent
                        )
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        formatPrecise(startMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = ReplayColors.TextMuted
                    )
                    Text(
                        "${formatPrecise(selectedMs)} SELECTED",
                        style = MaterialTheme.typography.labelSmall,
                        color = ReplayColors.Accent
                    )
                    Text(
                        formatPrecise(endMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = ReplayColors.TextMuted
                    )
                }

                OutlinedButton(
                    onClick = {
                        if (previewing) {
                            preview.release()
                        } else {
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) {
                                        WavTrimmer.trim(file, previewFile, startMs.toLong(), endMs.toLong())
                                    }
                                    preview.load(previewFile.absolutePath)
                                } catch (e: Exception) {
                                    Toast.makeText(context, "Could not preview", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    },
                    enabled = valid && !busy,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, ReplayColors.Outline)
                ) {
                    Text(
                        if (previewing) "STOP PREVIEW" else "PREVIEW SELECTION",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (valid) ReplayColors.Accent else ReplayColors.TextMuted
                    )
                }

                if (!valid) {
                    Text(
                        "Select at least half a second.",
                        style = MaterialTheme.typography.labelSmall,
                        color = ReplayColors.TextMuted
                    )
                }

                if (confirmReplace) {
                    Text(
                        "This overwrites the original clip. It can't be undone.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ReplayColors.Danger
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                confirmReplace = false
                                save(true)
                            },
                            enabled = !busy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ReplayColors.Danger,
                                contentColor = ReplayColors.OnAccent
                            )
                        ) { Text("YES, REPLACE", style = MaterialTheme.typography.labelLarge) }
                        TextButton(onClick = { confirmReplace = false }) {
                            Text("BACK", style = MaterialTheme.typography.labelLarge, color = ReplayColors.TextMuted)
                        }
                    }
                } else {
                    Button(
                        onClick = { save(false) },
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
                        Text(
                            if (busy) "SAVING..." else "SAVE AS NEW CLIP",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TextButton(
                            onClick = { confirmReplace = true },
                            enabled = valid && !busy
                        ) {
                            Text(
                                "REPLACE ORIGINAL",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (valid && !busy) ReplayColors.Danger else ReplayColors.TextMuted
                            )
                        }
                        TextButton(onClick = onDismiss, enabled = !busy) {
                            Text(
                                "CANCEL",
                                style = MaterialTheme.typography.labelLarge,
                                color = ReplayColors.TextMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClipCard(
    file: File,
    player: ClipPlayer,
    version: Int,
    onTrim: () -> Unit,
    onShare: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val isCurrent = player.path == file.absolutePath
    var menuOpen by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ReplayColors.Surface,
        border = BorderStroke(
            1.dp,
            if (isCurrent) ReplayColors.Accent.copy(alpha = 0.55f) else ReplayColors.Outline
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            if (isCurrent && player.isPlaying) ReplayColors.Accent
                            else ReplayColors.SurfaceHigh
                        )
                        .clickable {
                            if (isCurrent) {
                                player.toggle()
                            } else {
                                try {
                                    player.load(file.absolutePath)
                                } catch (e: Exception) {
                                    Toast.makeText(context, "Could not play clip", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (isCurrent && player.isPlaying) "❚❚" else "▶",
                        color = if (isCurrent && player.isPlaying) ReplayColors.OnAccent
                        else ReplayColors.Accent
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        clipTitle(file),
                        style = MaterialTheme.typography.titleMedium,
                        color = ReplayColors.TextPrimary
                    )
                    Text(
                        formatTime(remember(file, version) { clipDurationMs(file) }),
                        style = MaterialTheme.typography.labelSmall,
                        color = ReplayColors.TextMuted
                    )
                }

                Box {
                    TextButton(onClick = { menuOpen = true }) {
                        Text("⋮", color = ReplayColors.TextMuted)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Trim") },
                            onClick = { menuOpen = false; onTrim() }
                        )
                        DropdownMenuItem(
                            text = { Text("Share") },
                            onClick = { menuOpen = false; onShare() }
                        )
                        DropdownMenuItem(
                            text = { Text("Save to Downloads") },
                            onClick = { menuOpen = false; onDownload() }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete", color = ReplayColors.Danger) },
                            onClick = { menuOpen = false; onDelete() }
                        )
                    }
                }
            }

            if (isCurrent) {
                Spacer(Modifier.height(8.dp))
                Slider(
                    value = player.positionMs.toFloat(),
                    onValueChange = { player.seekTo(it.toInt()) },
                    valueRange = 0f..player.durationMs.coerceAtLeast(1).toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = ReplayColors.Accent,
                        activeTrackColor = ReplayColors.Accent,
                        inactiveTrackColor = ReplayColors.Outline
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        formatTime(player.positionMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = ReplayColors.TextMuted
                    )
                    Text(
                        formatTime(player.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = ReplayColors.TextMuted
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { player.skip(-10_000) }) {
                        Text("−10s", style = MaterialTheme.typography.labelLarge, color = ReplayColors.Accent)
                    }
                    TextButton(onClick = { player.skip(10_000) }) {
                        Text("+10s", style = MaterialTheme.typography.labelLarge, color = ReplayColors.Accent)
                    }
                    TextButton(onClick = { player.cycleSpeed() }) {
                        val label = if (player.speed % 1f == 0f) "${player.speed.toInt()}x" else "${player.speed}x"
                        Text(label, style = MaterialTheme.typography.labelLarge, color = ReplayColors.Accent)
                    }
                    TextButton(onClick = { player.release() }) {
                        Text("CLOSE", style = MaterialTheme.typography.labelLarge, color = ReplayColors.TextMuted)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Screen
// ---------------------------------------------------------------------------------------------

@Composable
fun ReplayEarScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val running by RecorderService.running.collectAsState()
    val startedAt by RecorderService.startedAt.collectAsState()
    val activeSeconds by RecorderService.activeSeconds.collectAsState()
    val version by RecorderService.clipsVersion.collectAsState()
    val prefs = remember { context.getSharedPreferences("replayear", Context.MODE_PRIVATE) }

    var seconds by remember { mutableIntStateOf(prefs.getInt("seconds", 180)) }
    var clips by remember { mutableStateOf(listClips(context)) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val player = remember { ClipPlayer() }
    var trimming by remember { mutableStateOf<File?>(null) }
    var showCustom by remember { mutableStateOf(false) }
    var showPeek by remember { mutableStateOf(false) }

    LaunchedEffect(version) { clips = listClips(context) }
    LaunchedEffect(Unit) {
        while (true) {
            player.tick()
            delay(200)
        }
    }
    LaunchedEffect(running) {
        while (running) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    DisposableEffect(Unit) { onDispose { player.release() } }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.RECORD_AUDIO] == true) {
            startRecorder(context, seconds)
        } else {
            Toast.makeText(context, "Microphone permission is required", Toast.LENGTH_LONG).show()
        }
    }

    val shownSeconds = if (running && activeSeconds > 0) activeSeconds else seconds
    val bufferedSeconds =
        if (running && startedAt > 0 && activeSeconds > 0)
            ((now - startedAt) / 1000).toInt().coerceIn(0, activeSeconds)
        else 0
    val progress = if (activeSeconds > 0) bufferedSeconds.toFloat() / activeSeconds else 0f

    if (showCustom) {
        CustomLengthDialog(
            initialMinutes = seconds / 60,
            onDismiss = { showCustom = false },
            onConfirm = { minutes ->
                seconds = minutes * 60
                prefs.edit().putInt("seconds", seconds).apply()
                showCustom = false
            }
        )
    }

    if (showPeek) {
        PeekDialog(onDismiss = { showPeek = false })
    }

    trimming?.let { target ->
        TrimDialog(
            file = target,
            onDismiss = { trimming = null },
            onSaved = { replaced ->
                if (replaced && player.path == target.absolutePath) player.release()
                RecorderService.clipsVersion.value += 1
                trimming = null
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().systemBarsPadding(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        item {
            Column {
                Text(
                    "ReplayEar",
                    style = MaterialTheme.typography.headlineMedium,
                    color = ReplayColors.TextPrimary
                )
                Text(
                    "REWIND THE LAST FEW MINUTES",
                    style = MaterialTheme.typography.labelSmall,
                    color = ReplayColors.TextMuted
                )
            }
        }

        // Status card
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = ReplayColors.Surface,
                border = BorderStroke(1.dp, ReplayColors.Outline)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ListenButton(running = running) {
                        if (running) {
                            sendToService(context, RecorderService.ACTION_STOP)
                        } else {
                            val perms = buildList {
                                add(Manifest.permission.RECORD_AUDIO)
                                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                            }.toTypedArray()
                            permissionLauncher.launch(perms)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (running) "LISTENING" else "OFF",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (running) ReplayColors.Accent else ReplayColors.TextMuted
                    )
                    Spacer(Modifier.height(16.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = ReplayColors.Accent,
                        trackColor = ReplayColors.Outline
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (running)
                            "${formatTime(bufferedSeconds * 1000)} / ${formatTime(activeSeconds * 1000)} IN BUFFER"
                        else "NOTHING IS BEING RECORDED",
                        style = MaterialTheme.typography.labelSmall,
                        color = ReplayColors.TextMuted
                    )
                }
            }
        }

        // Save button
        item {
            Button(
                onClick = { sendToService(context, RecorderService.ACTION_SAVE) },
                enabled = running,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ReplayColors.Accent,
                    contentColor = ReplayColors.OnAccent,
                    disabledContainerColor = ReplayColors.SurfaceHigh,
                    disabledContentColor = ReplayColors.TextMuted
                )
            ) {
                Text(
                    "SAVE LAST ${shownSeconds / 60} MIN",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }

        // Peek and pick
        item {
            OutlinedButton(
                onClick = { showPeek = true },
                enabled = running,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, if (running) ReplayColors.Accent else ReplayColors.Outline)
            ) {
                Text(
                    "PEEK AND PICK",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (running) ReplayColors.Accent else ReplayColors.TextMuted
                )
            }
        }

        // Settings
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("Buffer length")
                SegmentedRow(
                    options = listOf(60 to "1m", 120 to "2m", 180 to "3m", 300 to "5m", 600 to "10m"),
                    selected = seconds,
                    onSelect = {
                        seconds = it
                        prefs.edit().putInt("seconds", it).apply()
                    }
                )
                val isCustom = seconds !in PRESET_SECONDS
                TextButton(onClick = { showCustom = true }) {
                    Text(
                        if (isCustom) "CUSTOM · ${seconds / 60} MIN  ✎" else "CUSTOM LENGTH…",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isCustom) ReplayColors.Accent else ReplayColors.TextMuted
                    )
                }
                if (running) {
                    Text(
                        "Applies the next time you start listening.",
                        style = MaterialTheme.typography.labelSmall,
                        color = ReplayColors.TextMuted
                    )
                }
            }
        }

        // Schedule: reminder + auto-stop
        item { ScheduleSection() }

        // Clips
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SectionLabel("Clips")
                SectionLabel("${clips.size}")
            }
        }

        if (clips.isEmpty()) {
            item {
                Text(
                    "No clips yet. Start listening, then tap Save.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ReplayColors.TextMuted
                )
            }
        } else {
            items(clips, key = { it.absolutePath }) { file ->
                ClipCard(
                    file = file,
                    player = player,
                    version = version,
                    onTrim = { trimming = file },
                    onShare = { ClipExport.share(context, file) },
                    onDownload = {
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                            Toast.makeText(
                                context,
                                "Needs Android 10 or newer. Use Share instead.",
                                Toast.LENGTH_LONG
                            ).show()
                        } else {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    ClipExport.saveToDownloads(context, file)
                                }
                                Toast.makeText(
                                    context,
                                    if (ok) "Saved to Downloads/ReplayEar" else "Could not save the clip",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    onDelete = {
                        if (player.path == file.absolutePath) player.release()
                        file.delete()
                        RecorderService.clipsVersion.value += 1
                    }
                )
            }
        }
    }
}
