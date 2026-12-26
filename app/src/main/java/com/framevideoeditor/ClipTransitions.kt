package com.framevideoeditor

import android.graphics.Matrix
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.RgbMatrix

internal enum class ClipTransition(val label: String) {
    Cut("Cut"), Dip("Dip to Black"), Slide("Slide through Black"),
    DipWhite("Dip to White"), SlideUp("Slide Up"), Zoom("Zoom through Black")
}

internal data class TransitionJoin(val type: ClipTransition = ClipTransition.Cut, val durationMs: Long = 600) {
    fun halfDuration(left: Clip, right: Clip): Long =
        if (type == ClipTransition.Cut) 0L else minOf(durationMs / 2, left.length() / 2, right.length() / 2)
}

internal data class TransitionWindow(val type: ClipTransition, val startUs: Long, val endUs: Long)

internal data class ClipTransitionWindows(val incoming: TransitionWindow?, val outgoing: TransitionWindow?)

internal fun List<Clip>.transitionWindows(index: Int, timeUs: (Long) -> Long): ClipTransitionWindows {
    val clip = this[index]
    val incoming = getOrNull(index - 1)?.let { prior ->
        val half = prior.join.halfDuration(prior, clip)
        if (half > 0) TransitionWindow(prior.join.type, timeUs(0), timeUs(half)) else null
    }
    val outgoing = getOrNull(index + 1)?.let { next ->
        val half = clip.join.halfDuration(clip, next)
        if (half > 0) TransitionWindow(clip.join.type, timeUs(clip.length() - half), timeUs(clip.length())) else null
    }
    return ClipTransitionWindows(incoming, outgoing)
}

private fun TransitionWindow.progress(timeUs: Long): Float =
    ((timeUs - startUs).toFloat() / (endUs - startUs).coerceAtLeast(1)).coerceIn(0f, 1f)

internal data class TransitionVisual(
    val x: Float = 0f, val y: Float = 0f, val scale: Float = 1f,
    val brightness: Float = 1f, val white: Float = 0f
)

internal fun ClipTransitionWindows.visualAt(timeUs: Long): TransitionVisual {
    val entering = incoming?.takeIf { timeUs < it.endUs }
    val leaving = outgoing?.takeIf { timeUs > it.startUs }
    val window = entering ?: leaving ?: return TransitionVisual()
    val coverage = if (entering != null) 1f - window.progress(timeUs) else window.progress(timeUs)
    val direction = if (entering != null) 1f else -1f
    return when (window.type) {
        ClipTransition.Cut -> TransitionVisual()
        ClipTransition.Dip -> TransitionVisual(brightness = 1f - coverage)
        ClipTransition.Slide -> TransitionVisual(x = direction * 2f * coverage)
        ClipTransition.DipWhite -> TransitionVisual(brightness = 1f - coverage, white = coverage)
        ClipTransition.SlideUp -> TransitionVisual(y = -direction * 2f * coverage)
        ClipTransition.Zoom -> TransitionVisual(scale = 1f + .55f * coverage, brightness = 1f - coverage)
    }
}

@UnstableApi
internal class TransitionRenderer(initial: ClipTransitionWindows = ClipTransitionWindows(null, null), private val sourceTimeUs: (Long) -> Long = { it }) {
    @Volatile var windows = initial

    val effects: List<Effect> = listOf(
        MatrixTransformation { timeUs ->
            val visual = windows.visualAt(sourceTimeUs(timeUs))
            Matrix().apply {
                setScale(visual.scale, visual.scale)
                postTranslate(visual.x, visual.y)
            }
        },
        RgbMatrix { timeUs, _ ->
            val visual = windows.visualAt(sourceTimeUs(timeUs))
            val light = visual.brightness
            floatArrayOf(
                light, 0f, 0f, 0f,
                0f, light, 0f, 0f,
                0f, 0f, light, 0f,
                visual.white, visual.white, visual.white, 1f
            )
        }
    )
}
