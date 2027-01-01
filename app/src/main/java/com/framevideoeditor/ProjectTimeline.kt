package com.framevideoeditor

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import kotlin.math.roundToLong

@Composable
internal fun ProjectTimeline(
    clips: List<Clip>,
    selected: Int,
    sourceOffsetMs: Long,
    zoom: Float,
    clipAudioMuted: Boolean,
    tracks: List<AudioTrackItem>,
    chosenId: String?,
    selectAudio: (String) -> Unit,
    startAudioEdit: () -> Unit,
    updateAudio: (AudioTrackItem) -> Unit,
    onSeek: (Int, Long) -> Unit,
    playing: Boolean, pause: () -> Unit, onSelect: (Int) -> Unit,
    move: (Int, Int) -> Unit, join: (Int) -> Unit,
    handles: @Composable (Boolean, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    if (clips.isEmpty() || clips.any { it.length() <= 0L }) return
    val timing = clips.map { listOf(it.startMs, it.endMs, it.speed, it.speedPoints) }
    val clocks = remember(timing) { clips.map { it.timeMap() } }
    val boundaries = remember(clocks) { clocks.runningFold(0L) { time, clock -> time + clock.durationUs } }
    val total = boundaries.last()
    val playhead = boundaries.getOrElse(selected) { 0 } + (clocks.getOrNull(selected)?.outputAt(sourceOffsetMs * 1_000L) ?: 0L)
    var scrub by remember(boundaries) { mutableStateOf<Double?>(null) }
    val current = scrub ?: playhead.toDouble()
    val latestPlayhead by rememberUpdatedState(playhead)
    val seek by rememberUpdatedState(onSeek)
    val windowUs = (maxOf(12_000_000L, total / 18) / zoom.toDouble()).roundToLong().coerceAtLeast(1_000_000L)
    var pinned by remember(boundaries,windowUs) { mutableStateOf<Double?>(null) }
    val position = pinned?.takeIf { !playing && kotlin.math.abs(it-current) <= windowUs/2 } ?: current
    val cursor = (.5 + (current-position)/windowUs).toFloat()
    LaunchedEffect(playing) { if (playing) pinned = null }
    val latestCenter by rememberUpdatedState(position)
    val stop by rememberUpdatedState(pause)
    var dragStart by remember { mutableDoubleStateOf(0.0) }
    var dragCenter by remember { mutableDoubleStateOf(0.0) }
    var lastSeek by remember { mutableLongStateOf(0L) }
    val ticks = listOf(1L, 2L, 5L, 10L, 15L, 30L, 60L, 120L, 300L)
    val tickUs = (ticks.firstOrNull { it * 6_000_000L >= windowUs } ?: 600L) * 1_000_000L
    val viewportStart = (position - windowUs / 2).toLong().coerceAtLeast(0)
    val viewportEnd = (position + windowUs / 2).toLong().coerceAtMost(total)
    val visible = clips.indices.filter { boundaries[it] < viewportEnd && boundaries[it + 1] > viewportStart }
    val uris = buildSet {
        if (!clipAudioMuted) visible.forEach { add(clips[it].uri) }
        tracks.forEach { add(it.uri) }
    }
    val waveforms = rememberAudioWaveforms(uris)
    val colors = MaterialTheme.colorScheme
    val label = MaterialTheme.typography.labelSmall.copy(color = colors.onSurfaceVariant)
    val textMeasurer = rememberTextMeasurer()
    fun commit(time: Double) {
        val target = time.roundToLong().coerceIn(0L, total)
        val index = clipAtTime(boundaries,target)
        seek(index, clocks[index].sourceAt(target - boundaries[index]) / 1_000L)
    }

    fun pan(fraction: Float?) {
        if (fraction == null) {
            scrub?.let(::commit)
            scrub = null
            return
        }
        if (scrub == null) {
            stop()
            dragStart = latestPlayhead.toDouble()
            dragCenter = latestCenter
            lastSeek = 0L
        }
        val next = (dragStart - fraction.toDouble()*windowUs).coerceIn(0.0,total.toDouble())
        scrub = next
        pinned = dragCenter + next - dragStart
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastSeek >= 55L) {
            commit(next)
            lastSeek = now
        }
    }

    Canvas(
        modifier.fillMaxWidth().height(65.dp)
            .pointerInput(boundaries, windowUs) {
                detectTapGestures { tap ->
                    stop()
                    val at = latestCenter + (tap.x / size.width - 0.5) * windowUs
                    pinned = null
                    commit(at)
                }
            }
            .pointerInput(boundaries, windowUs) {
                var dx = 0f
                detectHorizontalDragGestures(
                    onDragStart = { dx = 0f },
                    onDragCancel = { pan(null) },
                    onDragEnd = { pan(null) }
                ) { change, distance ->
                    change.consume()
                    dx += distance
                    pan(dx / size.width.coerceAtLeast(1))
                }
            }.semantics {
                contentDescription = if (tracks.isEmpty()) "Timeline and clip audio waveform" else "Timeline, clip audio and music waveforms"
                progressBarRangeInfo = ProgressBarRangeInfo(position.toFloat(), 0f..total.toFloat())
                setProgress { commit(it.toDouble()); true }
            }
    ) {
        fun x(time: Long) = (size.width / 2 + (time - position) * size.width / windowUs).toFloat()
        fun time(x: Float) = (position + (x - size.width / 2) / size.width * windowUs).roundToLong()
        val firstTick = (viewportStart / tickUs + if (viewportStart % tickUs == 0L) 0 else 1) * tickUs
        for (tick in firstTick..viewportEnd step tickUs) {
            val offset = x(tick)
            val text = textMeasurer.measure(formatTime(tick / 1_000L), label)
            val labelStart = (offset - text.size.width / 2f).coerceIn(0f, (size.width - text.size.width).coerceAtLeast(0f))
            drawText(text, topLeft = Offset(labelStart, 4.dp.toPx()))
            drawLine(colors.outline, Offset(offset, 22.dp.toPx()), Offset(offset, 27.dp.toPx()))
        }
        fun drawWave(start: Long, end: Long, center: Float, color: androidx.compose.ui.graphics.Color, peak: (Long, Long) -> Float) {
            val stride = 3.dp.toPx().coerceAtLeast(1f)
            var column = x(start).coerceAtLeast(0f)
            val right = x(end).coerceAtMost(size.width)
            while (column < right) {
                val from = time(column).coerceIn(start, end)
                val to = time(minOf(column + stride, right)).coerceIn(from, end)
                val height = (peak(from, to) * 9.dp.toPx()).coerceAtLeast(.5.dp.toPx())
                drawLine(color, Offset(column, center - height), Offset(column, center + height), 1.dp.toPx())
                column += stride
            }
        }
        val clipY = 49.dp.toPx()
        if (!clipAudioMuted) visible.forEach { index ->
            val clip = clips[index]
            if (clip.audioDetached) return@forEach
            val waveform = waveforms[clip.uri] ?: return@forEach
            if (waveform.durationUs <= 0L) return@forEach
            val clipStart = boundaries[index]
            val sourceStart = clip.startMs * 1_000L
            val clock = clocks[index]
            drawWave(clipStart, boundaries[index + 1], clipY, colors.primary.copy(alpha = .78f)) { from, to ->
                waveform.peak(sourceStart + clock.sourceAt(from - clipStart), sourceStart + clock.sourceAt(to - clipStart))
            }
        }
        drawLine(colors.primary, Offset(size.width * cursor, 21.dp.toPx()), Offset(size.width * cursor, size.height), 2.dp.toPx())
    }
    VideoStrip(clips, boundaries, position, windowUs, cursor, selected, modifier, ::pan, pause,
        select = { index ->
            pause()
            pinned = position
            onSelect(index)
        }, move = move, join = join, handles = handles)
    tracks.forEachIndexed { index, item ->
        key(item.id) {
            AudioLane(item, index+1, item.id == chosenId, waveforms[item.uri], position, windowUs, total,
                cursor = cursor, select = { selectAudio(item.id) }, jump = { pinned = null; commit(item.start*1000.0) },
                begin = startAudioEdit, move = { start ->
                    if (item.duration > 0) updateAudio(item.copy(start=start,loop=false))
                })
        }
    }
}
