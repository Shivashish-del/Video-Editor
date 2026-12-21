package com.framevideoeditor

import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import java.io.FileInputStream

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { FrameEditorScreen() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FrameEditorScreen() {
    val context = LocalContext.current
    var videoUri by remember { mutableStateOf<Uri?>(null) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var startMs by remember { mutableLongStateOf(0L) }
    var endMs by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(0f) }

    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) {
                        durationMs = duration.coerceAtLeast(0L)
                        if (endMs == 0L) endMs = durationMs
                    }
                }
            })
        }
    }

    DisposableEffect(player) { onDispose { player.release() } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            videoUri = uri
            try { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            player.setMediaItem(MediaItem.fromUri(uri))
            player.prepare()
            player.pause()
            startMs = 0L
            endMs = 0L
        }
    }

    fun exportTrimmed() {
        val source = videoUri ?: return
        if (durationMs <= 0L || endMs <= startMs) {
            Toast.makeText(context, "Choose a valid trim range", Toast.LENGTH_SHORT).show()
            return
        }
        exporting = true
        exportProgress = 0f
        val output = File(context.cacheDir, "frame_export_${System.currentTimeMillis()}.mp4")
        val clippedItem = MediaItem.Builder()
            .setUri(source)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(startMs)
                    .setEndPositionMs(endMs)
                    .build()
            ).build()
        val edited = EditedMediaItem.Builder(clippedItem).build()
        val transformer = Transformer.Builder(context)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: androidx.media3.transformer.Composition, exportResult: ExportResult) {
                    try {
                        val values = ContentValues().apply {
                            put(MediaStore.Video.Media.DISPLAY_NAME, "FrameEditor_${System.currentTimeMillis()}.mp4")
                            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/FrameEditor")
                            put(MediaStore.Video.Media.IS_PENDING, 1)
                        }
                        val resolver = context.contentResolver
                        val destination = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                            ?: error("Could not create gallery file")
                        resolver.openOutputStream(destination)?.use { out ->
                            FileInputStream(output).use { input -> input.copyTo(out) }
                        } ?: error("Could not open gallery output")
                        values.clear()
                        values.put(MediaStore.Video.Media.IS_PENDING, 0)
                        resolver.update(destination, values, null, null)
                        output.delete()
                        Toast.makeText(context, "Export saved to Movies/FrameEditor", Toast.LENGTH_LONG).show()
                    } catch (e: Exception) {
                        Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_LONG).show()
                    } finally { exporting = false }
                }

                override fun onError(
                    composition: androidx.media3.transformer.Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    exporting = false
                    Toast.makeText(context, "Export failed: ${exportException.message}", Toast.LENGTH_LONG).show()
                }
            }).build()
        transformer.start(edited, output.absolutePath)
    }

    Scaffold(
        containerColor = Color(0xFF101116),
        topBar = {
            TopAppBar(
                title = { Text("Frame Video Editor", fontWeight = FontWeight.Bold, color = Color.White) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF171922))
            )
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                Modifier.fillMaxWidth().weight(1f).background(Color(0xFF050609), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (videoUri != null) {
                    AndroidView(
                        factory = { viewContext ->
                            PlayerView(viewContext).apply {
                                this.player = player
                                useController = false
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.FileOpen, null, tint = Color.LightGray, modifier = Modifier.size(42.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("Import a video to start editing", color = Color.LightGray)
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { picker.launch(arrayOf("video/*")) }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.FileOpen, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Import")
                }
                Button(
                    onClick = { if (playing) player.pause() else player.play() },
                    enabled = videoUri != null,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (playing) "Pause" else "Play")
                }
            }

            Text("Timeline & trim", color = Color.White, fontWeight = FontWeight.SemiBold)
            Slider(
                value = if (durationMs > 0) positionMs.toFloat().coerceIn(0f, durationMs.toFloat()) else 0f,
                onValueChange = { positionMs = it.toLong(); player.seekTo(positionMs) },
                valueRange = 0f..(durationMs.coerceAtLeast(1L).toFloat()),
                enabled = videoUri != null && durationMs > 0
            )
            Text("Playhead: ${formatTime(positionMs)} / ${formatTime(durationMs)}", color = Color.LightGray)
            Text("Trim start: ${formatTime(startMs)}", color = Color.White)
            Slider(
                value = startMs.toFloat().coerceIn(0f, durationMs.coerceAtLeast(1L).toFloat()),
                onValueChange = { startMs = it.toLong().coerceAtMost((endMs.takeIf { v -> v > 0 } ?: durationMs) - 1L) },
                valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
                enabled = videoUri != null && durationMs > 1
            )
            Text("Trim end: ${formatTime(if (endMs == 0L) durationMs else endMs)}", color = Color.White)
            Slider(
                value = (endMs.takeIf { it > 0 } ?: durationMs).toFloat().coerceIn(0f, durationMs.coerceAtLeast(1L).toFloat()),
                onValueChange = { endMs = it.toLong().coerceAtLeast(startMs + 1L) },
                valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
                enabled = videoUri != null && durationMs > 1
            )

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { startMs = positionMs }, enabled = videoUri != null, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.ContentCut, null)
                    Spacer(Modifier.width(4.dp))
                    Text("Set start")
                }
                OutlinedButton(onClick = { endMs = positionMs.coerceAtLeast(startMs + 1L) }, enabled = videoUri != null, modifier = Modifier.weight(1f)) {
                    Text("Set end")
                }
            }

            Button(
                onClick = { exportTrimmed() },
                enabled = videoUri != null && !exporting,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.SaveAlt, null)
                Spacer(Modifier.width(8.dp))
                Text(if (exporting) "Exporting…" else "Export MP4")
            }
            if (exporting) LinearProgressIndicator(progress = { exportProgress }, modifier = Modifier.fillMaxWidth())
            Text("Offline editing • No account • No watermark", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun formatTime(ms: Long): String {
    val seconds = (ms.coerceAtLeast(0L) / 1000L)
    return "%d:%02d".format(seconds / 60, seconds % 60)
}
