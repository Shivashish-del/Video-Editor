package com.framevideoeditor

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

internal enum class MotionEasing(val label: String) {
    Linear("Linear"), EaseIn("Ease in"), EaseOut("Ease out"), EaseInOut("Ease in/out"), Bounce("Bounce"), Elastic("Elastic");

    fun evaluate(t: Float): Float = when (this) {
        Linear -> t
        EaseIn -> t * t
        EaseOut -> t * (2f - t)
        EaseInOut -> t * t * (3f - 2f * t)
        Bounce -> {
            val adjusted = when {
                t < 1f / 2.75f -> t
                t < 2f / 2.75f -> t - 1.5f / 2.75f
                t < 2.5f / 2.75f -> t - 2.25f / 2.75f
                else -> t - 2.625f / 2.75f
            }
            7.5625f * adjusted * adjusted + when {
                t < 1f / 2.75f -> 0f
                t < 2f / 2.75f -> 0.75f
                t < 2.5f / 2.75f -> 0.9375f
                else -> 0.984375f
            }
        }
        Elastic -> if (t == 0f || t == 1f) t else (2.0.pow(-10.0 * t) * sin((10 * t - 0.75) * 2 * PI / 3) + 1).toFloat()
    }
}

internal data class EffectKeyframe(
    val progress: Float,
    val x: Float,
    val y: Float,
    val scale: Float,
    val rotation: Float,
    val opacity: Float = 1f,
    val easing: MotionEasing = MotionEasing.Linear
)

internal fun interpolateEffect(points: List<EffectKeyframe>, progress: Float): EffectKeyframe {
    if (points.isEmpty()) return EffectKeyframe(progress, 0f, 0f, 1f, 0f)
    val sorted = points.sortedBy { it.progress }
    if (progress <= sorted.first().progress) return sorted.first()
    if (progress >= sorted.last().progress) return sorted.last()
    val right = sorted.indexOfFirst { it.progress >= progress }
    val a = sorted[right - 1]
    val b = sorted[right]
    val fraction = ((progress - a.progress) / (b.progress - a.progress)).coerceIn(0f, 1f)
    val t = a.easing.evaluate(fraction)
    fun mix(start: Float, end: Float) = start + (end - start) * t
    return EffectKeyframe(progress, mix(a.x, b.x), mix(a.y, b.y),
        mix(a.scale, b.scale).coerceIn(0.2f, 2.5f), mix(a.rotation, b.rotation),
        mix(a.opacity, b.opacity).coerceIn(0f, 1f), a.easing)
}

internal enum class TextMotion(val label: String) {
    Fade("Fade"), Slide("Slide"), Zoom("Zoom"), Spin("Spin"), Shake("Shake"),
    Pulse("Pulse"), Wobble("Wobble"), Pop("Pop"), Drift("Drift");

    fun keyframes(x: Float, y: Float, duration: Float, strength: Float, easing: MotionEasing): List<EffectKeyframe> {
        val rest = EffectKeyframe(0f, x, y, 1f, 0f, easing = easing)
        val frames = when (this) {
            Fade -> listOf(rest.copy(opacity = 1f - strength), rest)
            Slide -> listOf(rest.copy(x = x - 0.65f * strength), rest)
            Zoom -> listOf(rest.copy(scale = 1f - 0.75f * strength), rest)
            Spin -> listOf(rest.copy(rotation = -180f * strength), rest)
            Shake -> listOf(rest, rest.copy(x = x - 0.12f * strength), rest.copy(x = x + 0.12f * strength), rest)
            Pulse -> listOf(rest, rest.copy(scale = 1f + 0.25f * strength), rest)
            Wobble -> listOf(rest, rest.copy(rotation = -18f * strength), rest.copy(rotation = 18f * strength), rest)
            Pop -> listOf(rest.copy(scale = 1f - 0.65f * strength), rest.copy(scale = 1f + 0.2f * strength), rest)
            Drift -> listOf(rest.copy(y = y - 0.22f * strength), rest)
        }
        return frames.mapIndexed { index, frame -> frame.copy(progress = duration * index / frames.lastIndex) }
    }
}
