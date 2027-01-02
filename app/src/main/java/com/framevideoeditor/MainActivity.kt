package com.framevideoeditor

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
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
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withContext

internal data class StickerTransform(val x: Float = 0f, val y: Float = 0f, val scale: Float = 1f, val rotation: Float = 0f, val opacity: Float = 1f,
    val followsNull: Boolean = false, val fill: LayerFill? = null, val blend: LayerBlend = LayerBlend.Normal)

internal fun perspectiveScale(z: Float): Float = (1f / (1f - z.coerceIn(-0.8f, 0.8f) * 0.65f)).coerceIn(0.55f, 2.8f)

internal data class SpeedPoint(val progress: Float, val speed: Float, val easing: KeyEasing = KeyEasing.Linear)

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
    val shapes: List<ShapeLayer> = emptyList(),
    val otherOverlays: List<OverlaySegment> = emptyList(),
    val audioDetached: Boolean = false,
    val id: String = java.util.UUID.randomUUID().toString()
) {
    fun length() = (endMs - startMs).coerceAtLeast(0L)
    private val orderedSpeeds by lazy { speedPoints.sortedBy { it.progress } }

    fun speedAt(progress: Float): Float {
        if (speedPoints.isEmpty()) return speed
        val p = progress.coerceIn(0f, 1f)
        val points = orderedSpeeds
        if (p <= points.first().progress) return points.first().speed
        if (p >= points.last().progress) return points.last().speed
        var low = 1
        var high = points.lastIndex
        while (low < high) {
            val mid = (low + high) ushr 1
            if (points[mid].progress < p) low = mid + 1 else high = mid
        }
        val right = low
        val a = points[right - 1]
        val b = points[right]
        if (p == b.progress) return b.speed
        val t = a.easing.apply((p - a.progress) / (b.progress - a.progress))
        return a.speed + (b.speed - a.speed) * t
    }
}

internal fun Clip.timeMap(): ClipTimeMap {
    val durationUs = length().coerceAtLeast(1L) * 1_000L
    val parts = (speedPoints.mapNotNull { it.progress.takeIf(Float::isFinite)?.coerceIn(0f, 1f) } + listOf(0f, 1f)).distinct().sorted()
    val boundaries = (listOf(0L) + parts.zipWithNext().flatMap { (from, to) ->
        val intervals = if (speedAt(from) == speedAt(to)) 1 else 12
        (1..intervals).map { (durationUs * (from + (to - from) * it / intervals).toDouble()).toLong() }
    } + durationUs).distinct().toLongArray()
    val rates = FloatArray(boundaries.lastIndex) { index ->
        speedAt((boundaries[index].toDouble() / durationUs).toFloat()).takeIf(Float::isFinite)?.coerceIn(.25f, 4f) ?: 1f
    }
    return ClipTimeMap(boundaries, rates)
}

@UnstableApi
internal fun ClipTimeMap.speedProvider() = object : androidx.media3.common.audio.SpeedProvider {
    override fun getSpeed(timeUs: Long): Float = speedAt(timeUs)
    override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = nextChangeAfter(timeUs) ?: C.TIME_UNSET
}

@UnstableApi
internal fun Clip.playbackOffsetUs(fromMs: Long): Long =
    timeMap().outputAt(fromMs.coerceIn(0, length()) * 1_000L)

@UnstableApi
internal fun Clip.overlayTimeUs(sourceMs: Long): Long =
    if (sourceMs < startMs) ((sourceMs - startMs) * 1_000 / speedAt(0f).toDouble()).toLong()
    else playbackOffsetUs(sourceMs - startMs)

@UnstableApi
internal fun Clip.videoOverlayWindow(layer: VideoOverlayLayer? = videoOverlay): VideoOverlayWindow? = layer?.let {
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
    val textFollowsNull: Boolean = false,
    val audioTracks: List<AudioTrackItem> = emptyList(),
    val selectedAudio: String? = null,
    val historyPositionMs: Long? = null
)

@Composable
internal fun TimelineClipCard(
    clip: Clip, index: Int, selected: Boolean, modifier: Modifier = Modifier,
    trimHandles: (@Composable () -> Unit)? = null, onClick: () -> Unit
) {
    val thumbnail = rememberClipFrame(clip.uri, clip.startMs)
    Surface(modifier = modifier.height(66.dp).semantics {
        this.onClick { onClick(); true }
    },
        color = if (selected) Color(0xFF245B54) else Color(0xFF30333D),
        shape = RoundedCornerShape(6.dp),
        border = androidx.compose.foundation.BorderStroke(if (selected) 2.dp else 1.dp, if (selected) Color(0xFF42E5CF) else Color(0xFF454955))) {
        Box(Modifier.fillMaxSize()) {
            if (thumbnail != null) Image(bitmap = thumbnail, contentDescription = "Clip thumbnail", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Box(Modifier.fillMaxSize().background(Color(0xFF252832)), contentAlignment = Alignment.Center) { Icon(Icons.Default.Videocam, null, tint = Color(0xFF777B88), modifier = Modifier.size(24.dp)) }
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0xCC08090D)).padding(horizontal = 6.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Clip ${index + 1}", maxLines = 1, color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                    Text(remember(clip) { formatTime(clip.timeMap().durationUs / 1000) }, maxLines = 1, color = Color(0xFFE4E6EB), style = MaterialTheme.typography.labelSmall)
                }
            }
            if (selected && trimHandles == null) Icon(Icons.Default.CheckCircle, "Selected clip", tint = Color(0xFF42E5CF), modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(16.dp))
            trimHandles?.invoke()
        }
    }
}
class MainActivity : ComponentActivity() {
    internal lateinit var rewardedAds: RewardedAds
        private set

    @OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        rewardedAds = RewardedAds(this)
        setContent {
            LaunchedEffect(rewardedAds) {
                withFrameNanos { }
                rewardedAds.refreshConsent()
            }
            CompositionLocalProvider(LocalRewardedAds provides rewardedAds) {
                EditorTheme { EditorRoot() }
            }
        }
    }

    override fun onDestroy() {
        rewardedAds.close()
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, UnstableApi::class)
@Composable
fun FrameEditorScreen(project: SavedProject, store: ProjectStore, onBack: () -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val rewardedAds = LocalRewardedAds.current
    val rewards = remember(project.id, store) {
        ProjectRewards({ store.rewardUnlocked(project.id, it) }, { store.unlockReward(project.id, it) })
    }
    data class PendingReward(val placement: RewardPlacement, val proceed: () -> Unit)
    var rewardPrompt by remember { mutableStateOf<PendingReward?>(null) }
    var rewardError by remember { mutableStateOf<String?>(null) }
    fun requestReward(placement: RewardPlacement, proceed: () -> Unit) {
        if (rewardedAds.busy || rewardPrompt != null) return
        if (rewards.needsReward(placement)) {
            rewardPrompt = PendingReward(placement, proceed)
            rewardedAds.preload(placement)
        } else proceed()
    }
    var clips by remember { mutableStateOf(listOf<Clip>()) }
    var selected by remember { mutableIntStateOf(0) }
    var activeTool by remember { mutableStateOf("Media") }
    var joinPreviewEnd by remember { mutableStateOf<Pair<Int, Long>?>(null) }
    var tracks by remember { mutableStateOf<List<AudioTrackItem>>(emptyList()) }
    var audioId by remember { mutableStateOf<String?>(null) }
    var pendingAudio by remember { mutableStateOf<AudioTrackItem?>(null) }
    var extractionJob by remember { mutableStateOf<Job?>(null) }
    var extractionPercent by remember { mutableIntStateOf(-1) }
    val extracting = pendingAudio != null
    val visibleTracks = remember(tracks,pendingAudio) { pendingAudio?.let { tracks + it } ?: tracks }
    val currentAudio = visibleTracks.firstOrNull { it.id == audioId } ?: visibleTracks.firstOrNull()
    fun cancelExtraction() {
        extractionJob?.cancel()
        if (audioId == pendingAudio?.id) audioId = tracks.firstOrNull()?.id
        pendingAudio = null
        extractionJob = null
    }
    val musicUri = tracks.firstOrNull()?.uri
    fun updateAudio(item: AudioTrackItem) {
        if (item.id == pendingAudio?.id) pendingAudio = item
        else tracks = tracks.map { if (it.id == item.id) item else it }
    }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var startMs by remember { mutableLongStateOf(0L) }
    var endMs by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var scopeSurface by remember { mutableStateOf<android.view.SurfaceView?>(null) }
    val previewHold = remember { PreviewHold() }
    var showLastFrame by remember { mutableStateOf(false) }
    var previewScrubbing by remember { mutableStateOf(false) }
    val motion = remember(project.id) { TimelineMotion() }
    var previewError by remember { mutableStateOf<String?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableStateOf<Float?>(null) }
    var exportPhase by remember { mutableStateOf(ExportPhase.Preparing) }
    var exportTask by remember { mutableStateOf<Job?>(null) }
    var runningExport by remember { mutableStateOf<Transformer?>(null) }
    var exportFile by remember { mutableStateOf<File?>(null) }
    val exportScope = rememberCoroutineScope()
    fun cancelExport() {
        exportTask?.cancel()
        exportTask = null
        val transformer = runningExport
        runningExport = null
        runCatching { transformer?.cancel() }
        if (exportPhase != ExportPhase.Saving) exportFile?.delete()
        exportFile = null
        exporting = false
    }
    DisposableEffect(Unit) { onDispose { cancelExport() } }
    LaunchedEffect(runningExport) {
        val transformer = runningExport ?: return@LaunchedEffect
        val progress = ProgressHolder()
        while (runningExport === transformer) {
            if (transformer.getProgress(progress) == Transformer.PROGRESS_STATE_AVAILABLE) {
                exportProgress = (progress.progress / 100f).coerceIn(0f, 1f)
            }
            delay(200)
        }
    }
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

    fun currentSnapshot() = EditorSnapshot(clips.toList(), selected, startMs, endMs, overlayText, stickerUris.toList(), stickerTransforms.toList(), selectedStickerIndex, musicUri, musicVolume, exportResolution, rotationDegrees, removeOriginalAudio, filterPreset, overlayX, overlayY, nullCreated, nullX, nullY, nullZ, nullRotationZ, nullRotationX, nullRotationY, stickerX, stickerY, stickerScale, stickerRotation, effectKeyframes.toList(), canvasRatio, blurAmount, vignetteAmount, brightness, contrast, saturation, finishStrengths, textFollowsNull, tracks, audioId?.takeIf { id -> tracks.any { it.id == id } })
    fun rememberEdit() {
        undoHistory.add(currentSnapshot().copy(historyPositionMs = positionMs))
        if (undoHistory.size > 50) undoHistory.removeAt(0)
        redoHistory.clear()
    }
    val activeClip = clips.getOrNull(selected)
    val projectClock = remember(clips) { ProjectClock(clips.map { it.timeMap() }) }
    val firstClipUri = clips.firstOrNull()?.uri
    val firstClipAspect by produceState<Float?>(null, firstClipUri) {
        value = null
        if (firstClipUri != null) value = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, firstClipUri)
                val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toFloatOrNull()
                val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toFloatOrNull()
                val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                if (width != null && height != null && width > 0 && height > 0) {
                    (if (rotation % 180 == 0) width / height else height / width).coerceIn(.2f, 5f)
                } else null
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
    }
    val projectSourceAspect = firstClipAspect ?: sourceAspect
    val projectAspect = canvasRatio.aspect ?: projectSourceAspect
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
    var previewState by remember { mutableIntStateOf(Player.STATE_IDLE) }
    val player = remember {
        ExoPlayer.Builder(context, androidx.media3.exoplayer.DefaultRenderersFactory(context).setEnableDecoderFallback(true))
            .setLoadControl(previewBuffers()).build().apply {
            PlaybackProbe.attach(this, "main")
            setVideoFrameMetadataListener { ptsUs, releaseNs, _, _ ->
                previewHold.frameUs = ptsUs
                if (PlaybackProbe.enabled) PlaybackProbe.mark("frame $ptsUs $releaseNs")
            }
            // Playback is paused throughout a scrub. Don't tear down/recreate AAC on every tap.
            setScrubbingModeParameters(androidx.media3.exoplayer.ScrubbingModeParameters.Builder()
                .setDisabledTrackTypes(setOf(C.TRACK_TYPE_METADATA)).build())
            addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() { previewHold.rendered() }
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    previewError = "Preview couldn’t play this clip (${error.errorCodeName})."
                }
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) {
                    if (size.width > 0 && size.height > 0) {
                        sourceAspect = (size.width * size.pixelWidthHeightRatio / size.height).coerceIn(0.2f, 5f)
                    }
                }
                override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                    if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || item == null) return
                    val next = clips.getOrNull(selected+1)
                    if (next == null || item.mediaId != next.id || next.uri != item.localConfiguration?.uri) {
                        pause()
                        return
                    }
                    // ExoPlayer has already switched renderers. Do not load or seek this item again.
                    selected++
                    startMs = next.startMs
                    endMs = next.endMs
                    durationMs = duration.coerceAtLeast(0L)
                    positionMs = currentPosition.coerceIn(startMs,endMs)
                    showLastFrame = false
                    previewHold.rendered()
                }
                override fun onPlaybackStateChanged(state: Int) {
                    previewState = state
                    if (state == Player.STATE_READY && currentMediaItem?.localConfiguration?.uri == clips.getOrNull(selected)?.uri) {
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
    // A decoder that keeps its output surface across a reset may not re-emit
    // onRenderedFirstFrame. Never leave the old cover on top of a ready player.
    LaunchedEffect(previewHold.image,selected,previewScrubbing) {
        val cover = previewHold.image ?: return@LaunchedEffect
        if (previewScrubbing) return@LaunchedEffect
        while (player.playbackState == Player.STATE_BUFFERING) delay(50)
        delay(180)
        if (player.playbackState == Player.STATE_READY && previewHold.image === cover) previewHold.rendered()
    }
    val previewClock = projectClock.maps.getOrNull(selected)
    val audioTotal = projectClock.total / 1000
    val clipStartInProjectUs = projectClock.cuts.getOrElse(selected) { 0L }
    val atProjectEnd = showLastFrame && selected == clips.lastIndex && positionMs == endMs-1 && !playing
    val projectUs = if (atProjectEnd) projectClock.total else projectClock.position(selected,(positionMs - startMs).coerceAtLeast(0))
    val audioNow = projectUs / 1000
    val inlineAudio = remember(tracks,activeClip,clipStartInProjectUs) {
        activeClip?.let { clip -> tracks.firstOrNull { it.aligned(clip,clipStartInProjectUs/1000) } }
    }
    val mixTracks = remember(tracks,inlineAudio) {
        if (inlineAudio == null) tracks else tracks.filterNot { it.id == inlineAudio.id }
    }
    val mixGain = activeClip?.curves.orEmpty().value(EditChannel.MusicVolume,positionMs,activeClip?.musicGain ?: musicVolume)
    SideEffect {
        // The detached lane owns the gain. When source timestamps agree it can use the
        // same audio sink as video, eliminating the second decoder and a second clock.
        val volume = when {
            // ExoPlayer can report the exact old duration for multiple ticks while
            // the next sink is already primed. A range check at that instant would
            // send volume zero to the shared decoder and silence buffered samples.
            inlineAudio != null -> mixGain * inlineAudio.level(
                inlineSample(audioNow - inlineAudio.start,inlineAudio.length),audioTotal)
            removeOriginalAudio || activeClip?.audioDetached == true -> 0f
            else -> activeClip?.curves.orEmpty().value(EditChannel.ClipVolume,positionMs,activeClip?.volume ?: 1f)
        }
        if (player.volume != volume) player.volume = volume
    }
    val previewSuspended = exporting || savedExport != null
    // A paused decoder may send its only output to a placeholder surface if
    // prepare races the first AndroidView composition (restore/import/export).
    var waitForSurface by remember { mutableStateOf(false) }
    fun preparePreview() {
        val surface = scopeSurface
        if (surface != null && surface.holder.surface.isValid && surface.isAttachedToWindow) {
            waitForSurface = false
            player.prepare()
        } else waitForSurface = true
    }
    LaunchedEffect(scopeSurface, waitForSurface, previewSuspended) {
        val surface = scopeSurface ?: return@LaunchedEffect
        if (!waitForSurface || previewSuspended) return@LaunchedEffect
        do {
            withFrameNanos { }
        } while (!surface.isAttachedToWindow || !surface.holder.surface.isValid)
        if (scopeSurface === surface && waitForSurface && player.currentMediaItem != null) {
            preparePreview()
        }
    }
    var resumePreview by remember { mutableStateOf(false) }
    LaunchedEffect(previewSuspended) {
        if (!previewSuspended && resumePreview) {
            resumePreview = false
            if (player.currentMediaItem != null && player.playbackState == Player.STATE_IDLE) {
                player.seekTo(positionMs)
                preparePreview()
            }
        }
    }
    if (!previewSuspended) AudioTrackPreview(mixTracks,audioNow,audioTotal,playing,mixGain,previewScrubbing) {
        projectClock.position(selected,(player.currentPosition - startMs).coerceAtLeast(0L)) / 1000
    }
    val legacy = tracks.firstOrNull { it.duration == 0L && it.loop }
    LaunchedEffect(legacy?.uri) {
        if (legacy != null) {
            val info = withContext(Dispatchers.IO) { runCatching { context.readAudioTrack(legacy.uri) }.getOrNull() }
            if (info != null) tracks = tracks.map {
                if (it.id == legacy.id && it.duration == 0L && it.uri == legacy.uri)
                    it.copy(name = info.name, duration = info.duration, until = info.duration) else it
            }
        }
    }
    val projectLook = remember(finishStrengths,blurAmount,vignetteAmount,brightness,contrast,saturation,filterPreset) {
        VideoLook(finishStrengths, blurAmount, vignetteAmount, brightness, contrast, saturation, VideoFilter.fromLabel(filterPreset))
    }
    var compareColor by remember(selected, activeTool) { mutableStateOf(false) }
    var compareEffects by remember(selected, activeTool) { mutableStateOf(false) }
    val clipLook = activeClip?.look ?: projectLook
    val clipChroma = activeClip?.chroma ?: ChromaKey()
    val clipRemoval = activeClip?.backgroundRemoval ?: BackgroundRemoval()
    val clipMask = activeClip?.mask ?: ClipMask()
    val clipCurves = activeClip?.curves.orEmpty()
    val videoLook = clipLook.at(clipCurves, positionMs)
    val catalogEnabled = remember(clipLook,clipCurves) { usesEffectCatalog(clipLook, clipCurves) }
    val motionCatalog = remember(clipLook,clipCurves) { motionCatalogGroups(clipLook, clipCurves) }
    val outputCatalog = remember(clipLook,clipCurves) { outputCatalogGroups(clipLook, clipCurves) }
    val temporalEnabled = remember(clipLook,clipCurves) { usesTemporalEffects(clipLook, clipCurves) }
    val previewTemporal = remember(if (temporalEnabled) activeClip?.id else null, activeClip?.startMs.takeIf { temporalEnabled }, activeClip?.endMs.takeIf { temporalEnabled }) { TemporalCatalogEffect() }
    val previewFinish = remember(catalogEnabled, motionCatalog, outputCatalog) {
        if (catalogEnabled || motionCatalog.isNotEmpty() || outputCatalog.isNotEmpty()) FinishEffects(
            previewMaskIntervalUs = 85_000L, catalogEnabled = catalogEnabled, motionCatalog = motionCatalog,
            outputCatalog = outputCatalog)
        else standardFinish
    }
    val previewStartUs = (activeClip?.startMs ?: 0L) * 1_000L
    fun previewOffsetUs(sourceTimeUs: Long): Long {
        val offset = (sourceTimeUs - previewStartUs).coerceAtLeast(0L)
        return previewClock?.outputAt(offset) ?: offset
    }
    val previewEffectDuration = remember(previewClock, activeClip?.endMs) {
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
        previewBlend, useBlendPreview, projectAspect, previewTemporal, temporalEnabled) {
        buildList<androidx.media3.common.Effect> {
            if (rotationDegrees != 0) add(ScaleAndRotateTransformation.Builder().setRotationDegrees(rotationDegrees.toFloat()).build())
            add(previewTransform)
            add(previewCamera)
            add(previewFinish)
            if (temporalEnabled) add(previewTemporal)
            addAll(previewTransitions.effects)
            if (useBlendPreview) {
                add(Presentation.createForAspectRatio(projectAspect, Presentation.LAYOUT_SCALE_TO_FIT))
                add(previewBlend)
            }
        }
    }
    // A plain clip needs no GL pipeline. Initializing one for every raw preview can
    // time out on slow GPUs. Media3 requires the first effect list before prepare.
    val needsPipeline = activeClip != null && (rotationDegrees != 0 || clipTransform != VideoTransform() ||
        clipFollowsNull || activeClip.camera != null || clipLook != VideoLook() || clipCurves.keys.any { it != EditChannel.ClipVolume && it != EditChannel.MusicVolume && it != EditChannel.Speed } ||
        clipChroma.enabled || clipRemoval.enabled || clipMask.enabled || useBlendPreview ||
        (android.os.Build.VERSION.SDK_INT < 24 && (activeClip.join.type != ClipTransition.Cut ||
            clips.getOrNull(selected - 1)?.join?.type?.let { it != ClipTransition.Cut } == true)))
    // Recover once from transient decoder / GL startup errors. Leave permanent
    // failures visible and retain the manual Retry control.
    var retried by remember(selected,activeClip?.uri) { mutableStateOf(false) }
    LaunchedEffect(previewError,previewSuspended,previewScrubbing,selected) {
        val error = player.playerError ?: return@LaunchedEffect
        if (retried || previewSuspended || previewScrubbing || previewError == null ||
            error.errorCode !in setOf(androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FAILED,
                androidx.media3.common.PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED,
                androidx.media3.common.PlaybackException.ERROR_CODE_DECODER_INIT_FAILED)) return@LaunchedEffect
        delay(300)
        if (player.playerError === error && player.currentMediaItem?.localConfiguration?.uri == activeClip?.uri) {
            retried = true
            previewError = null
            player.seekTo(positionMs)
            preparePreview()
        }
    }
    val transitionWindows = remember(clips,selected) {
        if (activeClip == null) ClipTransitionWindows(null, null)
        else clips.transitionWindows(selected) { (activeClip.startMs + it) * 1_000 }
    }
    SideEffect { previewTransitions.windows = transitionWindows }
    // A plain join only needs translation, scale and a black/white veil. Keep it
    // below all other layers. A running GL pipeline already applies these values.
    val surfaceJoin = if (!needsPipeline && !previewHold.effectsEnabled &&
        (transitionWindows.incoming != null || transitionWindows.outgoing != null))
        transitionWindows.visualAt(positionMs * 1000) else null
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
    // Publish render callbacks for this clip before the decoder can submit its
    // first paused frame. A subsequent selection supersedes any pending request.
    val request = previewHold.request
    LaunchedEffect(previewEffects, needsPipeline, request) {
        val firstUse = needsPipeline && !previewHold.effectsEnabled
        val restart = firstUse && player.playbackState != Player.STATE_IDLE
        if (restart) {
            previewHold.capture(scopeSurface)
            player.stop()
        }
        if (firstUse || (previewHold.effectsEnabled && previewHold.applied != previewEffects)) {
            player.setVideoEffects(previewEffects)
            previewHold.applied = previewEffects
            previewHold.effectsEnabled = true
        }
        if (request != null && request === previewHold.request) {
            previewHold.request = null
            if (!previewSuspended) request()
        } else if (restart && !previewSuspended) {
            player.seekTo(positionMs)
            preparePreview()
        }
    }
    val previewEdit = rememberUpdatedState(listOf(compareColor, compareEffects, clipLook, rotationDegrees, clipTransform, activeClip?.camera, clipCurves, clipChroma, clipRemoval, clipMask,
        if (clipFollowsNull) baseRig else null, blendedLayers))
    LaunchedEffect(player,activeClip?.id) {
        snapshotFlow { previewEdit.value }.drop(1).conflate().collect {
            // Request fresh frames while adjusting a paused video without flooding the decoder.
            if (!previewScrubbing && !player.playWhenReady && (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_ENDED) && player.duration > 1L) {
                val limit = player.duration - 1L
                val current = player.currentPosition.coerceIn(0L, limit)
                val target = if (current == limit && current % 2 == 0L) current - 1L else current xor 1L
                player.seekTo(target)
            }
            delay(85)
        }
    }
    // Queue just one compatible successor. The timeline retains source-relative
    // timestamps. Trimmed ends, joins and GL changes keep their explicit handoff.
    LaunchedEffect(player,playing,selected,clips,durationMs,needsPipeline,previewScrubbing,previewSuspended,joinPreviewEnd) {
        val next = clips.getOrNull(selected+1)
        val queue = player.playWhenReady && !previewScrubbing && !previewSuspended &&
            (joinPreviewEnd == null || joinPreviewEnd?.first == selected + 1) && android.os.Build.VERSION.SDK_INT >= 24 &&
            !needsPipeline && !previewHold.effectsEnabled && activeClip != null &&
            player.currentMediaItem?.localConfiguration?.uri == activeClip.uri &&
            activeClip.canQueuePreview() && durationMs == activeClip.endMs && next?.canQueuePreview() == true && !next.audioDetached
        val index = player.currentMediaItemIndex
        val ahead = index+1
        if (player.mediaItemCount > ahead && (!queue || player.getMediaItemAt(ahead).mediaId != next?.id ||
                player.getMediaItemAt(ahead).localConfiguration?.uri != next?.uri)) {
            player.removeMediaItems(ahead,player.mediaItemCount)
        }
        if (index > 0) player.removeMediaItems(0,index)
        if (queue && next != null && player.mediaItemCount == 1) {
            player.addMediaItem(MediaItem.Builder().setUri(next.uri).setMediaId(next.id).build())
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }

    fun restoreSnapshot(snapshot: EditorSnapshot) {
        cancelExtraction()
        previewHold.pending?.cancel()
        previewHold.request = null
        clips = snapshot.clips
        selected = snapshot.selected.coerceIn(0, (snapshot.clips.size - 1).coerceAtLeast(0))
        startMs = snapshot.startMs
        endMs = snapshot.endMs
        durationMs = 0L
        positionMs = (snapshot.historyPositionMs ?: startMs).coerceIn(startMs,maxOf(startMs,endMs-1))
        showLastFrame = false
        joinPreviewEnd = null
        overlayText = snapshot.overlayText
        stickerUris = snapshot.stickerUris
        stickerTransforms = snapshot.stickerTransforms
        selectedStickerIndex = snapshot.selectedStickerIndex.coerceAtLeast(0)
        tracks = snapshot.soundtracks()
        audioId = snapshot.selectedAudio ?: tracks.firstOrNull()?.id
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
            waitForSurface = false
            player.clearMediaItems()
        } else {
            player.setMediaItem(MediaItem.fromUri(clip.uri),positionMs)
            preparePreview()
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

    fun loadClip(index: Int, fromMs: Long? = null, autoplay: Boolean = false, continueJoinPreview: Boolean = false, scrubbing: Boolean = false) {
        val clip = clips.getOrNull(index) ?: return
        if (!continueJoinPreview) joinPreviewEnd = null
        previewError = null
        val changing = selected != index
        selected = index
        startMs = clip.startMs
        endMs = clip.endMs
        showLastFrame = index == clips.lastIndex && fromMs == endMs && endMs > startMs
        // Overlay intervals are half-open. Keep the final frame inside them at the end marker.
        positionMs = if (showLastFrame) endMs - 1 else fromMs ?: startMs
        previewHold.pending?.cancel()
        previewHold.request = null
        if (!autoplay || changing) player.pause()
        if (scrubbing != previewScrubbing) {
            previewScrubbing = scrubbing
            player.setScrubbingModeEnabled(scrubbing)
            player.setSeekParameters(if (scrubbing) androidx.media3.exoplayer.SeekParameters.CLOSEST_SYNC
                else androidx.media3.exoplayer.SeekParameters.EXACT)
        }
        val at = positionMs.coerceAtMost((endMs-1).takeIf { it >= startMs } ?: Long.MAX_VALUE)
        val reuse = player.currentMediaItem?.localConfiguration?.uri == clip.uri &&
            player.playbackState != Player.STATE_IDLE
        if (!reuse) durationMs = 0L
        fun show() {
            if (reuse && player.playbackState != Player.STATE_IDLE &&
                !(changing && previewHold.effectsEnabled && player.currentPosition == at)) {
                durationMs = player.duration.coerceAtLeast(0L)
                if (endMs == 0L) endMs = durationMs
                if (!scrubbing || player.currentPosition != at) player.seekTo(at)
            } else {
                previewHold.capture(scopeSurface)
                player.setMediaItem(MediaItem.fromUri(clip.uri), at)
                preparePreview()
            }
            val rate = clip.speedAt(((at-clip.startMs).toFloat() / clip.length().coerceAtLeast(1L)).coerceIn(0f,1f))
            if (rate != player.playbackParameters.speed) player.setPlaybackSpeed(rate)
            if (player.playWhenReady != autoplay) player.playWhenReady = autoplay
            if (!scrubbing && !autoplay && previewHold.effectsEnabled) {
                // READY can precede actual delivery of a paused GL frame. Check the
                // renderer timestamp, not currentPosition (which advances immediately).
                // A later gesture, undo, export or disposal cancels this one-shot check.
                previewHold.pending = exportScope.launch {
                    delay(1250)
                    while (player.playbackState == Player.STATE_BUFFERING) delay(100)
                    val frame = previewHold.frameUs
                    if (clips.getOrNull(selected)?.id == clip.id && positionMs == at && !player.playWhenReady &&
                        player.playbackState == Player.STATE_READY && !previewScrubbing &&
                        player.currentMediaItem?.localConfiguration?.uri == clip.uri &&
                        (frame == C.TIME_UNSET || kotlin.math.abs(frame - at * 1000L) > 500000L)) {
                        previewHold.capture(scopeSurface)
                        player.stop()
                        player.setMediaItem(MediaItem.fromUri(clip.uri),at)
                        preparePreview()
                    }
                }
            }
        }
        // Don't prepare every intermediate URI during a flick across multiple cuts.
        if (scrubbing && !reuse) previewHold.pending = exportScope.launch {
            delay(110)
            if (previewScrubbing && clips.getOrNull(selected)?.id == clip.id) show()
        } else if (changing || !reuse) {
            previewHold.request = {
                if (clips.getOrNull(selected)?.id == clip.id) show()
            }
        } else show()
    }

    // The player is the master clock. No polling when paused, no second cut timer
    // and no playback-parameter writes unless a ramp actually changes rate.
    LaunchedEffect(player,selected,activeClip,playing,previewState,previewScrubbing) {
        val clip = activeClip ?: return@LaunchedEffect
        while (player.playWhenReady && !previewScrubbing && clips.getOrNull(selected)?.id == clip.id) {
            val now = player.currentPosition
            val ended = player.playbackState == Player.STATE_ENDED
            if (!player.isPlaying && !ended) break
            val previewEnd = joinPreviewEnd
            if (previewEnd != null && selected == previewEnd.first && (now >= previewEnd.second || ended)) {
                player.pause()
                positionMs = now.coerceAtMost(clip.endMs)
                joinPreviewEnd = null
                break
            }
            if (ended || (clip.length() > 0 && now >= clip.endMs && !player.hasNextMediaItem())) {
                if (selected < clips.lastIndex) {
                    loadClip(selected + 1, autoplay = true, continueJoinPreview = true)
                } else {
                    player.pause()
                    positionMs = now.coerceAtMost(clip.endMs.takeIf { it > 0 } ?: Long.MAX_VALUE)
                }
                break
            }
            val rate = previewClock?.speedAt((now - clip.startMs).coerceAtLeast(0L)*1000L) ?: clip.speed
            if (player.playbackParameters.speed != rate) player.setPlaybackSpeed(rate)
            positionMs = now.coerceIn(clip.startMs,clip.endMs.takeIf { it > clip.startMs } ?: Long.MAX_VALUE)
            if (PlaybackProbe.enabled) PlaybackProbe.mark("clock $positionMs ${previewHold.frameUs}")
            val boundary = if (previewEnd?.first == selected) previewEnd.second else clip.endMs
            // A queued boundary is driven by onMediaItemTransition, not a polling race.
            delay(if (player.hasNextMediaItem()) 40L else ((boundary-now)/rate).toLong().coerceIn(6L,40L))
        }
    }
    val unknownLengths = remember(clips) { clips.filter { it.endMs == 0L }.map { it.uri }.distinct() }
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

    fun setLayerClip(next: Clip) {
        if (next == clips.getOrNull(selected)) return
        player.pause()
        rememberEdit()
        clips = clips.toMutableList().also { it[selected] = next }
    }

    fun editVideoOverlay(edit: (VideoOverlayLayer?) -> VideoOverlayLayer?) {
        val clip = clips.getOrNull(selected) ?: return
        clips = clips.toMutableList().also {
            val layer = edit(clip.videoOverlay)
            it[selected] = if (layer == null) clip.focusSegment(clip.otherOverlays.firstOrNull(), clip.otherOverlays)
                else clip.copy(videoOverlay = layer)
        }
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
                val slot = target.videoOverlay?.takeIf { target.otherOverlays.isNotEmpty() }
                val anchor = slot?.startMs ?: at
                editVideoOverlay { VideoOverlayLayer(uri, media.durationMs, media.aspect, anchor, endMs = slot?.let { target.overlayEnd(it) }) }
                positionMs = anchor
                player.seekTo(anchor)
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
    val importScope = rememberCoroutineScope()
    var replaceId by rememberSaveable { mutableStateOf<String?>(null) }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = replaceId
        replaceId = null
        if (uri != null) {
            player.pause()
            val at = if (audioNow < audioTotal) audioNow else 0L
            importScope.launch {
                val imported = withContext(Dispatchers.IO) {
                    runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                    runCatching { context.readAudioTrack(uri) }.getOrNull()
                }
                if (imported == null) {
                    Toast.makeText(context,"Cannot read audio. Choose another file.",Toast.LENGTH_LONG).show()
                    return@launch
                }
                val old = tracks.firstOrNull { it.id == target }
                if (target != null && old == null) return@launch
                rememberEdit()
                if (old == null) {
                    tracks = tracks + imported.copy(start = at)
                    audioId = imported.id
                } else {
                    updateAudio(imported.copy(id = old.id, start = old.start, gain = old.gain, muted = old.muted))
                    audioId = old.id
                }
                activeTool = "Audio"
            }
        }
    }
    fun pickMusic(replace: String? = null) {
        player.pause()
        replaceId = replace
        musicPicker.launch(arrayOf("audio/*"))
    }
    fun removeTrack(id: String) {
        if (pendingAudio?.id == id) return cancelExtraction()
        rememberEdit()
        tracks = tracks.filterNot { it.id == id }
        audioId = tracks.firstOrNull()?.id
        activeTool = "Audio"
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
        clips = clips.toMutableList().also { it[selected] = clip.withTrim(newStart, newEnd) }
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
            clip.withTrim(clip.startMs, positionMs).copy(join = TransitionJoin(),
                textLayers = clip.textLayers.mapNotNull { it.within(clip.startMs, positionMs) },
                shapes = clip.shapes.mapNotNull { it.within(clip.startMs, positionMs) }).withSegmentsWithin(clip),
            clip.withTrim(positionMs, end).copy(id = java.util.UUID.randomUUID().toString(),
                textLayers = clip.textLayers.mapNotNull { it.within(positionMs, end) },
                shapes = clip.shapes.mapNotNull { it.within(positionMs, end) }).withSegmentsWithin(clip)
        )
        rememberEdit()
        clips = clips.toMutableList().also { it.removeAt(selected); it.addAll(selected, parts) }
        loadClip(selected)
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun moveClip(move: ClipMove) {
        val anchor = clips.getOrNull(selected)?.id ?: return
        val ordered = move.applyTo(clips) { it.id } ?: return
        val next = ordered.indexOfFirst { it.id == anchor }
        val audio = tracks.followClips(clips,ordered)
        player.pause()
        rememberEdit()
        joinPreviewEnd = null
        previewHold.pending?.cancel()
        previewHold.request = null
        clips = ordered
        tracks = audio
        selected = next
        // The new project time follows from the reordered speed maps.
        if (player.currentMediaItem?.localConfiguration?.uri != ordered[next].uri || previewScrubbing)
            loadClip(next, positionMs)
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun exportClips(settings: EditorSnapshot) = settings.clips.mapIndexed { index, clip ->
        if (index == settings.selected) clip.copy(startMs = settings.startMs,
            endMs = settings.endMs.takeIf { it > 0L } ?: durationMs)
        else clip
    }

    fun exportReadiness(projectClips: List<Clip>): String? = when {
        android.os.Build.VERSION.SDK_INT < 29 -> "Saving to the gallery requires Android 10 or later."
        projectClips.isEmpty() -> "Add a clip before exporting."
        projectClips.any { it.length() <= 0L } ->
            "A clip duration is unavailable. Check that the source is accessible before exporting."
        else -> null
    }

    fun resourceWarning(clips: List<Clip>, bitrate: Int) = context.exportResourceWarning(
        clips.sumOf { it.playbackOffsetUs(it.length()) }, bitrate)

    fun exportProject(bitrate: Int, fps: Int?, codec: String, encoders: List<android.media.MediaCodecInfo>, requestedSize: ExportSize) {
        if (exporting) return
        val settings = currentSnapshot()
        val projectClips = exportClips(settings)
        (exportReadiness(projectClips) ?: resourceWarning(projectClips, bitrate))?.let {
            exportError = it
            return
        }
        player.pause()
        previewHold.pending?.cancel()
        previewHold.request = null
        resumePreview = true
        player.stop()
        exporting = true
        savedExport = null
        exportError = null
        exportProgress = null
        exportPhase = ExportPhase.Preparing
        val candidates = encoders.distinctBy { it.canonicalName }.sortedByDescending { it.isHardwareAccelerated }
        fun startAttempt(attempt: Int) {
            exportPhase = ExportPhase.Preparing
            exportProgress = null
            exportTask = exportScope.launch {
                try {
                    // Let Compose dispose preview surfaces and any overlay/audio players first.
                    withFrameNanos { }
                    val device = candidates[attempt]
                    val composition = withContext(Dispatchers.IO) {
                        prepareExport(context, projectClips, settings, baseRig, projectLook, requestedSize, fps)
                    }
                    val output = File(context.cacheDir, "lightcut_${java.util.UUID.randomUUID()}.mp4")
                    exportFile = output
                    val encoder = DefaultEncoderFactory.Builder(context)
                        .setEnableFallback(false)
                        .setVideoEncoderSelector { mime ->
                            com.google.common.collect.ImmutableList.copyOf(listOf(device).filter { mime in it.supportedTypes })
                        }
                        .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
                        .build()
                    val transformer = Transformer.Builder(context).setEncoderFactory(encoder).setVideoMimeType(codec)
                        .apply {
                            if (settings.exportResolution >= 1080) {
                                setMaxDelayBetweenMuxerSamplesMs(60_000L)
                                if (device.isHardwareAccelerated && attempt == 0) experimentalSetMaxFramesInEncoder(6)
                            }
                        }
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: androidx.media3.transformer.Composition, exportResult: ExportResult) {
                                if (exportFile != output) return
                                runningExport = null
                                exportPhase = ExportPhase.Saving
                                exportProgress = 0f
                                exportTask = exportScope.launch {
                                    try {
                                        savedExport = withContext(Dispatchers.IO) {
                                            requestedSize.verify(output)
                                            publishExport(context, output) { exportProgress = it }
                                        }
                                        showExport = false
                                        rewards.exportSaved()
                                    } catch (error: CancellationException) {
                                        throw error
                                    } catch (error: Exception) {
                                        exportError = "Could not save the video. ${error.message.orEmpty()}"
                                    } finally {
                                        output.delete()
                                        exportFile = null
                                        exporting = false
                                    }
                                }
                            }

                            override fun onError(composition: androidx.media3.transformer.Composition, exportResult: ExportResult, exportException: ExportException) {
                                if (exportFile != output) return
                                runningExport = null
                                val encoderFailure = exportException.errorCode in setOf(
                                    ExportException.ERROR_CODE_ENCODER_INIT_FAILED, ExportException.ERROR_CODE_ENCODING_FAILED,
                                    ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED)
                                if (encoderFailure && attempt == 0 && candidates.size > 1) {
                                    output.delete()
                                    exportFile = null
                                    startAttempt(1)
                                } else {
                                    cancelExport()
                                    exportError = "Export failed (${exportException.errorCodeName}, ${device.name}, $requestedSize). ${exportException.message.orEmpty()}"
                                }
                            }
                        }).build()
                    exportPhase = ExportPhase.Encoding
                    runningExport = transformer
                    transformer.start(composition, output.absolutePath)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: OutOfMemoryError) {
                    cancelExport()
                    exportError = "Memory ran out. Close other apps or choose a lower resolution and retry."
                } catch (error: Exception) {
                    cancelExport()
                    exportError = "Could not start export. ${error.message.orEmpty()}"
                }
            }
        }
        startAttempt(0)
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
    var pendingMaskGraph by remember(selected) { mutableStateOf<EditChannel?>(null) }
    LaunchedEffect(activeTool) { if (activeTool != "Mask") pendingMaskGraph = null }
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
    var keyframeChannel by remember { mutableStateOf(EditChannel.Opacity) }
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
            channel == EditChannel.Speed -> clip?.speedCurves().orEmpty()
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
        val changed = if (channel == EditChannel.Speed) {
            clip.copy(speedPoints = updated[channel].orEmpty().toSpeedPoints(clip.startMs, clip.length()))
        } else if (channel.layer) clip.copy(layerCurves =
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
            EditChannel.OverlayX -> clip?.videoOverlay?.x ?: channel.neutral
            EditChannel.OverlayY -> clip?.videoOverlay?.y ?: channel.neutral
            EditChannel.Speed -> clip?.speed ?: 1f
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
                channel.overlay -> channel.neutral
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
        channel.overlay -> maxOf(startMs, activeClip?.videoOverlay?.startMs ?: startMs)
        channel.textEffect -> maxOf(startMs, effectTextLayer?.startMs ?: endMs)
        channel.text -> maxOf(startMs, selectedTextLayer?.startMs ?: startMs)
        channel.shape -> maxOf(startMs, selectedShape?.startMs ?: startMs)
        else -> startMs
    }
    fun graphEnd(channel: EditChannel): Long = when {
        channel.overlay -> activeClip?.let { clip ->
            clip.videoOverlayWindow()?.let { window ->
                clip.startMs + clip.timeMap().sourceAt(window.offsetUs + window.durationUs) / 1_000L
            }
        } ?: endMs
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
        if (channel in curvesFor(clip, channel) || channel.text || activeTool == "Keyframes") {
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
            EditChannel.Speed -> updateEditorClip { it.copy(speed = value) }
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
        player.pause()
        if (time != positionMs) {
            positionMs = time
            player.seekTo(time)
        }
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
            EditChannel.NullTiltX, EditChannel.NullTiltY, EditChannel.NullRotation, EditChannel.MaskRotation, EditChannel.CameraRoll, EditChannel.ShapeRotation, EditChannel.OverlayRotation -> "${value.roundToInt()}°"
            EditChannel.Speed -> "${(value * 100).roundToInt() / 100f}×"
            EditChannel.Filter -> VideoFilter.entries[value.toInt().coerceIn(VideoFilter.entries.indices)].label
            EditChannel.Mirror -> if (value >= .5f) "On" else "Off"
            EditChannel.Brightness, EditChannel.Contrast, EditChannel.Saturation -> "${((value - channel.neutral) * 100).roundToInt()}%"
            else -> "${(value * 100).roundToInt()}%"
        }
        EditValue(label, display, value, channel.range, ::rememberEdit,
            { changeChannel(channel, it) }, reference = channel.neutral, showSlider = !channel.stepped, keyButton = {
                IconButton(onClick = { toggleChannelKey(channel) }, modifier = Modifier.size(42.dp),
                    enabled = to > from) {
                    KeyframeRhombus(if (keyed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        keyed, if (keyed) "Remove keyframe" else "Add keyframe")
                }
            })
        if (points.isNotEmpty() || activeTool == "Keyframes") {
            fun seek(time: Long) {
                player.pause()
                positionMs = time
                player.seekTo(time)
            }
            KeyframeStrip(points, from, to, positionMs, channel, ::rememberEdit, { updated ->
                replaceCurves(channel) { it + (channel to updated) }
            }, ::seek)
            val index = points.indexOfFirst { it.timeMs == positionMs }
            val point = points.getOrNull(index)
            val before = points.lastOrNull { it.timeMs >= from && it.timeMs < positionMs }
            val after = points.firstOrNull { it.timeMs <= to && it.timeMs > positionMs }
            var editTime by remember(channel, selected, from, to) { mutableStateOf<Long?>(null) }
            Row {
                TextButton(onClick = { before?.let { seek(it.timeMs) } }, enabled = before != null) { Text("Previous") }
                TextButton(onClick = { after?.let { seek(it.timeMs) } }, enabled = after != null) { Text("Next") }
                TextButton(onClick = { editTime = point?.timeMs }, enabled = point != null && point.timeMs in from..to) {
                    Text("Edit keyframe")
                }
            }
            val preciseIndex = points.indexOfFirst { it.timeMs == editTime }
            points.getOrNull(preciseIndex)?.let { current ->
                val low = maxOf(from, points.getOrNull(preciseIndex - 1)?.timeMs?.plus(1L) ?: from)
                val high = minOf(to, points.getOrNull(preciseIndex + 1)?.timeMs?.minus(1L) ?: to)
                KeyframeEditor(channel, current, from, low..high, { editTime = null }) { updated ->
                    rememberEdit()
                    replaceCurves(channel) { curves -> curves + (channel to points.map {
                        if (it.timeMs == current.timeMs) updated else it
                    }) }
                    seek(updated.timeMs)
                    editTime = null
                }
            }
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
    DisposableEffect(editorView, subtitleBusy, exporting) {
        val keepOn = subtitleBusy || exporting
        val wasOn = editorView.keepScreenOn
        if (keepOn) editorView.keepScreenOn = true
        onDispose { if (keepOn) editorView.keepScreenOn = wasOn }
    }
    val editorScope = rememberCoroutineScope()
    var speechPack by remember { mutableStateOf<SpeechPack?>(SpeechPack.English) }
    fun transcribeSelectedClip() {
        if (subtitleBusy) return
        val pack = speechPack
        val index = selected
        val clip = clips.getOrNull(index) ?: return
        subtitleBusy = true
        subtitleProgress = 0f
        subtitleStatus = "Transcribing clip audio…"
        subtitleJob = editorScope.launch {
            try {
                val report: (Int, Int) -> Unit = { done, total ->
                    subtitleProgress = done.toFloat() / total
                    subtitleStatus = if (done == total) "Preparing captions…"
                    else "Transcribing section ${done + 1} of $total"
                }
                val generated = when {
                    pack != null -> offlineCaptions(context, clip, pack, { subtitleStatus = it }, report)
                    android.os.Build.VERSION.SDK_INT >= 34 -> generateSubtitles(context, clip, report)
                    else -> error("Choose a speech pack.")
                }
                if (clips.getOrNull(index) !== clip) {
                    subtitleStatus = "The clip changed. Generate subtitles again for the new edit."
                } else {
                    val retained = clip.captions.filterNot { it.automatic && it.startMs >= clip.startMs && it.endMs <= clip.endMs }
                    val newCues = generated.filter { cue ->
                        retained.none { it.startMs < cue.endMs && it.endMs > cue.startMs }
                    }
                    if (newCues.isNotEmpty()) {
                        rememberEdit()
                        clips = clips.toMutableList().also {
                            it[index] = clip.copy(captions = (retained + newCues).sortedBy { cue -> cue.startMs })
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
            } catch (error: LinkageError) {
                subtitleStatus = "Speech recognition is unavailable on this processor."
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
        if (speechPack != null) return transcribeSelectedClip()
        if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED) transcribeSelectedClip()
        else speechPermission.launch(android.Manifest.permission.RECORD_AUDIO)
    }
    var showAddTrack by remember { mutableStateOf(false) }
    savedExport?.let { uri ->
        ExportConfirmation(uri) { savedExport = null }
    }
    if (showExport) {
        ExportScreen(exportResolution, projectAspect, clips.isNotEmpty() && clips.all { it.length() > 0 },
            clips.sumOf { it.playbackOffsetUs(it.length()) } / 1_000L,
            exporting, exportPhase, exportProgress, exportError, onCancel = { if (exportPhase != ExportPhase.Saving) cancelExport() },
            adBusy = rewardedAds.busy,
            rewardRequired = rewards.needsReward(RewardPlacement.Export),
            onDismiss = { if (!rewardedAds.busy && !exporting) showExport = false },
            onExport = { height, bitrate, fps, codec, encoders, size ->
                val pendingClips = exportClips(currentSnapshot())
                val error = exportReadiness(pendingClips) ?: resourceWarning(pendingClips, bitrate)
                if (error != null) exportError = error
                else requestReward(RewardPlacement.Export) {
                    exportResolution = height
                    exportProject(bitrate, fps, codec, encoders, size)
                }
            })
    }
    rewardPrompt?.let { prompt ->
        AlertDialog(
            onDismissRequest = { rewardPrompt = null },
            title = { Text(if (prompt.placement == RewardPlacement.Export) "Export video" else "Unlock ${prompt.placement.label}") },
            text = { Text(if (prompt.placement == RewardPlacement.Export)
                "Watch one rewarded ad for this export. If no ad is available, you can still export."
                else "Watch one rewarded ad to unlock all ${prompt.placement.label.lowercase()} tools for this project. If no ad is available, you can still use them this session.") },
            confirmButton = {
                TextButton(onClick = {
                    rewardPrompt = null
                    player.pause()
                    rewardedAds.watch(prompt.placement) { result ->
                        when (result) {
                            RewardResult.Earned, RewardResult.Unavailable -> {
                                if (rewards.proceedAfterResult(prompt.placement, result)) prompt.proceed()
                            }
                            RewardResult.Closed -> rewardError = "Finish the rewarded ad to continue."
                        }
                    }
                }) { Text(if (prompt.placement == RewardPlacement.Export) "Watch Ad and Export" else "Watch Ad and Unlock") }
            },
            dismissButton = { TextButton(onClick = { rewardPrompt = null }) { Text("Cancel") } }
        )
    }
    if (rewardedAds.loading) {
        AlertDialog(
            onDismissRequest = rewardedAds::cancelLoading,
            title = { Text("Loading rewarded ad") },
            text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = rewardedAds::cancelLoading) { Text("Cancel") } }
        )
    }
    rewardError?.let { message ->
        AlertDialog(
            onDismissRequest = { rewardError = null },
            title = { Text("Reward unavailable") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { rewardError = null }) { Text("OK") } }
        )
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

    val showScopes = activeTool == "Adjust" && scopesEnabled && !fullScreenPreview && activeClip != null
    var showResolution by remember { mutableStateOf(false) }
    var navigator by remember { mutableIntStateOf(0) }
    var timelineZoom by rememberSaveable(project.id) { mutableFloatStateOf(1f) }
    fun zoomBy(factor: Float) { timelineZoom = projectClock.zoomBy(timelineZoom,factor) }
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
        put("Video", listOf(EditChannel.Opacity, EditChannel.Scale) +
            EditChannel.entries.filter { it.videoTransform && it != EditChannel.Scale })
        put("Speed", listOf(EditChannel.Speed))
        if (activeClip?.videoOverlay != null) put("Overlay", EditChannel.entries.filter { it.overlay })
        put("Mask", EditChannel.entries.filter { it.mask })
        put("Effects", videoEffectChannels)
        put("Adjust", EditChannel.entries.filter { it.adjustment })
        put("Filter", listOf(EditChannel.Filter))
        if (selectedShape != null) put("Shape", EditChannel.entries.filter { it.shape })
        if (activeClip?.camera != null) put("Camera", EditChannel.entries.filter { it.camera })
        val textChannels = EditChannel.entries.filter {
            (it.text && (overlayText.isNotBlank() || selectedTextLayer != null)) ||
                (it.textEffect && effectTextLayer != null && !rewards.needsReward(RewardPlacement.Effects))
        }
        if (textChannels.isNotEmpty()) put("Text", textChannels)
        if (stickerUris.isNotEmpty()) put("Layers", EditChannel.entries.filter { it.layer })
        put("Audio", listOf(EditChannel.ClipVolume) + if (musicUri != null) listOf(EditChannel.MusicVolume) else emptyList())
        if (nullCreated) put("Null", EditChannel.entries.filter { it in EditChannel.NullX..EditChannel.NullRotation })
        if (clipChroma.enabled) put("Chroma", EditChannel.entries.filter { it.chroma })
        if (clipRemoval.enabled) put("Cutout", EditChannel.entries.filter { it.cutout })
    }
    fun openGraph(group: String, channel: EditChannel? = null) {
        if (group !in graphGroups) {
            Toast.makeText(context, "Enable the tool or select its layer first.", Toast.LENGTH_SHORT).show()
            return
        }
        val show = {
            if (group == "Mask" && !clipMask.enabled) {
                pendingMaskGraph = channel ?: maskControl
                activeTool = "Mask"
            } else {
                keyframeGroup = group
                keyframeChannel = channel ?: graphGroups.getValue(group).first()
                activeTool = "Keyframes"
            }
        }
        when (group) {
            "Effects" -> requestReward(RewardPlacement.Effects, show)
            "Adjust" -> requestReward(RewardPlacement.Adjust, show)
            else -> show()
        }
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
    val extractTool = EditorTool(when {
        extracting -> "Cancel extraction"
        activeClip?.audioDetached == true -> "Restore audio"
        else -> "Extract audio"
    }, Icons.Default.LibraryMusic) {
        val index = selected
        val clip = clips.getOrNull(index)
        if (extracting && pendingAudio != null) cancelExtraction()
        else if (clip != null && pendingAudio == null && clip.length() > 0) {
            player.pause()
            val linked = tracks.filter { it.sourceClipId == clip.id }
            if (clip.audioDetached || linked.isNotEmpty()) {
                // Restore keeps edited lanes, but never plays the source and its extraction twice.
                val restore = clip.audioDetached
                setLayerClip(clip.copy(audioDetached = !restore))
                tracks = tracks.map { if (it.sourceClipId != clip.id) it else it.copy(muted = restore) }
                if (!restore) {
                    audioId = linked.first().id
                    activeTool = "Audio"
                }
            } else {
                PlaybackProbe.mark("extract start")
                val at = clipStartInProjectUs / 1000
                val draft = clip.pendingAudio(index, at, durationMs)
                val snapshot = clips
                val output = if (clip.canReferenceAudio()) null
                    else File(context.filesDir, "extracted-audio/${draft.id}.m4a")
                pendingAudio = draft
                extractionPercent = -1
                audioId = draft.id
                activeTool = "Audio"
                extractionJob = editorScope.launch {
                    var committed = false
                    try {
                        val source = withContext(Dispatchers.IO) { context.readAudioTrack(clip.uri) }
                        val ready = if (output == null) source else {
                            renderClipAudio(context,clip,output) { extractionPercent = it }.copy(name=source.name)
                        }
                        val current = pendingAudio?.takeIf { it.id == draft.id } ?: return@launch
                        check(clips == snapshot) { "The video changed. Please extract again." }
                        val track = current.completeWith(ready,index)
                        player.pause()
                        rememberEdit()
                        clips = clips.toMutableList().also { it[index] = clip.copy(audioDetached = true) }
                        tracks = tracks + track
                        committed = true
                        PlaybackProbe.mark("extract committed")
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        val message = (error as? IllegalStateException)?.message ?: "No readable audio in this clip."
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                    } finally {
                        if (pendingAudio?.id == draft.id) {
                            pendingAudio = null
                            extractionJob = null
                            if (!committed && audioId == draft.id) audioId = tracks.firstOrNull()?.id
                        }
                        // Never delete the source URI. Only our private render can be temporary.
                        if (!committed && output != null) withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                            output.delete()
                        }
                    }
                }
            }
        }
    }
    val toolItems = when (toolGroup) {
        "Edit" -> listOf(
            EditorTool("Split", Icons.Default.ContentCut) { splitAtPlayhead() },
            EditorTool("Trim", Icons.Default.CropFree, activeTool == "Trim") { activeTool = "Trim" },
            extractTool,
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
                activeClip?.let { clip -> rememberEdit(); clips = clips.toMutableList().also { it.add(selected + 1, clip.copy(id = java.util.UUID.randomUUID().toString())) } }
            }
        ) + buildList {
            if (selected > 0) add(EditorTool("Move earlier", Icons.Default.ChevronLeft) { moveClip(ClipMove(clips.map { it.id }, clips[selected].id, selected - 1)) })
            if (selected < clips.lastIndex) add(EditorTool("Move later", Icons.Default.ChevronRight) { moveClip(ClipMove(clips.map { it.id }, clips[selected].id, selected + 2)) })
        }
        "Audio" -> buildList {
            add(EditorTool("Add audio", Icons.Default.LibraryMusic) { pickMusic() })
            if (activeClip != null) add(extractTool)
            if (activeClip != null) add(EditorTool("Clip volume", Icons.Default.VolumeUp, activeTool == "Clip volume") { activeTool = "Clip volume" })
            add(EditorTool(if (removeOriginalAudio) "Unmute clip" else "Mute clip", Icons.Default.VolumeOff, removeOriginalAudio) {
                rememberEdit()
                removeOriginalAudio = !removeOriginalAudio
            })
            if (musicUri != null) {
                add(EditorTool("Music volume", Icons.Default.VolumeUp, activeTool == "Audio volume") { activeTool = "Audio volume" })
                add(EditorTool("Remove audio", Icons.Default.Delete) { currentAudio?.let { removeTrack(it.id) } })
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
            if ((activeClip?.length() ?: 0) in 1..AUTO_SUBTITLE_LIMIT_MS) {
                if (subtitleBusy) add(EditorTool("Cancel", Icons.Default.Close) { subtitleJob?.cancel() })
                else add(EditorTool("Auto subtitles", Icons.Default.AutoAwesome) { requestSubtitles() })
            }
        }
        "Filters" -> listOf(
            EditorTool("Adjust", Icons.Default.Tune) { requestReward(RewardPlacement.Adjust) { activeTool = "Adjust" } },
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
            EditorTool(group, Icons.Default.Diamond, selectedGraphGroup == group) { openGraph(group) }
        }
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
            EditorTool("Effects", Icons.Default.AutoAwesome) { requestReward(RewardPlacement.Effects) { activeTool = "Effects" } },
            EditorTool("Adjust", Icons.Default.Tune) { requestReward(RewardPlacement.Adjust) { activeTool = "Adjust" } },
            EditorTool("More", Icons.Default.MoreHoriz) { activeTool = "More" }
        )
    }

    Scaffold(
        modifier = Modifier.imePadding().pointerInput(motion) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    event.changes.firstOrNull { it.pressed && !it.previousPressed }?.let { motion.stop(it.uptimeMillis) }
                }
            }
        },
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
                        enabled = clips.isNotEmpty() && !exporting && !extracting && !subtitleBusy && textDraft == null,
                        contentPadding = PaddingValues(horizontal = 17.dp, vertical = 7.dp),
                        shape = RoundedCornerShape(7.dp),
                        colors = ButtonDefaults.buttonColors()
                    ) { Text(if (exporting) "Exporting…" else "Export", fontWeight = FontWeight.Bold) }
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
                        .aspectRatio(projectAspect, matchHeightConstraintsFirst = true)
                        .background(Color(0xFF020204), RoundedCornerShape(4.dp))
                        .border(1.dp, Color(0xFF30333D), RoundedCornerShape(4.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (!previewSuspended && activeClip != null) {
                        BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
                            AndroidView(
                                factory = {
                                    PlayerView(it).apply {
                                        setKeepContentOnPlayerReset(true)
                                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                                        setPlayer(previewPlayer)
                                        useController = false
                                        scopeSurface = videoSurfaceView as? android.view.SurfaceView
                                    }
                                },
                                modifier = Modifier.fillMaxSize().graphicsLayer {
                                    val frame = surfaceJoin
                                    scaleX = frame?.scale ?: 1f
                                    scaleY = scaleX
                                    translationX = (frame?.x ?: 0f) * size.width / 2f
                                    translationY = -(frame?.y ?: 0f) * size.height / 2f
                                },
                                onRelease = {
                                    if (scopeSurface === it.videoSurfaceView) scopeSurface = null
                                    it.player = null
                                }
                            )
                            previewHold.image?.let { Image(it,null,Modifier.fillMaxSize(),contentScale=ContentScale.Fit) }
                            if (surfaceJoin != null && surfaceJoin.brightness < 1f) {
                                val tint = if (surfaceJoin.white > 0f) Color.White else Color.Black
                                Box(Modifier.fillMaxSize().background(tint.copy(alpha = 1f - surfaceJoin.brightness)))
                            }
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
                            activeClip.segments().forEach { segment ->
                                val layer = segment.layer
                                val window = activeClip.videoOverlayWindow(layer)
                                val timeUs = activeClip.overlayTimeUs(positionMs)
                                if (window != null && timeUs in window.offsetUs until (window.offsetUs + window.durationUs)) {
                                    VideoOverlayPreview(layer.at(segment.keys, positionMs), (window.sourceUs + timeUs - window.offsetUs) / 1_000L,
                                        playing, !fullScreenPreview && activeTool == "Overlay" && layer == activeClip.videoOverlay,
                                        onDragStart = { player.pause(); rememberEdit() },
                                        onMove = { x, y ->
                                            val current = clips.getOrNull(selected)
                                            val pose = current?.videoOverlay?.at(current.curves, positionMs)
                                            if (pose != null) {
                                                val nextX = (pose.x + x).coerceIn(-1f, 1f)
                                                val nextY = (pose.y + y).coerceIn(-1f, 1f)
                                                if (EditChannel.OverlayX in current.curves || EditChannel.OverlayY in current.curves) {
                                                    saveChannelKey(EditChannel.OverlayX, nextX)
                                                    saveChannelKey(EditChannel.OverlayY, nextY)
                                                } else editVideoOverlay { it?.copy(x = nextX, y = nextY) }
                                            }
                                        },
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
                                            readFillBitmap(context, stickerUri)?.asImageBitmap()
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
                                    val frame = if (previewClock != null && layer.hasTextEffects && !compareEffects) {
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
                Text("${formatTime(audioNow)} / ${formatTime(audioTotal)}", color = Color.White, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = {
                    if (previewError != null) {
                        previewError = null
                        preparePreview()
                        player.play()
                    } else if (playing) player.pause()
                    else {
                        if ((atProjectEnd || positionMs >= endMs) && endMs > startMs) {
                            showLastFrame = false
                            player.seekTo(startMs)
                        }
                        player.play()
                    }
                }, enabled = activeClip != null && textDraft == null) {
                    Icon(if (playing) Icons.Default.PauseCircleFilled else Icons.Default.PlayCircleFilled,
                        if (previewError != null) "Retry preview" else if (playing) "Pause" else "Play",
                        tint = Color.White, modifier = Modifier.size(34.dp))
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = {
                    when (activeTool) {
                        "Keyframes" -> toggleChannelKey(activeGraph)
                        "Speed" -> openGraph("Speed")
                        "Overlay" -> openGraph("Overlay")
                        "Mask" -> openGraph("Mask", maskControl)
                        "Adjust" -> openGraph("Adjust", colorControl)
                        "Filters" -> openGraph("Filter")
                        "Effects" -> {
                            val effect = selectedEffect?.let { selected ->
                                EditChannel.entries.firstOrNull { it.name == selected.name }
                            }
                            if (effect?.textEffect == true && effectTextLayer != null) openGraph("Text", effect)
                            else openGraph("Effects", effect?.takeUnless { it.textEffect })
                        }
                        "Advanced transform" -> openGraph("Video", if (showPosition) positionAxis else transformAxis)
                        "Text" -> openGraph("Text", textChannel)
                        "Shapes", "Shape Blend", "Shape Fill" -> openGraph("Shape",
                            if (activeTool == "Shape Blend") EditChannel.ShapeOpacity else shapeChannel)
                        "Stickers", "Image Fill", "Image Blend" -> openGraph("Layers",
                            if (activeTool == "Image Blend") EditChannel.LayerOpacity else layerChannel)
                        "Camera" -> openGraph("Camera", cameraChannel)
                        "Audio", "Clip volume" -> openGraph("Audio", EditChannel.ClipVolume)
                        "Audio volume" -> openGraph("Audio", EditChannel.MusicVolume)
                        "Chroma Key" -> openGraph("Chroma", EditChannel.KeyTolerance)
                        "Background Remover" -> openGraph("Cutout", EditChannel.CutoutAmount)
                        "Null", "Null group" -> openGraph("Null", when (nullControl) {
                            "Move" -> EditChannel.NullX
                            "Depth" -> EditChannel.NullDepth
                            else -> EditChannel.NullRotation
                        })
                        else -> openGraph("Video", EditChannel.Opacity)
                    }
                }, enabled = activeClip != null && textDraft == null) {
                    val color = if (activeTool == "Keyframes") MaterialTheme.colorScheme.primary else LocalContentColor.current
                    val keyed = activeTool == "Keyframes" && pointsFor(activeClip, activeGraph).any { it.timeMs == positionMs }
                    KeyframeRhombus(color, keyed, if (activeTool != "Keyframes") "Keyframes"
                        else if (keyed) "Remove current keyframe" else "Add current keyframe")
                }
                IconButton(onClick = { redoHistory.add(currentSnapshot().copy(historyPositionMs = positionMs)); restoreSnapshot(undoHistory.removeAt(undoHistory.lastIndex)) }, enabled = undoHistory.isNotEmpty() && textDraft == null) {
                    Icon(Icons.Default.Undo, "Undo")
                }
                IconButton(onClick = { undoHistory.add(currentSnapshot().copy(historyPositionMs = positionMs)); restoreSnapshot(redoHistory.removeAt(redoHistory.lastIndex)) }, enabled = redoHistory.isNotEmpty() && textDraft == null) {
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
                Modifier.fillMaxWidth().background(Color(0xFF101116)).padding(top = 2.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    val ready = clips.isNotEmpty() && unknownLengths.isEmpty()
                    TextButton(onClick = { player.pause(); navigator = 1 }, enabled = ready,
                        contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Text("${clips.size} clips",maxLines = 1)
                        Icon(Icons.Default.ExpandMore,null,Modifier.size(18.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { timelineZoom = 0f }, enabled = ready) {
                        Icon(Icons.Default.FitScreen, "Fit entire project",
                            tint = if (timelineZoom == 0f) MaterialTheme.colorScheme.primary else LocalContentColor.current)
                    }
                    IconButton(onClick = { zoomBy(.5f) }, enabled = ready && timelineZoom > 0f) {
                        Icon(Icons.Default.ZoomOut, "Zoom timeline out")
                    }
                    IconButton(onClick = { zoomBy(2f) }, enabled = ready && projectClock.window(timelineZoom)>projectClock.minimum) {
                        Icon(Icons.Default.ZoomIn, "Zoom timeline in")
                    }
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
                                    pickMusic()
                                })
                        }
                    }
                }
                if (clips.isEmpty()) {
                    Text("Add a video to begin", color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp))
                }
                ProjectTimeline(
                    clips = clips,
                    selected = selected,
                    zoom = timelineZoom,
                    clipAudioMuted = removeOriginalAudio,
                    tracks = visibleTracks, pendingId = pendingAudio?.id,
                    chosenId = currentAudio?.id,
                    selectAudio = { audioId = it; activeTool = "Audio" },
                    startAudioEdit = { id -> player.pause(); if (pendingAudio?.id != id) rememberEdit() },
                    updateAudio = ::updateAudio,
                    clock = projectClock, motion = motion, playhead = projectUs, onZoom = ::zoomBy,
                    navigator = navigator, closeNavigator = { navigator = 0 }, exact = { player.pause(); navigator = 2 },
                    playing = playing, pause = { player.pause() },
                    onSelect = { index, offset ->
                        if (index != selected) loadClip(index, clips[index].startMs + offset)
                        activeTool = "Edit"
                    },
                    move = ::moveClip,
                    join = { joinIndex = it; activeTool = "Transitions" },
                    handles = { showStart, showEnd ->
                        if (activeClip != null && activeTool == "Trim" && durationMs >= activeClip.endMs) {
                            ClipTrimHandles(activeClip,durationMs,showStart,showEnd,{ player.pause() }) { from,to,isStart ->
                                saveClipRange(from,to,seekToEnd = !isStart)
                            }
                        }
                    },
                    onSeek = { index, offset, final, atEnd ->
                        val clip = clips[index]
                        val at = if (atEnd) clip.endMs else minOf(clip.startMs + offset,clip.endMs-1)
                        loadClip(index,at,scrubbing = !final)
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
                    Row(verticalAlignment = Alignment.Top) {
                        Text("TEXT", color = Color(0xFF858A98), style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.width(48.dp).padding(top = 8.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            if (overlayText.isNotBlank()) {
                                FilterChip(false, onClick = { beginTextEdit(legacy = true) }, label = { Text(overlayText, maxLines = 1) })
                            }
                            activeClip?.textLayers.orEmpty().mapNotNull { it.within(startMs, endMs) }
                                .sortedBy { it.startMs }.forEach { layer ->
                                    TextTimelineStrip(layer, startMs, endMs, selectedTextId == layer.id, move = { at ->
                                        val clip = clips[selected]
                                        val moved = layer.copy(startMs = at, endMs = at + layer.endMs - layer.startMs,
                                            curves = layer.curves.shiftedBy(at - layer.startMs))
                                        selectedTextId = layer.id
                                        setLayerClip(clip.copy(textLayers = clip.textLayers.map { if (it.id == layer.id) moved else it }))
                                    }) {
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
                    if (stickerUris.isNotEmpty() || activeClip?.videoOverlay == null) Row(verticalAlignment = Alignment.CenterVertically) {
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
                        }
                    }
                    if (activeClip != null) activeClip.segments().forEachIndexed { index, part ->
                        val layer = part.layer
                        TimedLayerStrip("V${index+1} · Overlay", layer.startMs, activeClip.overlayEnd(layer), startMs, endMs,
                            layer == activeClip.videoOverlay, Color(0xFF634692), Color(0xFF362952), Color(0xFFE2D1FF),
                            move = { at -> setLayerClip(activeClip.moveSegment(part, at)) }) {
                            player.pause()
                            clips = clips.toMutableList().also { it[selected] = activeClip.focusSegment(part, activeClip.segments()) }
                            activeTool = "Overlay"
                            if (positionMs !in layer.startMs until activeClip.overlayEnd(layer)) {
                                positionMs = maxOf(startMs,layer.startMs)
                                player.seekTo(positionMs)
                            }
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
                        TextButton(onClick = { pickMusic() }) { Text("+ Add audio") }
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
                                    pendingMaskGraph?.let { property ->
                                        keyframeGroup = "Mask"
                                        keyframeChannel = property
                                        maskControl = property
                                        pendingMaskGraph = null
                                        activeTool = "Keyframes"
                                    }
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
                        GraphPicker(selectedGraphGroup, graphGroups, activeGraph) { group, channel -> openGraph(group, channel) }
                        if (selectedGraphGroup == "Layers" && stickerUris.size > 1) {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                stickerUris.indices.forEach { index ->
                                    FilterChip(selectedStickerIndex == index, { selectedStickerIndex = index }, label = { Text("Image ${index + 1}") })
                                }
                            }
                        }
                        if (graphChannels.size > 1) {
                            key(selectedGraphGroup) {
                                val scroll = androidx.compose.foundation.lazy.rememberLazyListState(
                                    initialFirstVisibleItemIndex = if (graphChannels.size > 10) graphChannels.indexOf(activeGraph).coerceAtLeast(0) else 0)
                                LaunchedEffect(activeGraph) {
                                    val index = graphChannels.indexOf(activeGraph)
                                    if (index >= 0 && scroll.layoutInfo.visibleItemsInfo.none { it.index == index }) {
                                        scroll.scrollToItem(index)
                                    }
                                }
                                LazyRow(state = scroll, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    itemsIndexed(graphChannels) { _, channel ->
                                        FilterChip(activeGraph == channel, { keyframeChannel = channel },
                                            label = { Text(channel.label) })
                                    }
                                }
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
                                val pack = speechPack
                                val needsPack = pack != null && !pack.directory(context).isDirectory
                                if (!subtitleBusy) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    SpeechPack.entries.forEach { option ->
                                        FilterChip(pack == option, { speechPack = option; subtitleStatus = null }, label = { Text(option.label) })
                                    }
                                    if (android.os.Build.VERSION.SDK_INT >= 34) FilterChip(pack == null,
                                        { speechPack = null; subtitleStatus = null }, label = { Text("Device") })
                                }
                                Text(when {
                                    subtitleBusy -> subtitleStatus.orEmpty()
                                    (activeClip?.length() ?: 0) > AUTO_SUBTITLE_LIMIT_MS -> "Trim the clip to 30 minutes or less."
                                    else -> subtitleStatus ?: if (needsPack) "One-time Vosk download (${pack?.mb} MB). Your clip stays on this phone."
                                        else "Generate editable subtitles from this clip’s audio."
                                }, style = MaterialTheme.typography.bodySmall)
                                if (!subtitleBusy && activeClip?.captions?.any { it.automatic } == true) {
                                    Text("Generating again replaces automatic lines and keeps your edits.", style = MaterialTheme.typography.bodySmall)
                                }
                                if (subtitleBusy) {
                                    if (needsPack) LinearProgressIndicator(Modifier.fillMaxWidth())
                                    else LinearProgressIndicator(progress = { subtitleProgress }, modifier = Modifier.fillMaxWidth())
                                } else if ((activeClip?.length() ?: 0) in 1..AUTO_SUBTITLE_LIMIT_MS) {
                                    Button(onClick = { requestSubtitles() }) {
                                        Text(if (needsPack) "Download & generate" else "Generate subtitles")
                                    }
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
                            Row {
                                fun copyText(split: Boolean) {
                                    val clip = clips[selected]
                                    val id = java.util.UUID.randomUUID().toString()
                                    val at = if (split) positionMs else layer.endMs.coerceAtMost(endMs - (layer.endMs - layer.startMs)).coerceAtLeast(startMs)
                                    val copy = if (split) layer.copy(id = id, startMs = at)
                                        else layer.copy(id = id, startMs = at, endMs = minOf(endMs, at + layer.endMs - layer.startMs),
                                            curves = layer.curves.shiftedBy(at - layer.startMs))
                                    setLayerClip(clip.copy(textLayers = clip.textLayers.flatMap {
                                        if (it.id != layer.id) listOf(it)
                                        else listOf(if (split) it.copy(endMs = positionMs) else it, copy)
                                    }))
                                    selectedTextId = id
                                }
                                TextButton(enabled = positionMs > layer.startMs && positionMs < layer.endMs,
                                    onClick = { copyText(true) }) { Text("Split text") }
                                TextButton(onClick = { copyText(false) }) { Text("Duplicate") }
                            }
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
                                Text("Drag the preview to position or the timeline strip to retime.", Modifier.weight(1f))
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
                            Row {
                                TextButton(enabled = inside, onClick = { setLayerClip(activeClip.splitSegment(positionMs)) }) { Text("Split overlay") }
                                TextButton(onClick = {
                                    val part = activeClip.segments().first { it.layer == layer }
                                    val next = activeClip.moveSegment(part, activeClip.overlayEnd(layer), duplicate = true)
                                    if (next == activeClip) Toast.makeText(context, "Trim the overlay to make room after it.", Toast.LENGTH_SHORT).show()
                                    else setLayerClip(next)
                                }) { Text("Duplicate") }
                            }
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
                        Text(if (removeOriginalAudio || activeClip?.audioDetached == true) "Clip audio muted" else "Original clip audio on", style = MaterialTheme.typography.titleMedium)
                        if (currentAudio == null) Text("Add an audio file at the playhead.")
                        else if (activeTool == "Audio volume") {
                            Text("Mix level for all added audio on this video clip")
                            AnimatedValue(EditChannel.MusicVolume)
                        } else if (currentAudio.duration == 0L) {
                            Text("Original music unavailable. Replace it or remove this track.")
                            TextButton(onClick = { pickMusic(currentAudio.id) }) { Text("Replace audio") }
                        } else key(currentAudio.id, currentAudio.uri) {
                            val preparing = currentAudio.id == pendingAudio?.id
                            if (preparing) {
                                TextButton(onClick = ::cancelExtraction) { Text("Cancel extraction") }
                                if (extractionPercent < 0) LinearProgressIndicator(Modifier.fillMaxWidth())
                                else LinearProgressIndicator(progress = { extractionPercent / 100f }, modifier = Modifier.fillMaxWidth())
                            }
                            AudioControls(visibleTracks, currentAudio, audioNow, audioTotal, preparing,
                                select = { audioId = it }, begin = { if (!preparing) rememberEdit() }, update = ::updateAudio,
                                split = {
                                    val halves = currentAudio.cut(audioNow)
                                    rememberEdit()
                                    tracks = tracks.flatMap { if (it.id == currentAudio.id) halves else listOf(it) }
                                    audioId = halves.last().id
                                }, duplicate = {
                                    rememberEdit()
                                    val copy = currentAudio.copy(id = java.util.UUID.randomUUID().toString(), sourceClipId = null,
                                        name = currentAudio.name + " copy",
                                        start = currentAudio.end(audioTotal).takeIf { it < audioTotal } ?: currentAudio.start)
                                    tracks = tracks + copy
                                    audioId = copy.id
                                }, replace = { pickMusic(currentAudio.id) }, remove = { removeTrack(currentAudio.id) })
                        }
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
                        var curvesOpen by remember { mutableStateOf(false) }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Color", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            TextButton(onClick = { curvesOpen = !curvesOpen }) {
                                Text(if (curvesOpen) "Sliders" else "Curves")
                            }
                            TextButton(onClick = { compareColor = !compareColor }) {
                                Text(if (compareColor) "Show edits" else "Compare")
                            }
                        }
                        if (curvesOpen) key(selected) {
                            ToneCurvePanel(clipLook.tones, ::rememberEdit) { channel, points ->
                                compareColor = false
                                changeLook { look ->
                                    look.copy(tones = if (points == identityTone) look.tones - channel
                                        else look.tones + (channel to points))
                                }
                            }
                        } else {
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
                        }
                        val allUnchanged = clipLook == clipLook.withoutAdjustments() && clipCurves.keys.none { it.adjustment }
                        if (!allUnchanged) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            val changed = clipLook.value(colorControl) != colorControl.neutral || colorControl in clipCurves
                            if (!curvesOpen) TextButton(enabled = changed, onClick = { resetColor(colorControl) }) { Text("Reset selected") }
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
                            val axes = if (showPosition) listOf(EditChannel.PositionX, EditChannel.PositionY, EditChannel.PositionZ, EditChannel.Scale, EditChannel.Opacity)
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
                            if (channelValue(selectedAxis) != selectedAxis.neutral) {
                                TextButton(onClick = { rememberEdit(); changeChannel(selectedAxis, selectedAxis.neutral) }) { Text("Reset ${selectedAxis.label}") }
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
                        TextButton(onClick = {
                            keyframeGroup = "Speed"
                            keyframeChannel = EditChannel.Speed
                            activeTool = "Keyframes"
                        }) { Text("Speed keyframes") }
                        val base = channelValue(EditChannel.Speed)
                        val ramp = activeClip?.speedPoints?.takeIf { it.isNotEmpty() }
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
                            val canAdd = endMs > startMs &&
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
            }
        }
        val editingArea: @Composable () -> Unit = {
            key(if (toolGroup == "Edit" || activeTool == "Media") "MainTimeline" else toolGroup) {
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
