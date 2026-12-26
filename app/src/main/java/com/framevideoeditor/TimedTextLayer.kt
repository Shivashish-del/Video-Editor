package com.framevideoeditor

import android.graphics.Color
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import androidx.media3.common.OverlaySettings
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextOverlay

internal data class TimedTextLayer(
    val id: String,
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val x: Float = 0f,
    val y: Float = 0f,
    val curves: EditCurves = emptyMap(),
    val followsNull: Boolean = false,
    val textEffectsStrength: Map<FinishEffect, Float> = emptyMap()
) {
    fun visibleAt(timeMs: Long): Boolean = timeMs in startMs until endMs

    fun within(clipStart: Long, clipEnd: Long): TimedTextLayer? {
        val start = maxOf(startMs, clipStart)
        val end = minOf(endMs, clipEnd)
        return if (end > start) copy(startMs = start, endMs = end) else null
    }

    fun poseAt(timeMs: Long) = EffectKeyframe(0f, x, y, 1f, 0f).at(curves, timeMs)

    fun baseValue(channel: EditChannel): Float = when (channel) {
        EditChannel.TextX -> x
        EditChannel.TextY -> y
        else -> channel.neutral
    }

    fun movedTo(x: Float, y: Float, timeMs: Long): TimedTextLayer {
        var updated = curves
        if (EditChannel.TextX in curves) updated = updated.withKey(EditChannel.TextX, timeMs, x, startMs, this.x)
        if (EditChannel.TextY in curves) updated = updated.withKey(EditChannel.TextY, timeMs, y, startMs, this.y)
        return copy(x = if (EditChannel.TextX in curves) this.x else x,
            y = if (EditChannel.TextY in curves) this.y else y, curves = updated)
    }
}

internal fun newTextLayer(id: String, playhead: Long, clipStart: Long, clipEnd: Long): TimedTextLayer? {
    if (clipEnd <= clipStart) return null
    val start = if (playhead >= clipEnd) (clipEnd - 3_000).coerceAtLeast(clipStart)
        else playhead.coerceAtLeast(clipStart)
    return TimedTextLayer(id, "", start, start + minOf(3_000, clipEnd - start))
}

@UnstableApi
internal fun TimedTextLayer.asOverlay(startUs: Long, endUs: Long, sourceMs: (Long) -> Long = { it / 1_000 }, rigAt: (Long) -> LayerRig): TextOverlay {
    fun labelFor(value: String) = SpannableString(value.ifEmpty { " " }).apply {
        setSpan(ForegroundColorSpan(Color.WHITE), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    val hidden = labelFor(" ")
    var lastText = text
    var lastLabel = labelFor(text)
    fun frame(timeUs: Long) = textEffectFrame(sourceMs(timeUs), (timeUs - startUs) / 1_000, (endUs - startUs) / 1_000)
    val hiddenSettings = StaticOverlaySettings.Builder().setAlphaScale(0f).build()
    return object : TextOverlay() {
        override fun getText(presentationTimeUs: Long): SpannableString {
            if (presentationTimeUs !in startUs until endUs) return hidden
            val rendered = frame(presentationTimeUs).label
            if (rendered != lastText) {
                lastText = rendered
                lastLabel = labelFor(rendered)
            }
            return lastLabel
        }

        override fun getVertexTransformation(presentationTimeUs: Long): FloatArray =
            rigAt(presentationTimeUs).vertexTransform(super.getVertexTransformation(presentationTimeUs))

        override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
            if (presentationTimeUs !in startUs until endUs) return hiddenSettings
            val appearance = frame(presentationTimeUs)
            if (appearance.label.isEmpty()) return hiddenSettings
            val key = appearance.pose
            val rig = rigAt(presentationTimeUs)
            val scale = (key.scale / (1f - rig.depth.coerceIn(-.8f, .8f) * .65f)).coerceIn(.2f, 2.8f)
            return StaticOverlaySettings.Builder()
                .setBackgroundFrameAnchor((key.x + rig.x).coerceIn(-.9f, .9f), (key.y + rig.y).coerceIn(-.9f, .9f))
                .setScale(scale, scale).setRotationDegrees(key.rotation + rig.rotation)
                .setAlphaScale(key.opacity).build()
        }
    }
}
