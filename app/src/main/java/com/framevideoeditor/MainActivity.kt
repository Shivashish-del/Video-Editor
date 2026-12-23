package com.framevideoeditor

import android.content.ContentValues
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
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
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.roundToInt
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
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
import androidx.media3.common.OverlaySettings
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.RgbFilter
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.FileInputStream
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class StickerTransform(val x: Float = 0f, val y: Float = 0f, val scale: Float = 1f, val rotation: Float = 0f, val opacity: Float = 1f)

private fun perspectiveScale(z: Float): Float = (1f / (1f - z.coerceIn(-0.8f, 0.8f) * 0.65f)).coerceIn(0.55f, 2.8f)

internal data class SpeedPoint(val progress: Float, val speed: Float)

internal data class Clip(
    val uri: Uri,
    val startMs: Long = 0L,
    val endMs: Long = 0L,
    val speed: Float = 1f,
    val speedPoints: List<SpeedPoint> = emptyList(),
    val captions: List<CaptionCue> = emptyList(),
    val join: TransitionJoin = TransitionJoin()
) {
    fun length() = (endMs - startMs).coerceAtLeast(0L)
    fun speedAt(progress: Float): Float {
        if (speedPoints.isEmpty()) return speed
        val p = progress.coerceIn(0f, 1f)
        val points = speedPoints.sortedBy { it.progress }
        if (p <= points.first().progress) return points.first().speed
        if (p >= points.last().progress) return points.last().speed
        val right = points.indexOfFirst { it.progress >= p }.coerceAtLeast(1)
        val a = points[right - 1]
        val b = points[right]
        val t = ((p - a.progress) / (b.progress - a.progress).coerceAtLeast(0.0001f))
        return a.speed + (b.speed - a.speed) * t
    }
}

internal data class EditorSnapshot(
    val clips: List<Clip>,
    val selected: Int,
    val startMs: Long,
    val endMs: Long,
    val overlayText: String,
    val stickerUris: List<Uri>,
    val stickerTransforms: List<StickerTransform>,
    val selectedStickerIndex: Int,
    val musicUri: Uri?,
    val musicVolume: Float,
    val exportResolution: Int,
    val rotationDegrees: Int,
    val removeOriginalAudio: Boolean,
    val filterPreset: String,
    val overlayX: Float,
    val overlayY: Float,
    val nullCreated: Boolean,
    val nullX: Float,
    val nullY: Float,
    val nullZ: Float,
    val nullRotationZ: Float,
    val nullRotationX: Float,
    val nullRotationY: Float,
    val stickerX: Float,
    val stickerY: Float,
    val stickerScale: Float,
    val stickerRotation: Float,
    val effectKeyframes: List<EffectKeyframe>,
    val canvasRatio: CanvasRatio = CanvasRatio.Source,
    val blurAmount: Float = 0f,
    val vignetteAmount: Float = 0f,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val finishStrengths: Map<FinishEffect, Float> = emptyMap()
)

@Composable
private fun TimelineClipCard(clip: Clip, index: Int, selected: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val thumbnail = remember(clip.uri) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, clip.uri)
            retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.asImageBitmap()
        } catch (_: Exception) { null }
        finally { try { retriever.release() } catch (_: Exception) { } }
    }
    Surface(onClick = onClick, modifier = Modifier.width(136.dp).height(66.dp),
        color = if (selected) Color(0xFF245B54) else Color(0xFF30333D),
        shape = RoundedCornerShape(6.dp),
        border = androidx.compose.foundation.BorderStroke(if (selected) 2.dp else 1.dp, if (selected) Color(0xFF42E5CF) else Color(0xFF454955))) {
        Box(Modifier.fillMaxSize()) {
            if (thumbnail != null) Image(bitmap = thumbnail, contentDescription = "Clip thumbnail", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Box(Modifier.fillMaxSize().background(Color(0xFF252832)), contentAlignment = Alignment.Center) { Icon(Icons.Default.Videocam, null, tint = Color(0xFF777B88), modifier = Modifier.size(24.dp)) }
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0xCC08090D)).padding(horizontal = 6.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Clip ${index + 1}", color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                    Text(formatTime(clip.length()), color = Color(0xFFE4E6EB), style = MaterialTheme.typography.labelSmall)
                }
            }
            if (selected) Icon(Icons.Default.CheckCircle, "Selected clip", tint = Color(0xFF42E5CF), modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(16.dp))
        }
    }
}
class MainActivity : ComponentActivity() {
    @OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { EditorTheme { EditorRoot() } }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, UnstableApi::class)
@Composable
fun FrameEditorScreen(project: SavedProject, store: ProjectStore, onBack: () -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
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
    var canvasRatio by remember { mutableStateOf(CanvasRatio.Source) }
    var sourceAspect by remember { mutableFloatStateOf(9f / 16f) }
    var blurAmount by remember { mutableFloatStateOf(0f) }
    var vignetteAmount by remember { mutableFloatStateOf(0f) }
    var finishStrengths by remember { mutableStateOf(emptyMap<FinishEffect, Float>()) }
    var brightness by remember { mutableFloatStateOf(0f) }
    var contrast by remember { mutableFloatStateOf(1f) }
    var saturation by remember { mutableFloatStateOf(1f) }
    var showExport by remember { mutableStateOf(false) }
    var savedExport by remember { mutableStateOf<Uri?>(null) }
    var exportError by remember { mutableStateOf<String?>(null) }
    var overlayText by remember { mutableStateOf("") }
    var stickerUris by remember { mutableStateOf(listOf<Uri>()) }
    var stickerTransforms by remember { mutableStateOf(listOf<StickerTransform>()) }
    var selectedStickerIndex by remember { mutableIntStateOf(0) }
    val selectedSticker = stickerTransforms.getOrNull(selectedStickerIndex) ?: StickerTransform()
    var musicVolume by remember { mutableFloatStateOf(0.8f) }
    var rotationDegrees by remember { mutableIntStateOf(0) }
    var removeOriginalAudio by remember { mutableStateOf(false) }
    var filterPreset by remember { mutableStateOf("None") }
    var overlayX by remember { mutableFloatStateOf(0f) }
    var overlayY by remember { mutableFloatStateOf(0f) }
    var nullCreated by remember { mutableStateOf(false) }
    var nullX by remember { mutableFloatStateOf(0f) }
    var nullY by remember { mutableFloatStateOf(0f) }
    var nullZ by remember { mutableFloatStateOf(0f) }
    var nullRotationZ by remember { mutableFloatStateOf(0f) }
    var nullRotationX by remember { mutableFloatStateOf(0f) }
    var nullRotationY by remember { mutableFloatStateOf(0f) }
    var stickerX by remember { mutableFloatStateOf(0f) }
    var stickerY by remember { mutableFloatStateOf(0f) }
    var stickerScale by remember { mutableFloatStateOf(1f) }
    var stickerRotation by remember { mutableFloatStateOf(0f) }
    var effectKeyframes by remember { mutableStateOf(listOf<EffectKeyframe>()) }
    val undoHistory = remember { mutableStateListOf<EditorSnapshot>() }
    val redoHistory = remember { mutableStateListOf<EditorSnapshot>() }

    fun currentSnapshot() = EditorSnapshot(clips.toList(), selected, startMs, endMs, overlayText, stickerUris.toList(), stickerTransforms.toList(), selectedStickerIndex, musicUri, musicVolume, exportResolution, rotationDegrees, removeOriginalAudio, filterPreset, overlayX, overlayY, nullCreated, nullX, nullY, nullZ, nullRotationZ, nullRotationX, nullRotationY, stickerX, stickerY, stickerScale, stickerRotation, effectKeyframes.toList(), canvasRatio, blurAmount, vignetteAmount, brightness, contrast, saturation, finishStrengths)
    fun rememberEdit() {
        undoHistory.add(currentSnapshot())
        if (undoHistory.size > 50) undoHistory.removeAt(0)
        redoHistory.clear()
    }
    val activeClip = clips.getOrNull(selected)
    val activeCaption = activeClip?.captions?.firstOrNull {
        positionMs >= startMs && positionMs < endMs && positionMs >= it.startMs && positionMs < it.endMs
    }
    fun changeCaptions(update: (List<CaptionCue>) -> List<CaptionCue>) {
        val clip = clips.getOrNull(selected) ?: return
        rememberEdit()
        clips = clips.toMutableList().also {
            it[selected] = clip.copy(captions = update(clip.captions).sortedBy { cue -> cue.startMs })
        }
    }
    val effectProgress = ((positionMs - startMs).toFloat() / ((endMs.takeIf { it > startMs } ?: durationMs) - startMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
    val animatedEffect = interpolateEffect(effectKeyframes, effectProgress)
    fun addTextKeyframe() {
        rememberEdit()
        val point = animatedEffect.copy(progress = effectProgress)
        val positioned = if (effectKeyframes.isEmpty()) point.copy(x = overlayX, y = overlayY) else point
        effectKeyframes = (effectKeyframes.filterNot { kotlin.math.abs(it.progress - effectProgress) < 0.015f } + positioned).sortedBy { it.progress }
    }
    fun applyTextMotion(preset: TextMotion, portion: Float, strength: Float, easing: MotionEasing) {
        if (overlayText.isBlank()) return
        rememberEdit()
        effectKeyframes = preset.keyframes(overlayX, overlayY, portion, strength, easing)
    }
    val previewFinish = remember { FinishEffects() }
    val previewTransitions = remember { TransitionRenderer() }
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            setVideoEffects(listOf(previewFinish) + previewTransitions.effects)
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) {
                    if (size.width > 0 && size.height > 0) {
                        sourceAspect = (size.width * size.pixelWidthHeightRatio / size.height).coerceIn(0.2f, 5f)
                    }
                }
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) {
                        durationMs = duration.coerceAtLeast(0L)
                        if (endMs == 0L && durationMs > 0) {
                            endMs = durationMs
                            val current = clips.getOrNull(selected)
                            if (current != null && current.endMs == 0L) {
                                clips = clips.toMutableList().also { it[selected] = current.copy(endMs = durationMs) }
                            }
                        }
                    }
                }
            })
        }
    }
    val previewPlayer = player
    SideEffect {
        previewTransitions.windows = if (activeClip == null) ClipTransitionWindows(null, null)
        else clips.transitionWindows(selected) { (activeClip.startMs + it) * 1_000 }
    }
    LaunchedEffect(finishStrengths) {
        if (previewFinish.strengths == finishStrengths) return@LaunchedEffect
        previewFinish.strengths = finishStrengths
        // Request a fresh decoded frame once the slider settles on a paused preview.
        if (!player.playWhenReady && player.playbackState == Player.STATE_READY) {
            delay(120)
            if (!player.playWhenReady && player.playbackState == Player.STATE_READY) {
                val current = player.currentPosition
                player.seekTo(current xor 1L)
            }
        }
    }
    LaunchedEffect(player, playing, activeClip, durationMs) {
        while (playing && activeClip != null) {
            val clip = activeClip
            val clipDuration = (clip.endMs.takeIf { it > clip.startMs } ?: durationMs).coerceAtLeast(1L)
            val progress = ((player.currentPosition - clip.startMs).toFloat() / (clipDuration - clip.startMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
            player.setPlaybackSpeed(clip.speedAt(progress))
            positionMs = player.currentPosition
            delay(80)
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }

    fun restoreSnapshot(snapshot: EditorSnapshot) {
        clips = snapshot.clips
        selected = snapshot.selected.coerceIn(0, (snapshot.clips.size - 1).coerceAtLeast(0))
        startMs = snapshot.startMs
        endMs = snapshot.endMs
        durationMs = 0L
        positionMs = startMs
        overlayText = snapshot.overlayText
        stickerUris = snapshot.stickerUris
        stickerTransforms = snapshot.stickerTransforms
        selectedStickerIndex = snapshot.selectedStickerIndex.coerceAtLeast(0)
        musicUri = snapshot.musicUri
        musicVolume = snapshot.musicVolume
        exportResolution = snapshot.exportResolution
        canvasRatio = snapshot.canvasRatio
        blurAmount = snapshot.blurAmount
        vignetteAmount = snapshot.vignetteAmount
        finishStrengths = snapshot.finishStrengths
        brightness = snapshot.brightness
        contrast = snapshot.contrast
        saturation = snapshot.saturation
        rotationDegrees = snapshot.rotationDegrees
        removeOriginalAudio = snapshot.removeOriginalAudio
        filterPreset = snapshot.filterPreset
        overlayX = snapshot.overlayX
        overlayY = snapshot.overlayY
        nullCreated = snapshot.nullCreated
        nullX = snapshot.nullX
        nullY = snapshot.nullY
        nullZ = snapshot.nullZ
        nullRotationZ = snapshot.nullRotationZ
        nullRotationX = snapshot.nullRotationX
        nullRotationY = snapshot.nullRotationY
        stickerX = snapshot.stickerX
        stickerY = snapshot.stickerY
        stickerScale = snapshot.stickerScale
        stickerRotation = snapshot.stickerRotation
        effectKeyframes = snapshot.effectKeyframes
        player.setPlaybackSpeed(clips.getOrNull(selected)?.speed ?: 1f)
        val clip = clips.getOrNull(selected)
        if (clip == null) {
            player.clearMediaItems()
        } else {
            player.setMediaItem(MediaItem.fromUri(clip.uri))
            player.prepare()
            player.seekTo(startMs)
            player.pause()
        }
    }

    val baseline = remember { mutableStateOf<EditorSnapshot?>(null) }
    LaunchedEffect(project.id) {
        store.readEdit(project.id)?.let(::restoreSnapshot)
        baseline.value = currentSnapshot()
        snapshotFlow { currentSnapshot() }.collect { snapshot ->
            if (snapshot != baseline.value) {
                store.saveEdit(project.id, snapshot)
                baseline.value = snapshot
            }
        }
    }
    DisposableEffect(project.id) {
        onDispose {
            val lastSaved = baseline.value
            if (lastSaved != null) {
                val snapshot = currentSnapshot()
                if (snapshot != lastSaved) store.saveEdit(project.id, snapshot)
            }
        }
    }

    fun loadClip(index: Int, fromMs: Long? = null, autoplay: Boolean = false) {
        val clip = clips.getOrNull(index) ?: return
        selected = index
        durationMs = 0L
        positionMs = fromMs ?: clip.startMs
        player.setMediaItem(MediaItem.fromUri(clip.uri), positionMs)
        player.prepare()
        player.setPlaybackSpeed(clip.speed)
        player.playWhenReady = autoplay
        startMs = clip.startMs
        endMs = clip.endMs
    }

    LaunchedEffect(player, selected, activeClip) {
        val clip = activeClip ?: return@LaunchedEffect
        // Follow the project sequence during playback, including an explicitly trimmed clip end.
        while (true) {
            if (player.playWhenReady && (player.playbackState == Player.STATE_ENDED ||
                    (player.isPlaying && clip.endMs > clip.startMs && player.currentPosition >= clip.endMs))) {
                if (selected < clips.lastIndex) {
                    loadClip(selected + 1, autoplay = true)
                    break
                } else {
                    player.pause()
                    positionMs = player.currentPosition.coerceAtMost(clip.endMs.takeIf { it > 0 } ?: Long.MAX_VALUE)
                }
            }
            delay(20)
        }
    }
    val unknownLengths = clips.filter { it.endMs == 0L }.map { it.uri }.distinct()
    LaunchedEffect(unknownLengths) {
        if (unknownLengths.isEmpty()) return@LaunchedEffect
        val lengths = withContext(Dispatchers.IO) {
            unknownLengths.associateWith { uri ->
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                } catch (_: Exception) { 0L } finally { runCatching { retriever.release() } }
            }
        }
        clips = clips.map { clip ->
            val length = lengths[clip.uri] ?: 0L
            if (clip.endMs == 0L && length > clip.startMs) clip.copy(endMs = length) else clip
        }
    }

    var mediaPicker by remember { mutableStateOf<String?>(null) }
    fun addVideos(uris: List<Uri>) {
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                try { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            }
            val added = uris.map { Clip(it) }
            rememberEdit()
            clips = clips + added
            if (clips.size == added.size) loadClip(0)
            Toast.makeText(context, "${uris.size} clip(s) added", Toast.LENGTH_SHORT).show()
        }
    }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            rememberEdit()
            musicUri = uri
            try { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
        }
    }

    fun addStickers(uris: List<Uri>) {
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                try { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            }
            rememberEdit()
            stickerUris = stickerUris + uris
            stickerTransforms = stickerTransforms + uris.map { StickerTransform() }
            selectedStickerIndex = stickerUris.lastIndex
            Toast.makeText(context, "${uris.size} image layer(s) added", Toast.LENGTH_SHORT).show()
        }
    }

    fun saveClipRange(newStart: Long = startMs, newEnd: Long = if (endMs > 0) endMs else durationMs) {
        val clip = clips.getOrNull(selected) ?: return
        val sourceEnd = if (durationMs > 0) durationMs else newEnd
        if (newStart < 0L || newEnd <= newStart || newEnd > sourceEnd) {
            Toast.makeText(context, "Choose a valid range inside the clip", Toast.LENGTH_SHORT).show()
            return
        }
        rememberEdit()
        startMs = newStart
        endMs = newEnd
        positionMs = newStart
        clips = clips.toMutableList().also { it[selected] = clip.copy(startMs = newStart, endMs = newEnd) }
        player.seekTo(newStart)
        Toast.makeText(context, "Trim applied", Toast.LENGTH_SHORT).show()
    }

    fun splitAtPlayhead() {
        val clip = clips.getOrNull(selected) ?: return
        val end = if (clip.endMs > 0) clip.endMs else durationMs
        if (positionMs <= clip.startMs || positionMs >= end) {
            Toast.makeText(context, "Move playhead inside the selected clip", Toast.LENGTH_SHORT).show()
            return
        }
        val parts = listOf(
            clip.copy(endMs = positionMs, join = TransitionJoin()),
            clip.copy(startMs = positionMs, endMs = end)
        )
        rememberEdit()
        clips = clips.toMutableList().also { it.removeAt(selected); it.addAll(selected, parts) }
        loadClip(selected)
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun moveClip(from: Int, to: Int) {
        if (to !in clips.indices) return
        rememberEdit()
        clips = clips.toMutableList().also { val item = it.removeAt(from); it.add(to, item) }
        selected = to
        loadClip(to)
    }

    fun exportProject(bitrate: Int, fps: Int?, codec: String) {
        if (clips.isEmpty() || exporting) return
        if (android.os.Build.VERSION.SDK_INT < 29) {
            exportError = "Saving to the gallery requires Android 10 or later."
            return
        }
        exportError = null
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
        val videoItems = finalClips.mapIndexed { index, media ->
            val clip = projectClips[index]
            val sourceDurationUs = ((clip.endMs - clip.startMs).coerceAtLeast(1L)) * 1000L
            val speedProvider = object : androidx.media3.common.audio.SpeedProvider {
                override fun getSpeed(timeUs: Long): Float = clip.speedAt((timeUs.toFloat() / sourceDurationUs.toFloat()).coerceIn(0f, 1f))
                override fun getNextSpeedChangeTimeUs(timeUs: Long): Long {
                    return clip.speedPoints.asSequence()
                        .map { (it.progress * sourceDurationUs).toLong() }
                        .filter { it > timeUs }.minOrNull() ?: C.TIME_UNSET
                }
            }
            val builder = EditedMediaItem.Builder(media)
                .setRemoveAudio(removeOriginalAudio)
                .setSpeed(speedProvider)
            val effects = mutableListOf<androidx.media3.common.Effect>()
            if (rotationDegrees != 0) {
                effects.add(ScaleAndRotateTransformation.Builder().setRotationDegrees(rotationDegrees.toFloat()).build())
            }
            canvasRatio.aspect?.let { aspect ->
                effects.add(Presentation.createForAspectRatio(aspect, Presentation.LAYOUT_SCALE_TO_FIT))
            }
            effects.add(Presentation.createForHeight(exportResolution))
            if (finishStrengths.isNotEmpty()) effects.add(FinishEffects(finishStrengths))
            if (blurAmount > 0f) effects.add(androidx.media3.effect.GaussianBlur(blurAmount * 18f + 0.5f))
            if (brightness != 0f || contrast != 1f || saturation != 1f) {
                effects.add(androidx.media3.effect.RgbMatrix { _, _ -> colorAdjustMatrix(brightness * 255f, contrast, saturation) })
            }
            fps?.let { effects.add(androidx.media3.effect.FrameDropEffect.createDefaultFrameDropEffect(it.toFloat())) }
            when (filterPreset) {
                "B&W" -> effects.add(RgbFilter.createGrayscaleFilter())
                "Negative" -> effects.add(RgbFilter.createInvertedFilter())
                "Sepia" -> {
                    val sepiaMatrix = floatArrayOf(
                        0.393f, 0.349f, 0.272f, 0f,
                        0.769f, 0.686f, 0.534f, 0f,
                        0.189f, 0.168f, 0.131f, 0f,
                        0f, 0f, 0f, 1f
                    )
                    effects.add(androidx.media3.effect.RgbMatrix { _, _ -> sepiaMatrix })
                }
            }
            val windows = projectClips.transitionWindows(index) { offset ->
                androidx.media3.common.util.SpeedProviderUtil.getDurationAfterSpeedProviderApplied(speedProvider, offset * 1_000)
            }
            if (windows.incoming != null || windows.outgoing != null) effects.addAll(TransitionRenderer(windows).effects)
            val visualOverlays = mutableListOf<androidx.media3.effect.TextureOverlay>()
            stickerUris.forEachIndexed { layerIndex, stickerUri ->
                val transform = stickerTransforms.getOrNull(layerIndex) ?: StickerTransform()
                try {
                    val bitmap = context.contentResolver.openInputStream(stickerUri)?.use { BitmapFactory.decodeStream(it) }
                    if (bitmap != null) {
                        val settings = androidx.media3.effect.StaticOverlaySettings.Builder()
                            .setBackgroundFrameAnchor((transform.x + if (nullCreated) nullX else 0f).coerceIn(-0.9f, 0.9f), (transform.y + if (nullCreated) nullY else 0f).coerceIn(-0.9f, 0.9f))
                            .setScale((0.38f * transform.scale * (if (nullCreated) perspectiveScale(nullZ) else 1f)).coerceIn(0.08f, 0.9f), (0.38f * transform.scale * (if (nullCreated) perspectiveScale(nullZ) else 1f)).coerceIn(0.08f, 0.9f))
                            .setRotationDegrees(transform.rotation + if (nullCreated) nullRotationZ else 0f)
                            .setAlphaScale(transform.opacity)
                            .build()
                        visualOverlays.add(BitmapOverlay.createStaticBitmapOverlay(bitmap, settings))
                    }
                } catch (_: Exception) { }
            }
            if (vignetteAmount > 0f) {
                val bitmap = vignetteBitmap(vignetteAmount)
                val settings = androidx.media3.effect.StaticOverlaySettings.Builder()
                    .setBackgroundFrameAnchor(0f, 0f).setScale(1f, 1f).build()
                visualOverlays.add(BitmapOverlay.createStaticBitmapOverlay(bitmap, settings))
            }
            if (overlayText.isNotBlank()) {
                val text = SpannableString(overlayText)
                text.setSpan(ForegroundColorSpan(android.graphics.Color.WHITE), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                val textOverlay = object : TextOverlay() {
                    override fun getText(presentationTimeUs: Long): SpannableString = text
                    override fun getOverlaySettings(presentationTimeUs: Long): androidx.media3.common.OverlaySettings {
                        val progress = (presentationTimeUs.toFloat() / sourceDurationUs.toFloat()).coerceIn(0f, 1f)
                        val key = if (effectKeyframes.isEmpty()) EffectKeyframe(progress, overlayX, overlayY, 1f, 0f)
                            else interpolateEffect(effectKeyframes, progress)
                        val scale = (key.scale * (if (nullCreated) perspectiveScale(nullZ) else 1f)).coerceIn(0.2f, 2.8f)
                        return androidx.media3.effect.StaticOverlaySettings.Builder()
                            .setBackgroundFrameAnchor((key.x + if (nullCreated) nullX else 0f).coerceIn(-0.9f, 0.9f), (key.y + if (nullCreated) nullY else 0f).coerceIn(-0.9f, 0.9f))
                            .setRotationDegrees(key.rotation + if (nullCreated) nullRotationZ else 0f)
                            .setScale(scale, scale)
                            .setAlphaScale(key.opacity)
                            .build()
                    }
                }
                visualOverlays.add(textOverlay)
            }
            clip.captionOverlay(speedProvider)?.let(visualOverlays::add)
            if (visualOverlays.isNotEmpty()) effects.add(OverlayEffect(visualOverlays))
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
        val encoder = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
            .build()
        val transformer = Transformer.Builder(context).setEncoderFactory(encoder).setVideoMimeType(codec).addListener(object : Transformer.Listener {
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
                    try {
                        resolver.openOutputStream(destination)?.use { out -> FileInputStream(output).use { it.copyTo(out) } } ?: error("Could not open gallery output")
                        values.clear()
                        values.put(MediaStore.Video.Media.IS_PENDING, 0)
                        check(resolver.update(destination, values, null, null) > 0) { "Could not publish gallery video" }
                        savedExport = destination
                    } catch (e: Exception) {
                        runCatching { resolver.delete(destination, null, null) }
                        throw e
                    }
                } catch (e: Exception) { exportError = "Save failed: ${e.message}" }
                finally { output.delete(); exporting = false }
            }
            override fun onError(composition: androidx.media3.transformer.Composition, exportResult: ExportResult, exportException: ExportException) {
                exporting = false
                output.delete()
                exportError = "Export failed: ${exportException.message}"
            }
        }).build()
        try {
            transformer.start(composition, output.absolutePath)
        } catch (e: RuntimeException) {
            output.delete()
            exporting = false
            exportError = "Export failed: ${e.message}"
            return
        }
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

    var activeTool by remember { mutableStateOf("Media") }
    var joinIndex by remember { mutableIntStateOf(0) }
    var subtitleStatus by remember { mutableStateOf<String?>(null) }
    var subtitleBusy by remember { mutableStateOf(false) }
    var subtitleProgress by remember { mutableFloatStateOf(0f) }
    var subtitleJob by remember { mutableStateOf<Job?>(null) }
    val editorView = LocalView.current
    DisposableEffect(editorView, subtitleBusy) {
        val keepOn = subtitleBusy
        val wasOn = editorView.keepScreenOn
        if (keepOn) editorView.keepScreenOn = true
        onDispose { if (keepOn) editorView.keepScreenOn = wasOn }
    }
    val editorScope = rememberCoroutineScope()
    fun transcribeSelectedClip() {
        if (android.os.Build.VERSION.SDK_INT < 34 || subtitleBusy) return
        val index = selected
        val clip = clips.getOrNull(index) ?: return
        subtitleBusy = true
        subtitleProgress = 0f
        subtitleStatus = "Transcribing clip audio…"
        subtitleJob = editorScope.launch {
            try {
                val generated = generateSubtitles(context, clip) { done, total ->
                    subtitleProgress = done.toFloat() / total
                    subtitleStatus = if (done == total) "Preparing captions…"
                    else "Transcribing section ${done + 1} of $total"
                }
                if (clips.getOrNull(index) !== clip) {
                    subtitleStatus = "The clip changed. Generate subtitles again for the new edit."
                } else {
                    val newCues = generated.filter { cue ->
                        clip.captions.none { it.startMs < cue.endMs && it.endMs > cue.startMs }
                    }
                    if (newCues.isNotEmpty()) {
                        rememberEdit()
                        clips = clips.toMutableList().also {
                            it[index] = clip.copy(captions = (clip.captions + newCues).sortedBy { cue -> cue.startMs })
                        }
                    }
                    subtitleStatus = when {
                        generated.isEmpty() -> "No timed speech was recognized."
                        newCues.isEmpty() -> "Existing captions already cover the recognized speech."
                        else -> "Added ${newCues.size} subtitles. Review them below."
                    }
                }
            } catch (cancelled: CancellationException) {
                subtitleStatus = "Subtitle generation canceled."
                throw cancelled
            } catch (error: Exception) {
                subtitleStatus = error.message ?: "Could not generate subtitles for this clip."
            } finally {
                subtitleBusy = false
            }
        }
    }
    val speechPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) transcribeSelectedClip()
        else subtitleStatus = "Android requires audio permission for speech recognition."
    }
    var showAddTrack by remember { mutableStateOf(false) }
    val toolPanel = remember { BringIntoViewRequester() }
    LaunchedEffect(activeTool) {
        if (activeTool != "Media") toolPanel.bringIntoView()
    }
    if (showExport) {
        ExportScreen(exportResolution, clips.sumOf { it.length() }, exporting, exportProgress, savedExport, exportError,
            onDismiss = { showExport = false },
            onExport = { height, bitrate, fps, codec ->
                exportResolution = height
                exportProject(bitrate, fps, codec)
            })
    }
    mediaPicker?.let { kind ->
        MediaPickerScreen(imagesOnly = kind == "image", onDismiss = { mediaPicker = null }) { uris ->
            mediaPicker = null
            if (kind == "image") addStickers(uris) else addVideos(uris)
        }
    }
    var fullScreenPreview by remember { mutableStateOf(false) }
    if (fullScreenPreview && activeClip != null) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { fullScreenPreview = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(Color.Black)) {
                AndroidView(factory = { PlayerView(it).apply { setPlayer(previewPlayer); useController = true } }, modifier = Modifier.fillMaxSize())
                activeCaption?.let { cue ->
                    CaptionPreview(cue.text, Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp))
                }
                IconButton(onClick = { fullScreenPreview = false }, modifier = Modifier.align(Alignment.TopEnd)) { Icon(Icons.Default.Close, "Close preview", tint = Color.White) }
            }
        }
    }
    var draggingClipIndex by remember { mutableIntStateOf(-1) }
    var timelineDragOffset by remember { mutableFloatStateOf(0f) }

    Scaffold(
        containerColor = Color(0xFF08090D),
        topBar = {
            Surface(color = Color(0xFF0E1718)) {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().height(54.dp).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack, enabled = !exporting) {
                        Icon(Icons.Default.ArrowBack, "Back to projects")
                    }
                    IconButton(onClick = { if (undoHistory.isNotEmpty()) { redoHistory.add(currentSnapshot()); restoreSnapshot(undoHistory.removeAt(undoHistory.lastIndex)) } }, enabled = undoHistory.isNotEmpty()) {
                        Icon(Icons.Default.Undo, "Undo", tint = if (undoHistory.isNotEmpty()) Color.White else Color(0xFF555762))
                    }
                    IconButton(onClick = { if (redoHistory.isNotEmpty()) { undoHistory.add(currentSnapshot()); restoreSnapshot(redoHistory.removeAt(redoHistory.lastIndex)) } }, enabled = redoHistory.isNotEmpty()) {
                        Icon(Icons.Default.Redo, "Redo", tint = if (redoHistory.isNotEmpty()) Color.White else Color(0xFF555762))
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(project.name, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(canvasRatio.label, color = Color(0xFF8FA4A3), style = MaterialTheme.typography.labelSmall)
                    }
                    IconButton(onClick = { if (activeClip != null) fullScreenPreview = true }, enabled = activeClip != null) {
                        Icon(Icons.Default.Fullscreen, "Preview", tint = if (activeClip != null) Color.White else Color(0xFF555762))
                    }
                    Button(
                        onClick = { savedExport = null; exportError = null; showExport = true },
                        enabled = clips.isNotEmpty() && !exporting,
                        contentPadding = PaddingValues(horizontal = 17.dp, vertical = 7.dp),
                        shape = RoundedCornerShape(7.dp),
                        colors = ButtonDefaults.buttonColors()
                    ) { Text(if (exporting) "${(exportProgress * 100).toInt()}%" else "Export", fontWeight = FontWeight.Bold) }
                }
            }
        },
        bottomBar = {
            Surface(color = Color(0xFF0E1718), tonalElevation = 8.dp, shadowElevation = 14.dp) {
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    @Composable fun Tool(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, action: () -> Unit, enabled: Boolean = true) {
                        val chosen = activeTool == label
                        Surface(
                                color = if (chosen) Color(0xFF263C39) else Color.Transparent,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            TextButton(onClick = { activeTool = label; action() }, enabled = enabled, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.widthIn(min = 42.dp)) {
                                    Icon(icon, null, tint = if (chosen) MaterialTheme.colorScheme.primary else Color(0xFFE2E3E8), modifier = Modifier.size(21.dp))
                                    Text(label, color = if (chosen) MaterialTheme.colorScheme.primary else Color(0xFFB9BBC4), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            }
                        }
                    }
                    Tool(Icons.Default.VideoLibrary, "Media", { mediaPicker = "video" })
                    Tool(Icons.Default.ContentCut, "Edit", { }, activeClip != null)
                    Tool(Icons.Default.MusicNote, "Audio", { })
                    Tool(Icons.Default.TextFields, "Text", { }, activeClip != null)
                    Tool(Icons.Default.AddPhotoAlternate, "Stickers", { mediaPicker = "image" }, activeClip != null)
                    Tool(Icons.Default.Layers, "Overlay", { }, activeClip != null)
                    Tool(Icons.Default.Subtitles, "Captions", { }, activeClip != null)
                    Tool(Icons.Default.Filter, "Filters", { }, activeClip != null)
                    Tool(Icons.Default.AutoAwesome, "Effects", { }, activeClip != null)
                    Tool(Icons.Default.Tune, "Adjust", { }, activeClip != null)
                    Tool(Icons.Default.CropFree, "Canvas", { }, activeClip != null)
                    Tool(Icons.Default.AspectRatio, "Aspect Ratio", { }, activeClip != null)
                    Tool(Icons.Default.Wallpaper, "Background", { }, activeClip != null)
                    Tool(Icons.Default.SwapHoriz, "Transitions", {
                        joinIndex = selected.coerceAtMost((clips.lastIndex - 1).coerceAtLeast(0))
                    }, clips.size >= 2)
                    Tool(Icons.Default.Mic, "Voiceover", { }, activeClip != null)
                    Tool(Icons.Default.AutoAwesome, "Motion", { }, activeClip != null)
                    Tool(Icons.Default.Layers, "3D/Null", { }, activeClip != null)
                }
            }
        }
    ) { padding ->
        val preview: @Composable (Dp) -> Unit = { height ->
            Box(
                Modifier.fillMaxWidth().height(height).background(Color(0xFF08090D)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier.heightIn(max = (height - 16.dp).coerceAtLeast(48.dp))
                        .aspectRatio(canvasRatio.aspect ?: sourceAspect, matchHeightConstraintsFirst = true)
                        .background(Color(0xFF020204), RoundedCornerShape(4.dp))
                        .border(1.dp, Color(0xFF30333D), RoundedCornerShape(4.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (activeClip != null) {
                        BoxWithConstraints(Modifier.fillMaxSize()) {
                            if (!fullScreenPreview) {
                            AndroidView(
                                    factory = { PlayerView(it).apply { setPlayer(previewPlayer); useController = false } },
                                modifier = Modifier.fillMaxSize().graphicsLayer {
                                    if (android.os.Build.VERSION.SDK_INT >= 31) {
                                        val blur = if (blurAmount > 0f) android.graphics.RenderEffect.createBlurEffect(
                                            blurAmount * 14f, blurAmount * 14f, android.graphics.Shader.TileMode.CLAMP) else null
                                        val colors = if (brightness != 0f || contrast != 1f || saturation != 1f) {
                                            android.graphics.RenderEffect.createColorFilterEffect(android.graphics.ColorMatrixColorFilter(
                                                android.graphics.ColorMatrix(colorAdjustMatrix(brightness, contrast, saturation))))
                                        } else null
                                        renderEffect = when {
                                            blur != null && colors != null -> android.graphics.RenderEffect.createChainEffect(colors, blur).asComposeRenderEffect()
                                            blur != null -> blur.asComposeRenderEffect()
                                            colors != null -> colors.asComposeRenderEffect()
                                            else -> null
                                        }
                                    }
                                }
                                )
                            if (vignetteAmount > 0f) {
                                Box(Modifier.fillMaxSize().background(
                                    androidx.compose.ui.graphics.Brush.radialGradient(
                                        0f to Color.Transparent,
                                        (0.45f + (1f - vignetteAmount) * 0.35f) to Color.Transparent,
                                        1f to Color.Black.copy(alpha = vignetteAmount * 0.88f)
                                    )
                                ))
                            }
                            }
                            stickerUris.forEachIndexed { layerIndex, stickerUri ->
                                val transform = stickerTransforms.getOrNull(layerIndex) ?: StickerTransform()
                                val stickerBitmap = remember(stickerUri) {
                                    try {
                                        context.contentResolver.openInputStream(stickerUri)?.use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
                                    } catch (_: Exception) { null }
                                }
                                if (stickerBitmap != null) {
                                    Image(
                                        bitmap = stickerBitmap,
                                        contentDescription = "Image layer",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .size(112.dp)
                                            .graphicsLayer {
                                                val depthScale = transform.scale * if (nullCreated) perspectiveScale(nullZ) else 1f
                                                cameraDistance = 8f * density
                                                rotationX = if (nullCreated) nullRotationX else 0f
                                                rotationY = if (nullCreated) nullRotationY else 0f
                                                scaleX = depthScale
                                                scaleY = depthScale
                                                rotationZ = transform.rotation + if (nullCreated) nullRotationZ else 0f
                                                alpha = transform.opacity
                                                translationX = (transform.x + if (nullCreated) nullX else 0f) * size.width
                                                translationY = (transform.y + if (nullCreated) nullY else 0f) * size.height
                                            }
                                    )
                                }
                            }
                            if (overlayText.isNotBlank()) {
                                val keyed = effectKeyframes.isNotEmpty()
                                val textX = (if (keyed) animatedEffect.x else overlayX) + if (nullCreated) nullX else 0f
                                val textY = (if (keyed) animatedEffect.y else overlayY) + if (nullCreated) nullY else 0f
                                Text(
                                    text = overlayText,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .offset(x = (textX * maxWidth.value / 2).dp, y = (-textY * maxHeight.value / 2).dp)
                                        .graphicsLayer {
                                            val depthScale = if (nullCreated) perspectiveScale(nullZ) else 1f
                                            cameraDistance = 8f * density
                                            rotationX = if (nullCreated) nullRotationX else 0f
                                            rotationY = if (nullCreated) nullRotationY else 0f
                                            scaleX = depthScale * animatedEffect.scale
                                            scaleY = depthScale * animatedEffect.scale
                                            alpha = animatedEffect.opacity
                                            rotationZ = -(animatedEffect.rotation + if (nullCreated) nullRotationZ else 0f)
                                            shadowElevation = if (nullCreated) kotlin.math.abs(nullZ) * 24f else 0f
                                        }
                                        .background(Color(0x55000000), RoundedCornerShape(4.dp))
                                        .padding(horizontal = 5.dp, vertical = 3.dp)
                                        .pointerInput(Unit) {
                                            detectDragGestures { change, dragAmount ->
                                                change.consume()
                                                overlayX = (overlayX + dragAmount.x / size.width.coerceAtLeast(1) * 2f).coerceIn(-0.8f, 0.8f)
                                                overlayY = (overlayY - dragAmount.y / size.height.coerceAtLeast(1) * 2f).coerceIn(-0.8f, 0.8f)
                                            }
                                        }
                                )
                            }
                            activeCaption?.let { cue ->
                                CaptionPreview(cue.text, Modifier.align(Alignment.BottomCenter).padding(6.dp))
                            }
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Movie, null, tint = Color(0xFF656A78), modifier = Modifier.size(38.dp))
                            Text("Preview", color = Color(0xFF9295A1))
                            TextButton(onClick = { mediaPicker = "video" }) { Text("＋ Add video", color = Color(0xFF35D8C4)) }
                        }
                    }
                }
            }

            // Transport controls and current time.
            Row(
                Modifier.fillMaxWidth().background(Color(0xFF08090D)).padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(formatTime(positionMs), color = Color.White, style = MaterialTheme.typography.labelMedium)
                Text(" / " + formatTime(durationMs), color = Color(0xFF858894), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = {
                    if (playing) player.pause()
                    else {
                        if (positionMs >= endMs && endMs > startMs) player.seekTo(startMs)
                        player.play()
                    }
                }, enabled = activeClip != null) {
                    Icon(if (playing) Icons.Default.PauseCircleFilled else Icons.Default.PlayCircleFilled, null, tint = Color.White, modifier = Modifier.size(34.dp))
                }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { activeTool = "Aspect Ratio" }) { Text(canvasRatio.label) }
            }

        }
        val workspace: @Composable () -> Unit = {
            // Multi-clip timeline.
            Column(
                Modifier.fillMaxWidth().background(Color(0xFF101116)).padding(top = 14.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Timeline", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.weight(1f))
                    Text("${clips.size} clips", color = Color(0xFF9295A1), style = MaterialTheme.typography.labelSmall)
                    IconButton(enabled = activeClip != null && overlayText.isNotBlank(), onClick = { addTextKeyframe() }) {
                        Icon(Icons.Default.Diamond, "Add text keyframe")
                    }
                    Box {
                        IconButton(onClick = { showAddTrack = true }) {
                            Icon(Icons.Default.Add, "Add to timeline", tint = MaterialTheme.colorScheme.primary)
                        }
                        DropdownMenu(expanded = showAddTrack, onDismissRequest = { showAddTrack = false }) {
                            DropdownMenuItem(text = { Text("Video clips") }, leadingIcon = { Icon(Icons.Default.VideoLibrary, null) },
                                onClick = { showAddTrack = false; mediaPicker = "video" })
                            DropdownMenuItem(text = { Text("Image overlay") }, leadingIcon = { Icon(Icons.Default.Image, null) },
                                enabled = activeClip != null, onClick = {
                                    showAddTrack = false
                                    activeTool = "Stickers"
                                    mediaPicker = "image"
                                })
                            DropdownMenuItem(text = { Text("Text overlay") }, leadingIcon = { Icon(Icons.Default.TextFields, null) },
                                enabled = activeClip != null, onClick = { showAddTrack = false; activeTool = "Text" })
                            DropdownMenuItem(text = { Text("Caption") }, leadingIcon = { Icon(Icons.Default.Subtitles, null) },
                                enabled = activeClip != null, onClick = { showAddTrack = false; activeTool = "Captions" })
                            DropdownMenuItem(text = { Text("Background audio") }, leadingIcon = { Icon(Icons.Default.MusicNote, null) },
                                onClick = {
                                    showAddTrack = false
                                    activeTool = "Audio"
                                    musicPicker.launch(arrayOf("audio/*"))
                                })
                        }
                    }
                }
                if (clips.isEmpty()) {
                    Text("＋  Add a video to begin", color = Color(0xFF9295A1), modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp))
                } else {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        clips.forEachIndexed { index, clip ->
                            Surface(
                                onClick = { loadClip(index) },
                                modifier = Modifier
                                    .graphicsLayer { translationX = if (draggingClipIndex == index) timelineDragOffset else 0f }
                                    .pointerInput(index, clips.size) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                draggingClipIndex = index
                                                timelineDragOffset = 0f
                                            },
                                            onDragEnd = {
                                                val step = (timelineDragOffset / (113.dp.toPx())).roundToInt()
                                                timelineDragOffset = 0f
                                                draggingClipIndex = -1
                                                if (step != 0) moveClip(index, (index + step).coerceIn(clips.indices))
                                            },
                                            onDragCancel = {
                                                timelineDragOffset = 0f
                                                draggingClipIndex = -1
                                            },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                timelineDragOffset += amount.x
                                            }
                                        )
                                    },
                                color = if (index == selected) Color(0xFF173B38) else Color(0xFF24262E),
                                shape = RoundedCornerShape(5.dp),
                                border = if (index == selected) androidx.compose.foundation.BorderStroke(1.5.dp, Color(0xFF42E5CF)) else androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF343742))
                            ) {
                                Column(Modifier.width(116.dp).height(82.dp).padding(7.dp), verticalArrangement = Arrangement.SpaceBetween) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Movie, null, tint = Color(0xFFB9BBC4), modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Clip ${index + 1}", color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                    }
                                    Text(formatTime(clip.length().takeIf { it > 0 } ?: 0L), color = Color(0xFFB9BBC4), style = MaterialTheme.typography.labelSmall)
                                    Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                                        IconButton(onClick = { moveClip(index, index - 1) }, enabled = index > 0, modifier = Modifier.size(22.dp)) {
                                            Icon(Icons.Default.ChevronLeft, "Move earlier", tint = Color.White, modifier = Modifier.size(17.dp))
                                        }
                                        IconButton(onClick = { moveClip(index, index + 1) }, enabled = index < clips.lastIndex, modifier = Modifier.size(22.dp)) {
                                            Icon(Icons.Default.ChevronRight, "Move later", tint = Color.White, modifier = Modifier.size(17.dp))
                                        }
                                        IconButton(onClick = {
                                            rememberEdit()
                                            clips = clips.toMutableList().also { it.removeAt(index) }
                                            if (clips.isEmpty()) { selected = 0; player.clearMediaItems() }
                                            else loadClip(selected.coerceAtMost(clips.lastIndex))
                                        }, modifier = Modifier.size(22.dp)) {
                                            Icon(Icons.Default.Delete, "Delete clip", tint = Color(0xFFFF8A80), modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                ProjectTimeline(
                    lengths = clips.map { it.length() },
                    selected = selected,
                    sourceOffsetMs = (positionMs - startMs).coerceIn(0L, activeClip?.length() ?: 0L),
                    onSeek = { index, offset ->
                        if (index != selected) loadClip(index)
                        positionMs = clips[index].startMs + offset
                        player.seekTo(positionMs)
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp)
                )
                // Stacked editing tracks for video, text, overlays and audio.
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Tracks", color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        if (clips.size >= 2) Text("Tap an arrow to edit a join", color = Color(0xFF858A98), style = MaterialTheme.typography.labelSmall)
                    }
                    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).background(Color(0xFF12141B), RoundedCornerShape(7.dp)).border(1.dp, Color(0xFF242731), RoundedCornerShape(7.dp)).padding(horizontal = 7.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("VIDEO", color = Color(0xFF858A98), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(48.dp))
                        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            clips.forEachIndexed { index, clip ->
                                TimelineClipCard(clip = clip, index = index, selected = index == selected, onClick = { loadClip(index) })
                                if (index < clips.lastIndex) {
                                    FilledTonalIconButton(onClick = {
                                        joinIndex = index
                                        activeTool = "Transitions"
                                        editorScope.launch { toolPanel.bringIntoView() }
                                    }) {
                                        val tint = if (clip.join.type == ClipTransition.Cut) Color.White else MaterialTheme.colorScheme.primary
                                        Icon(Icons.Default.SwapHoriz, "Join ${index + 1} to ${index + 2}, ${clip.join.type.label}", tint = tint)
                                    }
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("TEXT", color = Color(0xFF858A98), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(48.dp))
                        Surface(onClick = { activeTool = "Text" }, color = if (overlayText.isNotBlank()) Color(0xFF59442B) else Color(0xFF20232B), shape = RoundedCornerShape(4.dp)) {
                            Text(if (overlayText.isBlank()) "+ Add text" else overlayText, color = Color(0xFFFFD59A), style = MaterialTheme.typography.labelSmall, modifier = Modifier.widthIn(min = 88.dp, max = 220.dp).padding(horizontal = 8.dp, vertical = 7.dp), maxLines = 1)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("OVERLAY", color = Color(0xFF858A98), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(48.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                            stickerUris.forEachIndexed { index, _ ->
                                Surface(onClick = { selectedStickerIndex = index; activeTool = "Stickers" }, color = if (selectedStickerIndex == index) Color(0xFF3B315B) else Color(0xFF29243A), shape = RoundedCornerShape(4.dp)) {
                                    Text("Image ${index + 1}", color = Color(0xFFD5C4FF), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp))
                                }
                            }
                            if (stickerUris.isEmpty()) Text("＋ Add overlay", color = Color(0xFF8E83AD), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(vertical = 7.dp))
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("CC", color = Color(0xFF858A98), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(48.dp))
                        val cues = remember(activeClip?.captions, startMs, endMs) {
                            activeClip?.captions.orEmpty().visibleIn(startMs, endMs)
                        }
                        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (cues.isEmpty()) item {
                                TextButton(enabled = activeClip != null, onClick = { activeTool = "Captions" }) { Text("Add caption") }
                            }
                            itemsIndexed(cues, key = { _, cue -> cue.id }) { _, cue ->
                                FilterChip(selected = activeCaption?.id == cue.id, onClick = {
                                    positionMs = cue.startMs.coerceAtLeast(startMs)
                                    player.seekTo(positionMs)
                                    activeTool = "Captions"
                                }, label = { Text(cue.text, maxLines = 1, modifier = Modifier.widthIn(max = 140.dp)) })
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("AUDIO", color = Color(0xFF858A98), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(48.dp))
                        Surface(onClick = { activeTool = "Audio" }, color = if (musicUri != null) Color(0xFF214A3A) else Color(0xFF202B27), shape = RoundedCornerShape(4.dp)) {
                            Text(if (musicUri != null) "♫  Background music" else "+ Add audio", color = Color(0xFF9BE7B8), style = MaterialTheme.typography.labelSmall, modifier = Modifier.widthIn(min = 104.dp).padding(horizontal = 8.dp, vertical = 7.dp))
                        }
                    }
                }
                if (activeClip != null && durationMs > 0) {
                    TimelineScrubber(
                        durationMs = durationMs,
                        positionMs = positionMs,
                        range = com.framevideoeditor.domain.TimelineRange(startMs, endMs.takeIf { it > startMs } ?: durationMs),
                        onPositionChange = { positionMs = it; player.seekTo(it) },
                        onRangeChange = { saveClipRange(it.startMs, it.endMs) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)
                    )
                }
                Slider(
                    value = if (durationMs > 0) positionMs.toFloat().coerceIn(0f, durationMs.toFloat()) else 0f,
                    onValueChange = { positionMs = it.toLong(); player.seekTo(positionMs) },
                    valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
                    enabled = activeClip != null && durationMs > 0,
                    modifier = Modifier.padding(horizontal = 10.dp).height(28.dp),
                    colors = SliderDefaults.colors(thumbColor = Color(0xFF35D8C4), activeTrackColor = Color(0xFF35D8C4))
                )
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatTime(positionMs), color = Color(0xFF35D8C4), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    Text("TOTAL  ${formatTime(durationMs)}", color = Color(0xFFB9BBC4), style = MaterialTheme.typography.labelSmall)
                }
            }

            // Contextual editing panel, kept compact beneath the timeline.
            Column(
                Modifier.fillMaxWidth()
                    .background(Color(0xFF12141A), RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                    .border(1.dp, Color(0xFF252832), RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Spacer(Modifier.height(1.dp).bringIntoViewRequester(toolPanel))
                ToolOptions(activeTool, when (activeTool) {
                    "Edit" -> mapOf(
                        "Split" to { splitAtPlayhead() },
                        "Trim" to { activeTool = "Trim" },
                        "Speed" to { activeTool = "Adjust" },
                        "Rotate" to { activeTool = "Adjust" },
                        "Volume" to { activeTool = "Audio" },
                        "Opacity" to { activeTool = "Stickers" },
                        "Duplicate" to {
                            activeClip?.let { clip ->
                                rememberEdit()
                                clips = clips.toMutableList().also { it.add(selected + 1, clip.copy()) }
                            }
                        },
                        "Delete" to {
                            if (activeClip != null) {
                                rememberEdit()
                                clips = clips.toMutableList().also { it.removeAt(selected) }
                                if (clips.isEmpty()) { selected = 0; player.clearMediaItems() }
                                else loadClip(selected.coerceAtMost(clips.lastIndex))
                            }
                        }
                    )
                    "Audio" -> mapOf("Speed" to { activeTool = "Adjust" }, "Volume" to { })
                    "Text" -> mapOf("Add text" to { }, "Stickers" to { activeTool = "Stickers" }, "Auto captions" to { activeTool = "Captions" })
                    "Overlay" -> mapOf("Add image" to { mediaPicker = "image" }, "Image layers" to { activeTool = "Stickers" })
                    "Filters" -> mapOf("Color filters" to { activeTool = "Adjust" })
                    "Canvas" -> mapOf("Aspect ratio" to { activeTool = "Aspect Ratio" })
                    "Voiceover" -> mapOf("Import audio" to { musicPicker.launch(arrayOf("audio/*")) })
                    "Motion" -> mapOf("Keyframes" to { activeTool = "Text" }, "Speed ramps" to { activeTool = "Adjust" })
                    else -> emptyMap()
                })
                when (activeTool) {
                    "Filters" -> {
                        Text("Color filters", style = MaterialTheme.typography.titleMedium)
                        Text("Choose a film treatment for the full video.", style = MaterialTheme.typography.bodySmall)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("None", "B&W", "Sepia", "Negative").forEach { preset ->
                                FilterChip(selected = filterPreset == preset, onClick = { rememberEdit(); filterPreset = preset }, label = { Text(preset) })
                            }
                        }
                    }
                    "Effects" -> {
                        fun strength(effect: FinishEffect): Float = when (effect) {
                            FinishEffect.Blur -> blurAmount
                            FinishEffect.Vignette -> vignetteAmount
                            else -> finishStrengths[effect] ?: 0f
                        }
                        var selectedEffect by remember { mutableStateOf(FinishEffect.Glow) }
                        var adjusting by remember(selectedEffect) { mutableStateOf(false) }
                        Text("Video effects", style = MaterialTheme.typography.titleMedium)
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FinishEffect.entries.forEach { effect ->
                                FilterChip(
                                    selected = selectedEffect == effect,
                                    onClick = { selectedEffect = effect },
                                    label = {
                                        val percent = (strength(effect) * 100).toInt()
                                        Text(if (percent > 0) "${effect.label} · $percent%" else effect.label)
                                    }
                                )
                            }
                        }
                        Text(selectedEffect.description, style = MaterialTheme.typography.bodySmall)
                        Text("Strength · ${(strength(selectedEffect) * 100).toInt()}%")
                        Slider(
                            value = strength(selectedEffect),
                            onValueChange = { value ->
                                if (value != strength(selectedEffect)) {
                                    if (!adjusting) {
                                        rememberEdit()
                                        adjusting = true
                                    }
                                    when (selectedEffect) {
                                        FinishEffect.Blur -> blurAmount = value
                                        FinishEffect.Vignette -> vignetteAmount = value
                                        else -> finishStrengths = if (value == 0f) {
                                            finishStrengths - selectedEffect
                                        } else {
                                            finishStrengths + (selectedEffect to value)
                                        }
                                    }
                                }
                            },
                            onValueChangeFinished = { adjusting = false }
                        )
                        OutlinedButton(
                            enabled = FinishEffect.entries.any { strength(it) > 0f },
                            onClick = {
                                rememberEdit()
                                blurAmount = 0f
                                vignetteAmount = 0f
                                finishStrengths = emptyMap()
                            }
                        ) { Text("Reset effects") }
                    }
                    "Canvas", "Aspect Ratio" -> {
                        Text("Canvas ratio", style = MaterialTheme.typography.titleMedium)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CanvasRatio.entries.forEach { ratio ->
                                FilterChip(selected = canvasRatio == ratio, onClick = {
                                    if (canvasRatio != ratio) {
                                        rememberEdit()
                                        canvasRatio = ratio
                                    }
                                }, label = { Text(ratio.label) })
                            }
                        }
                        Text("Fits the clip inside the canvas with black padding when needed.", style = MaterialTheme.typography.bodySmall)
                    }
                    "Captions" -> key(selected, activeClip?.uri) {
                        Surface(
                            color = Color(0xFF19252B),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Auto subtitles", style = MaterialTheme.typography.titleMedium)
                                Text(when {
                                    android.os.Build.VERSION.SDK_INT < 34 -> "Requires Android 14 or later."
                                    subtitleBusy -> subtitleStatus.orEmpty()
                                    (activeClip?.length() ?: 0) > AUTO_SUBTITLE_LIMIT_MS -> "Trim the clip to 30 minutes or less."
                                    else -> subtitleStatus ?: "Generate editable captions for up to 30 minutes of clip audio."
                                }, style = MaterialTheme.typography.bodySmall)
                                if (subtitleBusy) {
                                    LinearProgressIndicator(progress = { subtitleProgress }, modifier = Modifier.fillMaxWidth())
                                    OutlinedButton(onClick = { subtitleJob?.cancel() }) { Text("Cancel") }
                                } else {
                                    Button(
                                        enabled = android.os.Build.VERSION.SDK_INT >= 34 &&
                                            (activeClip?.length() ?: 0L) in 1..AUTO_SUBTITLE_LIMIT_MS,
                                        onClick = {
                                            if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
                                                android.content.pm.PackageManager.PERMISSION_GRANTED) transcribeSelectedClip()
                                            else speechPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                                        }
                                    ) {
                                        Icon(Icons.Default.AutoAwesome, null)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Generate subtitles")
                                    }
                                }
                            }
                        }
                        CaptionPanel(
                            cues = activeClip?.captions.orEmpty(),
                            startMs = startMs, endMs = endMs, playheadMs = positionMs,
                            onSeek = { positionMs = it; player.seekTo(it) },
                            onSave = { cue -> changeCaptions { current -> current.filterNot { it.id == cue.id } + cue } },
                            onDelete = { cue -> changeCaptions { current -> current.filterNot { it.id == cue.id } } }
                        )
                    }
                    "Transitions" -> if (clips.size >= 2) {
                        val index = joinIndex.coerceIn(0, clips.lastIndex - 1)
                        val left = clips[index]
                        val right = clips[index + 1]
                        fun updateJoin(join: TransitionJoin) {
                            clips = clips.toMutableList().also { it[index] = it[index].copy(join = join) }
                        }
                        Text("Clip ${index + 1} → Clip ${index + 2}", style = MaterialTheme.typography.titleMedium)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ClipTransition.entries.forEach { transition ->
                                FilterChip(transition == left.join.type, onClick = {
                                    if (transition != left.join.type) {
                                        rememberEdit()
                                        updateJoin(left.join.copy(type = transition))
                                    }
                                }, label = { Text(transition.label) })
                            }
                        }
                        val half = left.join.halfDuration(left, right)
                        if (left.join.type != ClipTransition.Cut) {
                            var adjustingDuration by remember(index) { mutableStateOf(false) }
                            Text("Duration · ${half * 2} ms", style = MaterialTheme.typography.labelLarge)
                            Slider(
                                value = left.join.durationMs.toFloat(),
                                onValueChange = { value ->
                                    if (!adjustingDuration) { rememberEdit(); adjustingDuration = true }
                                    updateJoin(left.join.copy(durationMs = value.roundToInt().toLong()))
                                },
                                onValueChangeFinished = { adjustingDuration = false },
                                valueRange = 200f..2000f
                            )
                        }
                        OutlinedButton(enabled = left.length() > 0 && right.length() > 0, onClick = {
                            loadClip(index, (left.endMs - half - 300).coerceAtLeast(left.startMs), autoplay = true)
                        }) { Text("Preview join") }
                    } else Text("Add a second clip to edit a transition.")
                    "Motion" -> {
                        var portion by remember { mutableFloatStateOf(0.3f) }
                        var strength by remember { mutableFloatStateOf(0.8f) }
                        var easing by remember { mutableStateOf(effectKeyframes.firstOrNull()?.easing ?: MotionEasing.Linear) }
                        Text("Text motion", style = MaterialTheme.typography.titleSmall)
                        if (overlayText.isBlank()) Text("Add text to apply a motion preset.")
                        Text("Duration · ${(portion * 100).toInt()}% of clip")
                        Slider(value = portion, onValueChange = { portion = it }, valueRange = 0.05f..1f)
                        Text("Strength · ${(strength * 100).toInt()}%")
                        Slider(value = strength, onValueChange = { strength = it })
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MotionEasing.entries.forEach { value ->
                                FilterChip(selected = easing == value, onClick = {
                                    easing = value
                                    if (effectKeyframes.isNotEmpty()) {
                                        rememberEdit()
                                        effectKeyframes = effectKeyframes.map { it.copy(easing = value) }
                                    }
                                }, label = { Text(value.label) })
                            }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextMotion.entries.forEach { preset ->
                                OutlinedButton(enabled = overlayText.isNotBlank(), onClick = { applyTextMotion(preset, portion, strength, easing) }) { Text(preset.label) }
                            }
                        }
                    }
                    "Text" -> {
                        Text("Text overlay · keyframe graph", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Add transform keyframes at the playhead. Position, scale and rotation interpolate in preview and export.", color = Color(0xFF9295A1), style = MaterialTheme.typography.bodySmall)
                        var draggedKeyIndex by remember { mutableIntStateOf(-1) }
                        Canvas(
                            Modifier.fillMaxWidth().height(112.dp)
                                .background(Color(0xFF171920), RoundedCornerShape(8.dp))
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = { touch ->
                                            val w = size.width.toFloat().coerceAtLeast(1f)
                                            val h = size.height.toFloat().coerceAtLeast(1f)
                                            draggedKeyIndex = effectKeyframes.indices.minByOrNull { index ->
                                                val point = effectKeyframes[index]
                                                val dx = point.progress * w - touch.x
                                                val dy = h - ((point.scale - 0.2f) / 2.3f).coerceIn(0f, 1f) * h - touch.y
                                                dx * dx + dy * dy
                                            } ?: -1
                                            if (draggedKeyIndex >= 0) rememberEdit()
                                        },
                                        onDrag = { change, _ ->
                                            val index = draggedKeyIndex
                                            if (index in effectKeyframes.indices) {
                                                val progress = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                                val scale = (0.2f + (1f - change.position.y / size.height.toFloat()).coerceIn(0f, 1f) * 2.3f).coerceIn(0.2f, 2.5f)
                                                effectKeyframes = effectKeyframes.toMutableList().also { keys ->
                                                    keys[index] = keys[index].copy(progress = progress, scale = scale)
                                                }
                                                change.consume()
                                            }
                                        },
                                        onDragEnd = { draggedKeyIndex = -1; effectKeyframes = effectKeyframes.sortedBy { it.progress } },
                                        onDragCancel = { draggedKeyIndex = -1 }
                                    )
                                }.padding(8.dp)
                        ) {
                            val w = size.width
                            val h = size.height
                            for (i in 0..4) drawLine(Color(0xFF343742), Offset(0f, h - i / 4f * h), Offset(w, h - i / 4f * h), 1f)
                            val points = effectKeyframes.sortedBy { it.progress }
                            if (points.isNotEmpty()) {
                                val path = Path()
                                points.forEachIndexed { i, point ->
                                    val x = point.progress * w
                                    val y = h - ((point.scale - 0.2f) / 2.3f).coerceIn(0f, 1f) * h
                                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                    drawCircle(if (i == draggedKeyIndex) Color.White else Color(0xFF35D8C4), 6.dp.toPx(), Offset(x, y))
                                }
                                drawPath(path, Color(0xFF35D8C4), style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
                            }
                        }
                        Text("Drag graph points horizontally to change timing and vertically to change scale.", color = Color(0xFF9295A1), style = MaterialTheme.typography.labelSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                addTextKeyframe()
                            }, enabled = activeClip != null) { Text("＋ Add keyframe") }
                            OutlinedButton(onClick = { rememberEdit(); effectKeyframes = emptyList() }, enabled = effectKeyframes.isNotEmpty()) { Text("Clear keys") }
                        }
                        Text(effectKeyframes.size.toString() + " keyframe(s) · " + (effectProgress * 100).toInt() + "% through clip", color = Color(0xFFB9BBC4), style = MaterialTheme.typography.labelSmall)
                        Text("Scale · " + (animatedEffect.scale * 100).toInt() + "%", color = Color(0xFFB9BBC4))
                        Slider(value = animatedEffect.scale, onValueChange = { value ->
                            val point = animatedEffect.copy(progress = effectProgress, scale = value)
                            effectKeyframes = (effectKeyframes.filterNot { kotlin.math.abs(it.progress - effectProgress) < 0.015f } + point).sortedBy { it.progress }
                        }, valueRange = 0.2f..2.5f)
                        Text("Rotation · " + animatedEffect.rotation.toInt() + "°", color = Color(0xFFB9BBC4))
                        Slider(value = animatedEffect.rotation, onValueChange = { value ->
                            val point = animatedEffect.copy(progress = effectProgress, rotation = value)
                            effectKeyframes = (effectKeyframes.filterNot { kotlin.math.abs(it.progress - effectProgress) < 0.015f } + point).sortedBy { it.progress }
                        }, valueRange = -180f..180f)
                        OutlinedTextField(value = overlayText, onValueChange = { rememberEdit(); overlayText = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Type your text") }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                        Text("Drag the text directly on the preview to move it.", color = Color(0xFF9295A1), style = MaterialTheme.typography.labelSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { rememberEdit(); overlayX = 0f; overlayY = 0.45f }) { Text("Top") }
                            OutlinedButton(onClick = { rememberEdit(); overlayX = 0f; overlayY = 0f }) { Text("Center") }
                            OutlinedButton(onClick = { rememberEdit(); overlayX = 0f; overlayY = -0.55f }) { Text("Bottom") }
                        }
                    }
                    "Stickers" -> {
                        Text("Image & sticker layers", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Add transparent PNGs or photos as overlay layers. Layers are included in export.", color = Color(0xFF9295A1), style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { mediaPicker = "image" }) { Icon(Icons.Default.AddPhotoAlternate, null); Text(" Add image") }
                            Spacer(Modifier.width(8.dp))
                            Text("${stickerUris.size} layer(s)", color = Color.White)
                        }
                        Text("Select a layer to edit its independent transform.", color = Color(0xFF9295A1), style = MaterialTheme.typography.labelSmall)
                        stickerUris.forEachIndexed { index, uri ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                FilterChip(selected = selectedStickerIndex == index, onClick = { selectedStickerIndex = index }, label = { Text("Image ${index + 1}") })
                                Spacer(Modifier.weight(1f))
                                IconButton(onClick = {
                                    rememberEdit()
                                    stickerUris = stickerUris.toMutableList().also { it.removeAt(index) }
                                    stickerTransforms = stickerTransforms.toMutableList().also { if (index in it.indices) it.removeAt(index) }
                                    selectedStickerIndex = (selectedStickerIndex - if (index <= selectedStickerIndex) 1 else 0).coerceAtLeast(0)
                                }) { Icon(Icons.Default.Delete, "Remove image layer", tint = Color(0xFFFF8A80)) }
                            }
                        }
                        Text("Layer position X · ${selectedSticker.x.toInt()}", color = Color(0xFFB9BBC4))
                        Slider(value = selectedSticker.x, onValueChange = { v -> stickerTransforms = stickerTransforms.toMutableList().also { while (it.size <= selectedStickerIndex) it.add(StickerTransform()); it[selectedStickerIndex] = it[selectedStickerIndex].copy(x = v) } }, onValueChangeFinished = { rememberEdit() }, valueRange = -0.8f..0.8f, enabled = stickerUris.isNotEmpty())
                        Text("Layer position Y · ${selectedSticker.y.toInt()}", color = Color(0xFFB9BBC4))
                        Slider(value = selectedSticker.y, onValueChange = { v -> stickerTransforms = stickerTransforms.toMutableList().also { while (it.size <= selectedStickerIndex) it.add(StickerTransform()); it[selectedStickerIndex] = it[selectedStickerIndex].copy(y = v) } }, onValueChangeFinished = { rememberEdit() }, valueRange = -0.8f..0.8f, enabled = stickerUris.isNotEmpty())
                        Text("Layer scale · ${(selectedSticker.scale * 100).toInt()}%", color = Color(0xFFB9BBC4))
                        Slider(value = selectedSticker.scale, onValueChange = { v -> stickerTransforms = stickerTransforms.toMutableList().also { while (it.size <= selectedStickerIndex) it.add(StickerTransform()); it[selectedStickerIndex] = it[selectedStickerIndex].copy(scale = v) } }, onValueChangeFinished = { rememberEdit() }, valueRange = 0.25f..2.5f, enabled = stickerUris.isNotEmpty())
                        Text("Layer rotation · ${selectedSticker.rotation.toInt()}°", color = Color(0xFFB9BBC4))
                        Slider(value = selectedSticker.rotation, onValueChange = { v -> stickerTransforms = stickerTransforms.toMutableList().also { while (it.size <= selectedStickerIndex) it.add(StickerTransform()); it[selectedStickerIndex] = it[selectedStickerIndex].copy(rotation = v) } }, onValueChangeFinished = { rememberEdit() }, valueRange = -180f..180f, enabled = stickerUris.isNotEmpty())
                        Text("Layer opacity · ${(selectedSticker.opacity * 100).toInt()}%", color = Color(0xFFB9BBC4))
                        Slider(value = selectedSticker.opacity, onValueChange = { v -> stickerTransforms = stickerTransforms.toMutableList().also { while (it.size <= selectedStickerIndex) it.add(StickerTransform()); it[selectedStickerIndex] = it[selectedStickerIndex].copy(opacity = v) } }, onValueChangeFinished = { rememberEdit() }, valueRange = 0f..1f, enabled = stickerUris.isNotEmpty())
                        OutlinedButton(onClick = { rememberEdit(); stickerTransforms = stickerTransforms.toMutableList().also { while (it.size <= selectedStickerIndex) it.add(StickerTransform()); it[selectedStickerIndex] = StickerTransform() } }, enabled = stickerUris.isNotEmpty()) { Text("Reset selected layer") }
                    }
                    "Audio" -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = removeOriginalAudio, onCheckedChange = { rememberEdit(); removeOriginalAudio = it })
                            Text("Mute clip audio", color = Color.White)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Background music", color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text(if (musicUri == null) "No audio selected" else "Audio track added", color = Color(0xFF9295A1), style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(onClick = { musicPicker.launch(arrayOf("audio/*")) }) { Text(if (musicUri == null) "Add audio" else "Change") }
                            if (musicUri != null) IconButton(onClick = { rememberEdit(); musicUri = null }) { Icon(Icons.Default.Close, "Remove audio", tint = Color.White) }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Volume", color = Color(0xFFB9BBC4), modifier = Modifier.width(62.dp))
                            Slider(value = musicVolume, onValueChange = { if (kotlin.math.abs(it - musicVolume) > 0.08f) rememberEdit(); musicVolume = it }, modifier = Modifier.weight(1f), enabled = musicUri != null)
                            Text("${(musicVolume * 100).toInt()}%", color = Color.White)
                        }
                    }
                    "3D/Null" -> {
                        Text("Null object controller", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("A null is an invisible parent controller. The text overlay follows its transform.", color = Color(0xFF9295A1), style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (nullCreated) "Null 1 · active" else "No null object", color = Color.White, modifier = Modifier.weight(1f))
                            Button(onClick = {
                                rememberEdit()
                                nullCreated = !nullCreated
                                if (!nullCreated) { nullX = 0f; nullY = 0f; nullZ = 0f; nullRotationZ = 0f; nullRotationX = 0f; nullRotationY = 0f }
                            }) { Text(if (nullCreated) "Remove null" else "＋ Create null") }
                        }
                        if (nullCreated) {
                            Text("X position", color = Color(0xFFB9BBC4))
                            Slider(value = nullX, onValueChange = { nullX = it }, onValueChangeFinished = { rememberEdit() }, valueRange = -0.8f..0.8f)
                            Text("Y position", color = Color(0xFFB9BBC4))
                            Slider(value = nullY, onValueChange = { nullY = it }, onValueChangeFinished = { rememberEdit() }, valueRange = -0.8f..0.8f)
                            Text("Z depth · front / back", color = Color(0xFFB9BBC4))
                            Slider(value = nullZ, onValueChange = { nullZ = it }, onValueChangeFinished = { rememberEdit() }, valueRange = -1f..1f)
                            Text("X rotation · ${nullRotationX.toInt()}°", color = Color(0xFFB9BBC4))
                            Slider(value = nullRotationX, onValueChange = { nullRotationX = it }, onValueChangeFinished = { rememberEdit() }, valueRange = -80f..80f)
                            Text("Y rotation · ${nullRotationY.toInt()}°", color = Color(0xFFB9BBC4))
                            Slider(value = nullRotationY, onValueChange = { nullRotationY = it }, onValueChangeFinished = { rememberEdit() }, valueRange = -80f..80f)
                            Text("Z rotation · ${nullRotationZ.toInt()}°", color = Color(0xFFB9BBC4))
                            Slider(value = nullRotationZ, onValueChange = { nullRotationZ = it }, onValueChangeFinished = { rememberEdit() }, valueRange = -180f..180f)
                            OutlinedButton(onClick = { rememberEdit(); nullX = 0f; nullY = 0f; nullZ = 0f; nullRotationZ = 0f; nullRotationX = 0f; nullRotationY = 0f }) { Text("Reset null transform") }
                        }
                    }
                    "Adjust" -> {
                        Text("Color adjustment", style = MaterialTheme.typography.titleMedium)
                        Text("Brightness · ${(brightness * 100).toInt()}%")
                        Slider(value = brightness, onValueChange = { brightness = it }, onValueChangeFinished = { rememberEdit() }, valueRange = -1f..1f)
                        Text("Contrast · ${(contrast * 100).toInt()}%")
                        Slider(value = contrast, onValueChange = { contrast = it }, onValueChangeFinished = { rememberEdit() }, valueRange = 0.5f..1.5f)
                        Text("Saturation · ${(saturation * 100).toInt()}%")
                        Slider(value = saturation, onValueChange = { saturation = it }, onValueChangeFinished = { rememberEdit() }, valueRange = 0f..2f)
                        OutlinedButton(onClick = { rememberEdit(); brightness = 0f; contrast = 1f; saturation = 1f }) { Text("Reset color") }
                        Text("Speed ramp · curve editor", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Shape the speed over the clip. The curve is interpolated during preview and export.", color = Color(0xFF9295A1), style = MaterialTheme.typography.bodySmall)
                        val ramp = activeClip?.speedPoints?.takeIf { it.isNotEmpty() } ?: listOf(SpeedPoint(0f, 1f), SpeedPoint(1f, 1f))
                        Canvas(Modifier.fillMaxWidth().height(116.dp).background(Color(0xFF171920), RoundedCornerShape(8.dp)).padding(8.dp)) {
                            val w = size.width
                            val h = size.height
                            for (i in 0..4) {
                                val y = h - (i / 4f) * h
                                drawLine(Color(0xFF343742), Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                            }
                            val path = Path()
                            val sorted = ramp.sortedBy { it.progress }
                            sorted.forEachIndexed { i, point ->
                                val x = point.progress * w
                                val y = h - ((point.speed - 0.25f) / 3.75f).coerceIn(0f, 1f) * h
                                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                drawCircle(Color(0xFF35D8C4), 5.dp.toPx(), Offset(x, y))
                            }
                            drawPath(path, Color(0xFF35D8C4), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx()))
                        }
                        Text("Ramp presets", color = Color(0xFFB9BBC4), style = MaterialTheme.typography.labelMedium)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("Normal" to listOf(SpeedPoint(0f,1f),SpeedPoint(1f,1f)), "Ramp up" to listOf(SpeedPoint(0f,0.5f),SpeedPoint(0.45f,1f),SpeedPoint(1f,3f)), "Ramp down" to listOf(SpeedPoint(0f,3f),SpeedPoint(0.55f,1f),SpeedPoint(1f,0.5f)), "Montage" to listOf(SpeedPoint(0f,0.5f),SpeedPoint(0.25f,2.5f),SpeedPoint(0.5f,0.5f),SpeedPoint(0.75f,2.5f),SpeedPoint(1f,1f))).forEach { (name, points) ->
                                FilterChip(selected = activeClip?.speedPoints == points, onClick = {
                                    if (activeClip != null) {
                                        rememberEdit()
                                        clips = clips.toMutableList().also { it[selected] = it[selected].copy(speedPoints = points, speed = 1f) }
                                    }
                                }, label = { Text(name) })
                            }
                        }
                        Text("Base speed", color = Color(0xFFB9BBC4))
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { rate ->
                                FilterChip(selected = (activeClip?.speed ?: 1f) == rate && activeClip?.speedPoints.isNullOrEmpty(), onClick = {
                                    if (activeClip != null) {
                                        rememberEdit()
                                        clips = clips.toMutableList().also { it[selected] = it[selected].copy(speed = rate, speedPoints = emptyList()) }
                                        player.setPlaybackSpeed(rate)
                                    }
                                }, enabled = activeClip != null, label = { Text("${rate}x") })
                            }
                        }
                        Text("Transform & filters", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Color filter", color = Color(0xFFB9BBC4), style = MaterialTheme.typography.labelMedium)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            listOf("None", "B&W", "Sepia", "Negative").forEach { preset ->
                                FilterChip(selected = filterPreset == preset, onClick = { rememberEdit(); filterPreset = preset }, label = { Text(preset) })
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Rotation", color = Color(0xFFB9BBC4))
                                Text("${rotationDegrees}°", color = Color.White, style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(onClick = { rememberEdit(); rotationDegrees = (rotationDegrees + 270) % 360 }) { Icon(Icons.Default.RotateLeft, "Rotate left") }
                            Spacer(Modifier.width(6.dp))
                            OutlinedButton(onClick = { rememberEdit(); rotationDegrees = (rotationDegrees + 90) % 360 }) { Icon(Icons.Default.RotateRight, "Rotate right") }
                        }
                        SingleChoiceSegmentedButtonRow {
                            SegmentedButton(selected = exportResolution == 720, onClick = { rememberEdit(); exportResolution = 720 }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("720p") }
                            SegmentedButton(selected = exportResolution == 1080, onClick = { rememberEdit(); exportResolution = 1080 }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("1080p") }
                        }
                    }
                    "Edit", "Trim" -> {
                        Text("Edit clip", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { saveClipRange(positionMs, endMs.takeIf { it > positionMs } ?: durationMs) }, enabled = activeClip != null, modifier = Modifier.weight(1f)) { Text("Set start") }
                            OutlinedButton(onClick = { saveClipRange(startMs, positionMs) }, enabled = activeClip != null, modifier = Modifier.weight(1f)) { Text("Set end") }
                            OutlinedButton(onClick = { splitAtPlayhead() }, enabled = activeClip != null, modifier = Modifier.weight(1f)) { Icon(Icons.Default.ContentCut, null); Text("Split") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { saveClipRange(0L, durationMs) }, enabled = activeClip != null, modifier = Modifier.weight(1f)) { Text("Reset trim") }
                            OutlinedButton(onClick = { if (activeClip != null) { rememberEdit(); clips = clips.toMutableList().also { it.add(selected + 1, activeClip.copy()) } } }, enabled = activeClip != null, modifier = Modifier.weight(1f)) { Icon(Icons.Default.ContentCopy, null); Text("Duplicate") }
                        }
                    }
                    "Media" -> {
                        Text("Edit your video", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Select a clip in the timeline, then choose a tool below.", color = Color(0xFF9295A1), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (exporting) {
                    LinearProgressIndicator(progress = { exportProgress }, modifier = Modifier.fillMaxWidth(), color = Color(0xFF35D8C4))
                    Text("Exporting video… ${(exportProgress * 100).toInt()}%", color = Color(0xFFB9BBC4), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            if (maxWidth >= 480.dp && maxWidth > maxHeight) {
                val previewHeight = (maxHeight - 56.dp).coerceAtLeast(72.dp)
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    Column(Modifier.weight(0.43f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        preview(previewHeight)
                    }
                    Column(Modifier.weight(0.57f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        workspace()
                    }
                }
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    preview(220.dp)
                    workspace()
                }
            }
        }
    }
}

@Composable
private fun CaptionPreview(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Color.White, maxLines = 4, style = MaterialTheme.typography.labelSmall,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = modifier.background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 3.dp))
}

internal fun formatTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1000L
    return "%d:%02d".format(seconds / 60, seconds % 60)
}
