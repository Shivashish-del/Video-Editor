package com.framevideoeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.abs

internal const val MOVE_HOLD_MS = 5000L

internal fun clipAtTime(boundaries: List<Long>, time: Long): Int {
    val found = boundaries.binarySearch(time)
    return (if (found >= 0) found else -found - 2).coerceIn(0, boundaries.size - 2)
}

@Composable
internal fun VideoStrip(
    clips: List<Clip>, boundaries: List<Long>, centerUs: Double, windowUs: Long,
    cursor: Float, selected: Int, modifier: Modifier,
    scrub: (Float?) -> Unit, release: (Float) -> Unit, pause: () -> Unit, select: (Int) -> Unit,
    move: (Int, Int) -> Unit, join: (Int) -> Unit,
    handles: @Composable (Boolean, Boolean) -> Unit
) {
    val start by rememberUpdatedState(centerUs)
    val pan by rememberUpdatedState(scrub)
    val up by rememberUpdatedState(release)
    val stop by rememberUpdatedState(pause)
    val choose by rememberUpdatedState(select)
    val reorder by rememberUpdatedState(move)
    val haptic = LocalHapticFeedback.current
    var moving by remember { mutableIntStateOf(-1) }
    var target by remember { mutableIntStateOf(-1) }
    var distance by remember { mutableFloatStateOf(0f) }
    var finger by remember { mutableFloatStateOf(.5f) }
    var shift by remember { mutableDoubleStateOf(0.0) }
    val origin = centerUs + shift - windowUs / 2.0
    LaunchedEffect(moving) {
        if (moving < 0) return@LaunchedEffect
        while (true) {
            withFrameNanos {
                val edge = (finger - finger.coerceIn(.1f,.9f)).coerceIn(-.1f,.1f)
                if (distance != 0f && edge != 0f) {
                    shift = (shift + edge * windowUs / 10).coerceIn(-start,boundaries.last() - start)
                    target = clipAtTime(boundaries, (start + shift + (finger-.5) * windowUs).toLong())
                }
            }
        }
    }
    BoxWithConstraints(modifier.height(66.dp).clipToBounds().background(Color(0xFF16181F))
        .pointerInput(boundaries,windowUs) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val velocity = VelocityTracker()
                velocity.addPosition(down.uptimeMillis,down.position)
                val width = size.width.coerceAtLeast(1)
                val at = (start + (down.position.x/width - .5)*windowUs).toLong()
                val from = clipAtTime(boundaries,at)
                val slop = viewConfiguration.touchSlop
                var scrubbing = false
                try {
                    val initial = withTimeoutOrNull(MOVE_HOLD_MS) {
                        var change: PointerInputChange
                        do {
                            val event = awaitPointerEvent()
                            change = event.changes.first()
                            if (event.changes.size != 1 || !change.pressed || change.isConsumed) return@withTimeoutOrNull false
                        } while ((change.position-down.position).getDistance() <= slop)
                        val delta = change.position-down.position
                        if (abs(delta.x) <= abs(delta.y)) return@withTimeoutOrNull false
                        change.consume()
                        velocity.addPosition(change.uptimeMillis,change.position)
                        distance = delta.x
                        true
                    }
                    if (initial == false) return@awaitEachGesture
                    if (initial == null && (clips.size < 2 || at !in 0 until boundaries.last())) return@awaitEachGesture
                    stop()
                    if (initial == null) {
                        moving = from
                        target = from
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    } else {
                        scrubbing = true
                        pan(distance / width)
                    }
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.first()
                        if (event.changes.size != 1 || change.isConsumed && change.pressed) break
                        if (!change.pressed) {
                            if (scrubbing) {
                                scrubbing = false
                                velocity.addPosition(change.uptimeMillis,change.position)
                                up(velocity.calculateVelocity().x/width)
                            }
                            if (moving == from && abs(distance) > slop && target in clips.indices && target != from) reorder(from,target)
                            change.consume()
                            break
                        }
                        change.consume()
                        velocity.addPosition(change.uptimeMillis,change.position)
                        distance = change.position.x - down.position.x
                        if (scrubbing) pan(distance / width)
                        else {
                            finger = change.position.x / width
                            target = clipAtTime(boundaries, (start+shift+(finger-.5)*windowUs).toLong())
                        }
                    }
                } finally {
                    if (scrubbing) pan(null)
                    moving = -1
                    target = -1
                    distance = 0f
                    shift = 0.0
                }
            }
        }) {
        val w = maxWidth
        fun fraction(i: Int) = ((boundaries[i]-origin)/windowUs).toFloat()
        val first = clipAtTime(boundaries,origin.toLong())
        val last = clipAtTime(boundaries,(origin+windowUs).toLong())
        val visible = first..last
        // A fitted hour can contain a hundred slivers. Draw them in a single node
        // and resolve taps using the same boundaries as the scrubber.
        if (moving < 0 && visible.count() > 20 &&
            visible.all { w*(fraction(it+1)-fraction(it)) < 44.dp }) {
            val latestOrigin by rememberUpdatedState(origin)
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize().pointerInput(boundaries,windowUs) {
                detectTapGestures { tap ->
                    val at = (latestOrigin + tap.x.toDouble()/size.width*windowUs).toLong()
                    if (at in 0 until boundaries.last()) choose(clipAtTime(boundaries,at))
                }
            }) {
                for (i in visible) {
                    val left = size.width*fraction(i)
                    val right = size.width*fraction(i+1)
                    drawRect(if (i == selected) Color(0xFF31C9C1) else if (i%2 == 0)
                        Color(0xFF455569) else Color(0xFF293546),
                        androidx.compose.ui.geometry.Offset(left,0f),
                        androidx.compose.ui.geometry.Size(right-left,size.height))
                }
                drawLine(Color(0xFF42E5CF),androidx.compose.ui.geometry.Offset(size.width*cursor,0f),
                    androidx.compose.ui.geometry.Offset(size.width*cursor,size.height),2.dp.toPx())
            }
            return@BoxWithConstraints
        }
        val indices: Iterable<Int> = if (moving >= 0 && moving !in visible) visible.toList()+moving else visible
        for (i in indices) {
            val left = fraction(i)
            val right = fraction(i+1)
            if ((right <= 0 || left >= 1) && moving != i) continue
            val x = left.coerceIn(0f,1f)
            val span = (right.coerceIn(0f,1f)-x).coerceAtLeast(.001f)
            val active = moving == i
            val showTrim = selected == i && w*span >= 62.dp && moving < 0
            key(i) {
                if (w*span < 44.dp && !active) {
                    Box(Modifier.offset(x=w*x).width(w*span).fillMaxHeight()
                        .background(if (i == selected || target == i) Color(0xFF31C9C1)
                            else if (i%2==0) Color(0xFF455569) else Color(0xFF293546))
                        .pointerInput(i) { detectTapGestures { if (moving < 0) choose(i) } })
                } else TimelineClipCard(clips[i], i, selected == i || target == i,
                    Modifier.offset(x=w*x).width(w*span).zIndex(if (active) 3f else 0f)
                        .then(if (active) Modifier.offset(x=with(androidx.compose.ui.platform.LocalDensity.current) { distance.toDp() }) else Modifier),
                    trimHandles = if (showTrim) { { handles(left >= 0, right <= 1) } } else null,
                    onClick = { if (moving < 0) select(i) })
            }
        }
        if (moving < 0) for (i in maxOf(1,first)..last) {
            if (w*(fraction(i)-fraction(i-1)) < 64.dp || w*(fraction(i+1)-fraction(i)) < 64.dp) continue
            val x = fraction(i)
            if (x <= 0 || x >= 1) continue
            val type = clips[i-1].join.type
            FilledTonalIconButton(onClick = { join(i-1) }, modifier = Modifier.offset(x=w*x-15.dp).size(30.dp)) {
                Icon(Icons.Default.SwapHoriz,"Join $i to ${i+1}, ${type.label}",Modifier.size(17.dp),
                    tint = if (type == ClipTransition.Cut) Color.White else MaterialTheme.colorScheme.primary)
            }
        }
        if (moving < 0) Box(Modifier.offset(x=w*cursor).width(2.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
        else Text("Moving clip ${moving+1} to ${target+1}",Modifier.zIndex(4f).background(Color.Black).padding(4.dp),color=Color.White)
    }
}
