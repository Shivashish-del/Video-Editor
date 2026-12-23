package com.framevideoeditor

import android.graphics.Matrix
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.RgbMatrix

internal enum class ClipTransition(val label: String) {
    Cut("Cut"), Dip("Dip to Black"), Slide("Slide through Black")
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

@UnstableApi
internal class TransitionRenderer(initial: ClipTransitionWindows = ClipTransitionWindows(null, null)) {
    @Volatile var windows = initial

    val effects: List<Effect> = listOf(
        MatrixTransformation { timeUs ->
            val (incoming, outgoing) = windows
            val shift = when {
                incoming?.type == ClipTransition.Slide && timeUs < incoming.endUs -> 2f * (1f - incoming.progress(timeUs))
                outgoing?.type == ClipTransition.Slide && timeUs > outgoing.startUs -> -2f * outgoing.progress(timeUs)
                else -> 0f
            }
            Matrix().apply { setTranslate(shift, 0f) }
        },
        RgbMatrix { timeUs, _ ->
            val (incoming, outgoing) = windows
            val light = when {
                incoming?.type == ClipTransition.Dip && timeUs < incoming.endUs -> incoming.progress(timeUs)
                outgoing?.type == ClipTransition.Dip && timeUs > outgoing.startUs -> 1f - outgoing.progress(timeUs)
                else -> 1f
            }
            floatArrayOf(
                light, 0f, 0f, 0f,
                0f, light, 0f, 0f,
                0f, 0f, light, 0f,
                0f, 0f, 0f, 1f
            )
        }
    )
}
