package com.framevideoeditor

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToLong

private class Lift(val id: String, val from: Int, center: Double, finger: Float) {
    var center by mutableDoubleStateOf(center)
    var x by mutableFloatStateOf(finger)
    var dragged by mutableStateOf(false)
    var outside by mutableStateOf(false)
    var slot by mutableIntStateOf(from)
}

@Composable
internal fun VideoStrip(
    clips: List<Clip>, boundaries: List<Long>, centerUs: Double, windowUs: Long,
    cursor: Float, selected: Int, modifier: Modifier, fit: Boolean, motion: TimelineMotion,
    scrub: (Float?) -> Unit, release: (Float) -> Unit, pause: () -> Unit, select: (Int, Float) -> Unit,
    move: (ClipMove) -> Unit, join: (Int) -> Unit,
    handles: @Composable (Boolean, Boolean) -> Unit
) {
    val center by rememberUpdatedState(centerUs)
    val pan by rememberUpdatedState(scrub)
    val up by rememberUpdatedState(release)
    val stop by rememberUpdatedState(pause)
    val choose by rememberUpdatedState(select)
    val reorder by rememberUpdatedState(move)
    val haptic = LocalHapticFeedback.current
    val order = remember(clips) { clips.map { it.id } }
    var lift by remember(order, boundaries, windowUs) { mutableStateOf<Lift?>(null) }
    val active = lift
    fun timeAt(mid: Double, fraction: Float) = (mid + (fraction - .5) * windowUs).roundToLong()
    fun locate(drag: Lift) {
        drag.slot = insertionSlot(boundaries,timeAt(drag.center,drag.x))
    }
    fun cancel() {
        lift = null
        motion.browse = null
    }
    BackHandler(active != null) { cancel() }
    LaunchedEffect(active) {
        val drag = active ?: return@LaunchedEffect
        if (fit || windowUs >= boundaries.last()) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (lift === drag) {
            val now = withFrameNanos { it }
            val dt = ((now-previous)/1e9).coerceIn(0.0,.05)
            previous = now
            if (!drag.dragged || drag.outside || lift !== drag) continue
            val speed = edgeVelocity(drag.x)
            if (speed != 0.0) {
                drag.center = (drag.center + speed * dt * windowUs).coerceIn(0.0,boundaries.last().toDouble())
                motion.browse = drag.center
                locate(drag)
            }
        }
    }
    BoxWithConstraints(modifier.height(66.dp).clipToBounds().background(Color(0xFF16181F))
        .semantics { contentDescription = "Video track" }
        .pointerInput(order, boundaries, windowUs, fit) {
            awaitEachGesture {
                // Join and trim controls get first refusal. No child clickable can fire on drag-up.
                val down = awaitFirstDown()
                val width = size.width.coerceAtLeast(1)
                val initialCenter = center
                val at = timeAt(initialCenter,down.position.x / width)
                val from = clipAtTime(boundaries,at)
                val hit = at in 0 until boundaries.last()
                val interrupted = down.uptimeMillis == motion.interruptedAt
                val slop = viewConfiguration.touchSlop
                val velocity = VelocityTracker()
                velocity.addPosition(down.uptimeMillis,down.position)
                var panning = false
                var firstDelta = 0f
                if (hit) stop()
                try {
                    val horizontal = withTimeoutOrNull(if (hit && order.size > 1) MOVE_HOLD_MS else 60000L) {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.singleOrNull() ?: return@withTimeoutOrNull false
                            if (change.id != down.id || change.isConsumed) return@withTimeoutOrNull false
                            val delta = change.position - down.position
                            if (!change.pressed) {
                                if (hit && !interrupted && delta.getDistance() <= slop && change.changedToUp()) {
                                    change.consume()
                                    choose(from, down.position.x / width)
                                }
                                return@withTimeoutOrNull false
                            }
                            if (delta.getDistance() > slop) {
                                if (abs(delta.x) <= abs(delta.y)) return@withTimeoutOrNull false
                                velocity.addPosition(change.uptimeMillis,change.position)
                                change.consume()
                                firstDelta = delta.x
                                break
                            }
                        }
                        true
                    }
                    if (horizontal == false) return@awaitEachGesture
                    val drag = if (horizontal == null && hit && order.size > 1) {
                        val held = Lift(order[from],from,initialCenter,down.position.x / width)
                        lift = held
                        motion.browse = initialCenter
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        held
                    } else {
                        panning = true
                        pan(firstDelta / width)
                        null
                    }
                    while (true) {
                        val event = awaitPointerEvent(if (drag != null) PointerEventPass.Initial else PointerEventPass.Main)
                        val change = event.changes.singleOrNull() ?: break
                        if (change.id != down.id || change.isConsumed || (drag != null && lift !== drag)) break
                        val delta = change.position - down.position
                        val released = change.changedToUp()
                        change.consume()
                        if (drag != null) {
                            drag.x = (change.position.x / width).coerceIn(0f,1f)
                            drag.outside = change.position.y < -size.height*.6f || change.position.y > size.height*1.6f
                            if (abs(delta.x) > slop) drag.dragged = true
                            if (drag.dragged) locate(drag)
                            if (released) {
                                if (drag.dragged && !drag.outside) reorder(ClipMove(order,drag.id,drag.slot))
                                break
                            }
                        } else {
                            velocity.addPosition(change.uptimeMillis,change.position)
                            pan(delta.x / width)
                            if (released) {
                                panning = false
                                up(velocity.calculateVelocity().x / width)
                                break
                            }
                        }
                    }
                } finally {
                    if (panning) pan(null)
                    cancel()
                }
            }
        }) {
        val w = maxWidth
        val origin = centerUs - windowUs/2.0
        fun fraction(i: Int) = ((boundaries[i]-origin)/windowUs).toFloat()
        val first = clipAtTime(boundaries,origin.toLong())
        val last = clipAtTime(boundaries,(origin+windowUs).toLong())
        val visible = first..last
        val dense = visible.count() > 20 && visible.all { w*(fraction(it+1)-fraction(it)) < 44.dp }
        if (dense) {
            Canvas(Modifier.fillMaxSize()) {
                for (i in visible) {
                    val left = size.width * fraction(i)
                    val right = size.width * fraction(i+1)
                    drawRect(if (i == active?.from) Color.DarkGray else if (i == selected) Color(0xFF31C9C1)
                        else if (i%2 == 0) Color(0xFF455569) else Color(0xFF293546),
                        androidx.compose.ui.geometry.Offset(left,0f),
                        androidx.compose.ui.geometry.Size(right-left,size.height))
                }
            }
        } else for (i in visible) {
            val left = fraction(i)
            val right = fraction(i+1)
            if (right <= 0 || left >= 1) continue
            val x = left.coerceIn(0f,1f)
            val span = (right.coerceIn(0f,1f)-x).coerceAtLeast(.001f)
            val showTrim = selected == i && w*span >= 62.dp && active == null
            key(order[i]) {
                val card = Modifier.offset(x=w*x).width(w*span)
                    .graphicsLayer { alpha = if (i == active?.from) .28f else 1f }
                if (w*span < 44.dp) {
                    Box(card.fillMaxHeight().background(if (i == selected) Color(0xFF31C9C1)
                        else if (i%2==0) Color(0xFF455569) else Color(0xFF293546)))
                } else TimelineClipCard(clips[i], i, selected == i, card,
                    trimHandles = if (showTrim) { { handles(left >= 0, right <= 1) } } else null,
                    onClick = { if (lift == null) choose(i, x + span/2) })
            }
        }
        if (active == null) {
            if (!dense) for (i in maxOf(1,first)..last) {
                if (w*(fraction(i)-fraction(i-1)) < 64.dp || w*(fraction(i+1)-fraction(i)) < 64.dp) continue
                val x = fraction(i)
                if (x <= 0 || x >= 1) continue
                val type = clips[i-1].join.type
                FilledTonalIconButton(onClick = { join(i-1) }, modifier = Modifier.offset(x=w*x-15.dp).size(30.dp)) {
                    Icon(Icons.Default.SwapHoriz,"Join $i to ${i+1}, ${type.label}",Modifier.size(17.dp),
                        tint = if (type == ClipTransition.Cut) Color.White else MaterialTheme.colorScheme.primary)
                }
            }
            Box(Modifier.offset(x=w*cursor).width(2.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
        } else {
            val clip = clips[active.from]
            val bitmap = rememberClipFrame(clip.uri,clip.startMs)
            val destination = if (active.slot > active.from) active.slot-1 else active.slot
            val caption = if (active.outside) "Release to cancel"
                else "Moving clip ${active.from+1} to ${destination+1}"
            val accent = MaterialTheme.colorScheme.primary
            val width = minOf(138.dp,w*.56f)
            val scale by animateFloatAsState(if (active.outside) .88f else 1f,label="Lift")
            Surface(Modifier.offset(x=(w*active.x-width/2).coerceIn(0.dp,w-width),y=2.dp)
                .width(width).height(56.dp).graphicsLayer { scaleX=scale; scaleY=scale; alpha=.94f },
                shape=RoundedCornerShape(7.dp), shadowElevation=8.dp,
                border=androidx.compose.foundation.BorderStroke(2.dp,accent)) {
                Box {
                    if (bitmap != null) Image(bitmap,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                    Text(caption,Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Color(0xDD11141C)).padding(4.dp),
                        style=MaterialTheme.typography.labelSmall,color=Color.White,maxLines=1)
                }
            }
            if (!active.outside) {
                val x = (w*fraction(active.slot)-2.dp).coerceIn(0.dp,maxOf(0.dp,w-4.dp))
                Box(Modifier.offset(x=x).width(4.dp).fillMaxHeight().background(accent)
                    .semantics { contentDescription="Insert at position ${destination+1}" })
            }
        }
    }
}
