package com.framevideoeditor

import androidx.compose.ui.graphics.graphicsLayer
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.view.TextureView
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.OverlaySettings
import androidx.media3.common.Player
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val VIDEO_OVERLAY_FRACTION = .42f

internal data class VideoOverlayMedia(val durationMs: Long, val aspect: Float)

internal data class VideoOverlayLayer(
    val uri: Uri,
    val durationMs: Long,
    val aspect: Float,
    val startMs: Long,
    val sourceStartMs: Long = 0L,
    val x: Float = .5f,
    val y: Float = .5f,
    val endMs: Long? = null,
    val scale: Float = 1f,
    val rotation: Float = 0f,
    val opacity: Float = 1f
) {
    fun at(curves: EditCurves, timeMs: Long) = copy(
        x = curves.value(EditChannel.OverlayX, timeMs, x),
        y = curves.value(EditChannel.OverlayY, timeMs, y),
        scale = curves.value(EditChannel.OverlayScale, timeMs, scale),
        rotation = curves.value(EditChannel.OverlayRotation, timeMs, rotation),
        opacity = curves.value(EditChannel.OverlayOpacity, timeMs, opacity)
    )
}

internal data class VideoOverlayWindow(val offsetUs: Long, val sourceUs: Long, val durationUs: Long)

internal fun overlayWindow(
    anchorMs: Long, sourceStartMs: Long, mediaDurationMs: Long, clipStartMs: Long, clipEndMs: Long,
    outputTimeUs: (Long) -> Long
): VideoOverlayWindow? {
    val start = maxOf(anchorMs, clipStartMs)
    if (start >= clipEndMs) return null
    val offsetUs = outputTimeUs(start)
    val sourceUs = sourceStartMs * 1_000 + (offsetUs - outputTimeUs(anchorMs)).coerceAtLeast(0)
    val durationUs = minOf(mediaDurationMs * 1_000 - sourceUs, outputTimeUs(clipEndMs) - offsetUs)
    return if (durationUs >= 1_000) VideoOverlayWindow(offsetUs, sourceUs, durationUs) else null
}

internal fun overlaySourceAtNewStart(sourceStartMs: Long, oldStartUs: Long, newStartUs: Long): Long? {
    val offsetUs = sourceStartMs * 1_000 + newStartUs - oldStartUs
    return if (offsetUs >= 0) offsetUs / 1_000 else null
}

internal fun readVideoOverlay(context: Context, uri: Uri): VideoOverlayMedia? = runCatching {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri)
        val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        if (duration <= 0 || width <= 0 || height <= 0) null
        else VideoOverlayMedia(duration, if (rotation % 180 == 0) width.toFloat() / height else height.toFloat() / width)
    } finally {
        retriever.release()
    }
}.getOrNull()

@UnstableApi
@Composable
internal fun VideoOverlayPreview(
    layer: VideoOverlayLayer,
    timeMs: Long,
    playing: Boolean,
    editable: Boolean,
    onDragStart: () -> Unit,
    onMove: (Float, Float) -> Unit,
    onError: () -> Unit
) {
    val context = LocalContext.current
    val error by rememberUpdatedState(onError)
    val player = remember(layer.uri, layer.startMs) {
        ExoPlayer.Builder(context).setLoadControl(previewBuffers(overlay=true)).build().apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO,true).build()
            volume = 0f
            setMediaItem(MediaItem.fromUri(layer.uri), timeMs)
            addListener(object : Player.Listener {
                override fun onPlayerError(exception: androidx.media3.common.PlaybackException) { error() }
            })
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    val guard = remember(player,playing) { DriftGuard() }
    LaunchedEffect(player, timeMs, playing) {
        val drift = abs(player.currentPosition - timeMs)
        if ((!playing && drift > 30) || (playing && !player.playWhenReady && drift > 40) ||
            (player.isPlaying && guard.needsSeek(drift,android.os.SystemClock.elapsedRealtime()))) player.seekTo(timeMs)
        if (player.playWhenReady != playing) player.playWhenReady = playing
    }

    val startDrag by rememberUpdatedState(onDragStart)
    val move by rememberUpdatedState(onMove)
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
        val canvasWidth = maxWidth
        val canvasHeight = maxHeight
        val width = minOf(canvasWidth, canvasHeight * layer.aspect) * VIDEO_OVERLAY_FRACTION
        val height = width / layer.aspect
        val frame = Modifier
            .offset(canvasWidth * (layer.x / 2), canvasHeight * (-layer.y / 2))
            .size(width, height)
            .graphicsLayer {
                scaleX = layer.scale
                scaleY = layer.scale
                rotationZ = -layer.rotation
                alpha = layer.opacity
            }
            .then(if (editable) Modifier.border(1.dp, MaterialTheme.colorScheme.primary)
                .pointerInput(canvasWidth, canvasHeight) {
                    val dx = 2f / canvasWidth.toPx().coerceAtLeast(1f)
                    val dy = -2f / canvasHeight.toPx().coerceAtLeast(1f)
                    detectDragGestures(onDragStart = { startDrag() }) { change, delta ->
                        change.consume()
                        move(delta.x * dx, delta.y * dy)
                    }
                } else Modifier)
        androidx.compose.foundation.layout.Box(frame) {
            AndroidView(
                factory = { TextureView(it) },
                modifier = Modifier.fillMaxSize(),
                update = { player.setVideoTextureView(it) },
                onRelease = { player.clearVideoTextureView(it) }
            )
        }
    }
}

internal data class ExportOverlay(val layer: VideoOverlayLayer, val startUs: Long, val window: VideoOverlayWindow,
    val poseAt: (Long) -> VideoOverlayLayer)

@UnstableApi
internal fun overlaySequence(layers: List<ExportOverlay>, durationUs: Long, canvasAspect: Float, outputHeight: Int): EditedMediaItemSequence {
    val sequence = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_VIDEO))
    var cursor = 0L
    layers.forEach { (layer, start, window) ->
        if (start > cursor) sequence.addGap(start - cursor)
        val fromMs = window.sourceUs / 1_000
        val toMs = (window.sourceUs + window.durationUs) / 1_000
        val media = MediaItem.Builder().setUri(layer.uri)
            .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(fromMs).setEndPositionMs(toMs).build()).build()
        val height = (outputHeight * minOf(1f, canvasAspect / layer.aspect) * VIDEO_OVERLAY_FRACTION)
            .roundToInt().coerceAtLeast(2)
        sequence.addItem(EditedMediaItem.Builder(media)
            .setDurationUs(layer.durationMs * 1_000)
            .setRemoveAudio(true)
            .setEffects(Effects(emptyList(), listOf(Presentation.createForHeight(height))))
            .build())
        cursor = start + (toMs - fromMs) * 1_000
    }
    if (durationUs > cursor) sequence.addGap(durationUs - cursor)
    return sequence.build()
}

@UnstableApi
internal fun overlayCompositor(layers: List<ExportOverlay>): VideoCompositorSettings =
    object : VideoCompositorSettings {
        override fun getOutputSize(inputSizes: List<Size>): Size = inputSizes.last()

        override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
            if (inputId != 0) return VideoCompositorSettings.DEFAULT.getOverlaySettings(inputId, presentationTimeUs)
            val index = layers.binarySearchBy(presentationTimeUs) { it.startUs }.let { if (it < 0) -it - 2 else it }
            val shot = layers.getOrNull(index)
            return StaticOverlaySettings.Builder().apply {
                if (shot == null || presentationTimeUs >= shot.startUs + shot.window.durationUs) setAlphaScale(0f)
                else {
                    val pose = shot.poseAt(presentationTimeUs - shot.startUs + shot.window.offsetUs)
                    setBackgroundFrameAnchor(pose.x, pose.y)
                    setScale(pose.scale, pose.scale)
                    setRotationDegrees(pose.rotation)
                    setAlphaScale(pose.opacity)
                }
            }.build()
        }
    }
