package com.framevideoeditor

internal enum class EditChannel(val label: String, val range: ClosedFloatingPointRange<Float>, val neutral: Float) {
    Brightness("Brightness", -1f..1f, 0f),
    Contrast("Contrast", .5f..1.5f, 1f),
    Saturation("Saturation", 0f..2f, 1f),
    Blur("Blur", 0f..1f, 0f),
    Vignette("Vignette", 0f..1f, 0f),
    Glow("Glow", 0f..1f, 0f),
    Shadows("Deep Shadows", 0f..1f, 0f),
    RgbSplit("RGB Split", 0f..1f, 0f),
    Mosaic("Mosaic", 0f..1f, 0f),
    X("X tilt", -80f..80f, 0f),
    Y("Y tilt", -80f..80f, 0f),
    Z("Z rotation", -180f..180f, 0f);

    val effect: FinishEffect? get() = FinishEffect.entries.firstOrNull { it.name == name }
}

internal data class EditKeyframe(val timeMs: Long, val value: Float)
internal typealias EditCurves = Map<EditChannel, List<EditKeyframe>>

internal fun List<EditKeyframe>.valueAt(timeMs: Long): Float {
    val result = binarySearchBy(timeMs) { it.timeMs }
    if (result >= 0) return this[result].value
    val right = -result - 1
    if (right == 0) return first().value
    if (right == size) return last().value
    val from = this[right - 1]
    val to = this[right]
    val fraction = (timeMs - from.timeMs).toFloat() / (to.timeMs - from.timeMs)
    return from.value + (to.value - from.value) * fraction
}

internal fun EditCurves.withKey(channel: EditChannel, timeMs: Long, value: Float, startMs: Long, base: Float): EditCurves {
    val existing = this[channel].orEmpty()
    val initial = if (existing.isEmpty() && timeMs > startMs) listOf(EditKeyframe(startMs, base)) else existing
    return this + (channel to (initial.filterNot { it.timeMs == timeMs } + EditKeyframe(timeMs, value)).sortedBy { it.timeMs })
}

internal fun VideoLook.withValue(channel: EditChannel, value: Float): VideoLook = when (channel) {
    EditChannel.Brightness -> copy(brightness = value)
    EditChannel.Contrast -> copy(contrast = value)
    EditChannel.Saturation -> copy(saturation = value)
    EditChannel.Blur -> copy(blur = value)
    EditChannel.Vignette -> copy(vignette = value)
    else -> channel.effect?.let { copy(strengths = if (value == 0f) strengths - it else strengths + (it to value)) } ?: this
}

internal fun VideoLook.value(channel: EditChannel): Float = when (channel) {
    EditChannel.Brightness -> brightness
    EditChannel.Contrast -> contrast
    EditChannel.Saturation -> saturation
    EditChannel.Blur -> blur
    EditChannel.Vignette -> vignette
    else -> strengths[channel.effect] ?: 0f
}

internal fun VideoTransform.withValue(channel: EditChannel, value: Float): VideoTransform = when (channel) {
    EditChannel.X -> copy(x = value)
    EditChannel.Y -> copy(y = value)
    EditChannel.Z -> copy(z = value)
    else -> this
}

internal fun VideoTransform.value(channel: EditChannel): Float = when (channel) {
    EditChannel.X -> x
    EditChannel.Y -> y
    EditChannel.Z -> z
    else -> 0f
}

internal fun VideoLook.at(curves: EditCurves, timeMs: Long): VideoLook =
    curves.entries.fold(this) { look, (channel, keys) -> look.withValue(channel, keys.valueAt(timeMs)) }

internal fun VideoTransform.at(curves: EditCurves, timeMs: Long): VideoTransform =
    curves.entries.fold(this) { transform, (channel, keys) -> transform.withValue(channel, keys.valueAt(timeMs)) }
