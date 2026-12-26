package com.framevideoeditor

import kotlin.math.roundToLong

/** Piecewise-constant speed mapping used by Media3 and by source-time editing controls. */
internal class ClipTimeMap(
    private val sourceBoundariesUs: LongArray,
    private val speeds: FloatArray
) {
    private val outputBoundariesUs = LongArray(sourceBoundariesUs.size).apply {
        for (index in 1 until size) {
            this[index] = this[index - 1] +
                ((sourceBoundariesUs[index] - sourceBoundariesUs[index - 1]) / speeds[index - 1].toDouble()).roundToLong()
        }
    }
    val durationUs: Long get() = outputBoundariesUs.last()

    private fun LongArray.segmentAt(timeUs: Long): Int {
        val index = binarySearch(timeUs)
        return (if (index >= 0) index else -index - 2).coerceIn(speeds.indices)
    }

    fun speedAt(sourceUs: Long): Float = speeds[sourceBoundariesUs.segmentAt(sourceUs)]

    fun nextChangeAfter(sourceUs: Long): Long? {
        val index = sourceBoundariesUs.segmentAt(sourceUs) + 1
        return sourceBoundariesUs.getOrNull(index)?.takeIf { it > sourceUs }
    }

    fun outputAt(sourceUs: Long): Long {
        val time = sourceUs.coerceIn(0L, sourceBoundariesUs.last())
        val index = sourceBoundariesUs.segmentAt(time)
        return outputBoundariesUs[index] + ((time - sourceBoundariesUs[index]) / speeds[index].toDouble()).roundToLong()
    }

    fun sourceAt(outputUs: Long): Long {
        if (outputUs >= durationUs) return sourceBoundariesUs.last()
        val time = outputUs.coerceIn(0L, durationUs)
        val index = outputBoundariesUs.segmentAt(time)
        return (sourceBoundariesUs[index] + ((time - outputBoundariesUs[index]) * speeds[index].toDouble()).roundToLong())
            .coerceAtMost(sourceBoundariesUs[index + 1])
    }
}

/** Keep speed changes attached to their original source frames when a clip is trimmed or split. */
internal fun Clip.withTrim(fromMs: Long, toMs: Long): Clip {
    val oldDuration = length()
    if (oldDuration <= 0 || speedPoints.isEmpty() || fromMs == startMs && toMs == endMs) {
        return copy(startMs = fromMs, endMs = toMs)
    }
    val from = (fromMs - startMs).toDouble() / oldDuration
    val to = (toMs - startMs).toDouble() / oldDuration
    val remaining = speedPoints.asSequence().filter { it.progress > from && it.progress < to }
        .map { it.copy(progress = ((it.progress - from) / (to - from)).toFloat()) }
        .filter { it.progress > 0f && it.progress < 1f }.toList()
    val points = listOf(SpeedPoint(0f, speedAt(from.toFloat()))) + remaining + SpeedPoint(1f, speedAt(to.toFloat()))
    return copy(startMs = fromMs, endMs = toMs, speedPoints = points)
}
