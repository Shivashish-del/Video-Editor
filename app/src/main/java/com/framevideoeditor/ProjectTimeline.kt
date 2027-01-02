package com.framevideoeditor

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlin.math.abs
import kotlin.math.exp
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
    clock: ProjectClock,
    motion: TimelineMotion,
    playhead: Long,
    onZoom: (Float) -> Unit,
    navigator: Int, closeNavigator: () -> Unit, exact: () -> Unit,
    zoom: Float,
    clipAudioMuted: Boolean,
    tracks: List<AudioTrackItem>,
    chosenId: String?, pendingId: String?,
    selectAudio: (String) -> Unit,
    startAudioEdit: (String) -> Unit,
    updateAudio: (AudioTrackItem) -> Unit,
    onSeek: (Int, Long, Boolean, Boolean) -> Unit,
    playing: Boolean, pause: () -> Unit, onSelect: (Int, Long) -> Unit,
    move: (ClipMove) -> Unit, join: (Int) -> Unit,
    handles: @Composable (Boolean, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    if (remember(clips) { clips.isEmpty() || clips.any { it.length() <= 0L } }) return
    val clocks = clock.maps
    val boundaries = clock.cuts
    val total = clock.total
    val scope = rememberCoroutineScope()
    val zoomBy by rememberUpdatedState(onZoom)
    var scrub by remember(boundaries) { mutableStateOf<Double?>(null) }
    val current = scrub ?: playhead.toDouble()
    val latestPlayhead by rememberUpdatedState(playhead)
    val seek by rememberUpdatedState(onSeek)
    val windowUs = clock.window(zoom)
    var pinned by remember(boundaries,windowUs) { mutableStateOf<Double?>(null) }
    val position = motion.browse ?: if (zoom == 0f) total/2.0 else pinned?.takeIf { !playing && kotlin.math.abs(it-current) <= windowUs/2 } ?: current
    val cursor = (.5 + (current-position)/windowUs).toFloat()
    LaunchedEffect(playing) { if (playing) pinned = null }
    val latestCenter by rememberUpdatedState(position)
    val stop by rememberUpdatedState(pause)
    var dragStart by remember { mutableDoubleStateOf(0.0) }
    var dragCenter by remember { mutableDoubleStateOf(0.0) }
    var lastSeek by remember { mutableLongStateOf(0L) }
    val tickUs = listOf(100L,200L,500L,1000L,2000L,5000L,10000L,15000L,30000L,60000L,120000L,300000L,600000L,900000L,1800000L)
        .firstOrNull { it*5000 >= windowUs }?.times(1000) ?: maxOf(3600000000L,windowUs/4)
    val viewportStart = (position - windowUs / 2).toLong().coerceAtLeast(0)
    val viewportEnd = (position + windowUs / 2).toLong().coerceAtMost(total)
    val visible = clipAtTime(boundaries,viewportStart)..clipAtTime(boundaries,viewportEnd-1)
    val uris = remember(clips,visible,tracks,clipAudioMuted,pendingId) {
        buildSet {
            if (!clipAudioMuted) {
                // Bound distinct decoders even with the entire project visible.
                for (i in visible) {
                    if (size >= 16) break
                    if (!clips[i].audioDetached) add(clips[i].uri)
                }
            }
            tracks.forEach { if (it.id != pendingId) add(it.uri) }
        }
    }
    // Retain decoded peaks while the renderers have priority over background analysis.
    val waveforms = rememberAudioWaveforms(uris, scrub != null || playing)
    val colors = MaterialTheme.colorScheme
    val label = MaterialTheme.typography.labelSmall.copy(color = colors.onSurfaceVariant)
    val textMeasurer = rememberTextMeasurer()
    fun commit(time: Double, final: Boolean = true) {
        val target = time.roundToLong().coerceIn(0L, total)
        val (index,offset) = clock.locate(target)
        seek(index, offset, final, target == total)
    }

    fun update(next: Double) {
        scrub = next
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastSeek >= 85L) {
            commit(next,false)
            lastSeek = now
        }
    }
    fun finish() {
        scrub?.let { commit(it) }
        scrub = null
        lastSeek = 0L
    }
    fun jump(at:Long, final:Boolean) {
        stop()
        pinned = null
        if (final) {
            scrub = null
            lastSeek = 0L
            commit(at.toDouble())
        } else update(at.toDouble())
    }
    fun pan(fraction: Float?) {
        if (fraction == null) { finish(); return }
        if (scrub == null) {
            stop()
            dragStart = latestPlayhead.toDouble()
            dragCenter = latestCenter
            lastSeek = 0L
        }
        val next = (dragStart - fraction.toDouble()*windowUs).coerceIn(0.0,total.toDouble())
        pinned = dragCenter + next - dragStart
        update(next)
    }
    fun release(velocity:Float) {
        val from = scrub
        if (from == null || zoom == 0f || !velocity.isFinite() || abs(velocity)<.65f) { finish(); return }
        val speed = -velocity.coerceIn(-5f,5f) * minOf(windowUs, 45000000L).toDouble()
        motion.fling = scope.launch {
            val t0 = withFrameNanos { it }
            while (true) {
                val t = (withFrameNanos { it } - t0)/1e9
                val decay = exp(-5.5*t)
                val next = (from + speed*(1-decay)/5.5).coerceIn(0.0,total.toDouble())
                pinned = dragCenter + next - dragStart
                update(next)
                if (next <= 0 || next >= total || decay < .012) break
            }
            motion.fling = null
            finish()
        }
    }
    DisposableEffect(motion,clock) {
        motion.settle = ::finish
        onDispose {
            motion.fling?.cancel()
            motion.fling = null
            motion.settle = null
            motion.browse = null
        }
    }
    if (navigator != 0) Navigator(clips,clock,selected,current.toLong(),navigator == 2,closeNavigator) {
        closeNavigator()
        jump(it,true)
    }
    OverviewBar(clock,selected,current.toLong(),position,windowUs,::jump,exact)
    Column(Modifier.fillMaxWidth().pointerInput(clock) {
        awaitEachGesture {
            awaitFirstDown(false,PointerEventPass.Initial)
            var pinching=false
            do {
                val event=awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } >= 2) {
                    pinching=true
                    val factor=event.calculateZoom()
                    if (factor != 1f && motion.browse == null) zoomBy(factor)
                }
                if (pinching) event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }) {
    Canvas(
        modifier.fillMaxWidth().height(65.dp)
            .pointerInput(boundaries, windowUs) {
                detectTapGestures { tap ->
                    val at = latestCenter + (tap.x.toDouble() / size.width - 0.5) * windowUs
                    jump(at.toLong(),true)
                }
            }
            .pointerInput(boundaries, windowUs) {
                var dx = 0f
                val velocity = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = { dx = 0f; velocity.resetTracking() },
                    onDragCancel = { pan(null) },
                    onDragEnd = { release(velocity.calculateVelocity().x / size.width.coerceAtLeast(1)) }
                ) { change, distance ->
                    change.consume()
                    velocity.addPosition(change.uptimeMillis,change.position)
                    dx += distance
                    pan(dx / size.width.coerceAtLeast(1))
                }
            }.semantics {
                contentDescription = if (tracks.isEmpty()) "Timeline and clip audio waveform" else "Timeline, clip audio and music waveforms"
                progressBarRangeInfo = ProgressBarRangeInfo(current.toFloat(), 0f..total.toFloat())
                setProgress { jump(it.toLong(),true); true }
            }
    ) {
        fun x(time: Long) = (size.width / 2 + (time - position) * size.width / windowUs).toFloat()
        fun time(x: Float) = (position + (x - size.width / 2) / size.width * windowUs).roundToLong()
        val firstTick = (viewportStart / tickUs + if (viewportStart % tickUs == 0L) 0 else 1) * tickUs
        for (tick in firstTick..viewportEnd step tickUs) {
            val offset = x(tick)
            val text = textMeasurer.measure(if (tickUs < 1000000) projectStamp(tick).dropLast(2) else projectStamp(tick,false), label)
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
    VideoStrip(clips, boundaries, position, windowUs, cursor, selected, modifier, zoom == 0f, motion, ::pan, ::release, pause,
        select = { index, fraction ->
            pause()
            pinned = latestCenter
            // A partly visible clip may start many minutes before the screen.
            // Select its visible frame instead of jumping back to that hidden cut.
            val at = latestCenter + (fraction - .5) * windowUs
            val offset = if (index != selected && boundaries[index] < latestCenter - windowUs/2.0)
                clocks[index].sourceAt((at.roundToLong()-boundaries[index]).coerceAtLeast(0L))/1000 else 0L
            onSelect(index,offset)
        }, move = move, join = join, handles = handles)
    }
    tracks.forEachIndexed { index, item ->
        key(item.id) {
            AudioLane(item, index+1, item.id == chosenId, if (pendingId == item.id) null else waveforms[item.uri], position, windowUs, total,
                cursor = cursor, select = { selectAudio(item.id) }, jump = { jump(item.start*1000,true) },
                begin = { startAudioEdit(item.id) }, move = { start ->
                    if (item.duration > 0) updateAudio(item.copy(start=start,loop=false))
                })
        }
    }
}

internal class TimelineMotion {
    var browse by mutableStateOf<Double?>(null)
    var interruptedAt = -1L
    var fling: Job? = null
    var settle: (() -> Unit)? = null
    fun stop(at: Long) {
        if (fling == null) return
        interruptedAt = at
        fling?.cancel()
        fling = null
        settle?.invoke()
    }
}
