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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.roundToInt
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.drawscope.clipRect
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
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.FileInputStream
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.conflate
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
    val join: TransitionJoin = TransitionJoin(),
    val transform: VideoTransform = VideoTransform(),
    val look: VideoLook? = null,
    val curves: EditCurves = emptyMap()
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

@UnstableApi
private fun Clip.exportSpeedProvider() = object : androidx.media3.common.audio.SpeedProvider {
    private val durationUs = length().coerceAtLeast(1) * 1_000L
    private val changeTimesUs = if (speedPoints.isEmpty()) emptyList() else {
        val positions = (speedPoints.map { it.progress } + listOf(0f, 1f)).distinct().sorted()
        positions.zipWithNext().flatMap { (from, to) ->
            if (speedAt(from) == speedAt(to)) listOf(to)
            else (1..12).map { from + (to - from) * it / 12f }
        }.map { (it * durationUs).toLong() }.distinct()
    }

    override fun getSpeed(timeUs: Long): Float = speedAt((timeUs.toFloat() / durationUs).coerceIn(0f, 1f))
    override fun getNextSpeedChangeTimeUs(timeUs: Long): Long {
        val found = changeTimesUs.binarySearch(timeUs)
        return changeTimesUs.getOrNull(if (found >= 0) found + 1 else -found - 1) ?: C.TIME_UNSET
    }
}

@UnstableApi
private fun Clip.playbackOffsetUs(fromMs: Long): Long =
    androidx.media3.common.util.SpeedProviderUtil.getDurationAfterSpeedProviderApplied(
        exportSpeedProvider(), fromMs.coerceIn(0, length()) * 1_000L
    )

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
    val thumbnail = rememberClipFrame(clip.uri, clip.startMs)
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
    var previewError by remember { mutableStateOf<String?>(null) }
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
    val previewTransform = remember { VideoTransformEffect() }
    val previewTransitions = remember { TransitionRenderer() }
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            setVideoEffects(listOf(previewTransform, previewFinish) + previewTransitions.effects)
            addListener(object : Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    previewError = "Preview couldn’t play this clip (${error.errorCodeName})."
                }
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
    val musicPlayer = remember(musicUri) {
        musicUri?.let { uri ->
            ExoPlayer.Builder(context).build().apply {
                repeatMode = Player.REPEAT_MODE_ONE
                setMediaItem(MediaItem.fromUri(uri))
                prepare()
            }
        }
    }
    DisposableEffect(musicPlayer) { onDispose { musicPlayer?.release() } }
    SideEffect {
        player.volume = if (removeOriginalAudio) 0f else 1f
        musicPlayer?.volume = musicVolume
    }
    val clipStartInProjectUs = remember(clips, selected) { clips.take(selected).sumOf { it.playbackOffsetUs(it.length()) } }
    LaunchedEffect(musicPlayer, playing, activeClip, clipStartInProjectUs) {
        val background = musicPlayer ?: return@LaunchedEffect
        background.playWhenReady = false
        val clip = activeClip ?: return@LaunchedEffect
        while (true) {
            val audioDuration = background.duration
            if (audioDuration > 0L) {
                val projectOffset = (clipStartInProjectUs + clip.playbackOffsetUs(positionMs - clip.startMs)) / 1_000
                val target = projectOffset % audioDuration
                val drift = kotlin.math.abs(background.currentPosition - target)
                if ((!playing && drift > 0L) || (playing && minOf(drift, audioDuration - drift) > 180L)) {
                    background.seekTo(target)
                }
                background.playWhenReady = playing
            }
            delay(100)
        }
    }
    val projectLook = VideoLook(finishStrengths, blurAmount, vignetteAmount, brightness, contrast, saturation,
        VideoFilter.fromLabel(filterPreset))
    val clipLook = activeClip?.look ?: projectLook
    val clipCurves = activeClip?.curves.orEmpty()
    val videoLook = clipLook.at(clipCurves, positionMs)
    val clipTransform = activeClip?.transform ?: VideoTransform()
    val previewEffects = remember(rotationDegrees, previewTransform, previewFinish, previewTransitions) {
        buildList<androidx.media3.common.Effect> {
            if (rotationDegrees != 0) add(ScaleAndRotateTransformation.Builder().setRotationDegrees(rotationDegrees.toFloat()).build())
            add(previewTransform)
            add(previewFinish)
            addAll(previewTransitions.effects)
        }
    }
    LaunchedEffect(previewEffects) { player.setVideoEffects(previewEffects) }
    SideEffect {
        previewTransitions.windows = if (activeClip == null) ClipTransitionWindows(null, null)
        else clips.transitionWindows(selected) { (activeClip.startMs + it) * 1_000 }
    }
    SideEffect {
        previewFinish.lookAt = { timeUs -> clipLook.at(clipCurves, timeUs / 1_000L) }
        previewTransform.transformAt = { timeUs -> clipTransform.at(clipCurves, timeUs / 1_000L) }
    }
    val previewEdit = rememberUpdatedState(listOf(clipLook, rotationDegrees, clipTransform, clipCurves))
    LaunchedEffect(player) {
        snapshotFlow { previewEdit.value }.conflate().collect {
            // Request fresh frames while adjusting a paused video without flooding the decoder.
            if (!player.playWhenReady && player.playbackState == Player.STATE_READY && player.duration > 1L) {
                val limit = player.duration - 1L
                val current = player.currentPosition.coerceIn(0L, limit)
                val target = if (current == limit && current % 2 == 0L) current - 1L else current xor 1L
                player.seekTo(target)
            }
            delay(85)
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
        previewError = null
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
            val speedProvider = clip.exportSpeedProvider()
            val builder = EditedMediaItem.Builder(media)
                .setRemoveAudio(removeOriginalAudio)
                .setSpeed(speedProvider)
            val effects = mutableListOf<androidx.media3.common.Effect>()
            val exportCurves = clip.curves.mapValues { (_, points) ->
                (listOf(EditKeyframe(clip.startMs, points.valueAt(clip.startMs))) +
                    points.filter { it.timeMs > clip.startMs && it.timeMs < clip.endMs } +
                    EditKeyframe(clip.endMs, points.valueAt(clip.endMs)))
                    .map { point ->
                        val outputTimeUs = androidx.media3.common.util.SpeedProviderUtil.getDurationAfterSpeedProviderApplied(
                            speedProvider, (point.timeMs - clip.startMs).coerceAtLeast(0) * 1_000L
                        )
                        point.copy(timeMs = outputTimeUs / 1_000L)
                    }.distinctBy { it.timeMs }
            }
            if (rotationDegrees != 0) {
                effects.add(ScaleAndRotateTransformation.Builder().setRotationDegrees(rotationDegrees.toFloat()).build())
            }
            if (clip.transform != VideoTransform() || exportCurves.keys.any { it == EditChannel.X || it == EditChannel.Y || it == EditChannel.Z }) {
                effects.add(VideoTransformEffect(clip.transform).apply {
                    transformAt = { timeUs -> clip.transform.at(exportCurves, timeUs / 1_000L) }
                })
            }
            canvasRatio.aspect?.let { aspect ->
                effects.add(Presentation.createForAspectRatio(aspect, Presentation.LAYOUT_SCALE_TO_FIT))
            }
            effects.add(Presentation.createForHeight(exportResolution))
            val baseLook = clip.look ?: projectLook
            if (baseLook != VideoLook() || exportCurves.isNotEmpty()) {
                effects.add(FinishEffects(baseLook).apply {
                    lookAt = { timeUs -> baseLook.at(exportCurves, timeUs / 1_000L) }
                })
            }
            fps?.let { effects.add(androidx.media3.effect.FrameDropEffect.createDefaultFrameDropEffect(it.toFloat())) }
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
    var selectedEffect by remember { mutableStateOf<FinishEffect?>(null) }
    var colorControl by remember { mutableStateOf(EditChannel.Brightness) }
    var nullControl by remember { mutableStateOf("Move") }
    var linkClips by remember { mutableStateOf(false) }
    var transformAxis by remember { mutableStateOf(EditChannel.Z) }
    fun updateVideoTransform(change: (VideoTransform) -> VideoTransform) {
        clips = clips.mapIndexed { index, clip ->
            if (linkClips || index == selected) clip.copy(transform = change(clip.transform)) else clip
        }
    }
    fun changeLook(change: (VideoLook) -> VideoLook) {
        if (linkClips) {
            val updated = change(projectLook)
            finishStrengths = updated.strengths
            blurAmount = updated.blur
            vignetteAmount = updated.vignette
            brightness = updated.brightness
            contrast = updated.contrast
            saturation = updated.saturation
            filterPreset = updated.filter.label
            clips = clips.map { clip -> clip.look?.let { clip.copy(look = change(it)) } ?: clip }
        } else if (selected in clips.indices) {
            clips = clips.toMutableList().also { it[selected] = it[selected].copy(look = change(clipLook)) }
        }
    }
    fun isVideoAxis(channel: EditChannel) = channel == EditChannel.X || channel == EditChannel.Y || channel == EditChannel.Z
    fun channelValue(channel: EditChannel): Float =
        if (isVideoAxis(channel)) clipTransform.at(clipCurves, positionMs).value(channel) else videoLook.value(channel)
    fun saveChannelKey(channel: EditChannel, value: Float) {
        val clip = clips.getOrNull(selected) ?: return
        val base = if (isVideoAxis(channel)) clip.transform.value(channel) else (clip.look ?: projectLook).value(channel)
        val time = positionMs.coerceIn(clip.startMs, clip.endMs.coerceAtLeast(clip.startMs))
        clips = clips.toMutableList().also { it[selected] = clip.copy(curves = clip.curves.withKey(channel, time, value, clip.startMs, base)) }
    }
    fun changeChannel(channel: EditChannel, value: Float) {
        when {
            clipCurves.containsKey(channel) -> saveChannelKey(channel, value)
            isVideoAxis(channel) -> updateVideoTransform { it.withValue(channel, value) }
            else -> changeLook { it.withValue(channel, value) }
        }
    }
    fun toggleChannelKey(channel: EditChannel) {
        val clip = clips.getOrNull(selected) ?: return
        val time = positionMs.coerceIn(clip.startMs, clip.endMs.coerceAtLeast(clip.startMs))
        val points = clip.curves[channel].orEmpty()
        rememberEdit()
        if (points.any { it.timeMs == time }) {
            val remaining = points.filterNot { it.timeMs == time }
            val updated = if (remaining.isEmpty()) clip.curves - channel else clip.curves + (channel to remaining)
            clips = clips.toMutableList().also { it[selected] = clip.copy(curves = updated) }
        } else saveChannelKey(channel, channelValue(channel))
    }
    @Composable
    fun AnimatedValue(channel: EditChannel, label: String = channel.label) {
        val value = channelValue(channel)
        val points = clipCurves[channel].orEmpty()
        val keyed = points.any { it.timeMs == positionMs.coerceIn(startMs, endMs.coerceAtLeast(startMs)) }
        val display = if (isVideoAxis(channel)) "${value.roundToInt()}°"
            else "${((value - channel.neutral) * 100).roundToInt()}%"
        EditValue(label, display, value, channel.range, ::rememberEdit,
            { changeChannel(channel, it) }, reference = channel.neutral, keyButton = {
                IconButton(onClick = { toggleChannelKey(channel) }, modifier = Modifier.size(42.dp),
                    enabled = endMs > startMs) {
                    Icon(Icons.Default.Diamond, if (keyed) "Remove keyframe" else "Add keyframe",
                        tint = if (keyed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            })
        KeyframeStrip(points, startMs, endMs, positionMs) { time ->
            positionMs = time
            player.seekTo(time)
        }
    }
    fun resetNull() {
        nullX = 0f; nullY = 0f; nullZ = 0f
        nullRotationX = 0f; nullRotationY = 0f; nullRotationZ = 0f
    }
    var addCaptionRequested by remember { mutableStateOf(false) }
    fun effectStrength(effect: FinishEffect): Float = channelValue(EditChannel.valueOf(effect.name))
    fun setEffectStrength(effect: FinishEffect, value: Float) = changeChannel(EditChannel.valueOf(effect.name), value)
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
    fun requestSubtitles() {
        if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED) transcribeSelectedClip()
        else speechPermission.launch(android.Manifest.permission.RECORD_AUDIO)
    }
    var showAddTrack by remember { mutableStateOf(false) }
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
    var showResolution by remember { mutableStateOf(false) }
    val toolGroup = when (activeTool) {
        "Trim" -> "Edit"
        "Text keys" -> "Text"
        "Speed", "Rotation" -> "Adjust"
        "Advanced transform" -> "Transform"
        "Aspect Ratio", "Background" -> "Canvas"
        "Overlay" -> "Stickers"
        "Voiceover", "Audio volume" -> "Audio"
        else -> activeTool
    }
    androidx.activity.compose.BackHandler(activeTool != "Media" && mediaPicker == null && !fullScreenPreview && !showExport) {
        activeTool = "Media"
    }
    fun changeJoinType(type: ClipTransition) {
        val index = joinIndex.coerceAtMost(clips.lastIndex - 1)
        val clip = clips.getOrNull(index) ?: return
        if (clip.join.type == type) return
        rememberEdit()
        clips = clips.toMutableList().also { it[index] = clip.copy(join = clip.join.copy(type = type)) }
    }
    val toolItems = when (toolGroup) {
        "Edit" -> listOf(
            EditorTool("Trim", Icons.Default.CropFree, activeTool == "Trim") { activeTool = "Trim" },
            EditorTool("Split", Icons.Default.ContentCut) { splitAtPlayhead() },
            EditorTool("Speed", Icons.Default.Speed) { activeTool = "Speed" },
            EditorTool("Transform", Icons.Default.RotateRight) { activeTool = "Transform" },
            EditorTool("Duplicate", Icons.Default.ContentCopy) {
                activeClip?.let { clip -> rememberEdit(); clips = clips.toMutableList().also { it.add(selected + 1, clip.copy()) } }
            },
            EditorTool("Delete", Icons.Default.Delete) {
                if (activeClip != null) {
                    rememberEdit()
                    clips = clips.toMutableList().also { it.removeAt(selected) }
                    if (clips.isEmpty()) {
                        selected = 0
                        player.clearMediaItems()
                        activeTool = "Media"
                    } else loadClip(selected.coerceAtMost(clips.lastIndex))
                }
            }
        ) + buildList {
            if (selected > 0) add(EditorTool("Move earlier", Icons.Default.ChevronLeft) { moveClip(selected, selected - 1) })
            if (selected < clips.lastIndex) add(EditorTool("Move later", Icons.Default.ChevronRight) { moveClip(selected, selected + 1) })
        }
        "Audio" -> buildList {
            add(EditorTool(if (musicUri == null) "Add audio" else "Change audio", Icons.Default.LibraryMusic) { musicPicker.launch(arrayOf("audio/*")) })
            add(EditorTool(if (removeOriginalAudio) "Unmute clip" else "Mute clip", Icons.Default.VolumeOff, removeOriginalAudio) {
                rememberEdit()
                removeOriginalAudio = !removeOriginalAudio
            })
            if (musicUri != null) {
                add(EditorTool("Volume", Icons.Default.VolumeUp, activeTool == "Audio volume") { activeTool = "Audio volume" })
                add(EditorTool("Remove audio", Icons.Default.Delete) { rememberEdit(); musicUri = null })
            }
        }
        "Text" -> listOf(
            EditorTool("Add text", Icons.Default.TextFields, activeTool == "Text") { activeTool = "Text" },
            EditorTool("Keyframes", Icons.Default.Key, activeTool == "Text keys") { activeTool = "Text keys" },
            EditorTool("Captions", Icons.Default.Subtitles) { activeTool = "Captions" }
        ) + if (overlayText.isBlank()) emptyList() else TextMotion.entries.map { preset ->
            EditorTool(preset.label, Icons.Default.AutoAwesome) {
                applyTextMotion(preset, 0.3f, 0.8f, effectKeyframes.firstOrNull()?.easing ?: MotionEasing.Linear)
                positionMs = startMs
                player.seekTo(startMs)
                player.play()
            }
        }
        "Stickers" -> listOf(EditorTool("Add image", Icons.Default.AddPhotoAlternate) { mediaPicker = "image" }) +
            stickerUris.indices.map { index ->
                EditorTool("Image ${index + 1}", Icons.Default.Image, index == selectedStickerIndex) {
                    selectedStickerIndex = index
                    activeTool = "Stickers"
                }
            }
        "Captions" -> buildList {
            if (endMs > startMs) add(EditorTool("Add caption", Icons.Default.Add) { addCaptionRequested = true })
            if (android.os.Build.VERSION.SDK_INT >= 34 && (activeClip?.length() ?: 0) in 1..AUTO_SUBTITLE_LIMIT_MS) {
                if (subtitleBusy) add(EditorTool("Cancel", Icons.Default.Close) { subtitleJob?.cancel() })
                else add(EditorTool("Auto subtitles", Icons.Default.AutoAwesome) { requestSubtitles() })
            }
        }
        "Filters" -> listOf(
            EditorTool("Adjust", Icons.Default.Tune) { activeTool = "Adjust" },
            EditorTool("Done", Icons.Default.Check) { activeTool = "Media" }
        )
        "Effects" -> buildList {
            if (FinishEffect.entries.any { effectStrength(it) > 0f } || clipCurves.keys.any { it.effect != null }) {
                add(EditorTool("Clear effects", Icons.Default.DeleteSweep) {
                    rememberEdit()
                    changeLook { it.copy(blur = 0f, vignette = 0f, strengths = emptyMap()) }
                    clips = clips.mapIndexed { index, clip ->
                        if (linkClips || index == selected) clip.copy(curves = clip.curves.filterKeys { it.effect == null }) else clip
                    }
                    selectedEffect = null
                })
            }
            add(EditorTool("Done", Icons.Default.Check) { activeTool = "Media" })
        }
        "Adjust" -> listOf(
            EditorTool("Color", Icons.Default.Tune, activeTool == "Adjust") { activeTool = "Adjust" },
            EditorTool("Speed", Icons.Default.Speed, activeTool == "Speed") { activeTool = "Speed" },
            EditorTool("Transform", Icons.Default.RotateRight) { activeTool = "Transform" }
        )
        "Transform" -> listOf(
            EditorTool("Rotate", Icons.Default.RotateRight) {
                rememberEdit()
                if (EditChannel.Z in clipCurves) {
                    val next = channelValue(EditChannel.Z) - 90f
                    saveChannelKey(EditChannel.Z, if (next < -180f) next + 360f else next)
                } else updateVideoTransform {
                    val next = it.z - 90f
                    it.copy(z = if (next < -180f) next + 360f else next)
                }
            },
            EditorTool("Mirror", Icons.Default.Flip, clipTransform.mirrored) {
                rememberEdit()
                updateVideoTransform { it.copy(mirrored = !clipTransform.mirrored) }
            },
            EditorTool("Advanced", Icons.Default.Tune, activeTool == "Advanced transform") {
                activeTool = "Advanced transform"
            }
        )
        "Canvas" -> CanvasRatio.entries.map { ratio ->
            EditorTool(ratio.label, Icons.Default.AspectRatio, canvasRatio == ratio) {
                if (canvasRatio != ratio) { rememberEdit(); canvasRatio = ratio }
            }
        }
        "Transitions" -> ClipTransition.entries.map { transition ->
            val selectedJoin = clips.getOrNull(joinIndex.coerceAtMost(clips.lastIndex - 1))?.join
            EditorTool(transition.label, Icons.Default.SwapHoriz, selectedJoin?.type == transition) { changeJoinType(transition) }
        }
        "3D/Null" -> buildList {
            val hasLayers = overlayText.isNotBlank() || stickerUris.isNotEmpty()
            if (nullCreated || hasLayers) add(EditorTool(if (nullCreated) "Remove null" else "Create null", Icons.Default.Layers, nullCreated) {
                rememberEdit()
                nullCreated = !nullCreated
                if (!nullCreated) resetNull()
            })
            if (!hasLayers) {
                add(EditorTool("Add text", Icons.Default.TextFields) { activeTool = "Text" })
                add(EditorTool("Add image", Icons.Default.AddPhotoAlternate) { mediaPicker = "image" })
            }
            add(EditorTool("Done", Icons.Default.Check) { activeTool = "Media" })
        }
        else -> buildList {
            add(EditorTool("Add media", Icons.Default.VideoLibrary) { mediaPicker = "video" })
            if (activeClip != null) {
                add(EditorTool("Edit", Icons.Default.ContentCut) { activeTool = "Edit" })
                add(EditorTool("Audio", Icons.Default.MusicNote) { activeTool = "Audio" })
                add(EditorTool("Text", Icons.Default.TextFields) { activeTool = "Text" })
                add(EditorTool("Captions", Icons.Default.Subtitles) { activeTool = "Captions" })
                add(EditorTool("Effects", Icons.Default.AutoAwesome) { activeTool = "Effects" })
                add(EditorTool("Filters", Icons.Default.Filter) { activeTool = "Filters" })
                add(EditorTool("Adjust", Icons.Default.Tune) { activeTool = "Adjust" })
                add(EditorTool("Transform", Icons.Default.RotateRight) { activeTool = "Transform" })
                add(EditorTool("Canvas", Icons.Default.AspectRatio) { activeTool = "Canvas" })
                add(EditorTool("Overlay", Icons.Default.AddPhotoAlternate) { activeTool = "Stickers" })
                if (clips.size >= 2) add(EditorTool("Transitions", Icons.Default.SwapHoriz) {
                    joinIndex = selected.coerceAtMost(clips.lastIndex - 1)
                    activeTool = "Transitions"
                })
                add(EditorTool("3D/Null", Icons.Default.Layers) { activeTool = "3D/Null" })
            }
        }
    }

    Scaffold(
        containerColor = Color(0xFF08090D),
        contentColor = MaterialTheme.colorScheme.onSurface,
        topBar = {
            Surface(color = Color(0xFF0E1718), contentColor = MaterialTheme.colorScheme.onSurface) {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().height(54.dp).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack, enabled = !exporting) {
                        Icon(Icons.Default.ArrowBack, "Back to projects")
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(project.name, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(canvasRatio.label, color = Color(0xFF8FA4A3), style = MaterialTheme.typography.labelSmall)
                    }
                    Box {
                        TextButton(onClick = { showResolution = true }, enabled = activeClip != null && !exporting,
                            contentPadding = PaddingValues(horizontal = 4.dp)) {
                            Text("${exportResolution}p", maxLines = 1)
                        }
                        DropdownMenu(expanded = showResolution, onDismissRequest = { showResolution = false }) {
                            exportResolutions.forEach { height ->
                                DropdownMenuItem(text = { Text("${height}p") }, onClick = {
                                    if (height != exportResolution) { rememberEdit(); exportResolution = height }
                                    showResolution = false
                                })
                            }
                        }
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
            Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 10.dp) {
                EditorToolbar(toolGroup, toolItems, if (activeTool == "Media") null else { { activeTool = "Media" } })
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
                            AndroidView(
                                factory = { PlayerView(it).apply { setPlayer(previewPlayer); useController = false } },
                                modifier = Modifier.fillMaxSize(),
                                onRelease = { it.player = null }
                            )
                            if (!fullScreenPreview && (activeTool == "Transform" || activeTool == "Advanced transform")) {
                                val transform = clipTransform.at(clipCurves, positionMs)
                                val guideColor = MaterialTheme.colorScheme.primary.copy(alpha = .65f)
                                Canvas(Modifier.fillMaxSize()) {
                                    val corners = transform.corners(sourceAspect)
                                    val width = minOf(size.width, size.height * sourceAspect)
                                    val height = minOf(size.height, size.width / sourceAspect)
                                    fun corner(index: Int) = Offset(
                                        (size.width + corners[index * 2] * width) * .5f,
                                        (size.height - corners[index * 2 + 1] * height) * .5f
                                    )
                                    clipRect {
                                        for (index in 0..3) {
                                            drawLine(guideColor, corner(index), corner((index + 1) % 4), 1.dp.toPx())
                                        }
                                    }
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
                Modifier.fillMaxWidth().background(Color(0xFF08090D)).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { fullScreenPreview = !fullScreenPreview }, enabled = activeClip != null) {
                    Icon(if (fullScreenPreview) Icons.Default.FullscreenExit else Icons.Default.Fullscreen, "Toggle fullscreen preview")
                }
                Text("${formatTime(positionMs)} / ${formatTime(durationMs)}", color = Color.White, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = {
                    if (previewError != null) {
                        previewError = null
                        player.prepare()
                        player.play()
                    } else if (playing) player.pause()
                    else {
                        if (positionMs >= endMs && endMs > startMs) player.seekTo(startMs)
                        player.play()
                    }
                }, enabled = activeClip != null) {
                    Icon(if (playing) Icons.Default.PauseCircleFilled else Icons.Default.PlayCircleFilled,
                        if (previewError != null) "Retry preview" else if (playing) "Pause" else "Play",
                        tint = Color.White, modifier = Modifier.size(34.dp))
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { redoHistory.add(currentSnapshot()); restoreSnapshot(undoHistory.removeAt(undoHistory.lastIndex)) }, enabled = undoHistory.isNotEmpty()) {
                    Icon(Icons.Default.Undo, "Undo")
                }
                IconButton(onClick = { undoHistory.add(currentSnapshot()); restoreSnapshot(redoHistory.removeAt(redoHistory.lastIndex)) }, enabled = redoHistory.isNotEmpty()) {
                    Icon(Icons.Default.Redo, "Redo")
                }
            }
            previewError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 12.dp),
                    style = MaterialTheme.typography.labelSmall)
            }

        }
        if (fullScreenPreview && activeClip != null) {
            androidx.compose.ui.window.Dialog(onDismissRequest = { fullScreenPreview = false },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
                BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
                    val fullscreenHeight = (maxHeight - 56.dp).coerceAtLeast(48.dp)
                    Column { preview(fullscreenHeight) }
                    IconButton(onClick = { fullScreenPreview = false }, modifier = Modifier.align(Alignment.TopEnd)) {
                        Icon(Icons.Default.Close, "Close preview", tint = Color.White)
                    }
                }
            }
        }
        val timeline: @Composable () -> Unit = {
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
                    Text("Add a video to begin", color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp))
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
                    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).background(Color(0xFF12141B), RoundedCornerShape(7.dp)).border(1.dp, Color(0xFF242731), RoundedCornerShape(7.dp)).padding(horizontal = 7.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("VIDEO", color = Color(0xFF858A98), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(48.dp))
                        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            clips.forEachIndexed { index, clip ->
                                TimelineClipCard(clip = clip, index = index, selected = index == selected, onClick = {
                                    if (index != selected) loadClip(index)
                                    activeTool = "Edit"
                                })
                                if (index < clips.lastIndex) {
                                    FilledTonalIconButton(onClick = {
                                        joinIndex = index
                                        activeTool = "Transitions"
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
                        Text("LAYER", color = Color(0xFF858A98), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(48.dp), maxLines = 1)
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
                        Surface(onClick = {
                            activeTool = "Audio"
                            if (musicUri == null) musicPicker.launch(arrayOf("audio/*"))
                        }, color = if (musicUri != null) Color(0xFF214A3A) else Color(0xFF202B27), shape = RoundedCornerShape(4.dp)) {
                            Text(if (musicUri != null) "♫  Background music" else "+ Add audio", color = Color(0xFF9BE7B8), style = MaterialTheme.typography.labelSmall, modifier = Modifier.widthIn(min = 104.dp).padding(horizontal = 8.dp, vertical = 7.dp))
                        }
                    }
                }
            }
        }
        val clipScopeTools = setOf("Filters", "Effects", "Adjust", "Transform", "Advanced transform")
        val focusedTools = clipScopeTools - "Transform" + "3D/Null"
        val controls: @Composable () -> Unit = {
            Column(
                Modifier.fillMaxWidth()
                    .background(Color(0xFF12141A), RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                    .border(1.dp, Color(0xFF252832), RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (activeTool in clipScopeTools && clips.size >= 2) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (linkClips) "Linked clips" else "This clip", style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { linkClips = !linkClips }, modifier = Modifier.height(36.dp)) {
                            Text(if (linkClips) "Unlink" else "Link clips")
                        }
                    }
                    if (linkClips && clipCurves.isNotEmpty()) {
                        Text("Keyframes stay on this clip.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                when (activeTool) {
                    "Filters" -> {
                        Text("Filters", style = MaterialTheme.typography.titleMedium)
                        FilterGallery(activeClip, videoLook.filter) { filter ->
                            if (filter != videoLook.filter) { rememberEdit(); changeLook { it.copy(filter = filter) } }
                        }
                    }
                    "Effects" -> {
                        Text("Effects", style = MaterialTheme.typography.titleMedium)
                        ControlTiles(FinishEffect.entries.map { effect ->
                            val icon = when (effect) {
                                FinishEffect.Blur -> Icons.Default.BlurOn
                                FinishEffect.Vignette -> Icons.Default.Vignette
                                FinishEffect.Glow -> Icons.Default.AutoAwesome
                                FinishEffect.Shadows -> Icons.Default.Contrast
                                FinishEffect.RgbSplit -> Icons.Default.Layers
                                FinishEffect.Mosaic -> Icons.Default.GridOn
                            }
                            val strength = effectStrength(effect)
                            ControlTile(effect.label, icon, if (strength > 0f) "${(strength * 100).roundToInt()}%" else null,
                                selectedEffect == effect) {
                                selectedEffect = effect
                                if (strength == 0f && EditChannel.valueOf(effect.name) !in clipCurves) {
                                    rememberEdit()
                                    setEffectStrength(effect, .45f)
                                }
                            }
                        })
                        selectedEffect?.let { AnimatedValue(EditChannel.valueOf(it.name), "Strength") }
                    }
                    "Canvas", "Aspect Ratio" -> {
                        Text("Canvas · ${canvasRatio.label}", style = MaterialTheme.typography.titleMedium)
                        Text("Pick a ratio below. Extra space is filled with black.", style = MaterialTheme.typography.bodySmall)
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
                                }
                            }
                        }
                        CaptionPanel(
                            cues = activeClip?.captions.orEmpty(),
                            startMs = startMs, endMs = endMs, playheadMs = positionMs,
                            addRequested = addCaptionRequested,
                            onAddHandled = { addCaptionRequested = false },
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
                        Text(left.join.type.label, style = MaterialTheme.typography.bodySmall)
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
                    "Text keys" -> {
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
                    }
                    "Text" -> {
                        OutlinedTextField(value = overlayText, onValueChange = { rememberEdit(); overlayText = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Text on video") }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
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
                        if (stickerUris.isEmpty()) Text("Use Add image below to create a layer.")
                        else {
                            val index = selectedStickerIndex.coerceIn(stickerUris.indices)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Image ${index + 1} of ${stickerUris.size}")
                                Spacer(Modifier.weight(1f))
                                IconButton(onClick = {
                                    rememberEdit()
                                    stickerUris = stickerUris.toMutableList().also { it.removeAt(index) }
                                    stickerTransforms = stickerTransforms.toMutableList().also { if (index in it.indices) it.removeAt(index) }
                                    selectedStickerIndex = (selectedStickerIndex - if (index <= selectedStickerIndex) 1 else 0).coerceAtLeast(0)
                                }) { Icon(Icons.Default.Delete, "Remove image layer", tint = Color(0xFFFF8A80)) }
                            }
                        }
                        if (stickerUris.isNotEmpty()) {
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
                    }
                    "Audio", "Voiceover", "Audio volume" -> {
                        Text(if (removeOriginalAudio) "Clip audio muted" else "Original clip audio on", style = MaterialTheme.typography.titleMedium)
                        if (musicUri == null) Text("Use Add audio below to import a music track.")
                        else if (activeTool == "Audio volume") {
                            var adjusting by remember { mutableStateOf(false) }
                            Text("Music volume · ${(musicVolume * 100).toInt()}%")
                            Slider(value = musicVolume, onValueChange = {
                                if (!adjusting) { rememberEdit(); adjusting = true }
                                musicVolume = it
                            }, onValueChangeFinished = { adjusting = false })
                        } else Text("Music track added. Tap Volume to change its level.")
                    }
                    "3D/Null" -> {
                        Text("Layer null", style = MaterialTheme.typography.titleMedium)
                        if (overlayText.isBlank() && stickerUris.isEmpty()) {
                            Text("Add text or an image to control it here.", style = MaterialTheme.typography.bodySmall)
                        } else if (!nullCreated) {
                            Text("Create a null to move text and image layers together.", style = MaterialTheme.typography.bodySmall)
                        } else {
                            ControlTiles(listOf("Move" to Icons.Default.OpenWith, "Depth" to Icons.Default.Layers, "Rotate" to Icons.Default.RotateRight)
                                .map { (name, icon) -> ControlTile(name, icon, selected = nullControl == name) { nullControl = name } })
                            when (nullControl) {
                                "Move" -> {
                                    EditValue("X position", "${(nullX * 100).roundToInt()}%", nullX, -.8f.. .8f,
                                        ::rememberEdit, { nullX = it }, reference = 0f)
                                    EditValue("Y position", "${(nullY * 100).roundToInt()}%", nullY, -.8f.. .8f,
                                        ::rememberEdit, { nullY = it }, reference = 0f)
                                }
                                "Depth" -> EditValue("Z depth", "${(nullZ * 100).roundToInt()}%", nullZ, -1f..1f,
                                    ::rememberEdit, { nullZ = it }, reference = 0f)
                                else -> {
                                    EditValue("X tilt (preview)", "${nullRotationX.roundToInt()}°", nullRotationX, -80f..80f,
                                        ::rememberEdit, { nullRotationX = it }, reference = 0f)
                                    EditValue("Y tilt (preview)", "${nullRotationY.roundToInt()}°", nullRotationY, -80f..80f,
                                        ::rememberEdit, { nullRotationY = it }, reference = 0f)
                                    EditValue("Z rotation", "${nullRotationZ.roundToInt()}°", nullRotationZ, -180f..180f,
                                        ::rememberEdit, { nullRotationZ = it }, reference = 0f)
                                }
                            }
                            TextButton(onClick = { rememberEdit(); resetNull() }) { Text("Reset null") }
                        }
                    }
                    "Adjust" -> {
                        Text("Color", style = MaterialTheme.typography.titleMedium)
                        ControlTiles(listOf(EditChannel.Brightness to Icons.Default.LightMode,
                            EditChannel.Contrast to Icons.Default.Contrast, EditChannel.Saturation to Icons.Default.Opacity).map { (channel, icon) ->
                            ControlTile(channel.label, icon, selected = colorControl == channel) { colorControl = channel }
                        })
                        AnimatedValue(colorControl)
                        if (channelValue(colorControl) != colorControl.neutral) {
                            TextButton(onClick = { rememberEdit(); changeChannel(colorControl, colorControl.neutral) }) { Text("Reset ${colorControl.label.lowercase()}") }
                        }
                    }
                    "Transform", "Advanced transform" -> {
                        Text("Video transform", style = MaterialTheme.typography.titleMedium)
                        if (activeTool == "Advanced transform") {
                            ControlTiles(listOf(EditChannel.X, EditChannel.Y, EditChannel.Z).map { axis ->
                                ControlTile(axis.label, Icons.Default.RotateRight, "${channelValue(axis).roundToInt()}°", axis == transformAxis) {
                                    transformAxis = axis
                                }
                            })
                            AnimatedValue(transformAxis)
                            if (channelValue(transformAxis) != 0f) {
                                TextButton(onClick = { rememberEdit(); changeChannel(transformAxis, 0f) }) { Text("Reset ${transformAxis.name}") }
                            }
                        } else {
                            Text("${channelValue(EditChannel.Z).roundToInt()}° · ${if (clipTransform.mirrored) "Mirrored" else "Original orientation"}",
                                style = MaterialTheme.typography.bodySmall)
                            if (rotationDegrees != 0) {
                                TextButton(onClick = { rememberEdit(); rotationDegrees = 0 }) { Text("Clear previous project rotation") }
                            }
                        }
                    }
                    "Speed" -> {
                        Text("Speed curve", style = MaterialTheme.typography.titleMedium)
                        val base = activeClip?.speed ?: 1f
                        val ramp = activeClip?.speedPoints?.takeIf { it.size >= 2 }
                            ?: listOf(SpeedPoint(0f, base), SpeedPoint(1f, base))
                        var selectedPoint by remember(selected) { mutableIntStateOf(0) }
                        val pointIndex = selectedPoint.coerceIn(ramp.indices)
                        val point = ramp[pointIndex]
                        fun saveRamp(points: List<SpeedPoint>) {
                            if (selected in clips.indices) clips = clips.toMutableList().also {
                                it[selected] = it[selected].copy(speedPoints = points, speed = 1f)
                            }
                        }
                        SpeedCurveGraph(ramp, pointIndex, onSelect = { index ->
                            selectedPoint = index
                            if (endMs > startMs) {
                                positionMs = startMs + ((endMs - startMs) * ramp[index].progress).toLong()
                                player.seekTo(positionMs)
                            }
                        }, onDragStart = ::rememberEdit, onChange = ::saveRamp)
                        EditValue("Point ${pointIndex + 1} speed", "${(point.speed * 100).roundToInt() / 100f}×",
                            point.speed, .25f..4f, ::rememberEdit, { value ->
                                saveRamp(ramp.toMutableList().also { it[pointIndex] = point.copy(speed = value) })
                            }, reference = 1f)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            val canAdd = effectProgress > 0f && effectProgress < 1f &&
                                ramp.none { kotlin.math.abs(it.progress - effectProgress) < .008f }
                            TextButton(enabled = canAdd, onClick = {
                                rememberEdit()
                                val added = SpeedPoint(effectProgress, activeClip?.speedAt(effectProgress) ?: 1f)
                                val points = (ramp + added).sortedBy { it.progress }
                                saveRamp(points)
                                selectedPoint = points.indexOf(added)
                            }) { Text("Add point") }
                            TextButton(enabled = pointIndex > 0 && pointIndex < ramp.lastIndex, onClick = {
                                rememberEdit()
                                saveRamp(ramp.filterIndexed { index, _ -> index != pointIndex })
                                selectedPoint = pointIndex - 1
                            }) { Text("Remove point") }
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
                    }
                    "Rotation" -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Rotation", color = Color(0xFFB9BBC4))
                                Text("${rotationDegrees}°", color = Color.White, style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(onClick = { rememberEdit(); rotationDegrees = (rotationDegrees + 270) % 360 }) { Icon(Icons.Default.RotateLeft, "Rotate left") }
                            Spacer(Modifier.width(6.dp))
                            OutlinedButton(onClick = { rememberEdit(); rotationDegrees = (rotationDegrees + 90) % 360 }) { Icon(Icons.Default.RotateRight, "Rotate right") }
                        }
                    }
                    "Edit" -> Text("Choose a clip edit below.", style = MaterialTheme.typography.titleMedium)
                    "Trim" -> {
                        Text("Trim at the playhead", style = MaterialTheme.typography.titleMedium)
                        if (activeClip != null && durationMs > 0) {
                            TimelineScrubber(
                                durationMs = durationMs,
                                positionMs = positionMs,
                                range = com.framevideoeditor.domain.TimelineRange(startMs, endMs.takeIf { it > startMs } ?: durationMs),
                                onPositionChange = { positionMs = it; player.seekTo(it) },
                                onRangeChange = { saveClipRange(it.startMs, it.endMs) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { saveClipRange(positionMs, endMs.takeIf { it > positionMs } ?: durationMs) }, enabled = activeClip != null, modifier = Modifier.weight(1f)) { Text("Set start") }
                            OutlinedButton(onClick = { saveClipRange(startMs, positionMs) }, enabled = activeClip != null, modifier = Modifier.weight(1f)) { Text("Set end") }
                            OutlinedButton(onClick = { saveClipRange(0L, durationMs) }, enabled = activeClip != null, modifier = Modifier.weight(1f)) { Text("Reset") }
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
        val editingArea: @Composable () -> Unit = {
            key(toolGroup) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    if (activeTool != "Media") {
                        if (durationMs > 0 && activeClip != null && activeTool != "Trim" && activeTool != "Filters") {
                            ThinEditorSlider(
                                label = "Clip playhead",
                                value = positionMs.coerceIn(0, durationMs).toFloat(),
                                onChange = { positionMs = it.toLong(); player.seekTo(positionMs) },
                                range = 0f..durationMs.toFloat(),
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                        }
                        controls()
                    }
                    if (activeTool !in focusedTools) timeline()
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val availableHeight = maxHeight
            if (maxWidth >= 480.dp && maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    Column(Modifier.weight(0.43f).fillMaxHeight()) {
                        if (!fullScreenPreview) preview((availableHeight - 52.dp).coerceAtLeast(48.dp))
                    }
                    Box(Modifier.weight(0.57f).fillMaxHeight()) { editingArea() }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    val previewShare = if (activeTool in focusedTools && activeTool != "Filters") 0.40f else 0.49f
                    if (!fullScreenPreview) preview((availableHeight * previewShare).coerceIn(80.dp, 360.dp))
                    Box(Modifier.weight(1f).fillMaxWidth()) { editingArea() }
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
