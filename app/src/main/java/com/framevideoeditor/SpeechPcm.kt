package com.framevideoeditor

import java.io.File
import kotlin.math.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

// Resample on a continuous frame clock. A windowed low-pass filter suppresses
// frequencies that would otherwise fold into the voice band during downsampling.
internal suspend fun File.speechSamples(rate: Int, channels: Int, consume: (ShortArray, Int) -> Unit) {
    require(rate in 8000..192000 && channels in 1..2)
    val frames = (length() / (2 * channels)).toInt()
    if (frames == 0) return
    val cutoff = min(1.0, 15000.0 / rate)
    val taps = 48
    val filters = Array(160) { phase ->
        val weights = DoubleArray(taps) { i ->
            val x = i - 23 - phase / 160.0
            val sinc = if (x == 0.0) cutoff else sin(PI * cutoff * x) / (PI * x)
            sinc * (0.5 + 0.5 * cos(PI * x / 24))
        }
        val sum = weights.sum()
        FloatArray(taps) { (weights[it] / sum).toFloat() }
    }
    val samples = ShortArray(4000)
    val ring = FloatArray(128)
    var next = 0
    var count = 0
    inputStream().buffered().use { input ->
        val bytes = ByteArray(32768)
        var pos = 0
        var end = 0
        fun sample(): Int {
            if (pos == end) {
                end = input.read(bytes)
                check(end > 0 && end % 2 == 0) { "Incomplete audio sample." }
                pos = 0
            }
            return (bytes[pos++].toInt() and 255) or (bytes[pos++].toInt() shl 8)
        }
        val context = currentCoroutineContext()
        for (i in 0 until (frames.toLong()*16000/rate).toInt()) {
            if (count == 0) context.ensureActive()
            val clock = i.toLong() * rate
            val center = (clock / 16000).toInt()
            while (next <= center + 24) {
                val v = if (next >= frames) 0 else if (channels == 1) sample() else (sample()+sample())/2
                ring[next++ and 127] = v.toFloat()
            }
            val filter = filters[(clock % 16000 / 100).toInt()]
            var value = 0f
            for (k in filter.indices) value += ring[(center-23+k) and 127] * filter[k]
            samples[count++] = value.roundToInt().coerceIn(-32768,32767).toShort()
            if (count == samples.size) {
                consume(samples,count)
                count = 0
            }
        }
        if (count > 0) consume(samples,count)
    }
}
