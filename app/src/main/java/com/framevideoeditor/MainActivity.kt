package com.framevideoeditor

import android.content.ContentValues
import android.graphics.Bitmap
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

internal data class StickerTransform(val x: Float = 0f, val y: Float = 0f, val scale: Float = 1f, val rotation: Float = 0f, val opacity: Float = 1f,
    val followsNull: Boolean = false, val fill: LayerFill? = null, val blend: LayerBlend = LayerBlend.Normal)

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
    val curves: EditCurves = emptyMap(),
    val layerCurves: Map<Int, EditCurves> = emptyMap(),
    val volume: Float = 1f,
    val musicGain: Float? = null,
    val chroma: ChromaKey = ChromaKey(),
    val backgroundRemoval: BackgroundRemoval = BackgroundRemoval(),
    val mask: ClipMask = ClipMask(),
    val followsNull: Boolean = false,
    val textLayers: List<TimedTextLayer> = emptyList(),
    val videoOverlay: VideoOverlayLayer? = null,
    val camera: CameraPose? = null,
    val drawings: List<DrawPath> = emptyList(),
    val shapes: List<ShapeLayer> = emptyList()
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

@UnstableApi
private fun Clip.overlayTimeUs(sourceMs: Long): Long =
    if (sourceMs < startMs) ((sourceMs - startMs) * 1_000 / speedAt(0f).toDouble()).toLong()
    else playbackOffsetUs(sourceMs - startMs)

@UnstableApi
private fun Clip.videoOverlayWindow(): VideoOverlayWindow? = videoOverlay?.let {
    overlayWindow(it.startMs, it.sourceStartMs, it.durationMs, startMs, minOf(endMs, it.endMs ?: endMs), ::overlayTimeUs)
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
    val finishStrengths: Map<FinishEffect, Float> = emptyMap(),
    val textFollowsNull: Boolean = false
)

@Composable
private fun TimelineClipCard(
    clip: Clip, index: Int, selected: Boolean, modifier: Modifier = Modifier,
    trimHandles: (@Composable () -> Unit)? = null, onClick: () -> Unit
) {
    val thumbnail = rememberClipFrame(clip.uri, clip.startMs)
    Surface(onClick = onClick, modifier = modifier.width(136.dp).height(66.dp),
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
            if (selected && trimHandles == null) Icon(Icons.Default.CheckCircle, "Selected clip", tint = Color(0xFF42E5CF), modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(16.dp))
            trimHandles?.invoke()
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
    var activeTool by remember { mutableStateOf("Media") }
    var joinPreviewEnd by remember { mutableStateOf<Pair<Int, Long>?>(null) }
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
    var selectedTextId by remember { mutableStateOf<String?>(null) }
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
    var textFollowsNull by remember { mutableStateOf(false) }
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

    fun currentSnapshot() = EditorSnapshot(clips.toList(), selected, startMs, endMs, overlayText, stickerUris.toList(), stickerTransforms.toList(), selectedStickerIndex, musicUri, musicVolume, exportResolution, rotationDegrees, removeOriginalAudio, filterPreset, overlayX, overlayY, nullCreated, nullX, nullY, nullZ, nullRotationZ, nullRotationX, nullRotationY, stickerX, stickerY, stickerScale, stickerRotation, effectKeyframes.toList(), canvasRatio, blurAmount, vignetteAmount, brightness, contrast, saturation, finishStrengths, textFollowsNull)
    fun rememberEdit() {
        undoHistory.add(currentSnapshot())
        if (undoHistory.size > 50) undoHistory.removeAt(0)
        redoHistory.clear()
    }
    val activeClip = clips.getOrNull(selected)
    val selectedTextLayer = activeClip?.textLayers?.firstOrNull { it.id == selectedTextId }
    val effectTextLayers = activeClip?.textLayers.orEmpty().filter { it.startMs < endMs && it.endMs > startMs }
    val effectTextLayer = selectedTextLayer?.takeIf { it in effectTextLayers } ?: effectTextLayers.lastOrNull()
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
    val legacyText = if (effectKeyframes.isEmpty()) EffectKeyframe(effectProgress, overlayX, overlayY, 1f, 0f)
        else interpolateEffect(effectKeyframes, effectProgress)
    val animatedEffect = legacyText.at(activeClip?.curves.orEmpty(), positionMs)
    val baseRig = LayerRig(nullX, nullY, nullZ, nullRotationX, nullRotationY, nullRotationZ)
    val previewRig = if (nullCreated) baseRig.at(activeClip?.curves.orEmpty(), positionMs) else LayerRig.Identity
    fun applyTextMotion(preset: TextMotion, portion: Float, strength: Float, easing: MotionEasing) {
        if (selectedTextLayer != null) {
            val layer = selectedTextLayer
            val keys = preset.keyframes(layer.x, layer.y, portion, strength, easing)
            val channels = EditChannel.entries.filter { it.text }
            val curves = channels.associateWith { channel ->
                keys.map { key ->
                    val value = when (channel) {
                        EditChannel.TextX -> key.x
                        EditChannel.TextY -> key.y
                        EditChannel.TextScale -> key.scale
                        EditChannel.TextRotation -> key.rotation
                        else -> key.opacity
                    }
                    EditKeyframe(layer.startMs + ((layer.endMs - layer.startMs) * key.progress).toLong(), value)
                }.distinctBy { it.timeMs }
            }
            rememberEdit()
            clips = clips.toMutableList().also { list ->
                list[selected] = list[selected].copy(textLayers = list[selected].textLayers.map {
                    if (it.id == layer.id) it.copy(curves = curves) else it
                })
            }
            return
        }
        if (overlayText.isBlank()) return
        rememberEdit()
        effectKeyframes = preset.keyframes(overlayX, overlayY, portion, strength, easing)
        if (selected in clips.indices) clips = clips.toMutableList().also {
            it[selected] = it[selected].copy(curves = it[selected].curves.filterKeys { channel -> !channel.text })
        }
    }
    val standardFinish = remember { FinishEffects(previewMaskIntervalUs = 85_000L) }
    val previewTransform = remember { VideoTransformEffect() }
    val previewCamera = remember { CameraObjectEffect() }
    val previewTransitions = remember { TransitionRenderer() }
    val previewBlend = remember { BlendLayerEffect() }
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            setVideoEffects(listOf(previewTransform, previewCamera, standardFinish) + previewTransitions.effects)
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
        val curves = activeClip?.curves.orEmpty()
        player.volume = if (removeOriginalAudio) 0f else curves.value(EditChannel.ClipVolume, positionMs, activeClip?.volume ?: 1f)
        musicPlayer?.volume = curves.value(EditChannel.MusicVolume, positionMs, activeClip?.musicGain ?: musicVolume)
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
    var compareColor by remember(selected, activeTool) { mutableStateOf(false) }
    var compareEffects by remember(selected, activeTool) { mutableStateOf(false) }
    val clipLook = activeClip?.look ?: projectLook
    val clipChroma = activeClip?.chroma ?: ChromaKey()
    val clipRemoval = activeClip?.backgroundRemoval ?: BackgroundRemoval()
    val clipMask = activeClip?.mask ?: ClipMask()
    val clipCurves = activeClip?.curves.orEmpty()
    val videoLook = clipLook.at(clipCurves, positionMs)
    val catalogEnabled = usesEffectCatalog(clipLook, clipCurves)
    val motionCatalog = motionCatalogGroups(clipLook, clipCurves)
    val outputCatalog = outputCatalogGroups(clipLook, clipCurves)
    val temporalEnabled = usesTemporalEffects(clipLook, clipCurves)
    val previewTemporal = remember(activeClip?.uri, activeClip?.startMs, activeClip?.endMs) { TemporalCatalogEffect() }
    val previewFinish = remember(catalogEnabled, motionCatalog, outputCatalog) {
        if (catalogEnabled || motionCatalog.isNotEmpty() || outputCatalog.isNotEmpty()) FinishEffects(
            previewMaskIntervalUs = 85_000L, catalogEnabled = catalogEnabled, motionCatalog = motionCatalog,
            outputCatalog = outputCatalog)
        else standardFinish
    }
    val previewSpeed = remember(activeClip?.startMs, activeClip?.endMs, activeClip?.speed, activeClip?.speedPoints) {
        activeClip?.exportSpeedProvider()
    }
    val previewStartUs = (activeClip?.startMs ?: 0L) * 1_000L
    fun previewOffsetUs(sourceTimeUs: Long): Long {
        val offset = (sourceTimeUs - previewStartUs).coerceAtLeast(0L)
        return previewSpeed?.let {
            androidx.media3.common.util.SpeedProviderUtil.getDurationAfterSpeedProviderApplied(it, offset)
        } ?: offset
    }
    val previewEffectDuration = remember(previewSpeed, activeClip?.endMs) {
        previewOffsetUs((activeClip?.endMs ?: 0L) * 1_000L) / 1_000_000f
    }
    val clipTransform = activeClip?.transform ?: VideoTransform()
    val clipFollowsNull = nullCreated && activeClip?.followsNull == true
    val useBlendPreview = activeClip != null && (activeClip.shapes.any { it.blend != LayerBlend.Normal } ||
        stickerTransforms.take(stickerUris.size).any { it.blend != LayerBlend.Normal })
    val previewArt = if (useBlendPreview) {
        val artworks = activeClip?.shapes.orEmpty().map { it.blendArtwork() } +
            stickerUris.mapIndexed { index, uri ->
                (stickerTransforms.getOrNull(index) ?: StickerTransform()).blendArtwork(uri)
            }
        rememberBlendRasters(artworks.toSet())
    } else emptyMap()
    val blendedLayers = remember(useBlendPreview, previewArt, activeClip, stickerUris, stickerTransforms, nullCreated, baseRig) {
        if (!useBlendPreview || activeClip == null) emptyList()
        else buildList {
            stickerUris.forEachIndexed { index, uri ->
                val model = stickerTransforms.getOrNull(index) ?: StickerTransform()
                previewArt[model.blendArtwork(uri)]?.let { bitmap ->
                    add(imageBlendSource(model, bitmap, activeClip.layerCurves[index].orEmpty()) { ms ->
                        if (nullCreated && model.followsNull) baseRig.at(clipCurves, ms) else LayerRig.Identity
                    })
                }
            }
            activeClip.shapes.forEach { shape ->
                previewArt[shape.blendArtwork()]?.let { bitmap ->
                    add(shapeBlendSource(shape, bitmap, shape.startMs * 1_000, shape.endMs * 1_000))
                }
            }
        }
    }
    SideEffect { previewBlend.sources = blendedLayers }
    val previewEffects = remember(rotationDegrees, previewTransform, previewCamera, previewFinish, previewTransitions,
        previewBlend, useBlendPreview, canvasRatio, previewTemporal, temporalEnabled) {
        buildList<androidx.media3.common.Effect> {
            if (rotationDegrees != 0) add(ScaleAndRotateTransformation.Builder().setRotationDegrees(rotationDegrees.toFloat()).build())
            add(previewTransform)
            add(previewCamera)
            add(previewFinish)
            if (temporalEnabled) add(previewTemporal)
            addAll(previewTransitions.effects)
            if (useBlendPreview) {
                canvasRatio.aspect?.let { add(Presentation.createForAspectRatio(it, Presentation.LAYOUT_SCALE_TO_FIT)) }
                add(previewBlend)
            }
        }
    }
    LaunchedEffect(previewEffects) { player.setVideoEffects(previewEffects) }
    SideEffect {
        previewTransitions.windows = if (activeClip == null) ClipTransitionWindows(null, null)
        else clips.transitionWindows(selected) { (activeClip.startMs + it) * 1_000 }
    }
    SideEffect {
        val bypassColor = compareColor
        val bypassEffects = compareEffects
        previewFinish.lookAt = { timeUs ->
            val adjusted = clipLook.at(clipCurves, timeUs / 1_000L)
            when {
                bypassColor -> adjusted.withoutAdjustments()
                bypassEffects -> adjusted.withoutEffects()
                else -> adjusted
            }
        }
        previewFinish.keyAt = { timeUs -> clipChroma.at(clipCurves, timeUs / 1_000L) }
        previewFinish.effectClockAt = { timeUs -> previewOffsetUs(timeUs) / 1_000_000f }
        previewFinish.effectDurationSeconds = previewEffectDuration
        previewTemporal.finishAt = { timeUs ->
            if (bypassEffects) TemporalFinish()
            else clipLook.temporalFinish(clipCurves, timeUs / 1_000L)
        }
        previewTemporal.clockAt = { timeUs -> previewOffsetUs(timeUs) }
        previewFinish.removalAt = { timeUs -> clipRemoval.at(clipCurves, timeUs / 1_000L) }
        previewFinish.clipMaskAt = { timeUs -> clipMask.at(clipCurves, timeUs / 1_000L) }
        previewFinish.maskSource = activeClip?.uri?.toString().orEmpty()
        val camera = activeClip?.camera
        previewCamera.poseAt = { timeUs -> camera?.at(clipCurves, timeUs / 1_000L) ?: CameraPose() }
        previewTransform.transformAt = { timeUs -> clipTransform.at(clipCurves, timeUs / 1_000L) }
        previewTransform.parentAt = { timeUs ->
            if (clipFollowsNull) baseRig.at(clipCurves, timeUs / 1_000L).videoTransform() else VideoTransform()
        }
    }
    val previewEdit = rememberUpdatedState(listOf(compareColor, compareEffects, clipLook, rotationDegrees, clipTransform, activeClip?.camera, clipCurves, clipChroma, clipRemoval, clipMask,
        if (clipFollowsNull) baseRig else null, blendedLayers))
    LaunchedEffect(player) {
        snapshotFlow { previewEdit.value }.conflate().collect {
            // Request fresh frames while adjusting a paused video without flooding the decoder.
            if (!player.playWhenReady && (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_ENDED) && player.duration > 1L) {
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
        textFollowsNull = snapshot.textFollowsNull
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

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var lastSavedDraft by remember(project.id) { mutableStateOf<EditorSnapshot?>(null) }
    fun flushDraft() {
        val saved = lastSavedDraft ?: return
        val snapshot = currentSnapshot()
        if (snapshot != saved) {
            store.saveEdit(project.id, snapshot, snapshot.toJson().toString())
            lastSavedDraft = snapshot
        }
    }
    LaunchedEffect(project.id, store) {
        store.readEdit(project.id)?.let(::restoreSnapshot)
        lastSavedDraft = currentSnapshot()
        snapshotFlow { currentSnapshot() }.collectLatest { snapshot ->
            if (snapshot == lastSavedDraft) return@collectLatest
            delay(600)
            val encoded = withContext(Dispatchers.Default) { snapshot.toJson().toString() }
            // A lifecycle flush or a newer edit can happen during encoding.
            if (snapshot == currentSnapshot() && snapshot != lastSavedDraft) {
                store.saveEdit(project.id, snapshot, encoded)
                lastSavedDraft = snapshot
            }
        }
    }
    DisposableEffect(project.id, store, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) flushDraft()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            flushDraft()
        }
    }

    fun loadClip(index: Int, fromMs: Long? = null, autoplay: Boolean = false, continueJoinPreview: Boolean = false) {
        val clip = clips.getOrNull(index) ?: return
        if (!continueJoinPreview) joinPreviewEnd = null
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
            val previewEnd = joinPreviewEnd
            if (previewEnd != null && selected == previewEnd.first && player.playWhenReady &&
                (player.currentPosition >= previewEnd.second || player.playbackState == Player.STATE_ENDED)) {
                player.pause()
                positionMs = player.currentPosition.coerceAtMost(clip.endMs)
                joinPreviewEnd = null
            } else if (player.playWhenReady && (player.playbackState == Player.STATE_ENDED ||
                    (player.isPlaying && clip.endMs > clip.startMs && player.currentPosition >= clip.endMs))) {
                if (selected < clips.lastIndex) {
                    loadClip(selected + 1, autoplay = true, continueJoinPreview = true)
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
    var overlayLoading by remember { mutableStateOf(false) }
    var overlayError by remember { mutableStateOf<String?>(null) }
    val overlayScope = rememberCoroutineScope()

    fun editVideoOverlay(edit: (VideoOverlayLayer?) -> VideoOverlayLayer?) {
        val clip = clips.getOrNull(selected) ?: return
        clips = clips.toMutableList().also { it[selected] = clip.copy(videoOverlay = edit(clip.videoOverlay)) }
    }

    fun addVideoOverlay(uri: Uri) {
        val clip = clips.getOrNull(selected) ?: return
        val index = selected
        val insertionPoint = positionMs
        overlayLoading = true
        overlayError = null
        player.pause()
        overlayScope.launch {
            try {
                val media = withContext(Dispatchers.IO) { readVideoOverlay(context, uri) }
                if (media == null) {
                    overlayError = "This video couldn’t be opened as an overlay."
                    return@launch
                }
                // The editor may have moved on while the file was being read.
                val target = clips.getOrNull(index)
                if (selected != index || target?.uri != clip.uri || target.startMs != clip.startMs || activeTool != "Overlay") return@launch
                runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                val at = if (target.endMs > target.startMs && insertionPoint >= target.endMs) {
                    (target.endMs - media.durationMs).coerceAtLeast(target.startMs)
                } else insertionPoint.coerceAtLeast(target.startMs)
                rememberEdit()
                editVideoOverlay { VideoOverlayLayer(uri, media.durationMs, media.aspect, at) }
                positionMs = at
                player.seekTo(at)
            } finally {
                overlayLoading = false
            }
        }
    }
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

    fun saveClipRange(newStart: Long = startMs, newEnd: Long = if (endMs > 0) endMs else durationMs, seekToEnd: Boolean = false) {
        val clip = clips.getOrNull(selected) ?: return
        val sourceEnd = if (durationMs > 0) durationMs else newEnd
        if (newStart < 0L || newEnd <= newStart || newEnd > sourceEnd) {
            Toast.makeText(context, "Choose a valid range inside the clip", Toast.LENGTH_SHORT).show()
            return
        }
        if (newStart == clip.startMs && newEnd == clip.endMs) return
        rememberEdit()
        startMs = newStart
        endMs = newEnd
        positionMs = if (seekToEnd) newEnd - 1L else newStart
        clips = clips.toMutableList().also { it[selected] = clip.copy(startMs = newStart, endMs = newEnd) }
        player.seekTo(positionMs)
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
            clip.copy(endMs = positionMs, join = TransitionJoin(),
                textLayers = clip.textLayers.mapNotNull { it.within(clip.startMs, positionMs) },
                shapes = clip.shapes.mapNotNull { it.within(clip.startMs, positionMs) },
                videoOverlay = clip.videoOverlay?.takeIf { it.startMs < positionMs }),
            clip.copy(startMs = positionMs, endMs = end,
                textLayers = clip.textLayers.mapNotNull { it.within(positionMs, end) },
                shapes = clip.shapes.mapNotNull { it.within(positionMs, end) },
                videoOverlay = clip.videoOverlay?.let { layer ->
                    val shiftedSource = layer.sourceStartMs +
                        ((clip.overlayTimeUs(positionMs) - clip.overlayTimeUs(layer.startMs)).coerceAtLeast(0L) / 1_000L)
                    if (shiftedSource >= layer.durationMs || (layer.endMs?.let { positionMs >= it } == true)) null
                    else layer.copy(startMs = maxOf(positionMs, layer.startMs), sourceStartMs = shiftedSource)
                })
        )
        rememberEdit()
        clips = clips.toMutableList().also { it.removeAt(selected); it.addAll(selected, parts) }
        loadClip(selected)
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun moveClip(from: Int, to: Int) {
        if (from !in clips.indices || to !in clips.indices || from == to) return
        rememberEdit()
        clips = clips.toMutableList().also { val item = it.removeAt(from); it.add(to, item) }
        loadClip(to)
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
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
        val hasOverlays = projectClips.any { it.videoOverlayWindow() != null }
        if (hasOverlays && projectClips.any { it.length() == 0L }) {
            exportError = "A clip is still loading. Try exporting again when its duration appears."
            return
        }
        val mixedCanvasAspect = if (hasOverlays) canvasRatio.aspect ?: sourceAspect else null
        var projectTimeUs = 0L
        val exportOverlays = buildList {
            projectClips.forEach { clip ->
                val layer = clip.videoOverlay
                val window = clip.videoOverlayWindow()
                if (layer != null && window != null) add(ExportOverlay(layer, projectTimeUs + window.offsetUs, window))
                projectTimeUs += clip.playbackOffsetUs(clip.length())
            }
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
        val musicSections = mutableListOf<AudioSection>()
        val fillBitmaps = mutableMapOf<Uri, Bitmap?>()
        fun fillBitmap(uri: Uri): Bitmap? = fillBitmaps.getOrPut(uri) { readFillBitmap(context, uri) }
        val blendRasters = mutableMapOf<BlendArtwork, Bitmap?>()
        fun blendRaster(art: BlendArtwork): Bitmap? = blendRasters.getOrPut(art) {
            art.raster(art.fill.imageUri?.takeIf { art.fill.mode == FillMode.Image }?.let(::fillBitmap))
        }
        val videoItems = finalClips.mapIndexed { index, media ->
            val clip = projectClips[index]
            val speedProvider = clip.exportSpeedProvider()
            val builder = EditedMediaItem.Builder(media)
                .setRemoveAudio(removeOriginalAudio)
                .setSpeed(speedProvider)
            val effects = mutableListOf<androidx.media3.common.Effect>()
            fun mapCurves(curves: EditCurves): EditCurves = curves.mapValues { (channel, points) ->
                (listOf(EditKeyframe(clip.startMs, points.valueAt(clip.startMs, channel.stepped))) +
                    points.filter { it.timeMs > clip.startMs && it.timeMs < clip.endMs } +
                    EditKeyframe(clip.endMs, points.valueAt(clip.endMs, channel.stepped)))
                    .map { point ->
                        val outputTimeUs = androidx.media3.common.util.SpeedProviderUtil.getDurationAfterSpeedProviderApplied(
                            speedProvider, (point.timeMs - clip.startMs).coerceAtLeast(0) * 1_000L
                        )
                        point.copy(timeMs = outputTimeUs / 1_000L)
                    }.distinctBy { it.timeMs }
            }
            val exportCurves = mapCurves(clip.curves)
            fun rigAt(timeUs: Long, linked: Boolean) =
                if (nullCreated && linked) baseRig.at(exportCurves, timeUs / 1_000) else LayerRig.Identity
            val outputLength = clip.playbackOffsetUs(clip.length()) / 1_000L
            val musicBase = clip.musicGain ?: musicVolume
            if (outputLength > 0) musicSections.add(AudioSection(outputLength, musicBase, exportCurves[EditChannel.MusicVolume].orEmpty()))
            if (rotationDegrees != 0) {
                effects.add(ScaleAndRotateTransformation.Builder().setRotationDegrees(rotationDegrees.toFloat()).build())
            }
            if (clip.transform != VideoTransform() || exportCurves.keys.any { it.videoTransform } || (nullCreated && clip.followsNull)) {
                effects.add(VideoTransformEffect(clip.transform).apply {
                    transformAt = { timeUs -> clip.transform.at(exportCurves, timeUs / 1_000L) }
                    parentAt = { timeUs -> rigAt(timeUs, clip.followsNull).videoTransform() }
                })
            }
            clip.camera?.let { camera ->
                effects.add(CameraObjectEffect().apply { poseAt = { timeUs -> camera.at(exportCurves, timeUs / 1_000) } })
            }
            (mixedCanvasAspect ?: canvasRatio.aspect)?.let { aspect ->
                effects.add(Presentation.createForAspectRatio(aspect, Presentation.LAYOUT_SCALE_TO_FIT))
            }
            effects.add(Presentation.createForHeight(exportResolution))
            val baseLook = clip.look ?: projectLook
            if (baseLook != VideoLook() || exportCurves.isNotEmpty() || clip.chroma.enabled || clip.backgroundRemoval.enabled || clip.mask.enabled) {
                effects.add(FinishEffects(baseLook, catalogEnabled = usesEffectCatalog(baseLook, exportCurves),
                    motionCatalog = motionCatalogGroups(baseLook, exportCurves),
                    outputCatalog = outputCatalogGroups(baseLook, exportCurves)).apply {
                    effectDurationSeconds = outputLength / 1_000f
                    lookAt = { timeUs -> baseLook.at(exportCurves, timeUs / 1_000L) }
                    keyAt = { timeUs -> clip.chroma.at(exportCurves, timeUs / 1_000L) }
                    removalAt = { timeUs -> clip.backgroundRemoval.at(exportCurves, timeUs / 1_000L) }
                    clipMaskAt = { timeUs -> clip.mask.at(exportCurves, timeUs / 1_000L) }
                })
            }
            if (usesTemporalEffects(baseLook, exportCurves)) {
                effects.add(TemporalCatalogEffect().apply {
                    finishAt = { timeUs -> baseLook.temporalFinish(exportCurves, timeUs / 1_000L) }
                })
            }
            if (!hasOverlays) fps?.let { effects.add(androidx.media3.effect.FrameDropEffect.createDefaultFrameDropEffect(it.toFloat())) }
            val windows = projectClips.transitionWindows(index) { offset ->
                androidx.media3.common.util.SpeedProviderUtil.getDurationAfterSpeedProviderApplied(speedProvider, offset * 1_000)
            }
            if (windows.incoming != null || windows.outgoing != null) effects.addAll(TransitionRenderer(windows).effects)
            val visualOverlays = mutableListOf<androidx.media3.effect.TextureOverlay>()
            val useBlend = clip.shapes.any { it.blend != LayerBlend.Normal } ||
                stickerTransforms.take(stickerUris.size).any { it.blend != LayerBlend.Normal }
            fun outputTime(timeMs: Long) = androidx.media3.common.util.SpeedProviderUtil.getDurationAfterSpeedProviderApplied(
                speedProvider, (timeMs - clip.startMs) * 1_000L
            )
            if (useBlend) {
                val layers = buildList {
                    stickerUris.forEachIndexed { index, uri ->
                        val model = stickerTransforms.getOrNull(index) ?: StickerTransform()
                        blendRaster(model.blendArtwork(uri))?.let { bitmap ->
                            add(imageBlendSource(model, bitmap, mapCurves(clip.layerCurves[index].orEmpty())) { timeMs ->
                                rigAt(timeMs * 1_000, model.followsNull)
                            })
                        }
                    }
                    clip.shapes.mapNotNull { it.within(clip.startMs, clip.endMs) }.forEach { shape ->
                        blendRaster(shape.blendArtwork())?.let { bitmap ->
                            add(shapeBlendSource(shape.copy(curves = mapCurves(shape.curves)), bitmap,
                                outputTime(shape.startMs), outputTime(shape.endMs)))
                        }
                    }
                }
                if (layers.isNotEmpty()) effects.add(BlendLayerEffect().apply { sources = layers })
            }
            if (!useBlend) stickerUris.forEachIndexed { layerIndex, stickerUri ->
                val transform = stickerTransforms.getOrNull(layerIndex) ?: StickerTransform()
                try {
                    val fill = transform.fill
                    if (fill?.mode == FillMode.None) return@forEachIndexed
                    val bitmap = if (fill == null) {
                        context.contentResolver.openInputStream(stickerUri)?.use { BitmapFactory.decodeStream(it) }
                    } else null
                    if (fill == null && bitmap == null) return@forEachIndexed
                    val fillImage = fill?.takeIf { it.mode == FillMode.Image }?.let { fillBitmap(it.imageUri ?: stickerUri) }
                    val curve = mapCurves(clip.layerCurves[layerIndex].orEmpty())
                    visualOverlays.add(object : BitmapOverlay() {
                        private var styledBitmap: Bitmap? = null
                        private var side = 1
                        private var baseScale = IMAGE_LAYER_FRACTION

                        override fun configure(size: androidx.media3.common.util.Size) {
                            super.configure(size)
                            if (fill != null) {
                                val target = minOf(size.width, size.height) * IMAGE_LAYER_FRACTION
                                side = target.roundToInt().coerceIn(1, 768)
                                baseScale = target / side
                                styledBitmap?.recycle()
                                styledBitmap = null
                            }
                        }

                        override fun getBitmap(presentationTimeUs: Long): Bitmap =
                            bitmap ?: styledBitmap ?: Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
                                .also { raster ->
                                    checkNotNull(fill)
                                    android.graphics.Canvas(raster).paintFillRectangle(fill, fillImage, side.toFloat(), side.toFloat())
                                    styledBitmap = raster
                                }

                        override fun getVertexTransformation(presentationTimeUs: Long): FloatArray =
                            rigAt(presentationTimeUs, transform.followsNull).vertexTransform(super.getVertexTransformation(presentationTimeUs))

                        override fun getOverlaySettings(presentationTimeUs: Long): androidx.media3.common.OverlaySettings {
                            val layer = transform.at(curve, presentationTimeUs / 1_000L)
                            val rig = rigAt(presentationTimeUs, transform.followsNull)
                            val scale = if (fill == null) {
                                (baseScale * layer.scale * perspectiveScale(rig.depth)).coerceIn(.08f, .9f)
                            } else baseScale * layer.scale * perspectiveScale(rig.depth)
                            return androidx.media3.effect.StaticOverlaySettings.Builder()
                                .setBackgroundFrameAnchor((layer.x + rig.x).coerceIn(-.9f, .9f), (layer.y + rig.y).coerceIn(-.9f, .9f))
                                .setScale(scale, scale).setRotationDegrees(layer.rotation + rig.rotation)
                                .setAlphaScale(layer.opacity).build()
                        }

                        override fun release() {
                            super.release()
                            styledBitmap?.recycle()
                            styledBitmap = null
                            bitmap?.recycle()
                        }
                    })
                } catch (_: Exception) { }
            }
            if (overlayText.isNotBlank()) {
                val text = SpannableString(overlayText)
                text.setSpan(ForegroundColorSpan(android.graphics.Color.WHITE), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                val textOverlay = object : TextOverlay() {
                    override fun getText(presentationTimeUs: Long): SpannableString = text
                    override fun getVertexTransformation(presentationTimeUs: Long): FloatArray =
                        rigAt(presentationTimeUs, textFollowsNull).vertexTransform(super.getVertexTransformation(presentationTimeUs))
                    override fun getOverlaySettings(presentationTimeUs: Long): androidx.media3.common.OverlaySettings {
                        val progress = (presentationTimeUs.toFloat() / (outputLength * 1_000L).coerceAtLeast(1L)).coerceIn(0f, 1f)
                        val legacyKey = if (effectKeyframes.isEmpty()) EffectKeyframe(progress, overlayX, overlayY, 1f, 0f)
                            else interpolateEffect(effectKeyframes, progress)
                        val key = legacyKey.at(exportCurves, presentationTimeUs / 1_000L)
                        val rig = rigAt(presentationTimeUs, textFollowsNull)
                        val scale = (key.scale * perspectiveScale(rig.depth)).coerceIn(0.2f, 2.8f)
                        return androidx.media3.effect.StaticOverlaySettings.Builder()
                            .setBackgroundFrameAnchor((key.x + rig.x).coerceIn(-0.9f, 0.9f), (key.y + rig.y).coerceIn(-0.9f, 0.9f))
                            .setRotationDegrees(key.rotation + rig.rotation)
                            .setScale(scale, scale)
                            .setAlphaScale(key.opacity)
                            .build()
                    }
                }
                visualOverlays.add(textOverlay)
            }
            clip.textLayers.mapNotNull { it.within(clip.startMs, clip.endMs) }.forEach { layer ->
                visualOverlays.add(layer.copy(curves = mapCurves(layer.curves)).asOverlay(
                    outputTime(layer.startMs), outputTime(layer.endMs)
                ) { timeUs -> rigAt(timeUs, layer.followsNull) })
            }
            if (clip.drawings.isNotEmpty()) visualOverlays.add(DrawingOverlay(clip.drawings) { timeUs ->
                baseLook.at(exportCurves, timeUs / 1_000).drawingFinish(EditChannel.DrawingProgress in exportCurves)
            })
            val shapes = clip.shapes.mapNotNull { it.within(clip.startMs, clip.endMs) }.map { shape ->
                ExportShape(shape.copy(curves = mapCurves(shape.curves)), outputTime(shape.startMs), outputTime(shape.endMs))
            }
            if (!useBlend && shapes.isNotEmpty()) {
                val images = shapes.mapNotNull { it.layer.fill?.takeIf { fill -> fill.mode == FillMode.Image }?.imageUri }
                    .distinct().mapNotNull { uri -> fillBitmap(uri)?.let { uri to it } }.toMap()
                visualOverlays.add(ShapesOverlay(shapes, images))
            }
            clip.captionOverlay(speedProvider)?.let(visualOverlays::add)
            if (visualOverlays.isNotEmpty()) effects.add(OverlayEffect(visualOverlays))
            val audio = if (clip.volume == 1f && EditChannel.ClipVolume !in exportCurves) emptyList() else listOf(
                AudioAutomation { timeMs -> exportCurves.value(EditChannel.ClipVolume, timeMs, clip.volume) }
            )
            builder.setEffects(Effects(audio, effects)).build()
        }
        val videoSequence = EditedMediaItemSequence.withAudioAndVideoFrom(videoItems)
        val sequences = mutableListOf<EditedMediaItemSequence>()
        if (mixedCanvasAspect != null) {
            // Media3 composites its primary (first video) sequence above the other inputs.
            sequences.add(overlaySequence(exportOverlays, projectTimeUs, mixedCanvasAspect, exportResolution))
        }
        sequences.add(videoSequence)
        musicUri?.let { uri ->
            val gainAt = musicGainSchedule(musicSections, musicVolume)
            val audioItem = EditedMediaItem.Builder(MediaItem.fromUri(uri))
                .setEffects(Effects(listOf(AudioAutomation(gainAt)), emptyList()))
                .build()
            sequences.add(EditedMediaItemSequence.withAudioFrom(listOf(audioItem)).buildUpon().setIsLooping(true).build())
        }
        val composition = androidx.media3.transformer.Composition.Builder(sequences).apply {
            if (mixedCanvasAspect != null) {
                setVideoCompositorSettings(overlayCompositor(exportOverlays))
                fps?.let { setEffects(Effects(emptyList(), listOf(androidx.media3.effect.FrameDropEffect.createDefaultFrameDropEffect(it.toFloat())))) }
                setHdrMode(androidx.media3.transformer.Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            }
        }.build()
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

    data class TextDraft(val clipIndex: Int, val uri: Uri, val layer: TimedTextLayer, val legacy: Boolean = false)
    var textDraft by remember { mutableStateOf<TextDraft?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    fun updateTextLayer(id: String, edit: (TimedTextLayer) -> TimedTextLayer) {
        val clip = clips.getOrNull(selected) ?: return
        clips = clips.toMutableList().also { list ->
            list[selected] = clip.copy(textLayers = clip.textLayers.map { if (it.id == id) edit(it) else it })
        }
    }
    fun beginTextEdit(layer: TimedTextLayer? = null, legacy: Boolean = false) {
        val clip = clips.getOrNull(selected) ?: return
        val text = layer ?: newTextLayer(java.util.UUID.randomUUID().toString(), positionMs, startMs, endMs) ?: return
        if (legacy) selectedTextId = null else selectedTextId = layer?.id
        player.pause()
        if (!legacy && !text.visibleAt(positionMs)) {
            positionMs = text.startMs.coerceIn(startMs, endMs)
            player.seekTo(positionMs)
        }
        textDraft = TextDraft(selected, clip.uri, if (legacy) text.copy(text = overlayText, x = overlayX, y = overlayY) else text, legacy)
        activeTool = "Text"
    }
    fun finishTextEdit(save: Boolean) {
        val draft = textDraft ?: return
        keyboard?.hide()
        textDraft = null
        val clip = clips.getOrNull(draft.clipIndex) ?: return
        val value = draft.layer.text.trim()
        if (!save || value.isBlank() || clip.uri != draft.uri || selected != draft.clipIndex) return
        rememberEdit()
        if (draft.legacy) overlayText = value
        else {
            val layer = draft.layer.copy(text = value)
            clips = clips.toMutableList().also { list ->
                list[selected] = clip.copy(textLayers = if (clip.textLayers.any { it.id == layer.id }) {
                    clip.textLayers.map { if (it.id == layer.id) layer else it }
                } else clip.textLayers + layer)
            }
            selectedTextId = layer.id
        }
    }
    var joinIndex by remember { mutableIntStateOf(0) }
    var selectedEffect by remember { mutableStateOf<FinishEffect?>(null) }
    var effectFilter by remember { mutableStateOf(EffectGalleryFilter.All) }
    var maskControl by remember { mutableStateOf(EditChannel.MaskSize) }
    var colorControl by remember { mutableStateOf(EditChannel.Brightness) }
    var cameraChannel by remember { mutableStateOf(EditChannel.CameraX) }
    var trackFrom by remember(selected) { mutableStateOf<Long?>(null) }
    var trackingJob by remember { mutableStateOf<Job?>(null) }
    var trackProgress by remember { mutableFloatStateOf(0f) }
    var trackingMessage by remember(selected) { mutableStateOf<String?>(null) }
    var showShapePicker by remember { mutableStateOf(false) }
    var selectedShapeId by remember(selected) { mutableStateOf<String?>(null) }
    var shapeChannel by remember { mutableStateOf(EditChannel.ShapeSize) }
    val availableShapes = activeClip?.shapes.orEmpty().filter { it.startMs < endMs && it.endMs > startMs }
    val selectedShape = availableShapes.firstOrNull { it.id == selectedShapeId } ?: availableShapes.lastOrNull()
    var drawMode by remember { mutableStateOf(DrawMode.Freehand) }
    var drawColor by remember { mutableIntStateOf(0xFFFFFFFF.toInt()) }
    var drawWidth by remember { mutableFloatStateOf(.014f) }
    var closePath by remember { mutableStateOf(false) }
    var fillPath by remember { mutableStateOf(false) }
    var vectorNodes by remember(selected, activeClip?.uri) { mutableStateOf(emptyList<DrawPoint>()) }
    val draftPath = DrawPath(vectorNodes, drawColor, drawWidth, closePath, fillPath)
    val drawingScope = rememberCoroutineScope()

    fun updateEditorClip(edit: (Clip) -> Clip) {
        val clip = clips.getOrNull(selected) ?: return
        clips = clips.toMutableList().also { it[selected] = edit(clip) }
    }

    fun updateShape(id: String, edit: (ShapeLayer) -> ShapeLayer) {
        updateEditorClip { clip -> clip.copy(shapes = clip.shapes.map { if (it.id == id) edit(it) else it }) }
    }

    val defaultImageFill = LayerFill(mode = FillMode.Image, imageFit = ImageFillFit.Fit)
    fun setShapeFill(id: String, new: LayerFill) {
        val shape = clips.getOrNull(selected)?.shapes?.firstOrNull { it.id == id } ?: return
        if (shape.appearance == new) return
        rememberEdit()
        updateShape(id) {
            it.copy(fill = new, color = if (new.mode == FillMode.Solid) new.color else it.color)
        }
    }
    fun setImageFill(index: Int, new: LayerFill) {
        if (index !in stickerUris.indices) return
        val previous = stickerTransforms.getOrNull(index) ?: StickerTransform()
        if ((previous.fill ?: defaultImageFill) == new) return
        rememberEdit()
        stickerTransforms = stickerTransforms.toMutableList().also {
            while (it.size <= index) it.add(StickerTransform())
            it[index] = previous.copy(fill = new)
        }
    }

    data class FillImageTarget(val index: Int, val shapeId: String? = null, val imageUri: Uri? = null)
    var fillImageTarget by remember { mutableStateOf<FillImageTarget?>(null) }
    val fillImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = fillImageTarget
        fillImageTarget = null
        if (uri != null && target != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            if (target.shapeId != null && selected == target.index) {
                clips.getOrNull(target.index)?.shapes?.firstOrNull { it.id == target.shapeId }?.let {
                    setShapeFill(it.id, it.appearance.copy(mode = FillMode.Image, imageUri = uri))
                }
            } else if (target.shapeId == null && stickerUris.getOrNull(target.index) == target.imageUri) {
                val fill = stickerTransforms.getOrNull(target.index)?.fill ?: defaultImageFill
                setImageFill(target.index, fill.copy(mode = FillMode.Image, imageUri = uri))
            }
        }
    }

    fun selectShape(shape: ShapeLayer) {
        if (activeTool !in setOf("Shape Fill", "Shape Blend")) activeTool = "Shapes"
        selectedShapeId = shape.id
        player.pause()
        if (!shape.visibleAt(positionMs) || positionMs !in startMs until endMs) {
            positionMs = maxOf(startMs, shape.startMs)
            player.seekTo(positionMs)
        }
    }

    fun openShapes() {
        activeTool = "Shapes"
        player.pause()
        if (selectedShape == null) showShapePicker = true else selectShape(selectedShape)
    }

    if (showShapePicker) ShapePicker(onDismiss = { showShapePicker = false }) { kind ->
        val clip = clips.getOrNull(selected)
        if (clip != null) {
            newShapeLayer(java.util.UUID.randomUUID().toString(), kind, positionMs, startMs, endMs)?.let { shape ->
                rememberEdit()
                updateEditorClip { it.copy(shapes = it.shapes + shape) }
                selectShape(shape)
            }
        }
        showShapePicker = false
    }

    fun saveDrawing(path: DrawPath) {
        val clip = clips.getOrNull(selected) ?: return
        if (path.points.isEmpty() || clip.drawings.size >= 128) return
        rememberEdit()
        updateEditorClip { it.copy(drawings = it.drawings + path) }
    }

    fun runCameraTrack(clip: Clip, time: Long, seed: TrackPoint) {
        trackFrom = null
        player.pause()
        val index = selected
        trackingMessage = null
        trackProgress = 0f
        trackingJob = drawingScope.launch {
            try {
                val end = minOf(clip.endMs, time + CAMERA_TRACK_LIMIT_MS)
                val points = trackCameraPoint(context, clip.uri, time, end, seed) { progress ->
                    withContext(Dispatchers.Main) { trackProgress = progress }
                }
                if (selected != index || clips.getOrNull(index) != clip) return@launch
                if (points.size < 2) {
                    trackingMessage = "Couldn’t follow this point. Try a sharp, visible detail."
                } else {
                    rememberEdit()
                    val camera = clip.camera ?: CameraPose(zoom = 1.25f)
                    updateEditorClip {
                        it.copy(camera = camera, curves = trackingCameraCurves(it.curves, points, clip.startMs, camera))
                    }
                    trackingMessage = "Tracked %.1f s. Pan keyframes are ready to edit."
                        .format((points.last().timeMs - time) / 1_000f)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (selected == index) trackingMessage = "Couldn’t read the frames for tracking."
            } finally {
                trackingJob = null
            }
        }
    }

    trackFrom?.let { time ->
        activeClip?.let { clip ->
            CameraTrackPicker(clip, time, onDismiss = { trackFrom = null }) { seed -> runCameraTrack(clip, time, seed) }
        }
    }
    var nullControl by remember { mutableStateOf("Move") }
    var linkClips by remember { mutableStateOf(false) }
    var transformAxis by remember { mutableStateOf(EditChannel.Z) }
    var keyframeGroup by remember { mutableStateOf("Video") }
    var keyframeChannel by remember { mutableStateOf(EditChannel.Z) }
    var positionAxis by remember { mutableStateOf(EditChannel.PositionX) }
    var showPosition by remember { mutableStateOf(false) }
    fun updateChroma(change: (ChromaKey) -> ChromaKey) {
        clips = clips.mapIndexed { index, clip ->
            if (linkClips || index == selected) {
                val chroma = change(clip.chroma)
                clip.copy(chroma = chroma, backgroundRemoval =
                    if (chroma.enabled) clip.backgroundRemoval.copy(enabled = false) else clip.backgroundRemoval)
            } else clip
        }
    }
    fun updateRemoval(change: (BackgroundRemoval) -> BackgroundRemoval) {
        clips = clips.mapIndexed { index, clip ->
            if (linkClips || index == selected) {
                val removal = change(clip.backgroundRemoval)
                clip.copy(backgroundRemoval = removal, chroma =
                    if (removal.enabled) clip.chroma.copy(enabled = false) else clip.chroma)
            } else clip
        }
    }
    fun updateMask(change: (ClipMask) -> ClipMask) {
        clips = clips.mapIndexed { index, clip ->
            if (linkClips || index == selected) clip.copy(mask = change(clip.mask)) else clip
        }
    }
    val backdropPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && selected in clips.indices) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            rememberEdit()
            if (activeTool == "Background Remover") updateRemoval { it.copy(backdrop = uri) }
            else updateChroma { it.copy(backdrop = uri) }
        }
    }
    var textChannel by remember { mutableStateOf(EditChannel.TextScale) }
    var layerChannel by remember { mutableStateOf(EditChannel.LayerX) }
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
            clips = clips.map { clip -> clip.copy(look = change(clip.look ?: projectLook)) }
        } else if (selected in clips.indices) {
            clips = clips.toMutableList().also { it[selected] = it[selected].copy(look = change(clipLook)) }
        }
    }
    fun resetColor(channel: EditChannel? = null) {
        rememberEdit()
        compareColor = false
        changeLook { look -> if (channel == null) look.withoutAdjustments() else look.withValue(channel, channel.neutral) }
        clips = clips.mapIndexed { index, clip ->
            if (index == selected) clip.copy(curves = clip.curves.filterKeys {
                if (channel == null) !it.adjustment else it != channel
            }) else clip
        }
    }
    fun curvesFor(clip: Clip?, channel: EditChannel): EditCurves =
        when {
            channel.layer -> clip?.layerCurves?.get(selectedStickerIndex).orEmpty()
            channel.shape -> selectedShape?.curves.orEmpty()
            channel.textEffect -> effectTextLayer?.curves.orEmpty()
            channel.text && selectedTextLayer != null -> selectedTextLayer.curves
            else -> clip?.curves.orEmpty()
        }
    fun presetTextPoints(clip: Clip?, channel: EditChannel): List<EditKeyframe> {
        if (clip == null || !channel.text || selectedTextLayer != null) return emptyList()
        return effectKeyframes.map { key ->
            val value = when (channel) {
                EditChannel.TextX -> key.x
                EditChannel.TextY -> key.y
                EditChannel.TextScale -> key.scale
                EditChannel.TextRotation -> key.rotation
                else -> key.opacity
            }
            EditKeyframe(clip.startMs + (clip.length() * key.progress).toLong(), value)
        }.sortedBy { it.timeMs }.distinctBy { it.timeMs }
    }
    fun pointsFor(clip: Clip?, channel: EditChannel): List<EditKeyframe> =
        curvesFor(clip, channel)[channel] ?: presetTextPoints(clip, channel)
    fun replaceCurves(channel: EditChannel, update: (EditCurves) -> EditCurves) {
        if (channel.shape) {
            selectedShape?.let { layer -> updateShape(layer.id) { it.copy(curves = update(it.curves)) } }
            return
        }
        if (channel.textEffect) {
            effectTextLayer?.let { layer -> updateTextLayer(layer.id) { it.copy(curves = update(it.curves)) } }
            return
        }
        if (channel.text && selectedTextLayer != null) {
            updateTextLayer(selectedTextLayer.id) { it.copy(curves = update(it.curves)) }
            return
        }
        val clip = clips.getOrNull(selected) ?: return
        val updated = update(curvesFor(clip, channel))
        val changed = if (channel.layer) clip.copy(layerCurves =
            if (updated.isEmpty()) clip.layerCurves - selectedStickerIndex else clip.layerCurves + (selectedStickerIndex to updated))
            else clip.copy(curves = updated)
        clips = clips.toMutableList().also { it[selected] = changed }
    }
    fun baseChannelValue(channel: EditChannel, clip: Clip?): Float {
        if (channel.shape) return selectedShape?.pose?.value(channel) ?: channel.neutral
        if (channel.textEffect) return effectTextLayer?.textEffectValue(channel) ?: 0f
        if (channel.text && selectedTextLayer != null) return selectedTextLayer.baseValue(channel)
        val initialText = if (effectKeyframes.isEmpty()) EffectKeyframe(0f, overlayX, overlayY, 1f, 0f) else interpolateEffect(effectKeyframes, 0f)
        return when (channel) {
            EditChannel.ClipVolume -> clip?.volume ?: 1f
            EditChannel.MusicVolume -> clip?.musicGain ?: musicVolume
            EditChannel.TextX -> initialText.x
            EditChannel.TextY -> initialText.y
            EditChannel.TextScale -> initialText.scale
            EditChannel.TextRotation -> initialText.rotation
            EditChannel.TextOpacity -> initialText.opacity
            EditChannel.LayerX -> selectedSticker.x
            EditChannel.LayerY -> selectedSticker.y
            EditChannel.LayerScale -> selectedSticker.scale
            EditChannel.LayerRotation -> selectedSticker.rotation
            EditChannel.LayerOpacity -> selectedSticker.opacity
            EditChannel.NullX -> nullX
            EditChannel.NullY -> nullY
            EditChannel.NullDepth -> nullZ
            EditChannel.NullTiltX -> nullRotationX
            EditChannel.NullTiltY -> nullRotationY
            EditChannel.NullRotation -> nullRotationZ
            EditChannel.KeyTolerance -> clip?.chroma?.tolerance ?: channel.neutral
            EditChannel.KeySoftness -> clip?.chroma?.softness ?: channel.neutral
            EditChannel.CutoutAmount -> clip?.backgroundRemoval?.amount ?: channel.neutral
            EditChannel.CutoutFeather -> clip?.backgroundRemoval?.feather ?: channel.neutral
            else -> when {
                channel.camera -> (clip?.camera ?: CameraPose()).value(channel)
                channel.mask -> (clip?.mask ?: ClipMask()).value(channel)
                channel.videoTransform -> (clip?.transform ?: VideoTransform()).value(channel)
                else -> (clip?.look ?: projectLook).value(channel)
            }
        }
    }
    val editableTextPose = selectedTextLayer?.poseAt(positionMs) ?: animatedEffect
    fun channelValue(channel: EditChannel): Float = when (channel) {
        EditChannel.TextX -> editableTextPose.x
        EditChannel.TextY -> editableTextPose.y
        EditChannel.TextScale -> editableTextPose.scale
        EditChannel.TextRotation -> editableTextPose.rotation
        EditChannel.TextOpacity -> editableTextPose.opacity
        else -> curvesFor(activeClip, channel).value(channel, positionMs, baseChannelValue(channel, activeClip))
    }
    fun graphStart(channel: EditChannel): Long = when {
        channel.textEffect -> maxOf(startMs, effectTextLayer?.startMs ?: endMs)
        channel.text -> maxOf(startMs, selectedTextLayer?.startMs ?: startMs)
        channel.shape -> maxOf(startMs, selectedShape?.startMs ?: startMs)
        else -> startMs
    }
    fun graphEnd(channel: EditChannel): Long = when {
        channel.textEffect -> minOf(endMs, effectTextLayer?.endMs ?: startMs)
        channel.text -> minOf(endMs, selectedTextLayer?.endMs ?: endMs)
        channel.shape -> minOf(endMs, selectedShape?.endMs ?: endMs)
        else -> endMs
    }
    fun saveChannelKey(channel: EditChannel, value: Float) {
        val clip = clips.getOrNull(selected) ?: return
        val from = graphStart(channel)
        val to = graphEnd(channel)
        if (to <= from) return
        val time = positionMs.coerceIn(from, to)
        replaceCurves(channel) { curves ->
            val preset = presetTextPoints(clip, channel)
            val seeded = if (channel !in curves && preset.isNotEmpty()) curves + (channel to preset) else curves
            seeded.withKey(channel, time, value, from, baseChannelValue(channel, clip))
        }
    }
    fun changeChannel(channel: EditChannel, value: Float) {
        val clip = clips.getOrNull(selected) ?: return
        if (channel.adjustment) compareColor = false
        if (channel.effect != null) compareEffects = false
        if (channel in curvesFor(clip, channel) || channel.text) {
            saveChannelKey(channel, value)
            return
        }
        if (channel.textEffect) {
            val effect = requireNotNull(channel.effect)
            effectTextLayer?.let { layer -> updateTextLayer(layer.id) { it.withTextEffect(effect, value) } }
            return
        }
        if (channel.layer) {
            val updated = when (channel) {
                EditChannel.LayerX -> selectedSticker.copy(x = value)
                EditChannel.LayerY -> selectedSticker.copy(y = value)
                EditChannel.LayerScale -> selectedSticker.copy(scale = value)
                EditChannel.LayerRotation -> selectedSticker.copy(rotation = value)
                else -> selectedSticker.copy(opacity = value)
            }
            stickerTransforms = stickerTransforms.toMutableList().also {
                while (it.size <= selectedStickerIndex) it.add(StickerTransform())
                it[selectedStickerIndex] = updated
            }
            return
        }
        when (channel) {
            EditChannel.ClipVolume -> clips = clips.toMutableList().also { it[selected] = clip.copy(volume = value) }
            EditChannel.MusicVolume -> clips = clips.toMutableList().also { it[selected] = clip.copy(musicGain = value) }
            EditChannel.NullX -> nullX = value
            EditChannel.NullY -> nullY = value
            EditChannel.NullDepth -> nullZ = value
            EditChannel.NullTiltX -> nullRotationX = value
            EditChannel.NullTiltY -> nullRotationY = value
            EditChannel.NullRotation -> nullRotationZ = value
            EditChannel.KeyTolerance -> updateChroma { it.copy(tolerance = value) }
            EditChannel.KeySoftness -> updateChroma { it.copy(softness = value) }
            EditChannel.CutoutAmount -> updateRemoval { it.copy(amount = value) }
            EditChannel.CutoutFeather -> updateRemoval { it.copy(feather = value) }
            else -> when {
                channel.shape -> selectedShape?.let { layer ->
                    updateShape(layer.id) { it.copy(pose = it.pose.changed(channel, value)) }
                }
                channel.camera -> updateEditorClip { it.copy(camera = (it.camera ?: CameraPose()).changed(channel, value)) }
                channel.mask -> updateMask { it.withValue(channel, value) }
                channel.videoTransform -> updateVideoTransform { it.withValue(channel, value) }
                else -> changeLook { it.withValue(channel, value) }
            }
        }
    }
    fun toggleChannelKey(channel: EditChannel) {
        val clip = clips.getOrNull(selected) ?: return
        val from = graphStart(channel)
        val to = graphEnd(channel)
        if (to <= from) return
        val time = positionMs.coerceIn(from, to)
        val points = pointsFor(clip, channel)
        rememberEdit()
        if (points.any { it.timeMs == time }) {
            val remaining = points.filterNot { it.timeMs == time }
            replaceCurves(channel) {
                when {
                    remaining.isNotEmpty() -> it + (channel to remaining)
                    presetTextPoints(clip, channel).isNotEmpty() -> it + (channel to listOf(EditKeyframe(clip.startMs, baseChannelValue(channel, clip))))
                    else -> it - channel
                }
            }
        } else saveChannelKey(channel, channelValue(channel))
    }
    @Composable
    fun AnimatedValue(channel: EditChannel, label: String = channel.label) {
        val value = channelValue(channel)
        val points = pointsFor(activeClip, channel)
        val from = graphStart(channel)
        val to = graphEnd(channel)
        val keyed = points.any { it.timeMs == positionMs.coerceIn(from, to.coerceAtLeast(from)) }
        val display = when (channel) {
            EditChannel.X, EditChannel.Y, EditChannel.Z, EditChannel.TextRotation, EditChannel.LayerRotation,
            EditChannel.NullTiltX, EditChannel.NullTiltY, EditChannel.NullRotation, EditChannel.MaskRotation, EditChannel.CameraRoll, EditChannel.ShapeRotation -> "${value.roundToInt()}°"
            EditChannel.Filter -> VideoFilter.entries[value.toInt().coerceIn(VideoFilter.entries.indices)].label
            EditChannel.Mirror -> if (value >= .5f) "On" else "Off"
            EditChannel.Brightness, EditChannel.Contrast, EditChannel.Saturation -> "${((value - channel.neutral) * 100).roundToInt()}%"
            else -> "${(value * 100).roundToInt()}%"
        }
        EditValue(label, display, value, channel.range, ::rememberEdit,
            { changeChannel(channel, it) }, reference = channel.neutral, showSlider = !channel.stepped, keyButton = {
                IconButton(onClick = { toggleChannelKey(channel) }, modifier = Modifier.size(42.dp),
                    enabled = to > from) {
                    Icon(Icons.Default.Diamond, if (keyed) "Remove keyframe" else "Add keyframe",
                        tint = if (keyed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            })
        KeyframeStrip(points, from, to, positionMs, channel, ::rememberEdit, { updated ->
            replaceCurves(channel) { it + (channel to updated) }
        }) { time ->
            positionMs = time
            player.seekTo(time)
        }
    }
    fun resetNull() {
        nullX = 0f; nullY = 0f; nullZ = 0f
        nullRotationX = 0f; nullRotationY = 0f; nullRotationZ = 0f
    }
    fun openOrCreateNull() {
        if (nullCreated) {
            activeTool = "Null"
            return
        }
        if (selected !in clips.indices) return
        rememberEdit()
        nullCreated = true
        clips = clips.toMutableList().also { it[selected] = it[selected].copy(followsNull = true) }
        activeTool = "Media"
    }
    fun removeNull() {
        rememberEdit()
        nullCreated = false
        textFollowsNull = false
        stickerTransforms = stickerTransforms.map { it.copy(followsNull = false) }
        resetNull()
        clips = clips.map { clip ->
            clip.copy(followsNull = false, curves = clip.curves.filterKeys { it !in EditChannel.NullX..EditChannel.NullRotation },
                textLayers = clip.textLayers.map { it.copy(followsNull = false) })
        }
        activeTool = "Media"
    }
    var addCaptionRequested by remember { mutableStateOf(false) }
    fun effectStrength(effect: FinishEffect): Float =
        if (effect == FinishEffect.ParentingHelper) 0f else channelValue(EditChannel.valueOf(effect.name))
    fun effectApplied(effect: FinishEffect): Boolean {
        if (effect == FinishEffect.ParentingHelper) return false
        val channel = EditChannel.valueOf(effect.name)
        return baseChannelValue(channel, activeClip) > 0f || channel in curvesFor(activeClip, channel)
    }
    fun selectEffectText(layer: TimedTextLayer) {
        selectedTextId = layer.id
        if (!layer.visibleAt(positionMs)) {
            player.pause()
            positionMs = maxOf(startMs, layer.startMs)
            player.seekTo(positionMs)
        }
    }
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
        MediaPickerScreen(imagesOnly = kind == "image", single = kind == "overlay", onDismiss = { mediaPicker = null }) { uris ->
            mediaPicker = null
            when (kind) {
                "image" -> addStickers(uris)
                "overlay" -> uris.firstOrNull()?.let(::addVideoOverlay)
                else -> addVideos(uris)
            }
        }
    }
    var fullScreenPreview by remember { mutableStateOf(false) }
    var scopesEnabled by remember { mutableStateOf(false) }
    var scopeSurface by remember { mutableStateOf<android.view.SurfaceView?>(null) }
    val showScopes = activeTool == "Adjust" && scopesEnabled && !fullScreenPreview && activeClip != null
    var showResolution by remember { mutableStateOf(false) }
    val toolGroup = when (activeTool) {
        "Trim" -> "Edit"
        "Speed", "Rotation" -> "Adjust"
        "Advanced transform" -> "Transform"
        "Null group" -> "Null"
        "Aspect Ratio", "Background" -> "Canvas"
        "Voiceover", "Audio volume", "Clip volume" -> "Audio"
        else -> activeTool
    }
    fun closeCurrentTool() {
        if (textDraft != null) finishTextEdit(false)
        else activeTool = when (activeTool) {
            "Shape Fill", "Shape Blend" -> "Shapes"
            "Image Fill", "Image Blend" -> "Stickers"
            else -> "Media"
        }
    }
    androidx.activity.compose.BackHandler(activeTool != "Media" && mediaPicker == null && !fullScreenPreview && !showExport) {
        closeCurrentTool()
    }
    fun changeJoinType(type: ClipTransition) {
        val index = joinIndex.coerceAtMost(clips.lastIndex - 1)
        val clip = clips.getOrNull(index) ?: return
        if (clip.join.type == type) return
        rememberEdit()
        clips = clips.toMutableList().also { it[index] = clip.copy(join = clip.join.copy(type = type)) }
    }
    val graphGroups = buildMap {
        put("Video", EditChannel.entries.filter { it.videoTransform })
        if (selectedShape != null) put("Shape", EditChannel.entries.filter { it.shape })
        if (activeClip?.camera != null) put("Camera", EditChannel.entries.filter { it.camera })
        put("Color", EditChannel.entries.filter { it.adjustment } + EditChannel.Filter)
        put("Effects", EditChannel.entries.filter { it.effect != null && !it.textEffect })
        val textChannels = EditChannel.entries.filter {
            (it.text && (overlayText.isNotBlank() || selectedTextLayer != null)) ||
                (it.textEffect && effectTextLayer != null)
        }
        if (textChannels.isNotEmpty()) put("Text", textChannels)
        if (stickerUris.isNotEmpty()) put("Layers", EditChannel.entries.filter { it.layer })
        put("Audio", listOf(EditChannel.ClipVolume) + if (musicUri != null) listOf(EditChannel.MusicVolume) else emptyList())
        if (nullCreated) put("Null", EditChannel.entries.filter { it in EditChannel.NullX..EditChannel.NullRotation })
        if (clipChroma.enabled) put("Chroma", EditChannel.entries.filter { it.chroma })
        if (clipRemoval.enabled) put("Cutout", EditChannel.entries.filter { it.cutout })
        if (clipMask.enabled) put("Mask", EditChannel.entries.filter { it.mask })
    }
    val selectedGraphGroup = keyframeGroup.takeIf { it in graphGroups } ?: "Video"
    val graphChannels = graphGroups.getValue(selectedGraphGroup)
    val activeGraph = keyframeChannel.takeIf { it in graphChannels } ?: graphChannels.first()
    val nullMemberCount = clips.count { it.followsNull } +
        clips.sumOf { clip -> clip.textLayers.count { it.followsNull } } +
        stickerTransforms.take(stickerUris.size).count { it.followsNull } +
        if (textFollowsNull && overlayText.isNotBlank()) 1 else 0
    val moreTools = buildList {
        add(EditorTool("Camera", Icons.Default.Videocam) { activeTool = "Camera" })
        add(EditorTool("Shapes", Icons.Default.Category) { openShapes() })
        add(EditorTool("Draw", Icons.Default.Draw) { player.pause(); activeTool = "Draw" })
        add(EditorTool("Overlay", Icons.Default.Layers) { activeTool = "Overlay" })
        add(EditorTool("Captions", Icons.Default.Subtitles) { activeTool = "Captions" })
        add(EditorTool("Filters", Icons.Default.Filter) { activeTool = "Filters" })
        add(EditorTool("Transform", Icons.Default.RotateRight) { activeTool = "Transform" })
        add(EditorTool("Canvas", Icons.Default.AspectRatio) { activeTool = "Canvas" })
        add(EditorTool("Remove BG", Icons.Default.Person, clipRemoval.enabled) { activeTool = "Background Remover" })
        add(EditorTool("Mask", Icons.Default.Crop, clipMask.enabled) { activeTool = "Mask" })
        add(EditorTool("Chroma Key", Icons.Default.Colorize) { activeTool = "Chroma Key" })
        if (clips.size >= 2) add(EditorTool("Transitions", Icons.Default.SwapHoriz) {
            joinIndex = selected.coerceAtMost(clips.lastIndex - 1)
            activeTool = "Transitions"
        })
        add(EditorTool(if (nullCreated) "Null" else "Add Null", Icons.Default.Layers) { openOrCreateNull() })
        add(EditorTool("Add media", Icons.Default.VideoLibrary) { mediaPicker = "video" })
    }
    val toolItems = when (toolGroup) {
        "Edit" -> listOf(
            EditorTool("Split", Icons.Default.ContentCut) { splitAtPlayhead() },
            EditorTool("Trim", Icons.Default.CropFree, activeTool == "Trim") { activeTool = "Trim" },
            EditorTool("Volume", Icons.Default.VolumeUp) { activeTool = "Clip volume" },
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
            },
            EditorTool("Speed", Icons.Default.Speed) { activeTool = "Speed" },
            EditorTool("Transform", Icons.Default.RotateRight) { activeTool = "Transform" },
            EditorTool("Duplicate", Icons.Default.ContentCopy) {
                activeClip?.let { clip -> rememberEdit(); clips = clips.toMutableList().also { it.add(selected + 1, clip.copy()) } }
            }
        ) + buildList {
            if (selected > 0) add(EditorTool("Move earlier", Icons.Default.ChevronLeft) { moveClip(selected, selected - 1) })
            if (selected < clips.lastIndex) add(EditorTool("Move later", Icons.Default.ChevronRight) { moveClip(selected, selected + 1) })
        }
        "Audio" -> buildList {
            add(EditorTool(if (musicUri == null) "Add audio" else "Change audio", Icons.Default.LibraryMusic) { musicPicker.launch(arrayOf("audio/*")) })
            if (activeClip != null) add(EditorTool("Clip volume", Icons.Default.VolumeUp, activeTool == "Clip volume") { activeTool = "Clip volume" })
            add(EditorTool(if (removeOriginalAudio) "Unmute clip" else "Mute clip", Icons.Default.VolumeOff, removeOriginalAudio) {
                rememberEdit()
                removeOriginalAudio = !removeOriginalAudio
            })
            if (musicUri != null) {
                add(EditorTool("Music volume", Icons.Default.VolumeUp, activeTool == "Audio volume") { activeTool = "Audio volume" })
                add(EditorTool("Remove audio", Icons.Default.Delete) { rememberEdit(); musicUri = null })
            }
        }
        "Text" -> if (textDraft != null) listOf(
            EditorTool("Apply", Icons.Default.Check) { finishTextEdit(true) },
            EditorTool("Cancel", Icons.Default.Close) { finishTextEdit(false) }
        ) else buildList {
            add(EditorTool("Add text", Icons.Default.TextFields) { beginTextEdit() })
            if (selectedTextLayer != null || overlayText.isNotBlank()) {
                add(EditorTool("Edit text", Icons.Default.Edit) { beginTextEdit(selectedTextLayer, legacy = selectedTextLayer == null) })
            }
            if (selectedTextLayer != null) add(EditorTool("Delete text", Icons.Default.Delete) {
                val clip = clips.getOrNull(selected) ?: return@EditorTool
                rememberEdit()
                clips = clips.toMutableList().also { it[selected] = clip.copy(textLayers = clip.textLayers.filterNot { layer -> layer.id == selectedTextId }) }
                selectedTextId = null
            })
            add(EditorTool("Captions", Icons.Default.Subtitles) { activeTool = "Captions" })
            if (selectedTextLayer != null || overlayText.isNotBlank()) TextMotion.entries.forEach { preset ->
                add(EditorTool(preset.label, Icons.Default.AutoAwesome) {
                    applyTextMotion(preset, 0.3f, 0.8f, effectKeyframes.firstOrNull()?.easing ?: MotionEasing.Linear)
                    val start = selectedTextLayer?.startMs?.coerceAtLeast(startMs) ?: startMs
                    positionMs = start
                    player.seekTo(start)
                    player.play()
                })
            }
        }
        "Overlay" -> listOf(
            EditorTool(if (activeClip?.videoOverlay == null) "Add video" else "Replace video", Icons.Default.VideoLibrary) {
                if (!overlayLoading) mediaPicker = "overlay"
            },
            EditorTool("Images", Icons.Default.AddPhotoAlternate) { activeTool = "Stickers" },
            EditorTool("Done", Icons.Default.Check) { activeTool = "Media" }
        )
        "Stickers" -> listOf(EditorTool("Add image", Icons.Default.AddPhotoAlternate) { mediaPicker = "image" }) +
            listOfNotNull(if (selectedStickerIndex in stickerUris.indices)
                EditorTool("Color & Fill", Icons.Default.FormatColorFill) { activeTool = "Image Fill" } else null,
                if (selectedStickerIndex in stickerUris.indices)
                    EditorTool("Opacity", Icons.Default.Opacity) { activeTool = "Image Blend" } else null) +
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
            val applied = FinishEffect.entries.filter(::effectApplied)
            if (applied.isNotEmpty()) {
                add(EditorTool(if (compareEffects) "Show effects" else "Compare", Icons.Default.Compare, compareEffects) {
                    compareEffects = !compareEffects
                })
            }
            selectedEffect?.takeIf { it in applied }?.let { effect ->
                add(EditorTool("Remove selected", Icons.Default.DeleteOutline) {
                    val channel = EditChannel.valueOf(effect.name)
                    rememberEdit()
                    compareEffects = false
                    if (channel.textEffect) {
                        effectTextLayer?.let { layer ->
                            updateTextLayer(layer.id) { it.withTextEffect(effect, 0f).copy(curves = it.curves - channel) }
                        }
                    } else {
                        changeLook { it.withValue(channel, 0f) }
                        replaceCurves(channel) { it - channel }
                    }
                    selectedEffect = null
                })
            }
            add(EditorTool("Chroma Key", Icons.Default.Colorize) { activeTool = "Chroma Key" })
            if (applied.isNotEmpty()) {
                add(EditorTool("Clear effects", Icons.Default.DeleteSweep) {
                    rememberEdit()
                    compareEffects = false
                    changeLook { it.withoutEffects() }
                    clips = clips.mapIndexed { index, clip ->
                        if (linkClips || index == selected) clip.copy(
                            curves = clip.curves.filterKeys { it.effect == null },
                            textLayers = clip.textLayers.map { layer ->
                                layer.copy(textEffectsStrength = emptyMap(), curves = layer.curves.filterKeys { !it.textEffect })
                            }
                        ) else clip
                    }
                    selectedEffect = null
                })
            }
            add(EditorTool("Done", Icons.Default.Check) { activeTool = "Media" })
        }
        "Background Remover" -> buildList {
            add(EditorTool(if (clipRemoval.enabled) "Disable" else "Enable", Icons.Default.Person, clipRemoval.enabled) {
                rememberEdit()
                updateRemoval { it.copy(enabled = !clipRemoval.enabled) }
            })
            if (clipRemoval.enabled) {
                add(EditorTool("Background image", Icons.Default.AddPhotoAlternate) { backdropPicker.launch(arrayOf("image/*")) })
                if (clipRemoval.backdrop != null) add(EditorTool("Black background", Icons.Default.Close) {
                    rememberEdit()
                    updateRemoval { it.copy(backdrop = null) }
                })
            }
        }
        "Mask" -> buildList {
            if (clipMask.enabled) {
                add(EditorTool("Invert", Icons.Default.InvertColors, clipMask.inverted) {
                    rememberEdit()
                    updateMask { it.copy(inverted = !clipMask.inverted) }
                })
                add(EditorTool("Turn off", Icons.Default.Close) {
                    rememberEdit()
                    updateMask { it.copy(shape = MaskShape.None) }
                })
            }
            add(EditorTool("Done", Icons.Default.Check) { activeTool = "Media" })
        }
        "Chroma Key" -> buildList {
            add(EditorTool(if (clipChroma.enabled) "Disable key" else "Enable key", Icons.Default.Colorize, clipChroma.enabled) {
                rememberEdit()
                updateChroma { it.copy(enabled = !clipChroma.enabled) }
            })
            if (clipChroma.enabled) {
                add(EditorTool("Background image", Icons.Default.AddPhotoAlternate) { backdropPicker.launch(arrayOf("image/*")) })
                if (clipChroma.backdrop != null) add(EditorTool("Black background", Icons.Default.Close) {
                    rememberEdit()
                    updateChroma { it.copy(backdrop = null) }
                })
            }
        }
        "Keyframes" -> graphGroups.keys.map { group ->
            EditorTool(group, Icons.Default.Diamond, selectedGraphGroup == group) { keyframeGroup = group }
        } + EditorTool("Speed", Icons.Default.Speed) { activeTool = "Speed" }
        "Adjust" -> listOf(
            EditorTool("Color", Icons.Default.Tune, activeTool == "Adjust") { activeTool = "Adjust" },
            EditorTool("Scopes", Icons.Default.ShowChart, showScopes) {
                scopesEnabled = !showScopes
                activeTool = "Adjust"
            },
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
            EditorTool("Mirror", Icons.Default.Flip, channelValue(EditChannel.Mirror) >= .5f) {
                rememberEdit()
                changeChannel(EditChannel.Mirror, if (channelValue(EditChannel.Mirror) >= .5f) 0f else 1f)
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
        "Camera" -> buildList {
            if (activeClip?.camera == null) add(EditorTool("Add camera", Icons.Default.Videocam) {
                rememberEdit()
                updateEditorClip { it.copy(camera = CameraPose()) }
            })
            if (trackingJob != null) add(EditorTool("Cancel tracking", Icons.Default.Close) { trackingJob?.cancel() })
            else if (endMs - startMs >= 260) add(EditorTool("Track point", Icons.Default.CenterFocusStrong) {
                player.pause()
                trackFrom = positionMs.coerceIn(startMs, endMs - 260)
            })
            add(EditorTool("Done", Icons.Default.Check) { activeTool = "Media" })
        }
        "Shapes" -> buildList {
            if (activeClip != null && endMs > startMs) add(EditorTool("Add shape", Icons.Default.AddCircleOutline) {
                player.pause()
                showShapePicker = true
            })
            if (selectedShape != null) {
                add(EditorTool("Color & Fill", Icons.Default.FormatColorFill) { activeTool = "Shape Fill" })
                add(EditorTool("Opacity", Icons.Default.Opacity) { activeTool = "Shape Blend" })
            }
            if (selectedShape != null) add(EditorTool("Delete shape", Icons.Default.DeleteOutline) {
                rememberEdit()
                updateEditorClip { clip -> clip.copy(shapes = clip.shapes.filterNot { it.id == selectedShape.id }) }
                selectedShapeId = null
            })
            add(EditorTool("Done", Icons.Default.Check) { activeTool = "Media" })
        }
        "Shape Fill", "Image Fill", "Shape Blend", "Image Blend" -> listOf(EditorTool("Done", Icons.Default.Check) { closeCurrentTool() })
        "Draw" -> listOf(
            EditorTool("Freehand", Icons.Default.Brush, drawMode == DrawMode.Freehand) { drawMode = DrawMode.Freehand },
            EditorTool("Vector", Icons.Default.Polyline, drawMode == DrawMode.Vector) { drawMode = DrawMode.Vector },
            EditorTool("Done", Icons.Default.Check) { activeTool = "Media" }
        )
        "Transitions" -> listOf(EditorTool("Done", Icons.Default.Check) {
            if (joinPreviewEnd != null) player.pause()
            joinPreviewEnd = null
            activeTool = "Media"
        })
        "Null" -> buildList {
            if (activeTool == "Null group") {
                add(EditorTool("Transform", Icons.Default.OpenWith) { activeTool = "Null" })
                add(EditorTool("Remove null", Icons.Default.DeleteOutline) { removeNull() })
            } else {
                add(EditorTool("Group", Icons.Default.Link) { activeTool = "Null group" })
            }
            add(EditorTool("Done", Icons.Default.Check) { activeTool = "Media" })
        }
        "More" -> emptyList()
        else -> if (activeClip == null) listOf(EditorTool("Add media", Icons.Default.VideoLibrary) { mediaPicker = "video" })
        else listOf(
            EditorTool("Edit", Icons.Default.ContentCut) { activeTool = "Edit" },
            EditorTool("Audio", Icons.Default.MusicNote) { activeTool = "Audio" },
            EditorTool("Text", Icons.Default.TextFields) { beginTextEdit() },
            EditorTool("Effects", Icons.Default.AutoAwesome) { activeTool = "Effects" },
            EditorTool("Adjust", Icons.Default.Tune) { activeTool = "Adjust" },
            EditorTool("More", Icons.Default.MoreHoriz) { activeTool = "More" }
        )
    }

    Scaffold(
        modifier = Modifier.imePadding(),
        containerColor = Color(0xFF08090D),
        contentColor = MaterialTheme.colorScheme.onSurface,
        topBar = {
            Surface(color = Color(0xFF0E1718), contentColor = MaterialTheme.colorScheme.onSurface) {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().height(54.dp).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { if (textDraft != null) finishTextEdit(false) else onBack() }, enabled = !exporting) {
                        Icon(Icons.Default.ArrowBack, "Back to projects")
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(project.name, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(canvasRatio.label, color = Color(0xFF8FA4A3), style = MaterialTheme.typography.labelSmall)
                    }
                    Box {
                        TextButton(onClick = { showResolution = true }, enabled = activeClip != null && !exporting && textDraft == null,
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
                        enabled = clips.isNotEmpty() && !exporting && textDraft == null,
                        contentPadding = PaddingValues(horizontal = 17.dp, vertical = 7.dp),
                        shape = RoundedCornerShape(7.dp),
                        colors = ButtonDefaults.buttonColors()
                    ) { Text(if (exporting) "${(exportProgress * 100).toInt()}%" else "Export", fontWeight = FontWeight.Bold) }
                }
            }
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 10.dp) {
                EditorToolbar(toolGroup, toolItems, if (activeTool == "Media") null else {
                    ::closeCurrentTool
                })
            }
        }
    ) { padding ->
        val preview: @Composable (Dp) -> Unit = { height ->
            Row(
                Modifier.fillMaxWidth().height(height).background(Color(0xFF08090D)),
                verticalAlignment = Alignment.CenterVertically
            ) {
              Box(Modifier.weight(if (showScopes) .43f else 1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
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
                                factory = {
                                    PlayerView(it).apply {
                                        setPlayer(previewPlayer)
                                        useController = false
                                        scopeSurface = videoSurfaceView as? android.view.SurfaceView
                                    }
                                },
                                modifier = Modifier.fillMaxSize(),
                                onRelease = {
                                    if (scopeSurface === it.videoSurfaceView) scopeSurface = null
                                    it.player = null
                                }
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
                            activeClip.videoOverlay?.let { layer ->
                                val window = activeClip.videoOverlayWindow()
                                val timeUs = activeClip.overlayTimeUs(positionMs)
                                if (window != null && timeUs in window.offsetUs until (window.offsetUs + window.durationUs)) {
                                    VideoOverlayPreview(layer, (window.sourceUs + timeUs - window.offsetUs) / 1_000L,
                                        playing, !fullScreenPreview && activeTool == "Overlay",
                                        onDragStart = { player.pause(); rememberEdit() },
                                        onMove = { x, y -> editVideoOverlay { it?.copy(
                                            x = (it.x + x).coerceIn(-.78f, .78f), y = (it.y + y).coerceIn(-.78f, .78f)) } },
                                        onError = { overlayError = "Preview couldn’t play this video overlay." })
                                }
                            }
                            if (!useBlendPreview) stickerUris.forEachIndexed { layerIndex, stickerUri ->
                                val transform = (stickerTransforms.getOrNull(layerIndex) ?: StickerTransform())
                                    .at(activeClip.layerCurves[layerIndex].orEmpty(), positionMs)
                                val layerRig = previewRig.forMember(transform.followsNull)
                                val fill = transform.fill
                                val layerModifier = Modifier.align(Alignment.Center)
                                    .size(if (fill == null) 112.dp else minOf(maxWidth, maxHeight) * IMAGE_LAYER_FRACTION)
                                    .graphicsLayer {
                                        val depthScale = transform.scale * perspectiveScale(layerRig.depth)
                                        cameraDistance = 8f * density
                                        rotationX = layerRig.tiltX
                                        rotationY = layerRig.tiltY
                                        scaleX = depthScale
                                        scaleY = depthScale
                                        rotationZ = -(transform.rotation + layerRig.rotation)
                                        alpha = transform.opacity
                                        translationX = (transform.x + layerRig.x) * maxWidth.toPx() / 2f
                                        translationY = -(transform.y + layerRig.y) * maxHeight.toPx() / 2f
                                    }
                                if (fill == null) {
                                    val stickerBitmap = remember(stickerUri) {
                                        runCatching {
                                            context.contentResolver.openInputStream(stickerUri)?.use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
                                        }.getOrNull()
                                    }
                                    if (stickerBitmap != null) Image(stickerBitmap, "Image layer", layerModifier, contentScale = ContentScale.Fit)
                                } else if (fill.mode != FillMode.None) {
                                    val fillUri = (fill.imageUri ?: stickerUri).takeIf { fill.mode == FillMode.Image }
                                    val sources = rememberFillBitmaps(setOfNotNull(fillUri))
                                    Canvas(layerModifier) {
                                        drawContext.canvas.nativeCanvas.paintFillRectangle(fill, fillUri?.let(sources::get),
                                            size.width, size.height)
                                    }
                                }
                            }
                            if (overlayText.isNotBlank() && textDraft?.legacy != true) {
                                val textRig = previewRig.forMember(textFollowsNull)
                                val textX = animatedEffect.x + textRig.x
                                val textY = animatedEffect.y + textRig.y
                                Text(
                                    text = overlayText,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .offset(x = (textX * maxWidth.value / 2).dp, y = (-textY * maxHeight.value / 2).dp)
                                        .graphicsLayer {
                                            val depthScale = perspectiveScale(textRig.depth)
                                            cameraDistance = 8f * density
                                            rotationX = textRig.tiltX
                                            rotationY = textRig.tiltY
                                            scaleX = depthScale * animatedEffect.scale
                                            scaleY = depthScale * animatedEffect.scale
                                            alpha = animatedEffect.opacity
                                            rotationZ = -(animatedEffect.rotation + textRig.rotation)
                                            shadowElevation = kotlin.math.abs(textRig.depth) * 24f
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
                            activeClip.textLayers.filter { it.visibleAt(positionMs) && textDraft?.layer?.id != it.id }.forEach { layer ->
                                key(layer.id) {
                                    val frame = if (previewSpeed != null && layer.hasTextEffects && !compareEffects) {
                                        val beginUs = previewOffsetUs(maxOf(layer.startMs, startMs) * 1_000L)
                                        val endUs = previewOffsetUs(minOf(layer.endMs, endMs) * 1_000L)
                                        layer.textEffectFrame(positionMs, (previewOffsetUs(positionMs * 1_000L) - beginUs) / 1_000,
                                            (endUs - beginUs) / 1_000)
                                    } else layer.textEffectFrame(positionMs, bypass = compareEffects)
                                    PreviewTextLayer(layer, frame.pose, previewRig.forMember(layer.followsNull), maxWidth, maxHeight,
                                        selected = !fullScreenPreview && layer.id == selectedTextId, label = frame.label,
                                        modifier = Modifier.align(Alignment.Center), onSelect = {
                                            if (!fullScreenPreview && textDraft == null) beginTextEdit(layer)
                                        }, onDragStart = {
                                            if (!fullScreenPreview && textDraft == null) {
                                                rememberEdit()
                                                selectedTextId = layer.id
                                                activeTool = "Text"
                                            }
                                        }, onDrag = { x, y ->
                                            if (!fullScreenPreview && textDraft == null) updateTextLayer(layer.id) {
                                                val pose = it.poseAt(positionMs)
                                                it.movedTo((pose.x + x).coerceIn(-.8f, .8f), (pose.y + y).coerceIn(-.8f, .8f), positionMs)
                                            }
                                        })
                                }
                            }
                            textDraft?.let { draft ->
                                val pose = if (draft.legacy) animatedEffect else draft.layer.poseAt(positionMs)
                                val rig = previewRig.forMember(if (draft.legacy) textFollowsNull else draft.layer.followsNull)
                                val x = (pose.x + rig.x).coerceIn(-.16f, .16f)
                                val y = (pose.y + rig.y).coerceIn(-.74f, .74f)
                                key(draft.layer.id) {
                                    PreviewTextInput(draft.layer.text, { value ->
                                        textDraft = draft.copy(layer = draft.layer.copy(text = value.take(160)))
                                    }, onDone = { finishTextEdit(true) },
                                        modifier = Modifier.align(Alignment.Center).offset(x = maxWidth * (x / 2), y = -maxHeight * (y / 2)))
                                }
                            }
                            val isDrawing = activeTool == "Draw" && !fullScreenPreview && activeClip.drawings.size < 128
                            if (activeClip.drawings.isNotEmpty() || isDrawing) {
                                val finish = if (compareEffects) DrawingFinish()
                                else videoLook.drawingFinish(EditChannel.DrawingProgress in clipCurves)
                                DrawingLayer(activeClip.drawings, drawMode.takeIf { isDrawing }, draftPath.takeIf { isDrawing },
                                    finish = finish, onVectorPoint = { if (vectorNodes.size < 128) vectorNodes = vectorNodes + it },
                                    onMoveVectorPoint = { index, point ->
                                        if (index in vectorNodes.indices) vectorNodes = vectorNodes.toMutableList().also { it[index] = point }
                                    },
                                    onFreehand = { saveDrawing(DrawPath(it, drawColor, drawWidth)) })
                            }
                            if (activeClip.shapes.isNotEmpty() && positionMs in startMs until endMs) {
                                ShapePreview(activeClip.shapes, positionMs, selectedShape?.id,
                                    editable = activeTool in setOf("Shapes", "Shape Fill", "Shape Blend") && !fullScreenPreview,
                                    paintArtwork = !useBlendPreview, onSelect = ::selectShape, onDragBegin = ::rememberEdit,
                                    onMove = { id, x, y -> updateShape(id) { it.movedBy(x, y, positionMs) } })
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
              if (showScopes) {
                ColorScopes(scopeSurface, Modifier.weight(.57f).fillMaxHeight().padding(horizontal = 5.dp, vertical = 5.dp))
              }
            }

            // Transport controls and current time.
            Row(
                Modifier.fillMaxWidth().background(Color(0xFF08090D)).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { fullScreenPreview = !fullScreenPreview }, enabled = activeClip != null && textDraft == null) {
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
                }, enabled = activeClip != null && textDraft == null) {
                    Icon(if (playing) Icons.Default.PauseCircleFilled else Icons.Default.PlayCircleFilled,
                        if (previewError != null) "Retry preview" else if (playing) "Pause" else "Play",
                        tint = Color.White, modifier = Modifier.size(34.dp))
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = {
                    if (activeTool == "Keyframes") activeTool = "Media"
                    else {
                        if (activeTool == "Text" && (selectedTextLayer != null || overlayText.isNotBlank())) keyframeGroup = "Text"
                        if (activeTool == "Effects") selectedEffect?.takeUnless { it == FinishEffect.ParentingHelper }?.let { effect ->
                            val channel = EditChannel.valueOf(effect.name)
                            if (!channel.textEffect || effectTextLayer != null) {
                                keyframeGroup = if (channel.textEffect) "Text" else "Effects"
                                keyframeChannel = channel
                            }
                        }
                        if (activeTool in setOf("Shapes", "Shape Blend") && selectedShape != null) {
                            keyframeGroup = "Shape"
                            keyframeChannel = if (activeTool == "Shape Blend") EditChannel.ShapeOpacity else shapeChannel
                        }
                        if (activeTool == "Image Blend" && selectedStickerIndex in stickerUris.indices) {
                            keyframeGroup = "Layers"
                            keyframeChannel = EditChannel.LayerOpacity
                        }
                        if (activeTool == "Camera" && activeClip?.camera != null) {
                            keyframeGroup = "Camera"
                            keyframeChannel = cameraChannel
                        }
                        activeTool = "Keyframes"
                    }
                }, enabled = activeClip != null && textDraft == null) {
                    val color = if (activeTool == "Keyframes") MaterialTheme.colorScheme.primary else LocalContentColor.current
                    KeyframeRhombus(color)
                }
                IconButton(onClick = { redoHistory.add(currentSnapshot()); restoreSnapshot(undoHistory.removeAt(undoHistory.lastIndex)) }, enabled = undoHistory.isNotEmpty() && textDraft == null) {
                    Icon(Icons.Default.Undo, "Undo")
                }
                IconButton(onClick = { undoHistory.add(currentSnapshot()); restoreSnapshot(redoHistory.removeAt(redoHistory.lastIndex)) }, enabled = redoHistory.isNotEmpty() && textDraft == null) {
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
        val nullLane: @Composable () -> Unit = {
            if (nullCreated) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("NULL", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.width(48.dp))
                Surface(onClick = { activeTool = "Null" }, modifier = Modifier.weight(1f).heightIn(min = 42.dp),
                    shape = RoundedCornerShape(8.dp), color = Color(0xFF302742), contentColor = Color(0xFFE7D7FF)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Layers, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(7.dp))
                        Text("Null 1", style = MaterialTheme.typography.labelMedium)
                        val times = clipCurves.filterKeys { it in EditChannel.NullX..EditChannel.NullRotation }
                            .values.flatten().map { it.timeMs }.distinct()
                        Spacer(Modifier.width(10.dp))
                        Canvas(Modifier.weight(1f).height(20.dp)) {
                            val duration = (endMs - startMs).coerceAtLeast(1L)
                            for (time in times) if (time in startMs..endMs) {
                                val x = size.width * ((time - startMs).toDouble() / duration).toFloat()
                                drawCircle(Color(0xFFE7D7FF), 2.5.dp.toPx(), Offset(x, size.height / 2))
                            }
                        }
                        Text("$nullMemberCount linked", style = MaterialTheme.typography.labelSmall)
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
                    Box {
                        IconButton(onClick = { showAddTrack = true }) {
                            Icon(Icons.Default.Add, "Add to timeline", tint = MaterialTheme.colorScheme.primary)
                        }
                        DropdownMenu(expanded = showAddTrack, onDismissRequest = { showAddTrack = false }) {
                            DropdownMenuItem(text = { Text("Video clips") }, leadingIcon = { Icon(Icons.Default.VideoLibrary, null) },
                                onClick = { showAddTrack = false; mediaPicker = "video" })
                            DropdownMenuItem(text = { Text("Camera") }, leadingIcon = { Icon(Icons.Default.Videocam, null) },
                                enabled = activeClip != null, onClick = { showAddTrack = false; activeTool = "Camera" })
                            DropdownMenuItem(text = { Text("Shape") }, leadingIcon = { Icon(Icons.Default.Category, null) },
                                enabled = activeClip != null && endMs > startMs, onClick = {
                                    showAddTrack = false
                                    player.pause()
                                    activeTool = "Shapes"
                                    showShapePicker = true
                                })
                            DropdownMenuItem(text = { Text("Drawing") }, leadingIcon = { Icon(Icons.Default.Draw, null) },
                                enabled = activeClip != null, onClick = { showAddTrack = false; player.pause(); activeTool = "Draw" })
                            DropdownMenuItem(text = { Text("Null layer") }, leadingIcon = { Icon(Icons.Default.Layers, null) },
                                enabled = activeClip != null, onClick = {
                                    showAddTrack = false
                                    openOrCreateNull()
                                })
                            DropdownMenuItem(text = { Text("Video overlay") }, leadingIcon = { Icon(Icons.Default.Layers, null) },
                                enabled = activeClip != null, onClick = {
                                    showAddTrack = false
                                    activeTool = "Overlay"
                                    mediaPicker = "overlay"
                                })
                            DropdownMenuItem(text = { Text("Image overlay") }, leadingIcon = { Icon(Icons.Default.Image, null) },
                                enabled = activeClip != null, onClick = {
                                    showAddTrack = false
                                    activeTool = "Stickers"
                                    mediaPicker = "image"
                                })
                            DropdownMenuItem(text = { Text("Text overlay") }, leadingIcon = { Icon(Icons.Default.TextFields, null) },
                                enabled = activeClip != null, onClick = { showAddTrack = false; beginTextEdit() })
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
                    nullLane()
                    if (activeClip?.camera != null) FilterChip(activeTool == "Camera",
                        onClick = { activeTool = "Camera" }, label = { Text("Camera") },
                        leadingIcon = { Icon(Icons.Default.Videocam, null, Modifier.size(16.dp)) })
                    if (activeClip?.drawings?.isNotEmpty() == true) FilterChip(activeTool == "Draw",
                        onClick = { player.pause(); activeTool = "Draw" }, label = { Text("Drawing") },
                        leadingIcon = { Icon(Icons.Default.Draw, null, Modifier.size(16.dp)) })
                    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).background(Color(0xFF12141B), RoundedCornerShape(7.dp)).border(1.dp, Color(0xFF242731), RoundedCornerShape(7.dp)).padding(horizontal = 7.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("VIDEO", color = Color(0xFF858A98), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(48.dp))
                        val clipScroll = rememberScrollState()
                        val dragModifier = rememberClipDrag(clips, clipScroll, ::moveClip)
                        Row(Modifier.weight(1f).horizontalScroll(clipScroll), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            clips.forEachIndexed { index, clip ->
                                val showTrim = index == selected && activeTool in setOf("Edit", "Trim") &&
                                    clip.length() > 0 && durationMs >= clip.endMs
                                val handles: (@Composable () -> Unit)? = if (showTrim) { {
                                    ClipTrimHandles(clip, durationMs, { player.pause() }) { from, to, isStart ->
                                        saveClipRange(from, to, seekToEnd = !isStart)
                                    }
                                } } else null
                                TimelineClipCard(clip = clip, index = index, selected = index == selected,
                                    modifier = dragModifier(index), trimHandles = handles, onClick = {
                                    if (index != selected) loadClip(index)
                                    activeTool = "Edit"
                                })
                                if (index < clips.lastIndex) {
                                    FilledTonalIconButton(onClick = {
                                        joinIndex = index
                                        activeTool = "Transitions"
                                    }, modifier = Modifier.size(48.dp)) {
                                        val tint = if (clip.join.type == ClipTransition.Cut) Color.White else MaterialTheme.colorScheme.primary
                                        Icon(Icons.Default.SwapHoriz, "Join ${index + 1} to ${index + 2}, ${clip.join.type.label}", tint = tint)
                                    }
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.Top) {
                        Text("TEXT", color = Color(0xFF858A98), style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.width(48.dp).padding(top = 8.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            if (overlayText.isNotBlank()) {
                                FilterChip(false, onClick = { beginTextEdit(legacy = true) }, label = { Text(overlayText, maxLines = 1) })
                            }
                            activeClip?.textLayers.orEmpty().mapNotNull { it.within(startMs, endMs) }
                                .sortedBy { it.startMs }.forEach { layer ->
                                    TextTimelineStrip(layer, startMs, endMs, selectedTextId == layer.id) {
                                        selectedTextId = layer.id
                                        activeTool = "Text"
                                        player.pause()
                                        if (!layer.visibleAt(positionMs)) {
                                            positionMs = layer.startMs
                                            player.seekTo(positionMs)
                                        }
                                    }
                                }
                            if (activeClip != null) TextButton(onClick = { beginTextEdit() }) { Text("+ Add text") }
                        }
                    }
                    if (availableShapes.isNotEmpty()) Row(verticalAlignment = Alignment.Top) {
                        Text("SHAPE", color = Color(0xFF858A98), style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.width(48.dp).padding(top = 8.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            availableShapes.sortedBy { it.startMs }.forEach { shape ->
                                TimedLayerStrip(shape.kind.label, shape.startMs, shape.endMs, startMs, endMs,
                                    shape.id == selectedShape?.id, Color(0xFF3D5878), Color(0xFF243C56), Color(0xFFD5E8FF)) {
                                    selectShape(shape)
                                }
                            }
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
                            val layer = activeClip?.videoOverlay
                            if (layer == null) TextButton(enabled = activeClip != null && !overlayLoading, onClick = {
                                activeTool = "Overlay"
                                mediaPicker = "overlay"
                            }) { Text("+ Add video overlay") }
                            else FilterChip(activeTool == "Overlay", onClick = {
                                activeTool = "Overlay"
                                player.pause()
                                positionMs = layer.startMs.coerceIn(startMs, maxOf(startMs, endMs - 1))
                                player.seekTo(positionMs)
                            }, label = { Text("Video overlay") }, leadingIcon = {
                                val frame = rememberClipFrame(layer.uri, layer.sourceStartMs)
                                if (frame != null) Image(frame, null, Modifier.size(24.dp), contentScale = ContentScale.Crop)
                                else Icon(Icons.Default.Videocam, null, Modifier.size(18.dp))
                            })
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
        val clipScopeTools = setOf("Filters", "Effects", "Adjust", "Transform", "Advanced transform", "Chroma Key", "Background Remover", "Mask")
        val focusedTools = clipScopeTools - "Transform" + setOf("Null", "Null group", "Keyframes", "Transitions", "Camera", "Draw", "Shapes", "Shape Fill", "Image Fill", "Shape Blend", "Image Blend")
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
                        AnimatedValue(EditChannel.Filter)
                        FilterGallery(activeClip, videoLook.filter) { filter ->
                            if (filter != videoLook.filter) { rememberEdit(); changeChannel(EditChannel.Filter, filter.ordinal.toFloat()) }
                        }
                    }
                    "Camera" -> {
                        if (trackingJob != null) LinearProgressIndicator(progress = { trackProgress }, modifier = Modifier.fillMaxWidth())
                        trackingMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        if (activeClip?.camera == null) Text("Add a camera or track a point in the video.")
                        else {
                            ControlTiles(EditChannel.entries.filter { it.camera }.map { channel ->
                                val icon = when (channel) {
                                    EditChannel.CameraX -> Icons.Default.SwapHoriz
                                    EditChannel.CameraY -> Icons.Default.SwapVert
                                    EditChannel.CameraZoom -> Icons.Default.ZoomIn
                                    else -> Icons.Default.RotateRight
                                }
                                ControlTile(channel.label, icon, selected = cameraChannel == channel) { cameraChannel = channel }
                            }, compact = true)
                            AnimatedValue(cameraChannel)
                            TextButton(onClick = {
                                rememberEdit()
                                updateEditorClip { it.copy(camera = null, curves = it.curves.filterKeys { key -> !key.camera }) }
                                trackingMessage = null
                            }) { Text("Remove camera") }
                        }
                    }
                    "Shapes" -> {
                        if (selectedShape == null) Text("Add a shape at the playhead.")
                        else {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(selectedShape.kind.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                FilterChip(!selectedShape.filled, { rememberEdit(); updateShape(selectedShape.id) { it.copy(filled = !it.filled) } },
                                    enabled = !selectedShape.kind.open, label = { Text("Outline") })
                            }
                            TextButton(onClick = { activeTool = "Shape Fill" }) { Text("Color & Fill") }
                            ControlTiles(EditChannel.entries.filter { it.shape }.map { channel ->
                                val icon = when (channel) {
                                    EditChannel.ShapeX -> Icons.Default.SwapHoriz
                                    EditChannel.ShapeY -> Icons.Default.SwapVert
                                    EditChannel.ShapeSize -> Icons.Default.AspectRatio
                                    EditChannel.ShapeRotation -> Icons.Default.RotateRight
                                    else -> Icons.Default.Opacity
                                }
                                ControlTile(channel.label, icon, selected = shapeChannel == channel) {
                                    if (channel == EditChannel.ShapeOpacity) activeTool = "Shape Blend"
                                    else shapeChannel = channel
                                }
                            }, compact = true)
                            AnimatedValue(shapeChannel)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(enabled = positionMs in startMs until minOf(endMs, selectedShape.endMs) &&
                                    positionMs != selectedShape.startMs,
                                    onClick = { rememberEdit(); updateShape(selectedShape.id) { it.copy(startMs = positionMs) } }) {
                                    Text("Start here")
                                }
                                TextButton(enabled = positionMs > maxOf(startMs, selectedShape.startMs) &&
                                    positionMs <= endMs && positionMs != selectedShape.endMs,
                                    onClick = { rememberEdit(); updateShape(selectedShape.id) { it.copy(endMs = positionMs) } }) {
                                    Text("End here")
                                }
                            }
                        }
                    }
                    "Shape Blend" -> selectedShape?.let { shape ->
                        Text("Blending & Opacity", style = MaterialTheme.typography.titleMedium)
                        AnimatedValue(EditChannel.ShapeOpacity)
                        BlendModeOptions(shape.blend) { mode ->
                            if (mode != shape.blend) {
                                rememberEdit()
                                updateShape(shape.id) { it.copy(blend = mode) }
                            }
                        }
                    }
                    "Image Blend" -> if (selectedStickerIndex in stickerUris.indices) {
                        Text("Blending & Opacity", style = MaterialTheme.typography.titleMedium)
                        AnimatedValue(EditChannel.LayerOpacity)
                        BlendModeOptions(selectedSticker.blend) { mode ->
                            if (mode != selectedSticker.blend) {
                                rememberEdit()
                                stickerTransforms = stickerTransforms.toMutableList().also {
                                    while (it.size <= selectedStickerIndex) it.add(StickerTransform())
                                    it[selectedStickerIndex] = selectedSticker.copy(blend = mode)
                                }
                            }
                        }
                    }
                    "Shape Fill" -> selectedShape?.let { shape ->
                        ColorFillPanel(shape.appearance, hasOriginalImage = false,
                            onChange = { setShapeFill(shape.id, it) }, onPick = {
                                fillImageTarget = FillImageTarget(selected, shapeId = shape.id)
                                fillImagePicker.launch(arrayOf("image/*"))
                            })
                    }
                    "Image Fill" -> stickerUris.getOrNull(selectedStickerIndex)?.let { sticker ->
                        ColorFillPanel(selectedSticker.fill ?: defaultImageFill, hasOriginalImage = true,
                            onChange = { setImageFill(selectedStickerIndex, it) }, onPick = {
                                fillImageTarget = FillImageTarget(selectedStickerIndex, imageUri = sticker)
                                fillImagePicker.launch(arrayOf("image/*"))
                            })
                    }
                    "Draw" -> {
                        Text(if (drawMode == DrawMode.Freehand) "Draw on the preview" else "Tap to add points. Drag a point to move it.",
                            style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            listOf("White" to 0xFFFFFFFF, "Cyan" to 0xFF35D8E6, "Yellow" to 0xFFFFD55C,
                                "Pink" to 0xFFFF659A, "Black" to 0xFF151820).forEach { (label, color) ->
                                IconButton(onClick = { drawColor = color.toInt() }) {
                                    Icon(if (drawColor == color.toInt()) Icons.Default.CheckCircle else Icons.Default.Circle,
                                        label, tint = Color(color))
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(enabled = activeClip?.drawings?.isNotEmpty() == true, onClick = {
                                rememberEdit()
                                updateEditorClip { it.copy(drawings = it.drawings.dropLast(1)) }
                            }) { Icon(Icons.Default.DeleteOutline, "Remove last drawing") }
                        }
                        ThinEditorSlider(label = "Stroke width", value = drawWidth, range = .003f.. .06f, onChange = { drawWidth = it })
                        if (drawMode == DrawMode.Vector) {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                FilterChip(closePath, { closePath = !closePath }, label = { Text("Closed") })
                                FilterChip(fillPath, { fillPath = !fillPath }, enabled = closePath, label = { Text("Fill") })
                                TextButton(enabled = vectorNodes.isNotEmpty(), onClick = { vectorNodes = vectorNodes.dropLast(1) }) { Text("Undo point") }
                            }
                            Button(enabled = vectorNodes.size >= if (closePath) 3 else 2, onClick = {
                                saveDrawing(draftPath)
                                vectorNodes = emptyList()
                            }) { Text("Add path") }
                        }
                    }
                    "More" -> ControlTiles(moreTools.map {
                        ControlTile(it.label, it.icon, selected = it.selected, onSelect = it.onClick)
                    }, compact = true)
                    "Effects" -> {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            EffectGalleryFilter.entries.forEach { filter ->
                                FilterChip(effectFilter == filter, { effectFilter = filter }, label = { Text(filter.label) })
                            }
                        }
                        val visible = when (effectFilter) {
                            EffectGalleryFilter.All -> FinishEffect.entries
                            EffectGalleryFilter.Applied -> FinishEffect.entries.filter(::effectApplied)
                            else -> FinishEffect.entries.filter(effectFilter::includes)
                        }
                        if (effectTextLayers.size > 1 && (effectFilter == EffectGalleryFilter.Text || selectedEffect in textEffects)) {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                effectTextLayers.forEach { layer ->
                                    FilterChip(layer.id == effectTextLayer?.id, { selectEffectText(layer) },
                                        label = { Text(layer.text.lineSequence().first().take(24)) })
                                }
                            }
                        }
                        selectedEffect?.takeIf { it in visible }?.let { effect ->
                            if (effect in textEffects) Text(effect.description, style = MaterialTheme.typography.bodySmall)
                            if (effect in catalogDrawingEffects && activeClip?.drawings.isNullOrEmpty()) {
                                Text("Draw a path in More → Draw to use this effect.", style = MaterialTheme.typography.bodySmall)
                            }
                            if (effect !in textEffects || effectTextLayer != null) {
                                AnimatedValue(EditChannel.valueOf(effect.name), "${effect.label} strength")
                            }
                        }
                        if (visible.isEmpty()) Text("No effects applied to this clip.", style = MaterialTheme.typography.bodySmall)
                        else EffectsGallery(activeClip, selectedEffect, visible, ::effectStrength) { effect ->
                            if (activeClip == null) return@EffectsGallery
                            if (effect == FinishEffect.ParentingHelper) {
                                openOrCreateNull()
                                if (nullCreated) activeTool = "Null group"
                                return@EffectsGallery
                            }
                            selectedEffect = effect
                            compareEffects = false
                            if (effect in textEffects) {
                                val layer = effectTextLayer
                                if (layer == null) {
                                    val created = newTextLayer(java.util.UUID.randomUUID().toString(), positionMs, startMs, endMs)
                                        ?.copy(text = effect.sampleText())?.withTextEffect(effect, EFFECT_SAMPLE_STRENGTH)
                                        ?: return@EffectsGallery
                                    rememberEdit()
                                    updateEditorClip { it.copy(textLayers = it.textLayers + created) }
                                    selectEffectText(created)
                                } else {
                                    selectEffectText(layer)
                                    if (!effectApplied(effect)) {
                                        rememberEdit()
                                        changeChannel(EditChannel.valueOf(effect.name), EFFECT_SAMPLE_STRENGTH)
                                    }
                                }
                                return@EffectsGallery
                            }
                            if (!effectApplied(effect)) {
                                rememberEdit()
                                if (effect.category == EffectCategory.Model) {
                                    changeLook { look -> look.copy(strengths = look.strengths.filterKeys {
                                        it.category != EffectCategory.Model
                                    }).withValue(EditChannel.valueOf(effect.name), EFFECT_SAMPLE_STRENGTH) }
                                    clips = clips.mapIndexed { index, clip ->
                                        if (linkClips || index == selected) clip.copy(curves = clip.curves.filterKeys {
                                            it.effect?.category != EffectCategory.Model
                                        }) else clip
                                    }
                                } else changeChannel(EditChannel.valueOf(effect.name), EFFECT_SAMPLE_STRENGTH)
                            }
                        }
                    }
                    "Mask" -> {
                        Text("Mask", style = MaterialTheme.typography.titleMedium)
                        ControlTiles(MaskShape.entries.filter { it != MaskShape.None }.map { shape ->
                            val icon = when (shape) {
                                MaskShape.Oval -> Icons.Default.Circle
                                MaskShape.Diamond -> Icons.Default.Diamond
                                else -> Icons.Default.CropLandscape
                            }
                            ControlTile(shape.label, icon, selected = shape == clipMask.shape) {
                                if (shape != clipMask.shape) {
                                    rememberEdit()
                                    updateMask { it.copy(shape = shape) }
                                }
                            }
                        })
                        if (clipMask.enabled) {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                EditChannel.entries.filter { it.mask }.forEach { channel ->
                                    FilterChip(maskControl == channel, { maskControl = channel }, label = { Text(channel.label.removePrefix("Mask ")) })
                                }
                            }
                            key(maskControl) { AnimatedValue(maskControl) }
                        } else Text("Choose a shape to keep part of the clip visible.", style = MaterialTheme.typography.bodySmall)
                    }
                    "Chroma Key" -> {
                        Text("Chroma Key", style = MaterialTheme.typography.titleMedium)
                        if (clipChroma.enabled) {
                            ControlTiles(KeyColor.entries.map { color ->
                                ControlTile(color.label, Icons.Default.Colorize, selected = clipChroma.color == color) {
                                    if (clipChroma.color != color) { rememberEdit(); updateChroma { it.copy(color = color) } }
                                }
                            })
                            Text(if (clipChroma.backdrop != null) "Image background" else "Black background",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            AnimatedValue(EditChannel.KeyTolerance)
                            AnimatedValue(EditChannel.KeySoftness)
                        } else Text("Enable the key to replace a green, blue, or magenta background.", style = MaterialTheme.typography.bodySmall)
                    }
                    "Background Remover" -> {
                        Text("Background Remover", style = MaterialTheme.typography.titleMedium)
                        if (clipRemoval.enabled) {
                            Text(if (clipRemoval.backdrop != null) "Image background" else "Black background",
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            AnimatedValue(EditChannel.CutoutAmount)
                            AnimatedValue(EditChannel.CutoutFeather)
                        } else Text("Keep the person in the clip and replace the background. No green screen needed.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    "Keyframes" -> {
                        Text("$selectedGraphGroup keyframes", style = MaterialTheme.typography.titleMedium)
                        if (selectedGraphGroup == "Layers" && stickerUris.size > 1) {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                stickerUris.indices.forEach { index ->
                                    FilterChip(selectedStickerIndex == index, { selectedStickerIndex = index }, label = { Text("Image ${index + 1}") })
                                }
                            }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            graphChannels.forEach { channel ->
                                FilterChip(activeGraph == channel, { keyframeChannel = channel }, label = { Text(channel.label) })
                            }
                        }
                        key(selectedStickerIndex, activeGraph) { AnimatedValue(activeGraph) }
                        if (pointsFor(activeClip, activeGraph).isEmpty()) {
                            Text("Tap the diamond beside the value to add a point at the playhead.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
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
                        val playable = left.length() > 0 && right.length() > 0
                        fun previewJoin(type: ClipTransition) {
                            if (!playable) return
                            val half = left.join.copy(type = type).halfDuration(left, right)
                            loadClip(index, (left.endMs - half - 300).coerceAtLeast(left.startMs), autoplay = true)
                            joinPreviewEnd = (index + 1) to (right.startMs + half + 350).coerceAtMost(right.endMs)
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Clip ${index + 1} → Clip ${index + 2}", Modifier.weight(1f),
                                style = MaterialTheme.typography.titleMedium)
                            TextButton(enabled = playable, onClick = { previewJoin(left.join.type) }) { Text("Preview join") }
                        }
                        TransitionGallery(left, right) { type ->
                            changeJoinType(type)
                            previewJoin(type)
                        }
                    } else Text("Add a second clip to edit a transition.")
                    "Text" -> {
                        selectedTextLayer?.let { layer ->
                            Text("Text layer", style = MaterialTheme.typography.titleMedium)
                            Text("${formatTime(layer.startMs - startMs)} to ${formatTime(layer.endMs - startMs)}",
                                style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(enabled = positionMs in startMs until layer.endMs, onClick = {
                                    rememberEdit()
                                    updateTextLayer(layer.id) { it.copy(startMs = positionMs) }
                                }) { Text("Start here") }
                                TextButton(enabled = positionMs > layer.startMs && positionMs <= endMs, onClick = {
                                    rememberEdit()
                                    updateTextLayer(layer.id) { it.copy(endMs = positionMs) }
                                }) { Text("End here") }
                            }
                        }
                    }
                    "Overlay" -> {
                        val layer = activeClip?.videoOverlay
                        if (overlayLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                        overlayError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        if (layer == null) Text("Add a video overlay at the playhead.")
                        else if (activeClip != null) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Drag the overlay on the preview to move it.", Modifier.weight(1f))
                                IconButton(onClick = {
                                    rememberEdit()
                                    editVideoOverlay { null }
                                    overlayError = null
                                }) { Icon(Icons.Default.DeleteOutline, "Remove video overlay") }
                            }
                            val window = activeClip.videoOverlayWindow()
                            val now = activeClip.overlayTimeUs(positionMs)
                            val inside = window != null && now >= window.offsetUs + 1_000 &&
                                now <= window.offsetUs + window.durationUs - 1_000
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(enabled = inside, onClick = {
                                    val source = overlaySourceAtNewStart(layer.sourceStartMs,
                                        activeClip.overlayTimeUs(layer.startMs), now) ?: return@OutlinedButton
                                    rememberEdit()
                                    editVideoOverlay { it?.copy(startMs = positionMs, sourceStartMs = source) }
                                }) { Text("Trim start here") }
                                OutlinedButton(enabled = inside, onClick = {
                                    rememberEdit()
                                    editVideoOverlay { it?.copy(endMs = positionMs) }
                                }) { Text("Trim end here") }
                            }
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
                                    clips = clips.map { clip ->
                                        clip.copy(layerCurves = clip.layerCurves.filterKeys { it != index }
                                            .mapKeys { (layer, _) -> if (layer > index) layer - 1 else layer })
                                    }
                                    selectedStickerIndex = (selectedStickerIndex - if (index <= selectedStickerIndex) 1 else 0).coerceAtLeast(0)
                                }) { Icon(Icons.Default.Delete, "Remove image layer", tint = Color(0xFFFF8A80)) }
                            }
                        }
                        if (stickerUris.isNotEmpty()) {
                            ControlTiles(EditChannel.entries.filter { it.layer }.map { channel ->
                                ControlTile(channel.label.removePrefix("Layer "), Icons.Default.Image, selected = layerChannel == channel) {
                                    if (channel == EditChannel.LayerOpacity) activeTool = "Image Blend"
                                    else layerChannel = channel
                                }
                            })
                            AnimatedValue(layerChannel)
                            TextButton(onClick = {
                                rememberEdit()
                                replaceCurves(layerChannel) { emptyMap() }
                                stickerTransforms = stickerTransforms.toMutableList().also {
                                    while (it.size <= selectedStickerIndex) it.add(StickerTransform())
                                    it[selectedStickerIndex] = StickerTransform(followsNull = selectedSticker.followsNull, fill = selectedSticker.fill, blend = selectedSticker.blend)
                                }
                            }) { Text("Reset selected layer") }
                        }
                    }
                    "Clip volume" -> {
                        Text("Clip volume", style = MaterialTheme.typography.titleMedium)
                        if (removeOriginalAudio) Text("Unmute clip audio to hear this curve.", style = MaterialTheme.typography.bodySmall)
                        AnimatedValue(EditChannel.ClipVolume)
                    }
                    "Audio", "Voiceover", "Audio volume" -> {
                        Text(if (removeOriginalAudio) "Clip audio muted" else "Original clip audio on", style = MaterialTheme.typography.titleMedium)
                        if (musicUri == null) Text("Use Add audio below to import a music track.")
                        else if (activeTool == "Audio volume") {
                            AnimatedValue(EditChannel.MusicVolume)
                        } else Text("Music track added. Tap Volume to change its level.")
                    }
                    "Null" -> {
                        Text("Null layer", style = MaterialTheme.typography.titleMedium)
                        if (nullMemberCount == 0) Text("Open Group to link clips or layers.", style = MaterialTheme.typography.bodySmall)
                        if (nullCreated) {
                            ControlTiles(listOf("Move" to Icons.Default.OpenWith, "Depth" to Icons.Default.Layers, "Rotate" to Icons.Default.RotateRight)
                                .map { (name, icon) -> ControlTile(name, icon, selected = nullControl == name) { nullControl = name } })
                            when (nullControl) {
                                "Move" -> {
                                    AnimatedValue(EditChannel.NullX)
                                    AnimatedValue(EditChannel.NullY)
                                }
                                "Depth" -> AnimatedValue(EditChannel.NullDepth)
                                else -> {
                                    AnimatedValue(EditChannel.NullTiltX)
                                    AnimatedValue(EditChannel.NullTiltY)
                                    AnimatedValue(EditChannel.NullRotation)
                                }
                            }
                            TextButton(onClick = {
                                rememberEdit()
                                resetNull()
                                replaceCurves(EditChannel.NullX) { it.filterKeys { channel -> channel !in EditChannel.NullX..EditChannel.NullRotation } }
                            }) { Text("Reset null") }
                        }
                    }
                    "Null group" -> {
                        Text("Group with Null 1", style = MaterialTheme.typography.titleMedium)
                        Text("Linked clips and layers follow the null transform.", style = MaterialTheme.typography.bodySmall)
                        @Composable fun Member(label: String, linked: Boolean, onChange: (Boolean) -> Unit) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(label, modifier = Modifier.weight(1f))
                                Checkbox(checked = linked, onCheckedChange = onChange)
                            }
                        }
                        clips.forEachIndexed { index, clip ->
                            Member("Video clip ${index + 1}", clip.followsNull) { linked ->
                                rememberEdit()
                                clips = clips.toMutableList().also { it[index] = it[index].copy(followsNull = linked) }
                            }
                            clip.textLayers.forEach { layer ->
                                Member("Clip ${index + 1} · ${layer.text.take(24)}", layer.followsNull) { linked ->
                                    rememberEdit()
                                    clips = clips.toMutableList().also { list ->
                                        list[index] = list[index].copy(textLayers = list[index].textLayers.map {
                                            if (it.id == layer.id) it.copy(followsNull = linked) else it
                                        })
                                    }
                                }
                            }
                        }
                        if (overlayText.isNotBlank()) Member("Text layer", textFollowsNull) { linked ->
                            rememberEdit()
                            textFollowsNull = linked
                        }
                        stickerUris.forEachIndexed { index, _ ->
                            Member("Image layer ${index + 1}", stickerTransforms.getOrNull(index)?.followsNull == true) { linked ->
                                rememberEdit()
                                stickerTransforms = stickerTransforms.toMutableList().also {
                                    while (it.size <= index) it.add(StickerTransform())
                                    it[index] = it[index].copy(followsNull = linked)
                                }
                            }
                        }
                    }
                    "Adjust" -> {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Color", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            TextButton(onClick = { compareColor = !compareColor }) {
                                Text(if (compareColor) "Show edits" else "Compare")
                            }
                        }
                        ControlTiles(EditChannel.entries.filter { it.adjustment }.map { channel ->
                            val icon = when (channel) {
                                EditChannel.Brightness -> Icons.Default.LightMode
                                EditChannel.Contrast -> Icons.Default.Contrast
                                EditChannel.Saturation -> Icons.Default.Opacity
                                EditChannel.Exposure -> Icons.Default.Exposure
                                EditChannel.Warmth -> Icons.Default.Thermostat
                                EditChannel.Highlights -> Icons.Default.WbSunny
                                EditChannel.Tint -> Icons.Default.Colorize
                                EditChannel.Vibrance -> Icons.Default.Palette
                                EditChannel.Midtones -> Icons.Default.Tonality
                                EditChannel.Whites -> Icons.Default.LightMode
                                EditChannel.Blacks -> Icons.Default.Brightness2
                                else -> Icons.Default.DarkMode
                            }
                            ControlTile(channel.label, icon, selected = colorControl == channel) { colorControl = channel }
                        }, compact = true)
                        AnimatedValue(colorControl)
                        val allUnchanged = clipLook == clipLook.withoutAdjustments() && clipCurves.keys.none { it.adjustment }
                        if (!allUnchanged) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            val changed = clipLook.value(colorControl) != colorControl.neutral || colorControl in clipCurves
                            TextButton(enabled = changed, onClick = { resetColor(colorControl) }) { Text("Reset selected") }
                            TextButton(onClick = { resetColor() }) { Text("Reset all color") }
                        }
                    }
                    "Transform", "Advanced transform" -> {
                        Text("Video transform", style = MaterialTheme.typography.titleMedium)
                        if (activeTool == "Advanced transform") {
                            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                                SegmentedButton(
                                    selected = !showPosition, onClick = { showPosition = false },
                                    shape = SegmentedButtonDefaults.itemShape(0, 2)
                                ) { Text("Rotation") }
                                SegmentedButton(
                                    selected = showPosition, onClick = { showPosition = true },
                                    shape = SegmentedButtonDefaults.itemShape(1, 2)
                                ) { Text("Position") }
                            }
                            val axes = if (showPosition) listOf(EditChannel.PositionX, EditChannel.PositionY, EditChannel.PositionZ)
                                else listOf(EditChannel.X, EditChannel.Y, EditChannel.Z, EditChannel.Mirror)
                            val selectedAxis = if (showPosition) positionAxis else transformAxis
                            ControlTiles(axes.map { axis ->
                                val value = when {
                                    showPosition -> "${(channelValue(axis) * 100).roundToInt()}%"
                                    axis == EditChannel.Mirror -> null
                                    else -> "${channelValue(axis).roundToInt()}°"
                                }
                                val icon = if (showPosition) Icons.Default.OpenWith else Icons.Default.RotateRight
                                ControlTile(axis.label, icon, value, axis == selectedAxis) {
                                    if (showPosition) positionAxis = axis else transformAxis = axis
                                }
                            })
                            key(selectedAxis) { AnimatedValue(selectedAxis) }
                            if (channelValue(selectedAxis) != 0f) {
                                TextButton(onClick = { rememberEdit(); changeChannel(selectedAxis, 0f) }) { Text("Reset ${selectedAxis.label}") }
                            }
                        } else {
                            Text("${channelValue(EditChannel.Z).roundToInt()}° · ${if (channelValue(EditChannel.Mirror) >= .5f) "Mirrored" else "Original orientation"}",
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
                    if (activeTool !in setOf("Media", "Edit") && textDraft == null) {
                        if (durationMs > 0 && activeClip != null && activeTool !in setOf("Trim", "Transitions", "More", "Draw", "Shape Fill", "Image Fill")) {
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
                    if (activeTool !in focusedTools && textDraft == null) timeline()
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
                    val previewShare = if (textDraft != null) .76f
                        else if (activeTool == "Draw") .55f
                        else if (activeTool in focusedTools && activeTool != "Filters") .40f else .49f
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
