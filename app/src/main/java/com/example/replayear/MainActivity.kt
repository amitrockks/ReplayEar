package com.example.replayear

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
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

    /** Refreshes the position for the seek bar. */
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

@Composable
private fun PlayerPanel(player: ClipPlayer) {
    val name = player.path?.let { File(it).nameWithoutExtension } ?: return
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(name, style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = { player.release() }) { Text("Close") }
            }
            Slider(
                value = player.positionMs.toFloat(),
                onValueChange = { player.seekTo(it.toInt()) },
                valueRange = 0f..player.durationMs.coerceAtLeast(1).toFloat()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(formatTime(player.positionMs), style = MaterialTheme.typography.bodySmall)
                Text(formatTime(player.durationMs), style = MaterialTheme.typography.bodySmall)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { player.skip(-10_000) }) { Text("⏪ 10s") }
                Button(onClick = { player.toggle() }) {
                    Text(if (player.isPlaying) "Pause" else "Play")
                }
                TextButton(onClick = { player.skip(10_000) }) { Text("10s ⏩") }
                OutlinedButton(onClick = { player.cycleSpeed() }) {
                    Text(if (player.speed % 1f == 0f) "${player.speed.toInt()}x" else "${player.speed}x")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReplayEarScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val running by RecorderService.running.collectAsState()
    val version by RecorderService.clipsVersion.collectAsState()
    val prefs = remember { context.getSharedPreferences("replayear", Context.MODE_PRIVATE) }

    var seconds by remember { mutableIntStateOf(prefs.getInt("seconds", 180)) }
    var clips by remember { mutableStateOf(listClips(context)) }
    val player = remember { ClipPlayer() }
    var languageTag by remember { mutableStateOf(prefs.getString("lang", "hi-IN") ?: "hi-IN") }
    var transcribingPath by remember { mutableStateOf<String?>(null) }
    var transcribingStatus by remember { mutableStateOf("") }
    var viewing by remember { mutableStateOf<File?>(null) }

    LaunchedEffect(version) { clips = listClips(context) }
    LaunchedEffect(Unit) {
        while (true) {
            player.tick()
            delay(200)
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

    viewing?.let { clip ->
        val transcriptFile = Transcriber.transcriptFile(clip)
        val transcriptText = remember(clip) {
            try { transcriptFile.readText() } catch (_: Exception) { "" }
        }
        AlertDialog(
            onDismissRequest = { viewing = null },
            title = { Text("Transcript") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Approximate. Check anything important against the audio.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Box(
                        modifier = Modifier
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(transcriptText)
                    }
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("ReplayEar transcript", transcriptText))
                        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                    }) { Text("Copy") }
                    TextButton(onClick = { viewing = null }) { Text("Close") }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    transcriptFile.delete()
                    viewing = null
                }) { Text("Delete") }
            }
        )
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("ReplayEar", style = MaterialTheme.typography.headlineMedium)
        Text(
            if (running) "Listening. Audio stays in memory until you tap Save."
            else "Stopped. Nothing is being recorded.",
            style = MaterialTheme.typography.bodyMedium
        )

        Text("Keep the last:", style = MaterialTheme.typography.titleSmall)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(60, 120, 180, 300, 600).forEach { s ->
                FilterChip(
                    selected = seconds == s,
                    onClick = {
                        seconds = s
                        prefs.edit().putInt("seconds", s).apply()
                    },
                    label = { Text("${s / 60} min") }
                )
            }
        }
        if (running) {
            Text(
                "Length changes apply the next time you start.",
                style = MaterialTheme.typography.bodySmall
            )
        }

        Text("Transcribe in:", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("hi-IN" to "Hindi", "en-US" to "English").forEach { (tag, label) ->
                FilterChip(
                    selected = languageTag == tag,
                    onClick = {
                        languageTag = tag
                        prefs.edit().putString("lang", tag).apply()
                    },
                    label = { Text(label) }
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!running) {
                Button(onClick = {
                    val perms = buildList {
                        add(Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                    }.toTypedArray()
                    permissionLauncher.launch(perms)
                }) { Text("Start listening") }
            } else {
                OutlinedButton(onClick = { sendToService(context, RecorderService.ACTION_STOP) }) {
                    Text("Stop")
                }
            }
            Button(
                enabled = running,
                onClick = { sendToService(context, RecorderService.ACTION_SAVE) }
            ) { Text("Save last ${seconds / 60} min") }
        }

        Spacer(Modifier.height(8.dp))
        Text("Saved clips", style = MaterialTheme.typography.titleMedium)

        PlayerPanel(player)

        if (clips.isEmpty()) {
            Text("No clips yet.", style = MaterialTheme.typography.bodySmall)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(clips, key = { it.absolutePath }) { file ->
                val isCurrent = player.path == file.absolutePath
                var menuOpen by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(file.nameWithoutExtension, style = MaterialTheme.typography.bodyMedium)
                        val secs = (file.length() - 44) / (RecorderService.SAMPLE_RATE * 2)
                        Text("$secs sec", style = MaterialTheme.typography.bodySmall)
                        if (transcribingPath == file.absolutePath) {
                            Text(transcribingStatus, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    TextButton(onClick = {
                        if (isCurrent) {
                            player.toggle()
                        } else {
                            try {
                                player.load(file.absolutePath)
                            } catch (e: Exception) {
                                Toast.makeText(context, "Could not play clip", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }) { Text(if (isCurrent && player.isPlaying) "Pause" else "Play") }

                    Box {
                        TextButton(onClick = { menuOpen = true }) { Text("⋮") }
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Share") },
                                onClick = {
                                    menuOpen = false
                                    ClipExport.share(context, file)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Save to Downloads") },
                                onClick = {
                                    menuOpen = false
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
                                                if (ok) "Saved to Downloads/ReplayEar"
                                                else "Could not save the clip",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (Transcriber.transcriptFile(file).exists()) "View transcript"
                                        else "Transcribe"
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    if (Transcriber.transcriptFile(file).exists()) {
                                        viewing = file
                                    } else if (!Transcriber.isSupported()) {
                                        Toast.makeText(
                                            context,
                                            "Transcription needs Android 12 or newer",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    } else if (transcribingPath != null) {
                                        Toast.makeText(
                                            context,
                                            "Already transcribing another clip",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    } else {
                                        transcribingPath = file.absolutePath
                                        transcribingStatus = "Starting..."
                                        scope.launch {
                                            val result = try {
                                                Transcriber.transcribe(
                                                    file,
                                                    Locale.forLanguageTag(languageTag)
                                                ) { transcribingStatus = it }
                                            } catch (e: Exception) {
                                                TranscribeResult.Failure(e.message ?: "Transcription failed")
                                            }
                                            transcribingPath = null
                                            when (result) {
                                                is TranscribeResult.Success -> viewing = file
                                                is TranscribeResult.Failure -> Toast.makeText(
                                                    context, result.message, Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        }
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete") },
                                onClick = {
                                    menuOpen = false
                                    if (isCurrent) player.release()
                                    file.delete()
                                    Transcriber.transcriptFile(file).delete()
                                    RecorderService.clipsVersion.value += 1
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
