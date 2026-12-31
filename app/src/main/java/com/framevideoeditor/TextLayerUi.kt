package com.framevideoeditor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import kotlin.math.roundToLong
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun KeyframeRhombus(color: Color, keyed: Boolean = false, description: String? = "Keyframes") {
    Canvas(Modifier.size(26.dp).semantics { if (description != null) contentDescription = description }) {
        val unit = size.width / 26f
        val weight = 1.7f * unit
        fun line(x: Float, y: Float, x2: Float, y2: Float) {
            drawLine(color, androidx.compose.ui.geometry.Offset(x * unit, y * unit),
                androidx.compose.ui.geometry.Offset(x2 * unit, y2 * unit), weight)
        }
        val outline = Path().apply {
            moveTo(12 * unit, 5 * unit)
            lineTo(19 * unit, 14 * unit)
            lineTo(12 * unit, 23 * unit)
            lineTo(5 * unit, 14 * unit)
            close()
        }
        drawPath(outline, color, style = Stroke(weight))
        line(18f, 6f, 24f, 14f)
        line(24f, 14f, 18f, 22f)
        line(0f, 5f, 7f, 5f)
        if (!keyed) line(3.5f, 1.5f, 3.5f, 8.5f)
    }
}

@Composable
internal fun PreviewTextInput(
    text: String, onChange: (String) -> Unit, onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        focus.requestFocus()
        keyboard?.show()
    }
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        value = text, onValueChange = onChange, singleLine = true,
        textStyle = MaterialTheme.typography.titleMedium.copy(color = Color.White, textAlign = TextAlign.Center),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier.fillMaxWidth(.82f).focusRequester(focus).semantics { contentDescription = "Video text" },
        decorationBox = { input ->
            Surface(color = Color(0xDC101419), shape = RoundedCornerShape(8.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, colors.primary)) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                    if (text.isEmpty()) Text("Type here", color = colors.onSurfaceVariant, style = MaterialTheme.typography.titleMedium)
                    input()
                }
            }
        }
    )
}

@Composable
internal fun PreviewTextLayer(
    layer: TimedTextLayer, pose: EffectKeyframe, rig: LayerRig, width: Dp, height: Dp,
    selected: Boolean, modifier: Modifier = Modifier, label: String = layer.text, onSelect: () -> Unit,
    onDragStart: () -> Unit, onDrag: (Float, Float) -> Unit
) {
    val select by rememberUpdatedState(onSelect)
    val start by rememberUpdatedState(onDragStart)
    val move by rememberUpdatedState(onDrag)
    if (label.isEmpty() && !selected) return
    Text(label.ifEmpty { " " }, color = Color.White, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
        modifier = modifier.offset(x = width * ((pose.x + rig.x) / 2f), y = -height * ((pose.y + rig.y) / 2f))
            .widthIn(max = width * .88f)
            .graphicsLayer {
                val scale = pose.scale / (1f - rig.depth.coerceIn(-.8f, .8f) * .65f)
                scaleX = scale
                scaleY = scale
                rotationX = rig.tiltX
                rotationY = rig.tiltY
                rotationZ = -(pose.rotation + rig.rotation)
                alpha = pose.opacity
            }
            .background(if (selected) Color(0xBB183438) else Color(0x66000000), RoundedCornerShape(4.dp))
            .clickable { select() }
            .pointerInput(layer.id, width, height) {
                detectDragGestures(onDragStart = { start() }) { change, delta ->
                    change.consume()
                    move(delta.x * 2f / width.toPx().coerceAtLeast(1f), -delta.y * 2f / height.toPx().coerceAtLeast(1f))
                }
            }
            .padding(horizontal = 6.dp, vertical = 3.dp))
}

@Composable
internal fun TextTimelineStrip(layer: TimedTextLayer, startMs: Long, endMs: Long, selected: Boolean, move: (Long) -> Unit, onSelect: () -> Unit) {
    TimedLayerStrip(layer.text, layer.startMs, layer.endMs, startMs, endMs, selected,
        Color(0xFF705331), Color(0xFF473621), Color(0xFFFFD7A0), move, onSelect)
}

@Composable
internal fun TimedLayerStrip(
    label: String, layerStartMs: Long, layerEndMs: Long, clipStartMs: Long, clipEndMs: Long,
    selected: Boolean, activeColor: Color, inactiveColor: Color, labelColor: Color, move: ((Long) -> Unit)? = null,
    onSelect: () -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(32.dp)) {
        val span = clipEndMs - clipStartMs
        val start = maxOf(clipStartMs, layerStartMs)
        val end = minOf(clipEndMs, layerEndMs)
        if (span <= 0 || end <= start) return@BoxWithConstraints
        var drag by remember(start, end) { mutableFloatStateOf(0f) }
        val update by rememberUpdatedState(move)
        val pixels = constraints.maxWidth.coerceAtLeast(1)
        fun target() = (start + (drag.toDouble() * span / pixels).roundToLong())
            .coerceIn(clipStartMs, clipEndMs - (end - start))
        val left = maxWidth * ((target() - clipStartMs).toFloat() / span)
        val gesture = if (move == null) Modifier else Modifier.pointerInput(start, end, pixels, clipStartMs, clipEndMs) {
            detectHorizontalDragGestures(
                onDragCancel = { drag = 0f },
                onDragEnd = {
                    val at = target()
                    drag = 0f
                    if (at != start) update?.invoke(at)
                }
            ) { change, dx ->
                change.consume()
                drag += dx
            }
        }
        val width = (maxWidth * ((end - start).toFloat() / span)).coerceAtLeast(70.dp).coerceAtMost(maxWidth)
        Surface(onClick = onSelect, modifier = Modifier.offset(x = left.coerceAtMost(maxWidth - width)).width(width).fillMaxHeight().then(gesture),
            color = if (selected) activeColor else inactiveColor, contentColor = labelColor,
            shape = RoundedCornerShape(6.dp)) {
            Box(Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
