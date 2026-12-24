package com.framevideoeditor

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal const val CAMERA_TRACK_LIMIT_MS = 8_000L
private const val TRACK_STEP_MS = 130L
private const val PATCH_RADIUS = 8

internal data class TrackPoint(val x: Float, val y: Float)
internal data class TrackedPoint(val timeMs: Long, val x: Float, val y: Float)

internal class TrackingFrame(val width: Int, val height: Int, val luma: IntArray) {
    fun sample(x: Int, y: Int): FloatArray? {
        if (x !in PATCH_RADIUS until width - PATCH_RADIUS || y !in PATCH_RADIUS until height - PATCH_RADIUS) return null
        return FloatArray(81) { i ->
            luma[(y + i / 9 * 2 - PATCH_RADIUS) * width + x + i % 9 * 2 - PATCH_RADIUS].toFloat()
        }
    }

    fun match(reference: FloatArray, centerX: Int, centerY: Int): Pair<Int, Int>? {
        var bestScore = .68f
        var best: Pair<Int, Int>? = null
        val minX = maxOf(PATCH_RADIUS, centerX - 14)
        val minY = maxOf(PATCH_RADIUS, centerY - 14)
        val maxX = minOf(width - PATCH_RADIUS - 1, centerX + 14)
        val maxY = minOf(height - PATCH_RADIUS - 1, centerY + 14)
        for (y in minY..maxY) for (x in minX..maxX) {
            var sum = 0
            var squareSum = 0
            var dot = 0f
            for (i in reference.indices) {
                val value = luma[(y + i / 9 * 2 - PATCH_RADIUS) * width + x + i % 9 * 2 - PATCH_RADIUS]
                sum += value
                squareSum += value * value
                dot += reference[i] * value
            }
            val energy = squareSum - (sum.toFloat() * sum) / reference.size
            if (energy < reference.size * 36f) continue
            val dx = x - centerX
            val dy = y - centerY
            val score = dot / sqrt(energy) - (dx * dx + dy * dy) * .00022f
            if (score > bestScore) {
                bestScore = score
                best = x to y
            }
        }
        return best
    }
}

internal fun normalizedPatch(values: FloatArray): FloatArray? {
    val average = values.average().toFloat()
    var energy = 0f
    for (i in values.indices) {
        values[i] -= average
        energy += values[i] * values[i]
    }
    if (energy < values.size * 36f) return null
    val magnitude = sqrt(energy)
    for (i in values.indices) values[i] /= magnitude
    return values
}

private fun MediaMetadataRetriever.trackingBitmap(timeMs: Long, size: Int): Bitmap? {
    if (Build.VERSION.SDK_INT >= 27) return getScaledFrameAtTime(
        timeMs * 1_000, MediaMetadataRetriever.OPTION_CLOSEST, size, size
    )
    val frame = getFrameAtTime(timeMs * 1_000, MediaMetadataRetriever.OPTION_CLOSEST) ?: return null
    val scale = size.toFloat() / maxOf(frame.width, frame.height)
    return Bitmap.createScaledBitmap(frame, (frame.width * scale).roundToInt().coerceAtLeast(1),
        (frame.height * scale).roundToInt().coerceAtLeast(1), true).also { if (it !== frame) frame.recycle() }
}

private fun MediaMetadataRetriever.trackingFrame(timeMs: Long): TrackingFrame? {
    val bitmap = trackingBitmap(timeMs, 192) ?: return null
    try {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        for (i in pixels.indices) {
            val pixel = pixels[i]
            pixels[i] = (77 * ((pixel ushr 16) and 255) + 150 * ((pixel ushr 8) and 255) + 29 * (pixel and 255)) ushr 8
        }
        return TrackingFrame(bitmap.width, bitmap.height, pixels)
    } finally {
        bitmap.recycle()
    }
}

internal suspend fun trackCameraPoint(
    context: Context, uri: Uri, startMs: Long, endMs: Long, seed: TrackPoint, onProgress: suspend (Float) -> Unit
): List<TrackedPoint> = withContext(Dispatchers.IO) {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri)
        val first = retriever.trackingFrame(startMs) ?: return@withContext emptyList()
        if (first.width <= PATCH_RADIUS * 2 || first.height <= PATCH_RADIUS * 2) return@withContext emptyList()
        var x = (seed.x * first.width).roundToInt().coerceIn(PATCH_RADIUS, first.width - PATCH_RADIUS - 1)
        var y = (seed.y * first.height).roundToInt().coerceIn(PATCH_RADIUS, first.height - PATCH_RADIUS - 1)
        val template = first.sample(x, y)?.let(::normalizedPatch) ?: return@withContext emptyList()
        val points = mutableListOf(TrackedPoint(startMs, x.toFloat() / first.width, y.toFloat() / first.height))
        var misses = 0
        for (time in startMs + TRACK_STEP_MS until endMs step TRACK_STEP_MS) {
            currentCoroutineContext().ensureActive()
            val frame = retriever.trackingFrame(time)
            val match = frame?.takeIf { it.width == first.width && it.height == first.height }?.match(template, x, y)
            if (match == null) {
                if (++misses >= 3) break
            } else {
                misses = 0
                x = match.first
                y = match.second
                points.add(TrackedPoint(time, x.toFloat() / first.width, y.toFloat() / first.height))
            }
            onProgress((time - startMs).toFloat() / (endMs - startMs))
        }
        points
    } finally {
        runCatching { retriever.release() }
    }
}

@Composable
internal fun CameraTrackPicker(clip: Clip, timeMs: Long, onDismiss: () -> Unit, onTrack: (TrackPoint) -> Unit) {
    val context = LocalContext.current
    var seed by remember { mutableStateOf<TrackPoint?>(null) }
    var loading by remember { mutableStateOf(true) }
    val bitmap by produceState<Bitmap?>(null, clip.uri, timeMs) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, clip.uri)
                    retriever.trackingBitmap(timeMs, 440)
                } finally {
                    retriever.release()
                }
            }.getOrNull()
        }
        loading = false
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Track a point") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val frame = bitmap
            if (frame == null) Text(if (loading) "Loading source frame…" else "Couldn’t read this frame.")
            else {
                Text("Tap a distinct detail. Tracking runs for up to 8 seconds from the playhead.")
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val aspect = frame.width.toFloat() / frame.height
                    val width = minOf(maxWidth, 230.dp * aspect)
                    Box(Modifier.size(width, width / aspect).pointerInput(frame) {
                        detectTapGestures {
                            seed = TrackPoint((it.x / size.width).coerceIn(.01f, .99f), (it.y / size.height).coerceIn(.01f, .99f))
                        }
                    }) {
                        Image(frame.asImageBitmap(), "Source frame", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                        Canvas(Modifier.fillMaxSize()) {
                            seed?.let {
                                val center = androidx.compose.ui.geometry.Offset(size.width * it.x, size.height * it.y)
                                drawCircle(Color.Black, 12.dp.toPx(), center, style = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx()))
                                drawCircle(Color.Cyan, 12.dp.toPx(), center, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                            }
                        }
                    }
                }
            }
        }
    }, confirmButton = {
        TextButton(enabled = seed != null, onClick = { seed?.let(onTrack) }) { Text("Track") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

internal fun trackingCameraCurves(original: EditCurves, track: List<TrackedPoint>, clipStart: Long, base: CameraPose): EditCurves {
    if (track.size < 2) return original
    val range = track.first().timeMs..track.last().timeMs
    fun keys(channel: EditChannel, coordinate: (TrackedPoint) -> Float): List<EditKeyframe> {
        val outside = original[channel].orEmpty().filter { it.timeMs !in range }
        val initial = if (outside.none { it.timeMs < range.first } && clipStart < range.first) {
            listOf(EditKeyframe(clipStart, base.value(channel)))
        } else emptyList()
        return (initial + outside + track.map { EditKeyframe(it.timeMs, coordinate(it).coerceIn(channel.range)) }).sortedBy { it.timeMs }
    }
    return original + mapOf(EditChannel.CameraX to keys(EditChannel.CameraX) { 2 * it.x - 1 },
        EditChannel.CameraY to keys(EditChannel.CameraY) { 1 - 2 * it.y })
}
