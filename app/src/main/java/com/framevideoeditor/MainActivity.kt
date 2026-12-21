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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
        durationMs = 0L
        positionMs = clip.startMs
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
        val projectClips = clips.mapIndexed { index, clip ->
            if (index == selected) clip.copy(startMs = startMs, endMs = endMs.takeIf { it > 0L } ?: durationMs)
            else clip
        }
        val finalClips = projectClips.map { clip ->
            val mediaBuilder = MediaItem.Builder().setUri(clip.uri)
            if (clip.endMs > clip.startMs) {
                mediaBuilder.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.startMs)
                        .setEndPositionMs(clip.endMs)
                        .build()
                )
            }
            mediaBuilder.build()
        }
        val videoItems = finalClips.map { media ->
            val builder = EditedMediaItem.Builder(media)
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
            for (channels in 1..6) {
                val coefficients = FloatArray(channels * channels)
                for (channel in 0 until channels) coefficients[channel * channels + channel] = musicVolume
                mixer.putChannelMixingMatrix(ChannelMixingMatrix(channels, channels, coefficients))
            }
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
        containerColor = Color(0xFF08090D),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Frame", color = Color.White, fontWeight = FontWeight.Bold)
                        Text("Video project", color = Color(0xFF9295A1), style = MaterialTheme.typography.labelSmall)
                    }
                },
                actions = {
                    IconButton(onClick = { }) { Icon(Icons.Default.Undo, "Undo", tint = Color.White) }
                    IconButton(onClick = { }) { Icon(Icons.Default.Redo, "Redo", tint = Color.White) }
                    Button(
                        onClick = { exportProject() },
                        enabled = clips.isNotEmpty() && !exporting,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        modifier = Modifier.padding(end = 10.dp)
                    ) { Text(if (exporting) "Exporting" else "Export") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF11131A))
            )
        },
        bottomBar = {
            Surface(color = Color(0xFF11131A), tonalElevation = 8.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    @Composable fun Tool(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, action: () -> Unit, enabled: Boolean = true) {
                        TextButton(onClick = action, enabled = enabled) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(icon, null, tint = if (enabled) Color.White else Color.Gray)
                                Text(label, color = if (enabled) Color.White else Color.Gray, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    Tool(Icons.Default.VideoLibrary, "Media", { videoPicker.launch(arrayOf("video/*")) })
                    Tool(Icons.Default.ContentCut, "Split", { splitAtPlayhead() }, activeClip != null)
                    Tool(Icons.Default.MusicNote, "Audio", { musicPicker.launch(arrayOf("audio/*")) })
                    Tool(Icons.Default.TextFields, "Text", { }, activeClip != null)
                    Tool(Icons.Default.Tune, "Adjust", { }, activeClip != null)
                }
            }
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Preview stage
            Box(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(238.dp)
                    .background(Color(0xFF020307), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (activeClip != null) {
                    AndroidView(
                        factory = { PlayerView(it).apply { setPlayer(previewPlayer); useController = false } },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Movie, null, tint = Color(0xFF656A78), modifier = Modifier.size(42.dp))
                        Text("Your preview appears here", color = Color(0xFF9295A1))
                        Button(onClick = { videoPicker.launch(arrayOf("video/*")) }) { Text("Add video") }
                    }
                }
            }
            // Playback and time ruler
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(formatTime(positionMs) + " / " + formatTime(durationMs), color = Color(0xFFB8BBC5), style = MaterialTheme.typography.labelMedium)
                IconButton(onClick = { if (playing) player.pause() else player.play() }, enabled = activeClip != null) {
                    Icon(if (playing) Icons.Default.PauseCircleFilled else Icons.Default.PlayCircleFilled, null, tint = Color.White, modifier = Modifier.size(34.dp))
                }
                Text("9:16", color = Color(0xFF9295A1), style = MaterialTheme.typography.labelSmall)
            }
            // Timeline
            Column(
                Modifier.fillMaxWidth().background(Color(0xFF11131A)).padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("TIMELINE", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                    Text("${clips.size} clips", color = Color(0xFF9295A1), style = MaterialTheme.typography.labelSmall)
                }
                if (clips.isEmpty()) {
                    Text("Import videos to start editing", color = Color(0xFF9295A1), modifier = Modifier.padding(horizontal = 14.dp))
                } else {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        clips.forEachIndexed { index, clip ->
                            Surface(
                                onClick = { loadClip(index) },
                                color = if (index == selected) Color(0xFF254F50) else Color(0xFF252833),
                                shape = RoundedCornerShape(8.dp),
                                border = if (index == selected) androidx.compose.foundation.BorderStroke(2.dp, Color(0xFF55D6C2)) else null
                            ) {
                                Column(Modifier.width(116.dp).padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Movie, null, tint = Color(0xFFB7C5C8), modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("Clip ${index + 1}", color = Color.White, fontWeight = FontWeight.SemiBold)
                                    }
                                    Text(formatTime(clip.length().takeIf { it > 0 } ?: 0L), color = Color(0xFFB8BBC5), style = MaterialTheme.typography.labelSmall)
                                    Row {
                                        IconButton(onClick = { moveClip(index, index - 1) }, enabled = index > 0, modifier = Modifier.size(28.dp)) {
                                            Icon(Icons.Default.ChevronLeft, "Move earlier", tint = Color.White)
                                        }
                                        IconButton(onClick = { moveClip(index, index + 1) }, enabled = index < clips.lastIndex, modifier = Modifier.size(28.dp)) {
                                            Icon(Icons.Default.ChevronRight, "Move later", tint = Color.White)
                                        }
                                        IconButton(
                                            onClick = {
                                                clips = clips.toMutableList().also { it.removeAt(index) }
                                                if (clips.isEmpty()) { selected = 0; player.clearMediaItems() }
                                                else loadClip(selected.coerceAtMost(clips.lastIndex))
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) { Icon(Icons.Default.Delete, "Delete clip", tint = Color(0xFFFF8A80)) }
                                    }
                                }
                            }
                        }
                    }
                }
                Slider(
                    value = if (durationMs > 0) positionMs.toFloat().coerceIn(0f, durationMs.toFloat()) else 0f,
                    onValueChange = { positionMs = it.toLong(); player.seekTo(positionMs) },
                    valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
                    enabled = activeClip != null && durationMs > 0,
                    modifier = Modifier.padding(horizontal = 10.dp)
                )
                Text("PLAYHEAD  ${formatTime(positionMs)}", color = Color(0xFF9295A1), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 14.dp))
            }
            // Editing inspector
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Clip controls", color = Color.White, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { startMs = positionMs }, enabled = activeClip != null, modifier = Modifier.weight(1f)) { Text("Set start") }
                    OutlinedButton(onClick = { endMs = positionMs }, enabled = activeClip != null, modifier = Modifier.weight(1f)) { Text("Set end") }
                    OutlinedButton(onClick = { splitAtPlayhead() }, enabled = activeClip != null, modifier = Modifier.weight(1f)) { Icon(Icons.Default.ContentCut, null); Text("Split") }
                }
                Text("Text overlay", color = Color.White, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = overlayText, onValueChange = { overlayText = it },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("Add text to your video") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Background music", color = Color.White, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { musicPicker.launch(arrayOf("audio/*")) }) { Text(if (musicUri == null) "Choose" else "Change") }
                    if (musicUri != null) IconButton(onClick = { musicUri = null }) { Icon(Icons.Default.Close, "Remove music", tint = Color.White) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Volume", color = Color(0xFFB8BBC5), modifier = Modifier.width(70.dp))
                    Slider(value = musicVolume, onValueChange = { musicVolume = it }, modifier = Modifier.weight(1f), enabled = musicUri != null)
                    Text("${(musicVolume * 100).toInt()}%", color = Color.White)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Resolution", color = Color.White)
                    SingleChoiceSegmentedButtonRow {
                        SegmentedButton(selected = exportResolution == 720, onClick = { exportResolution = 720 }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("720p") }
                        SegmentedButton(selected = exportResolution == 1080, onClick = { exportResolution = 1080 }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("1080p") }
                    }
                }
                if (exporting) {
                    LinearProgressIndicator(progress = { exportProgress }, modifier = Modifier.fillMaxWidth())
                    Text("Rendering video… ${(exportProgress * 100).toInt()}%", color = Color(0xFFB8BBC5))
                }
                Text("Offline editing • No account • No watermark", color = Color(0xFF777B88), style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1000L
    return "%d:%02d".format(seconds / 60, seconds % 60)
}
