package com.framevideoeditor

import java.util.Locale
import kotlin.math.roundToLong

internal class ProjectClock(val maps: List<ClipTimeMap>) {
    val cuts = maps.runningFold(0L) { start, clock -> start + clock.durationUs }
    val total = cuts.last()
    val base = maxOf(12_000_000L, total / 18)
    val minimum = minOf(500_000L, total).coerceAtLeast(1L)

    fun position(index: Int, sourceMs: Long) =
        (cuts.getOrNull(index) ?: 0L) + (maps.getOrNull(index)?.outputAt(sourceMs * 1000) ?: 0L)

    fun locate(timeUs: Long): Pair<Int, Long> {
        val target = timeUs.coerceIn(0,total)
        val index = clipAtTime(cuts, target)
        return index to (maps[index].sourceAt(target-cuts[index]) / 1000)
    }

    // Zero is a persistent fit mode, including after inserting, trimming or retiming clips.
    fun window(zoom: Float): Long = if (zoom <= 0f) total.coerceAtLeast(1)
        else (base / zoom.toDouble()).roundToLong().coerceIn(minimum, maxOf(total,base))

    fun zoomBy(zoom: Float, factor: Float): Float {
        if (!factor.isFinite() || factor <= 0f || total == 0L) return zoom
        val target = window(zoom) / factor.toDouble()
        if (target >= total && factor <= 1f) return 0f
        return (base / target.coerceIn(minimum.toDouble(),total.toDouble())).toFloat()
    }
}

internal fun projectStamp(us: Long, millis: Boolean = true): String {
    val ms = (us.coerceAtLeast(0L)+500)/1000
    val base = if (ms < 3600000) String.format(Locale.ROOT,"%d:%02d",ms/60000,ms/1000%60)
        else String.format(Locale.ROOT,"%d:%02d:%02d",ms/3600000,ms/60000%60,ms/1000%60)
    return if (millis) base + String.format(Locale.ROOT,".%03d",ms%1000) else base
}

internal fun parseProjectTime(value: String, totalUs: Long): Long? {
    val parts = value.trim().split(':')
    if (parts.size !in 1..3) return null
    val tail = parts.last().split('.')
    if (tail.size > 2 || (tail.size == 2 && tail[1].length !in 1..3)) return null
    val units = parts.dropLast(1) + tail.first()
    if ((units + tail.drop(1)).any { part -> part.isEmpty() || part.any { it !in '0'..'9' } }) return null
    var seconds = 0L
    for ((i,part) in units.withIndex()) {
        val number = part.toIntOrNull() ?: return null
        if (i > 0 && number > 59) return null
        seconds = seconds * 60 + number
        if (seconds > totalUs / 1000000 + 1) return null
    }
    val us = seconds*1000000 + tail.getOrNull(1).orEmpty().padEnd(3,'0').toLong()*1000
    if (us > totalUs + 499) return null
    return if (us >= totalUs-500) totalUs else us
}
