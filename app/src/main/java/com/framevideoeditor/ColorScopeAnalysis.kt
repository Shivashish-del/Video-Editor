package com.framevideoeditor

internal const val SCOPE_LEVELS = 101

internal enum class ScopeMode(val label: String) {
    Waveform("Waveform"), Parade("RGB Parade"), Histogram("Histogram"), Vector("Vectorscope")
}

internal class ScopeFrame(
    val columns: Int,
    val traces: Array<IntArray>,
    val histogram: IntArray,
    val chroma: IntArray,
    val nearBlack: Int,
    val nearWhite: Int,
    val total: Int
)

internal fun analyzeScopeFrame(argb: IntArray, columns: Int): ScopeFrame {
    val traces = Array(4) { IntArray(columns * SCOPE_LEVELS) }
    val histogram = IntArray(SCOPE_LEVELS)
    val chroma = IntArray(SCOPE_LEVELS * SCOPE_LEVELS)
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
        chroma[chromaIndex(red, green, blue)]++
        if (luma <= 2) black++
        if (luma >= 98) white++
    }
    return ScopeFrame(columns, traces, histogram, chroma, black, white, argb.size)
}

// Rec.709 Cb runs left to right, positive Cr is above the neutral center.
internal fun chromaIndex(red: Int, green: Int, blue: Int): Int {
    val y = red * 2126 + green * 7152 + blue * 722
    val cb = (blue * 10000 - y) * 100
    val cr = (red * 10000 - y) * 100
    val x = (cb + 255 * 9278 * 101) / (255 * 9278 * 2)
    val row = (255 * 7874 * 101 - cr) / (255 * 7874 * 2)
    return row * SCOPE_LEVELS + x
}
