package com.framevideoeditor

internal enum class MaskShape(val label: String, val shaderId: Float) {
    None("Off", 0f),
    Oval("Oval", 1f),
    Rectangle("Rectangle", 2f),
    Diamond("Diamond", 3f)
}

internal data class ClipMask(
    val shape: MaskShape = MaskShape.None,
    val x: Float = 0f,
    val y: Float = 0f,
    val size: Float = .75f,
    val rotation: Float = 0f,
    val feather: Float = .1f,
    val inverted: Boolean = false
) {
    val enabled: Boolean get() = shape != MaskShape.None

    fun value(channel: EditChannel): Float = when (channel) {
        EditChannel.MaskX -> x
        EditChannel.MaskY -> y
        EditChannel.MaskSize -> size
        EditChannel.MaskRotation -> rotation
        EditChannel.MaskFeather -> feather
        else -> channel.neutral
    }

    fun withValue(channel: EditChannel, value: Float): ClipMask = when (channel) {
        EditChannel.MaskX -> copy(x = value)
        EditChannel.MaskY -> copy(y = value)
        EditChannel.MaskSize -> copy(size = value)
        EditChannel.MaskRotation -> copy(rotation = value)
        EditChannel.MaskFeather -> copy(feather = value)
        else -> this
    }

    fun at(curves: EditCurves, timeMs: Long): ClipMask {
        if (!enabled) return this
        return curves.entries.fold(this) { current, (channel, points) ->
            if (channel.mask) current.withValue(channel, points.valueAt(timeMs)) else current
        }
    }
}
