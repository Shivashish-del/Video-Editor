package com.framevideoeditor

internal const val SCOPE_LEVELS = 101

internal enum class ScopeMode(val label: String) {
    Waveform("Waveform"), Parade("RGB Parade"), Histogram("Histogram")
}

internal class ScopeFrame(
    val columns: Int,
    val traces: Array<IntArray>,
    val histogram: IntArray,
    val nearBlack: Int,
    val nearWhite: Int,
    val total: Int
)

internal fun analyzeScopeFrame(argb: IntArray, columns: Int): ScopeFrame {
    val traces = Array(4) { IntArray(columns * SCOPE_LEVELS) }
    val histogram = IntArray(SCOPE_LEVELS)
    var black = 0
    var white = 0
    for (index in argb.indices) {
        val pixel = argb[index]
        val red = (pixel ushr 16) and 255
        val green = (pixel ushr 8) and 255
        val blue = pixel and 255
        val luma = (red * 2126 + green * 7152 + blue * 722 + 12_750) / 25_500
        val column = (index % columns) * SCOPE_LEVELS
        traces[0][column + luma]++
        traces[1][column + (red * 100 + 127) / 255]++
        traces[2][column + (green * 100 + 127) / 255]++
        traces[3][column + (blue * 100 + 127) / 255]++
        histogram[luma]++
        if (luma <= 2) black++
        if (luma >= 98) white++
    }
    return ScopeFrame(columns, traces, histogram, black, white, argb.size)
}
