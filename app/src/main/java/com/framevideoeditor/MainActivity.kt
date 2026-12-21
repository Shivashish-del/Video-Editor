package com.framevideoeditor

import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.Spanned
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.media3.transformer.*
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.Presentation
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.FileInputStream

private data class Clip(val uri: Uri, val startMs: Long = 0L, val endMs: Long = 0L) {
    fun length() = (endMs - startMs).coerceAtLeast(0L)
}

class MainActivity : ComponentActivity() {
    @OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { FrameEditorScreen() }
    }
}

@OptIn(ExperimentalMaterial3Api::class, UnstableApi::class)
@Composable
private fun FrameEditorScreen() {
    val context = LocalContext.current
    var clips by remember { mutableStateOf(listOf<Clip>()) }
    var selected by remember { mutableIntStateOf(0) }
    var musicUri by remember { mutableStateOf<Uri?>(null) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var startMs by remember { mutableLongStateOf(0L) }
    var endMs by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(0f) }
    var exportResolution by remember { mutableIntStateOf(1080) }
    var overlayText by remember { mutableStateOf("") }
    var musicVolume by remember { mutableFloatStateOf(0.8f) }

    val activeClip = clips.getOrNull(selected)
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
    val previewPlayer = player
    DisposableEffect(player) { onDispose { player.release() } }

    fun loadClip(index: Int) {
        val clip = clips.getOrNull(index) ?: return
        selected = index
        player.setMediaItem(MediaItem.fromUri(clip.uri))
        player.prepare()
        player.pause()
        startMs = clip.startMs
        endMs = clip.endMs
        positionMs = clip.startMs
    }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                try { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            }
            val added = uris.map { Clip(it) }
            clips = clips + added
            if (clips.size == added.size) loadClip(0)
            Toast.makeText(context, "${uris.size} clip(s) added", Toast.LENGTH_SHORT).show()
        }
    }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            musicUri = uri
            try { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
        }
    }

    fun saveClipRange() {
        val clip = clips.getOrNull(selected) ?: return
        val end = if (endMs > 0) endMs else durationMs
        if (end <= startMs) {
            Toast.makeText(context, "End must be after start", Toast.LENGTH_SHORT).show()
            return
        }
        clips = clips.toMutableList().also { it[selected] = clip.copy(startMs = startMs, endMs = end) }
    }

    fun splitAtPlayhead() {
        val clip = clips.getOrNull(selected) ?: return
        val end = if (clip.endMs > 0) clip.endMs else durationMs
        if (positionMs <= clip.startMs || positionMs >= end) {
            Toast.makeText(context, "Move playhead inside the selected clip", Toast.LENGTH_SHORT).show()
            return
        }
        val parts = listOf(clip.copy(endMs = positionMs), clip.copy(startMs = positionMs, endMs = end))
        clips = clips.toMutableList().also { it.removeAt(selected); it.addAll(selected, parts) }
        loadClip(selected)
    }

    fun moveClip(from: Int, to: Int) {
        if (to !in clips.indices) return
        clips = clips.toMutableList().also { val item = it.removeAt(from); it.add(to, item) }
        selected = to
        loadClip(to)
    }

    fun exportProject() {
        if (clips.isEmpty() || exporting) return
        saveClipRange()
        val finalClips = clips.map { clip ->
            val mediaBuilder = MediaItem.Builder().setUri(clip.uri)
            if (clip.endMs > clip.startMs) {
                mediaBuilder.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.startMs)
                        .setEndPositionMs(clip.endMs)
                        .build()
                )
            }
            val media = mediaBuilder.build()
            val editedBuilder = EditedMediaItem.Builder(media)
            if (overlayText.isNotBlank()) {
                val text = SpannableString(overlayText)
                text.setSpan(ForegroundColorSpan(android.graphics.Color.WHITE), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                editedBuilder.setEffects(Effects(emptyList(), listOf(OverlayEffect(listOf(TextOverlay.createStaticTextOverlay(text))))))
            }
            editedBuilder.build()
        }
        val videoItems = finalClips.map { item ->
            val builder = EditedMediaItem.Builder(item)
            val effects = mutableListOf<androidx.media3.common.Effect>()
            effects.add(Presentation.createForHeight(exportResolution))
            if (overlayText.isNotBlank()) {
                val text = SpannableString(overlayText)
                text.setSpan(ForegroundColorSpan(android.graphics.Color.WHITE), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                effects.add(OverlayEffect(listOf(TextOverlay.createStaticTextOverlay(text))))
            }
            builder.setEffects(Effects(emptyList(), effects)).build()
        }
        val videoSequence = EditedMediaItemSequence.withAudioAndVideoFrom(videoItems)
        val sequences = mutableListOf(videoSequence)
        musicUri?.let { uri ->
            val mixer = ChannelMixingAudioProcessor()
            mixer.putChannelMixingMatrix(ChannelMixingMatrix(1, 1, floatArrayOf(musicVolume)))
            mixer.putChannelMixingMatrix(ChannelMixingMatrix(2, 2, floatArrayOf(musicVolume, 0f, 0f, musicVolume)))
            val audioItem = EditedMediaItem.Builder(MediaItem.fromUri(uri))
                .setEffects(Effects(listOf(mixer), emptyList()))
                .build()
            sequences.add(EditedMediaItemSequence.withAudioFrom(listOf(audioItem)).buildUpon().setIsLooping(true).build())
        }
        val composition = androidx.media3.transformer.Composition.Builder(sequences).build()
        exporting = true
        exportProgress = 0f
        val output = File(context.cacheDir, "frame_export_${System.currentTimeMillis()}.mp4")
        val transformer = Transformer.Builder(context).addListener(object : Transformer.Listener {
            override fun onCompleted(composition: androidx.media3.transformer.Composition, exportResult: ExportResult) {
                try {
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.DISPLAY_NAME, "FrameEditor_${System.currentTimeMillis()}.mp4")
                        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                        put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/FrameEditor")
                        put(MediaStore.Video.Media.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val destination = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: error("Could not create gallery file")
                    resolver.openOutputStream(destination)?.use { out -> FileInputStream(output).use { it.copyTo(out) } } ?: error("Could not open gallery output")
                    values.clear(); values.put(MediaStore.Video.Media.IS_PENDING, 0)
                    resolver.update(destination, values, null, null)
                    output.delete()
                    Toast.makeText(context, "Export saved to Movies/FrameEditor", Toast.LENGTH_LONG).show()
                } catch (e: Exception) { Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_LONG).show() }
                finally { exporting = false }
            }
            override fun onError(composition: androidx.media3.transformer.Composition, exportResult: ExportResult, exportException: ExportException) {
                exporting = false
                Toast.makeText(context, "Export failed: ${exportException.message}", Toast.LENGTH_LONG).show()
            }
        }).build()
        transformer.start(composition, output.absolutePath)
        val progressHolder = ProgressHolder()
        val handler = Handler(Looper.getMainLooper())
        val pollProgress = object : Runnable {
            override fun run() {
                if (!exporting) return
                if (transformer.getProgress(progressHolder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    exportProgress = (progressHolder.progress / 100f).coerceIn(0f, 1f)
                }
                handler.postDelayed(this, 300)
            }
        }
        handler.post(pollProgress)
    }

    Scaffold(
        containerColor = Color(0xFF101116),
        topBar = { TopAppBar(title = { Text("Frame Video Editor", fontWeight = FontWeight.Bold, color = Color.White) },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF171922))) }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.fillMaxWidth().weight(0.9f).background(Color(0xFF050609), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                if (activeClip != null) AndroidView(factory = { PlayerView(it).apply { player = previewPlayer; useController = false } }, modifier = Modifier.fillMaxSize())
                else Text("Import one or more videos to begin", color = Color.LightGray)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = { videoPicker.launch(arrayOf("video/*")) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.VideoLibrary, null); Text(" Add clips") }
                OutlinedButton(onClick = { if (playing) player.pause() else player.play() }, enabled = activeClip != null, modifier = Modifier.weight(1f)) {
                    Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null); Text(if (playing) " Pause" else " Play")
                }
            }
            Text("Timeline • ${clips.size} clip(s)", color = Color.White, fontWeight = FontWeight.SemiBold)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 108.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(clips) { index, clip ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("${index + 1}. ${clip.uri.lastPathSegment?.takeLast(18) ?: "Video clip"}", color = if (index == selected) Color(0xFF80CBC4) else Color.White, modifier = Modifier.weight(1f))
                        TextButton(onClick = { loadClip(index) }) { Text("Select") }
                        IconButton(onClick = { moveClip(index, index - 1) }, enabled = index > 0) { Icon(Icons.Default.KeyboardArrowUp, "Move up", tint = Color.White) }
                        IconButton(onClick = { moveClip(index, index + 1) }, enabled = index < clips.lastIndex) { Icon(Icons.Default.KeyboardArrowDown, "Move down", tint = Color.White) }
                        IconButton(onClick = { clips = clips.toMutableList().also { it.removeAt(index) }; if (clips.isEmpty()) { selected = 0; player.clearMediaItems() } else loadClip((selected.coerceAtMost(clips.lastIndex))) }) { Icon(Icons.Default.Delete, "Delete clip", tint = Color(0xFFFF8A80)) }
                    }
                }
            }
            Slider(value = if (durationMs > 0) positionMs.toFloat().coerceIn(0f, durationMs.toFloat()) else 0f,
                onValueChange = { positionMs = it.toLong(); player.seekTo(positionMs) },
                valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(), enabled = activeClip != null && durationMs > 0)
            Text("Playhead ${formatTime(positionMs)} / ${formatTime(durationMs)}", color = Color.LightGray)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { startMs = positionMs }, enabled = activeClip != null, modifier = Modifier.weight(1f)) { Text("Set in") }
                OutlinedButton(onClick = { endMs = positionMs }, enabled = activeClip != null, modifier = Modifier.weight(1f)) { Text("Set out") }
                OutlinedButton(onClick = { splitAtPlayhead() }, enabled = activeClip != null, modifier = Modifier.weight(1f)) { Icon(Icons.Default.ContentCut, null); Text(" Split") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Text overlay", color = Color.White, modifier = Modifier.width(104.dp))
                OutlinedTextField(value = overlayText, onValueChange = { overlayText = it }, modifier = Modifier.weight(1f), singleLine = true,
                    placeholder = { Text("Enter title") }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Music", color = Color.White, modifier = Modifier.width(104.dp))
                OutlinedButton(onClick = { musicPicker.launch(arrayOf("audio/*")) }) { Icon(Icons.Default.MusicNote, null); Text(if (musicUri == null) "Choose audio" else "Change audio") }
                if (musicUri != null) IconButton(onClick = { musicUri = null }) { Icon(Icons.Default.Close, "Remove music", tint = Color.White) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Export size", color = Color.White)
                SegmentedButtonRow {
                    SegmentedButton(selected = exportResolution == 720, onClick = { exportResolution = 720 }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("720p") }
                    SegmentedButton(selected = exportResolution == 1080, onClick = { exportResolution = 1080 }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("1080p") }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Music volume", color = Color.White, modifier = Modifier.width(104.dp))
                Slider(value = musicVolume, onValueChange = { musicVolume = it }, modifier = Modifier.weight(1f), enabled = musicUri != null)
                Text("${(musicVolume * 100).toInt()}%", color = Color.White)
            }
            Button(onClick = { exportProject() }, enabled = clips.isNotEmpty() && !exporting, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.SaveAlt, null); Text(if (exporting) " Exporting…" else " Export merged MP4")
            }
            if (exporting) LinearProgressIndicator(progress = { exportProgress }, modifier = Modifier.fillMaxWidth())
            Text("Offline editing • No account • No watermark", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun formatTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1000L
    return "%d:%02d".format(seconds / 60, seconds % 60)
}
