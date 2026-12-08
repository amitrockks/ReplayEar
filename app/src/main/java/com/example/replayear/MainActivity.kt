package com.example.replayear

import android.Manifest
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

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

private class PlayerHolder {
    private var mp: MediaPlayer? = null
    fun play(path: String, onDone: () -> Unit) {
        stop()
        mp = MediaPlayer().apply {
            setDataSource(path)
            setOnCompletionListener { onDone() }
            prepare()
            start()
        }
    }
    fun stop() {
        try { mp?.release() } catch (_: Exception) {}
        mp = null
    }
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
    var playingPath by remember { mutableStateOf<String?>(null) }
    val player = remember { PlayerHolder() }

    LaunchedEffect(version) { clips = listClips(context) }
    DisposableEffect(Unit) { onDispose { player.stop() } }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.RECORD_AUDIO] == true) {
            startRecorder(context, seconds)
        } else {
            Toast.makeText(context, "Microphone permission is required", Toast.LENGTH_LONG).show()
        }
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

        if (clips.isEmpty()) {
            Text("No clips yet.", style = MaterialTheme.typography.bodySmall)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(clips, key = { it.absolutePath }) { file ->
                val isPlaying = playingPath == file.absolutePath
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
                    }
                    TextButton(onClick = {
                        if (isPlaying) {
                            player.stop()
                            playingPath = null
                        } else {
                            try {
                                player.play(file.absolutePath) { playingPath = null }
                                playingPath = file.absolutePath
                            } catch (e: Exception) {
                                Toast.makeText(context, "Could not play clip", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }) { Text(if (isPlaying) "Stop" else "Play") }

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
                                text = { Text("Delete") },
                                onClick = {
                                    menuOpen = false
                                    if (isPlaying) { player.stop(); playingPath = null }
                                    file.delete()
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
