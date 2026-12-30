package com.framevideoeditor

import kotlin.math.roundToInt

internal enum class ToneChannel { Master, Red, Green, Blue }
internal data class TonePoint(val x: Int, val y: Int)
internal val identityTone = listOf(TonePoint(0,0), TonePoint(255,255))
internal typealias ToneCurves = Map<ToneChannel, List<TonePoint>>

// Shape-preserving cubic Hermite interpolation. Horizontal tangents at
// extrema prevent extra peaks when adjacent segments change direction.
internal fun List<TonePoint>.sampleTone(x: Float): Float {
    if (x <= 0) return first().y.toFloat()
    if (x >= 255) return last().y.toFloat()
    val i = indexOfFirst { it.x >= x } - 1
    fun slope(j: Int) = (this[j+1].y - this[j].y).toFloat() / (this[j+1].x - this[j].x)
    fun tangent(j: Int): Float {
        if (j == 0) return slope(0)
        if (j == lastIndex) return slope(j-1)
        val a = slope(j-1)
        val b = slope(j)
        return if (a*b <= 0f) 0f else 2*a*b/(a+b)
    }
    val width = this[i+1].x - this[i].x
    val t = (x - this[i].x) / width
    val u = 1f - t
    return (this[i].y * u*u*(1+2*t) + this[i+1].y * t*t*(1+2*u) +
        width*t*u*(u*tangent(i)-t*tangent(i+1))).coerceIn(0f,255f)
}

internal fun ToneCurves.lookupPixels(): IntArray {
    val master = this[ToneChannel.Master] ?: identityTone
    return IntArray(256) { x ->
        val base = master.sampleTone(x.toFloat())
        fun value(channel: ToneChannel) = (this[channel]?.sampleTone(base) ?: base).roundToInt()
        (255 shl 24) or (value(ToneChannel.Red) shl 16) or
            (value(ToneChannel.Green) shl 8) or value(ToneChannel.Blue)
    }
}
